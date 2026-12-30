package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.HallActionPayload;
import fr.colonie.core.network.HallScreenPayload;
import fr.colonie.core.network.HallScreenPayload.Action;
import fr.colonie.core.network.HallScreenPayload.Row;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.Ambition;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.Motivation;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.population.Inheritance;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.transport.Coaches;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Les prêts et la banque.
 * <ul>
 *   <li><b>Le maire</b> prête au fermier à court d'argent, sur le trésor de la ville (villages compris). Dans la
 *       colonie d'un joueur, c'est lui le maire : la demande attend sa réponse au menu de l'hôtel de ville.</li>
 *   <li><b>La banque</b> (villes et bourgs) naît d'une part du trésor. Les habitants prudents et les très riches y
 *       déposent ce qu'ils ont en trop, le joueur aussi ; elle le prête à qui veut ouvrir son atelier, regarnir son
 *       échoppe, ou, pour un marchand déjà riche, fonder une compagnie de transport.</li>
 *   <li><b>Les marchands riches</b> prêtent eux-mêmes quand ni le maire ni la banque ne le peuvent.</li>
 * </ul>
 * <b>Rien ne se crée.</b> Chaque pièce prêtée sort d'une caisse (trésor, coffre de la banque, bourse) et y revient,
 * avec des intérêts payés par l'emprunteur. Pour la banque, on a toujours : coffre + prêts en cours (hors intérêts)
 * = part de la ville + comptes + intérêts à partager ({@link Book#balanced}). Un prêt jamais rendu est une perte pour
 * le prêteur : les pièces, elles, ont été dépensées et circulent toujours.
 */
public final class Bank {
    private Bank() {
    }

    /** Pourquoi on emprunte : intérêts (en centièmes), durée et répit avant la première échéance (en jours). */
    public enum Purpose {
        HARVEST("harvest", 5, 20, 3), LAND("land", 5, 60, 5), WORKSHOP("workshop", 10, 40, 5),
        STOCK("stock", 10, 20, 3), COMPANY("company", 10, 50, 10), PLAYER("player", 10, 14, 14);

        public final String id;
        final int rate, term, grace;

        Purpose(String id, int rate, int term, int grace) {
            this.id = id;
            this.rate = rate;
            this.term = term;
            this.grace = grace;
        }

        Component label() {
            return Component.translatable("bank.colonie.purpose." + id);
        }

        static Purpose byId(String id) {
            for (Purpose p : values()) if (p.id.equals(id)) return p;
            return HARVEST;
        }
    }

    /** Qui prête : le trésor (le maire), la banque, ou un habitant. */
    public enum Lender { TOWN, BANK, PERSON }

    /** Un prêt en cours. Le capital restant est de l'argent sorti ; les intérêts restants ne sont qu'une promesse. */
    public static final class Loan {
        final UUID borrower;
        final String name;
        final boolean player;
        final Purpose purpose;
        final long amount, start;
        Lender from;
        @Nullable
        UUID lender;
        long principal, interest;

        Loan(UUID borrower, String name, boolean player, Purpose purpose, long amount, long interest, long start, Lender from, @Nullable UUID lender) {
            this.borrower = borrower;
            this.name = name;
            this.player = player;
            this.purpose = purpose;
            this.amount = amount;
            this.start = start;
            this.from = from;
            this.lender = lender;
            this.principal = amount;
            this.interest = interest;
        }

        long left() {
            return principal + interest;
        }

        long due() {
            return start + purpose.term;
        }

        long instalment() {
            long all = amount + interestOn(amount, purpose);
            long days = Math.max(1, purpose.term - purpose.grace);
            return (all + days - 1) / days;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("who", borrower);
            t.putString("name", name);
            t.putBoolean("player", player);
            t.putString("why", purpose.id);
            t.putLong("amount", amount);
            t.putLong("start", start);
            t.putInt("from", from.ordinal());
            if (lender != null) t.putUUID("lender", lender);
            t.putLong("principal", principal);
            t.putLong("interest", interest);
            return t;
        }

        static Loan load(CompoundTag t) {
            int f = Math.max(0, Math.min(Lender.values().length - 1, t.getInt("from")));
            Loan l = new Loan(t.getUUID("who"), t.getString("name"), t.getBoolean("player"), Purpose.byId(t.getString("why")),
                    t.getLong("amount"), t.getLong("interest"), t.getLong("start"), Lender.values()[f],
                    t.hasUUID("lender") ? t.getUUID("lender") : null);
            l.principal = t.getLong("principal");
            return l;
        }
    }

    /** Le registre d'une ville, gardé avec elle ({@link ColonyData.Colony#bank}) : ses prêts et, s'il y en a une, sa banque. */
    public static final class Book {
        boolean open;
        /** Pièces dans le coffre ; part de la ville ; intérêts encaissés pas encore partagés. */
        long vault, capital, pool;
        final Map<UUID, Long> accounts = new LinkedHashMap<>();
        final List<Loan> loans = new ArrayList<>();
        /** Qui n'aura plus de prêt avant ce jour (prêt jamais rendu, demande refusée). */
        final Map<UUID, Long> barred = new LinkedHashMap<>();

        public boolean isEmpty() {
            return !open && loans.isEmpty() && barred.isEmpty();
        }

        long deposits() {
            long n = 0;
            for (long v : accounts.values()) n += v;
            return n;
        }

        /** Capital que la banque a dehors. */
        long lent() {
            long n = 0;
            for (Loan l : loans) if (l.from == Lender.BANK) n += l.principal;
            return n;
        }

        boolean balanced() {
            return vault >= 0 && vault + lent() == capital + deposits() + pool;
        }

        @Nullable
        Loan loanOf(UUID who) {
            for (Loan l : loans) if (l.borrower.equals(who)) return l;
            return null;
        }

        /** Le plus gros prêt que la banque accorde : elle garde toujours de quoi rendre leurs pièces aux déposants. */
        long cap() {
            return open ? vault * 3 / 5 : 0;
        }

        /** Retire d'un compte, dans la limite du coffre. */
        long withdraw(UUID who, long want) {
            long has = accounts.getOrDefault(who, 0L);
            long got = Math.max(0, Math.min(Math.min(want, has), vault));
            vault -= got;
            if (has - got <= 0) accounts.remove(who);
            else accounts.put(who, has - got);
            return got;
        }

        void deposit(UUID who, long coins) {
            if (coins <= 0) return;
            vault += coins;
            accounts.merge(who, coins, Long::sum);
        }

        /** Les intérêts, partagés selon ce que chacun a mis ; les miettes attendent la semaine suivante. */
        void share() {
            long all = capital + deposits(), pot = pool;
            if (pot <= 0 || all <= 0) return;
            long mine = pot * capital / all;
            capital += mine;
            pool -= mine;
            for (Map.Entry<UUID, Long> e : accounts.entrySet()) {
                long part = pot * e.getValue() / all;
                e.setValue(e.getValue() + part);
                pool -= part;
            }
        }

        /** Un prêt perdu : les intérêts en attente, puis la part de la ville, et les comptes en dernier. */
        void loss(long p) {
            long a = Math.min(pool, p);
            pool -= a;
            p -= a;
            a = Math.min(capital, p);
            capital -= a;
            p -= a;
            if (p <= 0) return;
            long all = deposits(), rest = p;
            for (Map.Entry<UUID, Long> e : accounts.entrySet()) {
                long cut = Math.min(rest, Math.min(e.getValue(), (p * e.getValue() + all - 1) / Math.max(1, all)));
                e.setValue(e.getValue() - cut);
                rest -= cut;
            }
            accounts.values().removeIf(v -> v <= 0);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putBoolean("open", open);
            t.putLong("vault", vault);
            t.putLong("capital", capital);
            t.putLong("pool", pool);
            t.put("accounts", save(accounts));
            t.put("barred", save(barred));
            ListTag list = new ListTag();
            for (Loan l : loans) list.add(l.save());
            t.put("loans", list);
            return t;
        }

        private static CompoundTag save(Map<UUID, Long> m) {
            CompoundTag t = new CompoundTag();
            m.forEach((k, v) -> t.putLong(k.toString(), v));
            return t;
        }

        private static void load(CompoundTag t, Map<UUID, Long> into) {
            for (String k : t.getAllKeys()) into.put(UUID.fromString(k), t.getLong(k));
        }

        public static Book load(CompoundTag t) {
            Book b = new Book();
            b.open = t.getBoolean("open");
            b.vault = t.getLong("vault");
            b.capital = t.getLong("capital");
            b.pool = t.getLong("pool");
            load(t.getCompound("accounts"), b.accounts);
            load(t.getCompound("barred"), b.barred);
            for (Tag raw : t.getList("loans", Tag.TAG_COMPOUND)) b.loans.add(Loan.load((CompoundTag) raw));
            return b;
        }
    }

    /** La ville met un tiers de son trésor dans sa banque, si elle a au moins ceci. */
    private static final long OPENING = 120;
    /** Ce que le trésor garde avant de prêter. */
    private static final long TOWN_KEEPS = 60;
    /** Un fermier sous cette somme demande un prêt, de ce montant : un outil, des semences, du pain en attendant la moisson. */
    private static final long BROKE = 12, HARVEST_LOAN = 30;
    /** Un marchand sous cette somme ne peut plus rien acheter aux habitants. */
    private static final long EMPTY_SHOP = 20, STOCK_LOAN = 60;
    /** À partir de là un marchand est « très riche » : il voit plus grand, et peut prêter ce qu'il a au-delà. */
    public static final long RICH = 160;
    /** Au-delà, on dépose : l'habitant prudent, et tous les autres. */
    private static final long KEEP_CAREFUL = 120, KEEP_RICH = 320;
    /** Un habitant qui n'a rien rendu tant de jours après l'échéance ne rendra plus ; on ne lui prête plus avant longtemps. */
    private static final long GIVE_UP = 30, BARRED = 120, REFUSED = 14;
    /** Réputation perdue par jour de retard par un joueur. */
    private static final int LATE = -2;
    private static final double COUNTER = 10;

    static long interestOn(long amount, Purpose p) {
        return Math.max(1, (amount * p.rate + 99) / 100);
    }

    // ================================================================ chaque jour

    /** Une fois par jour (depuis {@link SocialLife#tick}), que la ville soit chargée ou non. */
    static void daily(ServerLevel level, long day) {
        ColonyData data = ColonyData.get(level);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (BlockPos hall : new ArrayList<>(data.townHalls())) {
            ColonyData.Colony town = data.colony(hall);
            if (town == null) continue;
            Book b = town.bank;
            b.barred.values().removeIf(until -> until <= day);
            for (Loan l : new ArrayList<>(b.loans)) collect(level, reg, town, l, day);
            if (!town.npcOwned) continue; // chez le joueur, c'est lui qui décide (voir asks)
            List<NpcRecord> people = WorkSite.members(level, hall);
            if (people.isEmpty()) continue;
            if (!b.open && hasBank(level, town) && town.treasury >= OPENING) {
                b.open = true;
                b.capital = b.vault = town.treasury / 3;
                town.treasury -= b.capital;
                ColonieMod.LOGGER.info("La banque de {} ouvre avec {} pièces du trésor", ColonyData.displayName(town), b.capital);
            }
            if (b.open) {
                accounts(level, reg, town, people);
                if (day % 7 == 0) b.share();
            }
            for (NpcRecord r : people) apply(level, data, town, people, r, day);
            if (!b.balanced()) ColonieMod.LOGGER.warn("Banque de {} : comptes faux", ColonyData.displayName(town));
        }
        data.markDirty();
    }

    /** Une banque dans les villes et les bourgs ; ailleurs, on n'emprunte qu'au maire ou à un marchand. */
    private static boolean hasBank(ServerLevel level, ColonyData.Colony town) {
        Site s = WorldPlan.get(level).byId(town.siteId);
        return s != null && (s.kind == SiteKind.VILLE || s.kind == SiteKind.BOURG);
    }

    // ================================================================ les comptes des habitants

    private static void accounts(ServerLevel level, NpcRegistry reg, ColonyData.Colony town, List<NpcRecord> people) {
        Book b = town.bank;
        for (UUID id : new ArrayList<>(b.accounts.keySet())) {
            NpcRecord r = reg.find(id);
            if (r == null) continue; // un joueur
            if (r.status() == NpcRecord.Status.VIVANT) {
                // parti vivre ailleurs : il reprend tout ; à sec : de quoi vivre
                if (!town.hall.equals(r.hall())) r.addCoins(b.withdraw(id, Long.MAX_VALUE));
                else if (r.coins() < 30) r.addCoins(b.withdraw(id, 50));
            } else inherit(level, town, r);
        }
        for (NpcRecord r : people) {
            if (r.caravan() != 0 || r.clan() != 0 || b.loanOf(r.id()) != null) continue;
            boolean careful = r.job() != JobType.MERCHANT && r.role() == NpcRole.NONE && r.personality().weight(Motivation.SECURITE) > 0.5f;
            long extra = (r.coins() - (careful ? KEEP_CAREFUL : KEEP_RICH)) / 4;
            if (extra < 10) continue;
            r.addCoins(-extra);
            b.deposit(r.id(), extra);
        }
    }

    /** Le compte d'un mort : à ses héritiers, sinon à la ville. Ce que le coffre ne peut pas rendre attend le lendemain. */
    private static void inherit(ServerLevel level, ColonyData.Colony town, NpcRecord dead) {
        long got = town.bank.withdraw(dead.id(), Long.MAX_VALUE);
        if (got <= 0) return;
        List<NpcRecord> heirs = Inheritance.heirs(level, dead);
        if (heirs.isEmpty()) town.treasury += got;
        else heirs.get(0).addCoins(got);
    }

    // ================================================================ demander

    private static boolean canBorrow(ServerLevel level, ColonyData.Colony town, NpcRecord r) {
        return r.status() == NpcRecord.Status.VIVANT && r.role() == NpcRole.NONE && r.clan() == 0 && r.caravan() == 0 && !r.fence()
                && r.companion() == null && r.hunting() == null && !town.bank.barred.containsKey(r.id())
                && r.stage(ColonieCalendar.get(level.getServer()).totalTicks()) == NpcRecord.LifeStage.ADULTE;
    }

    /** Le prêt en cours d'un habitant, dans n'importe quelle ville (il a pu déménager depuis). */
    @Nullable
    private static Loan loan(ServerLevel level, UUID who) {
        ColonyData data = ColonyData.get(level);
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            Loan l = c == null ? null : c.bank.loanOf(who);
            if (l != null) return l;
        }
        return null;
    }

    /** Cet habitant a-t-il besoin d'emprunter aujourd'hui, et à qui ? */
    private static void apply(ServerLevel level, ColonyData data, ColonyData.Colony town, List<NpcRecord> people, NpcRecord r, long day) {
        Ambition a = r.ambition();
        boolean broke = r.job() == JobType.FARMER && r.coins() < BROKE;
        boolean dream = a != null && a.dream() == Ambition.Dream.ATELIER && a.job() != null
                && a.saved() * 3 >= a.goal() && a.saved() < a.goal();
        boolean trader = r.job() == JobType.MERCHANT;
        if (!broke && !dream && !trader || !canBorrow(level, town, r) || loan(level, r.id()) != null) return;
        if (dream) {
            long miss = a.goal() - a.saved();
            // inutile de s'endetter tant qu'aucun atelier n'est libre
            if (data.findFreeHut(level, town.hall, town.hall, a.job()) != null && borrow(level, town, people, r, Purpose.WORKSHOP, miss, day)) {
                r.addCoins(-miss);
                a.deposit(miss, day);
            }
        } else if (broke) borrow(level, town, people, r, Purpose.HARVEST, HARVEST_LOAN, day);
        else if (trader && r.coins() < EMPTY_SHOP) borrow(level, town, people, r, Purpose.STOCK, STOCK_LOAN, day);
        else if (trader && r.coins() >= RICH) {
            for (Loan l : town.bank.loans) if (l.purpose == Purpose.COMPANY) return; // un seul à la fois : la ville n'a qu'une compagnie
            Coaches.Need n = Coaches.need(level, town, r);
            if (n == null) return;
            long most = town.bank.cap();
            for (NpcRecord o : people) if (canLend(town, o, r)) most = Math.max(most, o.coins() - RICH);
            long amount = Math.min(most, n.wanted() - r.coins());
            if (amount > 0 && r.coins() + amount >= n.least()) borrow(level, town, people, r, Purpose.COMPANY, amount, day);
        }
    }

    /**
     * De quoi payer {@code price} (un terrain acheté au maire, par exemple) : si sa bourse ne suffit pas, il emprunte
     * ce qui manque. Vrai s'il a maintenant la somme en bourse ; l'appelant fait le paiement. Pour la terre, le maire
     * peut prêter tout son trésor, puisque le prix y revient aussitôt.
     */
    public static boolean finance(ServerLevel level, ColonyData.Colony town, NpcRecord r, Purpose purpose, long price) {
        if (r.coins() >= price) return true;
        Loan old = loan(level, r.id());
        if (old != null) return purpose == Purpose.LAND && refinance(level, town, r, old, price);
        if (!canBorrow(level, town, r)) return false;
        return borrow(level, town, WorkSite.members(level, town.hall), r, purpose, price - r.coins(), NpcInteractions.today(level));
    }

    /** Il doit déjà une petite avance au maire (ses semences) : le prêt pour la terre la solde et la remplace. */
    private static boolean refinance(ServerLevel level, ColonyData.Colony town, NpcRecord r, Loan old, long price) {
        long day = NpcInteractions.today(level), owed = old.left();
        if (old.from != Lender.TOWN || old.purpose != Purpose.HARVEST || day > old.due() || !town.bank.loans.remove(old)) return false;
        if (!canBorrow(level, town, r) || !borrow(level, town, WorkSite.members(level, town.hall), r, Purpose.LAND, price - r.coins() + owed, day)) {
            town.bank.loans.add(old);
            return false;
        }
        r.addCoins(-owed);
        town.treasury += owed;
        return true;
    }

    private static boolean canLend(ColonyData.Colony town, NpcRecord o, NpcRecord borrower) {
        return o != borrower && town.bank.loanOf(o.id()) == null && (o.job() == JobType.MERCHANT || o.role() == NpcRole.MERCHANT_MASTER) && o.caravan() == 0 && o.clan() == 0;
    }

    /** Le maire d'abord pour la terre et les récoltes ; sinon la banque, puis le marchand le plus riche. */
    private static boolean borrow(ServerLevel level, ColonyData.Colony town, List<NpcRecord> people, NpcRecord r, Purpose why, long amount, long day) {
        if (amount <= 0) return false;
        Book b = town.bank;
        if (why == Purpose.LAND && town.treasury >= amount || why == Purpose.HARVEST && (town.treasury - TOWN_KEEPS) / 3 >= amount) {
            town.treasury -= amount;
            lend(level, town, r, why, amount, day, Lender.TOWN, null);
            return true;
        }
        if (b.cap() >= amount) {
            b.vault -= amount;
            lend(level, town, r, why, amount, day, Lender.BANK, null);
            return true;
        }
        NpcRecord rich = null;
        for (NpcRecord o : people) {
            if (canLend(town, o, r) && o.coins() - RICH >= amount && (rich == null || o.coins() > rich.coins())) rich = o;
        }
        if (rich == null) return false;
        rich.addCoins(-amount);
        lend(level, town, r, why, amount, day, Lender.PERSON, rich.id());
        return true;
    }

    /** Les pièces, déjà sorties de la caisse du prêteur, arrivent dans la bourse de l'emprunteur. */
    private static void lend(ServerLevel level, ColonyData.Colony town, NpcRecord r, Purpose why, long amount, long day, Lender from, @Nullable UUID lender) {
        r.addCoins(amount);
        Loan l = new Loan(r.id(), r.fullName(), false, why, amount, interestOn(amount, why), day, from, lender);
        town.bank.loans.add(l);
        ColonyData.get(level).markDirty();
        ColonieMod.LOGGER.info("Prêt à {} : {} emprunte {} pièces ({}, {})", ColonyData.displayName(town), l.name, amount, why.id, from);
    }

    // ================================================================ rembourser

    /** L'échéance du jour. */
    private static void collect(ServerLevel level, NpcRegistry reg, ColonyData.Colony town, Loan l, long day) {
        if (l.from == Lender.PERSON) { // le prêteur est mort : la créance passe à son héritier, sinon à la ville
            NpcRecord o = reg.find(l.lender);
            if (o == null || o.status() != NpcRecord.Status.VIVANT) {
                List<NpcRecord> heirs = o == null ? List.of() : Inheritance.heirs(level, o);
                if (heirs.isEmpty()) {
                    l.from = Lender.TOWN;
                    l.lender = null;
                } else l.lender = heirs.get(0).id();
            }
        }
        boolean late = day > l.due();
        if (l.player) {
            if (!late) return;
            // en retard : la banque se paie sur le compte, et la ville le fait savoir
            pay(level, town, l, town.bank.withdraw(l.borrower, l.left()));
            if (l.left() > 0) town.addReputation(l.borrower, LATE);
            return;
        }
        NpcRecord r = reg.find(l.borrower);
        if (r == null || r.status() != NpcRecord.Status.VIVANT) {
            writeOff(town, l);
            return;
        }
        if (l.borrower.equals(l.lender)) { // il a hérité de sa propre dette
            town.bank.loans.remove(l);
            return;
        }
        if (day - l.start < l.purpose.grace) return;
        if (late) r.addCoins(town.bank.withdraw(r.id(), l.left()));
        // il garde de quoi vivre (le marchand, de quoi acheter) ; en retard, il se serre la ceinture
        long spare = r.coins() - (late ? 4 : r.job() == JobType.MERCHANT ? EMPTY_SHOP + 10 : Debts.KEEP);
        if (spare > 0) {
            // l'échéance, tout ce qu'il peut s'il est en retard, ou le reste d'un coup s'il est à l'aise
            long part = late || spare >= l.left() * 4 ? l.left() : l.instalment();
            long coins = Math.min(spare, Math.min(part, l.left()));
            r.addCoins(-coins);
            pay(level, town, l, coins);
        }
        if (l.left() > 0 && day > l.due() + GIVE_UP) {
            town.bank.barred.put(r.id(), day + BARRED);
            writeOff(town, l);
        }
    }

    /** Verse au prêteur des pièces déjà sorties de la bourse de l'emprunteur (jamais plus que {@link Loan#left}). */
    private static void pay(ServerLevel level, ColonyData.Colony town, Loan l, long coins) {
        if (coins <= 0) return;
        long gain = coins >= l.left() ? l.interest : coins * l.interest / l.left();
        gain = Math.max(gain, coins - l.principal);
        l.interest -= gain;
        l.principal -= coins - gain;
        switch (l.from) {
            case TOWN -> town.treasury += coins;
            case BANK -> {
                town.bank.vault += coins;
                town.bank.pool += gain;
            }
            case PERSON -> {
                NpcRecord o = NpcRegistry.get(level.getServer()).find(l.lender);
                if (o != null && o.status() == NpcRecord.Status.VIVANT) o.addCoins(coins);
                else town.treasury += coins;
            }
        }
        if (l.left() <= 0) {
            town.bank.loans.remove(l);
            ColonieMod.LOGGER.info("Prêt à {} : {} a tout rendu ({} pièces)", ColonyData.displayName(town), l.name, l.amount);
        }
        ColonyData.get(level).markDirty();
    }

    /** Un prêt qu'on ne reverra pas. L'argent, lui, a été dépensé : il est chez d'autres. */
    private static void writeOff(ColonyData.Colony town, Loan l) {
        if (!town.bank.loans.remove(l)) return;
        if (l.from == Lender.BANK) town.bank.loss(l.principal);
        ColonieMod.LOGGER.info("Prêt à {} : {} ne rendra pas {} pièces", ColonyData.displayName(town), l.name, l.principal);
    }

    /** À la mort d'un habitant, avant l'héritage : son compte est rendu, puis ses prêts payés sur ce qu'il laisse. */
    public static void settle(ServerLevel level, NpcRecord dead) {
        ColonyData data = ColonyData.get(level);
        List<ColonyData.Colony> towns = new ArrayList<>();
        for (BlockPos hall : data.townHalls()) if (data.colony(hall) != null) towns.add(data.colony(hall));
        for (ColonyData.Colony c : towns) dead.addCoins(c.bank.withdraw(dead.id(), Long.MAX_VALUE));
        for (ColonyData.Colony c : towns) {
            for (Loan l : new ArrayList<>(c.bank.loans)) {
                if (!l.borrower.equals(dead.id())) continue;
                long coins = Math.min(dead.coins(), l.left());
                dead.addCoins(-coins);
                pay(level, c, l, coins);
                if (l.left() > 0) writeOff(c, l);
            }
        }
        data.markDirty();
    }

    // ================================================================ la colonie du joueur : c'est lui le maire

    /** Les fermiers de la colonie qui demandent un prêt au joueur, leur seigneur. */
    public static List<Row> asks(ServerPlayer p, ColonyData.Colony town) {
        List<Row> out = new ArrayList<>();
        if (town.npcOwned || !town.founded || !town.isLord(p.getUUID())) return out;
        for (NpcRecord r : WorkSite.members(p.serverLevel(), town.hall)) {
            if (!asking(p.serverLevel(), town, r)) continue;
            boolean can = town.treasury >= HARVEST_LOAN;
            String id = r.id().toString();
            out.add(new Row(new ItemStack(Items.EMERALD), Component.translatable("bank.colonie.ask", r.fullName(), HARVEST_LOAN),
                    Component.translatable("bank.colonie.ask.why", HARVEST_LOAN + interestOn(HARVEST_LOAN, Purpose.HARVEST), Purpose.HARVEST.term), false,
                    List.of(new Action("lend", id, Component.translatable("bank.colonie.lend"),
                                    Component.translatable(can ? "bank.colonie.lend.tip" : "bank.colonie.lend.poor"), can),
                            new Action("lend_no", id, Component.translatable("screen.colonie.guild.refuse"), Component.translatable("bank.colonie.refuse.tip"), true))));
        }
        return out;
    }

    private static boolean asking(ServerLevel level, ColonyData.Colony town, NpcRecord r) {
        return r.job() == JobType.FARMER && r.coins() < BROKE && canBorrow(level, town, r) && loan(level, r.id()) == null;
    }

    /** La réponse du joueur à une demande de prêt. */
    public static Component answer(ServerPlayer p, ColonyData.Colony town, String who, boolean yes) {
        ServerLevel level = p.serverLevel();
        NpcRecord r;
        try {
            r = NpcRegistry.get(level.getServer()).find(UUID.fromString(who));
        } catch (IllegalArgumentException e) {
            return Component.empty();
        }
        if (town.npcOwned || !town.founded || !town.isLord(p.getUUID()) || r == null || !town.hall.equals(r.hall()) || !asking(level, town, r)) {
            return Component.translatable("hall.colonie.gone");
        }
        long day = NpcInteractions.today(level);
        if (!yes) {
            town.bank.barred.put(r.id(), day + REFUSED);
            ColonyData.get(level).markDirty();
            return Component.translatable("bank.colonie.refused", r.fullName());
        }
        if (town.treasury < HARVEST_LOAN) return Component.translatable("bank.colonie.lend.poor");
        town.treasury -= HARVEST_LOAN;
        lend(level, town, r, Purpose.HARVEST, HARVEST_LOAN, day, Lender.TOWN, null);
        return Component.translatable("bank.colonie.lent", r.fullName(), HARVEST_LOAN);
    }

    // ================================================================ le guichet

    /** Le banquier tient le guichet ; le maître de la guilde des marchands et le maire le peuvent aussi. */
    private static boolean teller(ColonistEntity npc) {
        ColonyData.Colony c = npc.colony();
        NpcRole role = npc.record().role();
        return c != null && c.bank.open && npc.isAlive() && (role == NpcRole.BANKER || role == NpcRole.MERCHANT_MASTER || role == NpcRole.CHEF);
    }

    /** La sonnette du guichet de la banque : ouvre l'écran, si quelqu'un est là pour servir. Faux ailleurs qu'à la banque. */
    public static boolean ring(ServerPlayer p, BlockPos bell) {
        ServerLevel level = p.serverLevel();
        ColonyData data = ColonyData.get(level);
        BlockPos hall = data.nearestTownHall(bell, 400);
        ColonyData.Colony town = hall == null ? null : data.colony(hall);
        if (town == null || town.bankDesk == null || town.bankDesk.distManhattan(bell) > 3) return false;
        if (!town.bank.open) p.displayClientMessage(Component.translatable("bank.colonie.not_open"), true);
        else if (!served(p, town)) p.displayClientMessage(Component.translatable("bank.colonie.away"), true);
        else send(p, town, Component.empty());
        return true;
    }

    private static boolean served(ServerPlayer p, ColonyData.Colony town) {
        return !p.serverLevel().getEntitiesOfClass(ColonistEntity.class, p.getBoundingBox().inflate(COUNTER), n -> teller(n) && n.colony() == town).isEmpty();
    }

    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        if (!teller(npc)) return List.of();
        return List.of(new QuestOffer(NpcActions.PREFIX + "bank", Component.translatable("bank.colonie.open"),
                Component.translatable("bank.colonie.open.tip"), QuestOffer.ACTION));
    }

    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        if (!a.equals("bank")) return false;
        if (teller(npc)) send(p, npc.colony(), Component.empty());
        return true;
    }

    /** Sur la fiche : ce qu'il doit, à qui, et ce qu'il a à la banque. */
    public static void infoLines(ColonistEntity npc, List<Component> lines) {
        if (!(npc.level() instanceof ServerLevel level)) return;
        UUID id = npc.record().id();
        ColonyData.Colony c = npc.colony();
        Loan l = loan(level, id);
        if (l != null) {
            lines.add(Component.translatable("bank.colonie.line.loan", l.left(), lender(level, l), l.purpose.label()).withStyle(ChatFormatting.GRAY));
        }
        long saved = c == null ? 0 : c.bank.accounts.getOrDefault(id, 0L);
        if (saved > 0) lines.add(Component.translatable("bank.colonie.line.account", saved).withStyle(ChatFormatting.GRAY));
    }

    private static Component lender(ServerLevel level, Loan l) {
        if (l.from == Lender.PERSON) {
            NpcRecord o = NpcRegistry.get(level.getServer()).find(l.lender);
            if (o != null) return Component.literal(o.fullName());
        }
        return Component.translatable(l.from == Lender.BANK ? "bank.colonie.lender.bank" : "bank.colonie.lender.town");
    }

    /** Ce que la banque veut bien prêter à ce joueur : selon sa réputation dans la ville. */
    private static long credit(ServerPlayer p, ColonyData.Colony town) {
        int rep = town.reputationOf(p.getUUID());
        return rep < 0 ? 0 : Math.min(town.bank.cap(), 50 + rep * 5L);
    }

    private static Action button(String op, long amount, String key, Component tip, boolean active) {
        return new Action("bank_" + op, String.valueOf(amount), Component.translatable(key, amount), tip, active);
    }

    private static Component coins(long n) {
        return Component.translatable("bank.colonie.coins", n);
    }

    private static void send(ServerPlayer p, ColonyData.Colony town, Component notice) {
        ServerLevel level = p.serverLevel();
        Book b = town.bank;
        long day = NpcInteractions.today(level);
        long purse = Commerce.wallet(p), mine = b.accounts.getOrDefault(p.getUUID(), 0L), out = Math.min(mine, b.vault);
        List<Row> rows = new ArrayList<>();
        Component none = Component.empty();
        rows.add(new Row(new ItemStack(Items.CHEST), Component.translatable("bank.colonie.account", mine), Component.translatable("bank.colonie.account.why"), false,
                List.of(button("in", 20, "bank.colonie.in", none, purse >= 20),
                        button("in", purse, "bank.colonie.all", coins(purse), purse > 0))));
        if (mine > 0) {
            rows.add(new Row(new ItemStack(Items.GOLD_NUGGET), Component.translatable("bank.colonie.take"), Component.translatable("bank.colonie.take.why", b.vault), false,
                    List.of(button("out", 20, "bank.colonie.out", none, out >= 20),
                            button("out", out, "bank.colonie.all", coins(out), out > 0))));
        }
        Loan l = b.loanOf(p.getUUID());
        if (l != null) {
            long left = l.due() - day;
            rows.add(new Row(new ItemStack(Items.PAPER), Component.translatable("bank.colonie.owe", l.left()),
                    left >= 0 ? Component.translatable("bank.colonie.owe.why", left) : Component.translatable("bank.colonie.owe.late", -left), false,
                    List.of(button("pay", 20, "bank.colonie.pay", none, purse >= 20 && l.left() > 20),
                            button("pay", l.left(), "bank.colonie.all", coins(l.left()), purse >= l.left()))));
        } else {
            long max = credit(p, town);
            List<Action> offers = new ArrayList<>();
            for (long n : new long[]{25, 50, 100}) {
                offers.add(button("borrow", n, "bank.colonie.borrow", Component.translatable(n <= max ? "bank.colonie.borrow.tip" : "bank.colonie.borrow.no",
                        n + interestOn(n, Purpose.PLAYER), Purpose.PLAYER.term), n <= max));
            }
            rows.add(new Row(new ItemStack(Items.EMERALD), Component.translatable("bank.colonie.loan"), Component.translatable("bank.colonie.loan.why", max), false, offers));
        }
        // le registre : qui a emprunté dans la ville, à qui et pourquoi
        for (Loan o : b.loans) {
            if (o == l || rows.size() >= HallScreenPayload.MAX_ROWS) continue;
            rows.add(new Row(new ItemStack(Items.WRITABLE_BOOK), Component.translatable("bank.colonie.entry", o.name, o.amount, o.purpose.label()),
                    Component.translatable("bank.colonie.entry.why", lender(level, o), o.left()), true, List.of()));
        }
        ColonieNetwork.toPlayer(p, new HallScreenPayload(town.hall, Component.translatable("bank.colonie.title", ColonyData.displayName(town)),
                Component.translatable("bank.colonie.status", b.vault, b.lent(), purse), notice, Component.translatable("bank.colonie.heading"), rows, List.of()));
    }

    /** Un bouton du guichet. */
    public static void handle(ServerPlayer p, HallActionPayload a) {
        ServerLevel level = p.serverLevel();
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony town = data.colony(a.hall());
        if (town == null || !town.bank.open) return;
        if (!served(p, town)) {
            p.displayClientMessage(Component.translatable("bank.colonie.away"), true);
            return;
        }
        long n;
        try {
            n = Long.parseLong(a.arg());
        } catch (NumberFormatException e) {
            return;
        }
        if (n <= 0) return;
        Book b = town.bank;
        UUID me = p.getUUID();
        Loan l = b.loanOf(me);
        Component notice = Component.empty();
        switch (a.op()) {
            case "bank_in" -> {
                if (!Commerce.take(p, n)) return;
                b.deposit(me, n);
                notice = Component.translatable("bank.colonie.done.in", n);
            }
            case "bank_out" -> {
                long got = b.withdraw(me, n);
                Commerce.give(p, got);
                notice = Component.translatable("bank.colonie.done.out", got);
            }
            case "bank_borrow" -> {
                if (l != null || n > credit(p, town)) return;
                b.vault -= n;
                b.loans.add(new Loan(me, p.getGameProfile().getName(), true, Purpose.PLAYER, n, interestOn(n, Purpose.PLAYER),
                        NpcInteractions.today(level), Lender.BANK, null));
                Commerce.give(p, n);
                notice = Component.translatable("bank.colonie.done.borrow", n);
            }
            case "bank_pay" -> {
                if (l == null) return;
                n = Math.min(n, l.left());
                if (!Commerce.take(p, n)) return;
                pay(level, town, l, n);
                notice = Component.translatable("bank.colonie.done.pay", n);
            }
            default -> {
                return;
            }
        }
        data.markDirty();
        p.inventoryMenu.broadcastChanges();
        level.playSound(null, p.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.6f, 1.6f);
        send(p, town, notice);
    }

    // ================================================================ commande de test

    /** {@code /colonie banque} : l'état des prêts et de la banque, ligne par ligne. */
    public static List<Component> report(ServerLevel level, ColonyData.Colony town) {
        Book b = town.bank;
        long day = NpcInteractions.today(level), purses = 0;
        for (NpcRecord r : WorkSite.members(level, town.hall)) purses += r.wealth();
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(ColonyData.displayName(town) + " jour " + day + " : trésor " + town.treasury + ", bourses " + purses
                + (b.open ? ", coffre " + b.vault + ", prêté " + b.lent() + ", part de la ville " + b.capital + ", " + b.accounts.size() + " comptes "
                + b.deposits() + ", intérêts " + b.pool + (b.balanced() ? " (comptes justes)" : " (COMPTES FAUX)") : ", pas de banque")
                + ", total " + (town.treasury + purses + b.vault)));
        for (Loan l : b.loans) {
            out.add(Component.literal("- " + l.name + " : " + l.amount + " (" + l.purpose.id + "), reste " + l.left() + ", prêteur ").append(lender(level, l))
                    .append(", échéance jour " + l.due()));
        }
        return out;
    }

    /** {@code /colonie banque terrain <prix>} : un fermier paie ce prix au maire, en empruntant ce qui lui manque. */
    public static Component tryLand(ServerLevel level, ColonyData.Colony town, long price) {
        for (NpcRecord r : WorkSite.members(level, town.hall)) {
            if (r.job() != JobType.FARMER || loan(level, r.id()) != null || !finance(level, town, r, Purpose.LAND, price)) continue;
            r.addCoins(-price);
            town.treasury += price;
            ColonyData.get(level).markDirty();
            return Component.literal(r.fullName() + " a payé " + price + " pièces au maire");
        }
        return Component.literal("aucun fermier ne peut payer " + price + " pièces");
    }
}
