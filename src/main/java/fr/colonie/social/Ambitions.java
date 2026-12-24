package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.HallMenu;
import fr.colonie.colony.JobType;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.Ambition;
import fr.colonie.npc.Ambition.Dream;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.Motivation;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.npc.TrustEvent;
import fr.colonie.population.PopulationService;
import fr.colonie.skills.Skill;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Caravans;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Les ambitions des habitants. Chaque adulte peut avoir un rêve : ouvrir sa boutique (sa forge, sa taverne, son
 * élevage), devenir chevalier, quitter la ville pour une ville plus prospère, ou doter son enfant. Le rêve dépend
 * de qui il est (sa personnalité, son métier, ses compétences, sa famille) et de sa ville.
 * <p>
 * <b>Rien ne naît de rien.</b> Il économise avec ses vraies pièces : chaque jour, il met de côté une part de ce qu'il
 * a au-delà de quoi vivre (plus s'il aime l'argent). Quand le rêve se réalise, l'argent va à quelqu'un : le droit
 * d'établissement au trésor de la ville, l'adoubement au seigneur, l'épée et la cotte au forgeron qui les vend (ce
 * sont les vraies pièces de son coffre), la dot à l'enfant ; celui qui part emporte son épargne. S'il renonce ou
 * s'il meurt, l'épargne retourne dans sa bourse (et à ses héritiers).
 * <p>
 * <b>Le joueur peut aider.</b> L'habitant parle de son rêve sur sa fiche, et le demande parfois au joueur qu'il
 * connaît quand il passe près de lui. Un don d'argent (Maj + clic) va dans son épargne ; le futur chevalier prend
 * l'épée ou la cotte qu'on lui offre. Quand le rêve se réalise, il s'en souvient : grosse confiance pour ceux qui
 * l'ont aidé. Dans une colonie de joueur, le seigneur adoube lui-même le garde qui a réuni de quoi devenir chevalier,
 * et on lui fait savoir qu'il manque un atelier à celui qui veut ouvrir le sien.
 */
public final class Ambitions {
    private Ambitions() {
    }

    /** Chance par jour qu'un adulte sans rêve s'en trouve un (s'il y en a un à sa portée). */
    private static final double DREAM_CHANCE = 0.05;
    /** Il garde au moins tant de pièces dans sa bourse pour vivre (le marchand, de quoi acheter sa marchandise). */
    private static final long RESERVE = 20, MERCHANT_RESERVE = 80;
    /** Un rêve qui n'avance plus depuis tant de jours est abandonné. */
    private static final long GIVE_UP_DAYS = 120;
    /** Le garde doit être aguerri pour viser la chevalerie. */
    private static final int KNIGHT_COMBAT = 12;
    /** Prix de l'adoubement (payé au seigneur, ou au trésor de la colonie du joueur). */
    private static final long KNIGHT_FEE = 150;
    private static final long LEAVE_GOAL = 100, DOWRY_GOAL = 120;
    /** L'équipement du chevalier : de vrais objets, achetés au forgeron (ou à l'échoppe) ou offerts. */
    private static final List<Item> KNIGHT_KIT = List.of(Items.IRON_SWORD, Items.IRON_CHESTPLATE);
    /** On part pour une ville à moins de tant de blocs. */
    private static final int LEAVE_RANGE = 800;
    /** On redit au seigneur ce qui manque au plus tous les tant de jours. */
    private static final long LORD_REMINDER_DAYS = 7;
    /** Demander de l'aide au joueur : à moins de tant de blocs, une fois par jour au plus, à qui il fait confiance. */
    private static final double ASK_RANGE = 6;
    private static final int ASK_TRUST = 10;

    /** Dernière demande d'aide de chaque habitant (temps de jeu), et dernier rappel au seigneur (jour). */
    private static final Map<UUID, Long> ASKED = new HashMap<>();
    private static final Map<UUID, Long> REMINDED = new HashMap<>();

    // ================================================================ chaque jour

    /** Une fois par jour (depuis {@link SocialLife#tick}). Marche aussi pour les habitants qui ne sont pas chargés. */
    static void daily(ServerLevel level, long day) {
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        ColonyData data = ColonyData.get(level);
        for (NpcRecord r : new ArrayList<>(NpcRegistry.get(level.getServer()).all())) {
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            Ambition a = r.ambition();
            if (a == null) {
                if (level.random.nextDouble() < DREAM_CHANCE) dream(level, data, r, now, day);
                continue;
            }
            if (!stillPossible(level, data, r, a, now)) {
                r.dropAmbition();
                continue;
            }
            if (away(r)) continue; // en route avec une caravane, compagnon d'un joueur… le rêve attend
            save(r, a, day);
            if (a.dream() == Dream.CHEVALIER) equip(level, r, a, day);
            if (ready(r, a)) fulfil(level, data, r, a, day);
            else if (day - a.progressDay() > GIVE_UP_DAYS) r.dropAmbition(); // il n'y croit plus
        }
    }

    /** Parti en voyage pour un temps : le rêve ne bouge pas. */
    private static boolean away(NpcRecord r) {
        return r.caravan() != 0 || r.companion() != null || r.hunting() != null;
    }

    // ================================================================ naître d'un rêve

    private static void dream(ServerLevel level, ColonyData data, NpcRecord r, long now, long day) {
        if (r.hall() == null || r.stage(now) != NpcRecord.LifeStage.ADULTE || r.role() != NpcRole.NONE || r.attire() != 0
                || r.clan() != 0 || r.fence() || away(r)) return;
        ColonyData.Colony town = data.colony(r.hall());
        if (town == null) return;
        List<Ambition> options = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        float money = r.personality().weight(Motivation.ARGENT), honor = r.personality().weight(Motivation.HONNEUR);
        float safety = r.personality().weight(Motivation.SECURITE), family = r.personality().weight(Motivation.COMMUNAUTE);

        // devenir chevalier : un garde aguerri, dans une ville où quelqu'un peut l'adouber
        if (r.job() == JobType.GUARD && r.training() <= 0 && r.level(Skill.COMBAT) >= KNIGHT_COMBAT
                && (noble(level, r.hall()) != null || (town.owner != null && town.founded))) {
            options.add(new Ambition(Dream.CHEVALIER, KNIGHT_FEE, null, null, day));
            weights.add(0.3 + honor);
        }
        // ouvrir son atelier : un journalier (sans atelier à lui), dans le métier où il est le meilleur
        if (r.hut() == null && r.job() != JobType.GUARD) {
            JobType best = null;
            int lvl = -1;
            for (JobType j : List.of(JobType.MERCHANT, JobType.SMITH, JobType.COOK, JobType.BREEDER)) {
                if (r.level(j.skill()) > lvl) {
                    lvl = r.level(j.skill());
                    best = j;
                }
            }
            options.add(new Ambition(Dream.ATELIER, workshopGoal(best), best, null, day));
            weights.add(0.3 + money);
        }
        // partir : un célibataire libre d'une ville de PNJ, s'il y a mieux ailleurs
        if (town.npcOwned && r.partner() == null && Wanderers.free(r, now) && WorkSite.members(level, r.hall()).size() >= Wanderers.MIN_TOWN
                && betterTown(level, data, r.hall()) != null) {
            options.add(new Ambition(Dream.DEPART, LEAVE_GOAL, null, null, day));
            weights.add(0.1 + safety * 0.3 + (prosperity(level, town) < 5 ? 0.3 : 0));
        }
        // doter son enfant (un enfant encore petit, que personne ne dote encore)
        NpcRecord child = childToEndow(level, r, now);
        if (child != null) {
            options.add(new Ambition(Dream.DOT, DOWRY_GOAL, null, child.id(), day));
            weights.add(0.2 + family);
        }
        if (options.isEmpty()) return;
        double total = 0;
        for (double w : weights) total += w;
        double pick = level.random.nextDouble() * total;
        for (int i = 0; i < options.size(); i++) {
            pick -= weights.get(i);
            if (pick <= 0 || i == options.size() - 1) {
                r.setAmbition(options.get(i));
                return;
            }
        }
    }

    private static long workshopGoal(JobType job) {
        return switch (job) {
            case MERCHANT -> 200;
            case BREEDER -> 180;
            case SMITH -> 160;
            default -> 140;
        };
    }

    /** Un enfant de cet habitant, encore petit, que l'autre parent ne dote pas déjà. */
    @Nullable
    private static NpcRecord childToEndow(ServerLevel level, NpcRecord parent, long now) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (NpcRecord c : reg.all()) {
            if (c.status() != NpcRecord.Status.VIVANT || c.stage(now) != NpcRecord.LifeStage.ENFANT) continue;
            if (!parent.id().equals(c.mother()) && !parent.id().equals(c.father())) continue;
            UUID other = parent.id().equals(c.mother()) ? c.father() : c.mother();
            NpcRecord o = other == null ? null : reg.find(other);
            if (o != null && o.ambition() != null && c.id().equals(o.ambition().child())) continue;
            return c;
        }
        return null;
    }

    // ================================================================ épargner

    /** Met de côté une part de ce qu'il a au-delà de quoi vivre ; en cas de coup dur, il y reprend de quoi manger. */
    private static void save(NpcRecord r, Ambition a, long day) {
        long reserve = r.job() == JobType.MERCHANT ? MERCHANT_RESERVE : RESERVE;
        if (r.coins() < 5 && a.saved() > 0) {
            long back = Math.min(10, a.saved());
            a.deposit(-back, day);
            r.addCoins(back);
            return;
        }
        long spare = r.coins() - reserve;
        long room = need(a) - a.saved();
        if (spare <= 0 || room <= 0) return;
        double rate = 0.2 + 0.4 * r.personality().weight(Motivation.ARGENT);
        long put = Math.min(room, Math.max(1, (long) Math.floor(spare * rate)));
        r.addCoins(-put);
        a.deposit(put, day);
    }

    /** Ce qu'il lui faut en tout : le but, plus ce que coûteront les objets qui manquent encore (chevalier). */
    public static long need(Ambition a) {
        long n = a.goal();
        if (a.dream() == Dream.CHEVALIER) for (Item it : missingKit(a)) n += kitPrice(it);
        return n;
    }

    public static long missing(Ambition a) {
        return Math.max(0, need(a) - a.saved());
    }

    private static long kitPrice(Item it) {
        int p = Economy.price(new ItemStack(it));
        return p + Math.max(1, p / 4); // au prix de l'échoppe
    }

    static List<Item> missingKit(Ambition a) {
        List<Item> out = new ArrayList<>();
        if (a.dream() != Dream.CHEVALIER) return out;
        for (Item it : KNIGHT_KIT) {
            boolean has = false;
            for (ItemStack s : a.kit()) if (s.is(it)) has = true;
            if (!has) out.add(it);
        }
        return out;
    }

    private static boolean ready(NpcRecord r, Ambition a) {
        return a.saved() >= need(a) && (a.dream() != Dream.CHEVALIER || missingKit(a).isEmpty());
    }

    /** Le futur chevalier achète son équipement chez le forgeron ou à l'échoppe de sa ville, dès qu'il en a les moyens. */
    private static void equip(ServerLevel level, NpcRecord r, Ambition a, long day) {
        for (Item it : missingKit(a)) {
            for (NpcRecord seller : WorkSite.members(level, r.hall())) {
                if (seller == r || seller.chest() == null || (seller.job() != JobType.SMITH && seller.job() != JobType.MERCHANT)) continue;
                Container c = WorkSite.container(level, seller.chest());
                if (c == null || Economy.count(c, s -> s.is(it)) == 0) continue;
                int price = WorkSite.askingPrice(level, new WorkSite.Seller(seller.chest(), c, seller.id()), new ItemStack(it));
                if (a.saved() < a.goal() + price) return; // il garde de quoi payer l'adoubement
                ItemStack got = Economy.take(c, s -> s.is(it), 1);
                if (got.isEmpty()) continue;
                c.setChanged();
                a.deposit(-price, day);
                seller.addCoins(price); // le forgeron est payé : l'argent change de main
                a.kit().add(got);
                break;
            }
        }
    }

    // ================================================================ le rêve se réalise

    private static void fulfil(ServerLevel level, ColonyData data, NpcRecord r, Ambition a, long day) {
        ColonyData.Colony town = data.colony(r.hall());
        if (town == null) return;
        switch (a.dream()) {
            case ATELIER -> openWorkshop(level, data, town, r, a, day);
            case CHEVALIER -> {
                NpcRecord lord = noble(level, r.hall());
                if (lord != null) dub(level, r, a, lord, null);
                else if (town.owner != null) remindLord(level, town, r, day);
            }
            case DEPART -> leave(level, data, town, r);
            case DOT -> endow(level, r, a);
        }
    }

    private static void openWorkshop(ServerLevel level, ColonyData data, ColonyData.Colony town, NpcRecord r, Ambition a, long day) {
        if (!(level.getEntity(r.id()) instanceof ColonistEntity body)) return; // il s'installera quand on le verra
        BlockPos hut = data.findFreeHut(level, town.hall, body.blockPosition(), a.job());
        if (hut == null) {
            if (town.owner != null) remindLord(level, town, r, day);
            return;
        }
        // le droit d'établissement va au trésor de la ville ; le surplus éventuel retourne dans sa bourse
        long fee = Math.min(a.goal(), a.saved());
        town.treasury += fee;
        data.markDirty();
        a.deposit(-fee, day);
        Component what = a.describe();
        List<UUID> helpers = new ArrayList<>(a.helpers().keySet());
        r.dropAmbition();
        body.assignJob(a.job());
        if (data.claim(hut, r.id())) {
            r.setHut(hut);
            r.setWorkplace(hut);
        }
        celebrate(level, r, town, Component.translatable("dream.colonie.done.workshop", r.fullName(), what, ColonyData.displayName(town)), helpers);
    }

    /**
     * L'adoubement : le garde devient chevalier. L'adoubement est payé au seigneur qui adoube (ou au trésor de la
     * colonie quand c'est le joueur), il revêt la cotte et prend l'épée réunies pour son rêve.
     */
    private static boolean dub(ServerLevel level, NpcRecord r, Ambition a, @Nullable NpcRecord lord, @Nullable ColonyData.Colony treasury) {
        if (!(level.getEntity(r.id()) instanceof ColonistEntity body)) return false;
        long fee = Math.min(a.goal(), a.saved());
        a.deposit(-fee, 0);
        if (lord != null) lord.addCoins(fee);
        else if (treasury != null) {
            treasury.treasury += fee;
            ColonyData.get(level).markDirty();
        } else r.addCoins(fee);
        List<ItemStack> kit = new ArrayList<>(a.kit());
        a.kit().clear();
        List<UUID> helpers = new ArrayList<>(a.helpers().keySet());
        r.dropAmbition(); // le reste de l'épargne retourne dans sa bourse
        if (r.hut() != null) ColonyData.get(level).release(r.hut(), r.id());
        r.setHut(null);
        r.setRole(NpcRole.KNIGHT);
        r.setFightClass(fr.colonie.player.PlayerClass.SWORDSMAN);
        for (ItemStack s : kit) {
            EquipmentSlot slot = s.is(Items.IRON_CHESTPLATE) ? EquipmentSlot.CHEST : EquipmentSlot.MAINHAND;
            ItemStack old = body.getItemBySlot(slot);
            if (!old.isEmpty()) body.storeItem(old); // l'ancienne arme va dans son sac (ou son coffre)
            body.setItemSlot(slot, s);
            body.setDropChance(slot, 0f); // à sa mort, son équipement va à ses héritiers comme le reste de ses affaires // À VÉRIFIER
        }
        body.refreshName();
        ColonyData.Colony town = ColonyData.get(level).colony(r.hall());
        celebrate(level, r, town, Component.translatable("dream.colonie.done.knight", r.fullName(),
                town == null ? "?" : ColonyData.displayName(town)), helpers);
        return true;
    }

    /** Il part pour la ville la plus prospère du voisinage, à pied, avec son épargne. */
    private static void leave(ServerLevel level, ColonyData data, ColonyData.Colony town, NpcRecord r) {
        BlockPos from = r.hall();
        BlockPos to = betterTown(level, data, from);
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        ColonyData.Colony dest = to == null ? null : data.colony(to);
        if (dest == null || !Wanderers.free(r, now)) return;
        List<UUID> helpers = new ArrayList<>(r.ambition().helpers().keySet());
        r.dropAmbition(); // l'épargne retourne dans sa bourse : il l'emporte
        PopulationService.releaseHome(level, r);
        if (r.hut() != null) data.release(r.hut(), r.id());
        r.setHut(null);
        r.setJob(null);
        r.setWorkplace(null);
        r.setChest(null);
        r.setHall(to);
        Caravans.walkHome(level, r, from);
        SocialLife.carry(level, from, to);
        Component news = Component.translatable("dream.colonie.done.leave", r.fullName(), ColonyData.displayName(town), ColonyData.displayName(dest));
        SocialLife.rumor(level, from, news);
        thank(level, r, helpers);
        if (!dest.npcOwned) {
            PopulationService.tellLord(level.getServer(), dest, Component.translatable("dream.colonie.newcomer", r.fullName(),
                    ColonyData.displayName(town)).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    private static void endow(ServerLevel level, NpcRecord r, Ambition a) {
        NpcRecord child = a.child() == null ? null : NpcRegistry.get(level.getServer()).find(a.child());
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        if (child == null || child.status() != NpcRecord.Status.VIVANT) {
            r.dropAmbition();
            return;
        }
        if (child.stage(now) == NpcRecord.LifeStage.ENFANT) return; // la dot attend qu'il soit grand
        child.addCoins(a.empty());
        List<UUID> helpers = new ArrayList<>(a.helpers().keySet());
        r.dropAmbition();
        ColonyData.Colony town = r.hall() == null ? null : ColonyData.get(level).colony(r.hall());
        celebrate(level, r, town, Component.translatable("dream.colonie.done.dowry", r.fullName(), child.fullName()), helpers);
    }

    private static void celebrate(ServerLevel level, NpcRecord r, @Nullable ColonyData.Colony town, Component news, List<UUID> helpers) {
        if (town != null) {
            SocialLife.rumor(level, town.hall, news);
            Wanderers.tellNear(level, town.hall, ColonyData.radius(town.hall) + 40, news.copy().withStyle(ChatFormatting.GOLD));
            if (!town.npcOwned) PopulationService.tellLord(level.getServer(), town, news.copy().withStyle(ChatFormatting.GOLD));
        }
        thank(level, r, helpers);
    }

    /** Ceux qui l'ont aidé : il ne l'oublie pas. */
    private static void thank(ServerLevel level, NpcRecord r, List<UUID> helpers) {
        long day = NpcInteractions.today(level);
        for (UUID id : helpers) {
            r.applyTrust(id, TrustEvent.QUETE, 1.0, day);
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            if (p != null) p.sendSystemMessage(Component.translatable("dream.colonie.thanks", r.fullName()).withStyle(ChatFormatting.GOLD));
        }
    }

    /** Rappelle au seigneur, une fois par semaine, qu'un rêve l'attend (le détail est au menu de l'hôtel de ville). */
    private static void remindLord(ServerLevel level, ColonyData.Colony town, NpcRecord r, long day) {
        Long last = REMINDED.get(r.id());
        if (last != null && day - last < LORD_REMINDER_DAYS) return;
        REMINDED.put(r.id(), day);
        HallMenu.ping(level, town);
    }

    /** Un habitant prêt à réaliser son rêve, mais à qui il manque quelque chose que seul le seigneur peut donner. */
    public record Plea(NpcRecord who, Component what, Component detail, Item icon) {}

    /** Les rêves de la colonie d'un joueur qui attendent son seigneur : un adoubement, un atelier libre. */
    public static List<Plea> pleas(ServerLevel level, ColonyData.Colony town) {
        List<Plea> out = new ArrayList<>();
        if (town.owner == null) return out;
        ColonyData data = ColonyData.get(level);
        for (NpcRecord r : WorkSite.members(level, town.hall)) {
            Ambition a = r.ambition();
            if (a == null || away(r) || !ready(r, a)) continue;
            if (a.dream() == Dream.CHEVALIER && noble(level, town.hall) == null) {
                out.add(new Plea(r, a.describe(), Component.translatable("hall.colonie.dream.knight"), Items.IRON_SWORD));
            } else if (a.dream() == Dream.ATELIER && a.job() != null && data.findFreeHut(level, town.hall, town.hall, a.job()) == null) {
                out.add(new Plea(r, a.describe(), Component.translatable("hall.colonie.dream.workshop", a.goal()), a.job().icon().getItem()));
            }
        }
        return out;
    }

    // ================================================================ la ville

    /** Le noble de la ville qui peut adouber (seigneur, baron, roi), ou null. */
    @Nullable
    private static NpcRecord noble(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return null;
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (r.role() == NpcRole.LORD || r.role() == NpcRole.BARON || r.role() == NpcRole.KING) return r;
        }
        return null;
    }

    /** Prospérité d'une ville : son trésor par habitant, plus un peu pour sa taille. */
    private static double prosperity(ServerLevel level, ColonyData.Colony c) {
        int pop = WorkSite.members(level, c.hall).size();
        return (double) c.treasury / Math.max(1, pop) + pop * 0.2;
    }

    /** La ville voisine nettement plus prospère que celle-ci, ou null. */
    @Nullable
    private static BlockPos betterTown(ServerLevel level, ColonyData data, BlockPos home) {
        ColonyData.Colony here = data.colony(home);
        if (here == null) return null;
        double mine = prosperity(level, here);
        BlockPos best = null;
        double bestScore = mine * 1.5 + 2;
        for (BlockPos other : data.townHalls()) {
            if (other.equals(home) || other.distSqr(home) > (double) LEAVE_RANGE * LEAVE_RANGE) continue;
            ColonyData.Colony oc = data.colony(other);
            if (oc == null || !(oc.founded || oc.npcOwned)) continue;
            double s = prosperity(level, oc);
            if (s > bestScore) {
                bestScore = s;
                best = other;
            }
        }
        return best;
    }

    private static boolean stillPossible(ServerLevel level, ColonyData data, NpcRecord r, Ambition a, long now) {
        if (r.hall() == null || data.colony(r.hall()) == null || r.clan() != 0 || r.fence()) return false;
        if (r.role() != NpcRole.NONE) return false; // devenu marchand de caravane, cocher, chevalier…
        return switch (a.dream()) {
            case ATELIER -> r.hut() == null || r.job() != a.job();
            case CHEVALIER -> r.job() == JobType.GUARD;
            case DEPART -> r.partner() == null; // il s'est marié ici : il reste
            case DOT -> {
                NpcRecord c = a.child() == null ? null : NpcRegistry.get(level.getServer()).find(a.child());
                yield c != null && c.status() == NpcRecord.Status.VIVANT;
            }
        };
    }

    // ================================================================ le joueur

    /** Toutes les quelques secondes, pour un habitant chargé : s'il connaît le joueur tout proche, il lui parle de son rêve. */
    public static void tend(ColonistEntity npc, ServerLevel level) {
        NpcRecord r = npc.record();
        Ambition a = r.ambition();
        if (a == null || away(r) || (ready(r, a) && a.dream() != Dream.CHEVALIER)) return; // prêt : il attend un atelier, ou d'être vu
        long now = level.getGameTime();
        Long last = ASKED.get(r.id());
        if (last != null && now - last < ColonieCalendar.TICKS_PER_DAY) return;
        if (level.random.nextInt(4) != 0) return;
        ServerPlayer near = null;
        double best = ASK_RANGE * ASK_RANGE;
        for (ServerPlayer p : level.players()) {
            double d = p.distanceToSqr(npc);
            if (d < best && r.trust(p.getUUID()) >= ASK_TRUST) {
                best = d;
                near = p;
            }
        }
        if (near == null) return;
        ASKED.put(r.id(), now);
        near.sendSystemMessage(Component.literal(r.firstName() + " : ").withStyle(ChatFormatting.YELLOW).append(plea(r, a).copy().withStyle(ChatFormatting.WHITE)));
    }

    /** Ce qu'il dit de son rêve au joueur. */
    private static Component plea(NpcRecord r, Ambition a) {
        List<Item> kit = a.dream() == Dream.CHEVALIER ? missingKit(a) : List.of();
        if (!kit.isEmpty()) {
            return Component.translatable("dream.colonie.ask.item", a.describe(), new ItemStack(kit.get(0)).getHoverName(), missing(a));
        }
        long miss = missing(a);
        if (miss > 0) return Component.translatable("dream.colonie.ask.coins", a.describe(), miss);
        return Component.translatable("dream.colonie.ask.ready", a.describe());
    }

    /**
     * Un don du joueur (Maj + clic). L'argent va dans l'épargne (ce qui dépasse le rêve, dans sa bourse) ; une pièce
     * d'équipement qui manque au futur chevalier rejoint son paquetage. Retourne l'événement appliqué, ou null si ce
     * don ne concerne pas son rêve (le don ordinaire s'applique alors).
     */
    @Nullable
    public static TrustEvent gift(ServerPlayer p, ColonistEntity npc, NpcRecord r, ItemStack held) {
        Ambition a = r.ambition();
        if (a == null) return null;
        long day = NpcInteractions.today(p.serverLevel());
        int money = NpcInteractions.moneyValue(held);
        if (p.getAbilities().instabuild) return null; // en créatif, rien ne quitte la main du joueur : ce n'est pas un vrai don
        if (money > 0) {
            long miss = missing(a);
            if (miss <= 0) return null;
            held.shrink(1);
            long into = Math.min(money, miss);
            a.deposit(into, day);
            r.addCoins(money - into);
            a.helped(p.getUUID(), money, day);
            int delta = r.applyTrust(p.getUUID(), TrustEvent.ARGENT, Math.sqrt(money) * 1.5, day);
            p.displayClientMessage(Component.translatable("dream.colonie.gift.coins", r.firstName(), money, a.describe(), missing(a), delta), true);
            return TrustEvent.ARGENT;
        }
        if (a.dream() == Dream.CHEVALIER) {
            for (Item it : missingKit(a)) {
                if (!held.is(it)) continue;
                ItemStack one = held.copyWithCount(1);
                held.shrink(1);
                a.kit().add(one);
                a.helped(p.getUUID(), kitPrice(it), day);
                int delta = r.applyTrust(p.getUUID(), TrustEvent.CADEAU_AIME, 1.5, day);
                p.displayClientMessage(Component.translatable("dream.colonie.gift.item", r.firstName(), one.getHoverName(), delta), true);
                return TrustEvent.CADEAU_AIME;
            }
        }
        return null;
    }

    /** La ligne de la fiche : son rêve, où il en est, ce qui lui manque. */
    public static void infoLines(ServerPlayer p, ColonistEntity npc, List<Component> lines) {
        Ambition a = npc.record().ambition();
        if (a == null) return;
        lines.add(Component.translatable("dream.colonie.line", a.describe(), a.saved(), need(a)).withStyle(ChatFormatting.GOLD));
        if (a.dream() == Dream.CHEVALIER) {
            List<Item> kit = missingKit(a);
            if (!kit.isEmpty()) {
                Component names = Component.empty();
                for (int i = 0; i < kit.size(); i++) {
                    if (i > 0) names = names.copy().append(", ");
                    names = names.copy().append(new ItemStack(kit.get(i)).getHoverName());
                }
                lines.add(Component.translatable("dream.colonie.line.kit", names).withStyle(ChatFormatting.GRAY));
            }
        }
        Long mine = a.helpers().get(p.getUUID());
        if (mine != null) lines.add(Component.translatable("dream.colonie.line.helped", mine).withStyle(ChatFormatting.GRAY));
    }

    private static QuestOffer action(String id, Component title, Component tooltip) {
        return new QuestOffer(NpcActions.PREFIX + id, title, tooltip, QuestOffer.ACTION);
    }

    /** Ce que la fiche propose : l'aider de quelques pièces, ou de tout ce qui manque ; l'adouber, pour le seigneur. */
    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        NpcRecord r = npc.record();
        Ambition a = r.ambition();
        if (a == null || away(r)) return out;
        long miss = missing(a);
        long wallet = Commerce.wallet(p);
        Component tip = Component.translatable("dream.colonie.help.tip", a.describe(), a.saved(), need(a), wallet);
        if (miss > 10) out.add(action("dream_give:10", Component.translatable("dream.colonie.help", 10), tip));
        if (miss > 0) out.add(action("dream_give:" + miss, Component.translatable("dream.colonie.help", miss), tip));
        ColonyData.Colony c = npc.colony();
        if (a.dream() == Dream.CHEVALIER && ready(r, a) && c != null && c.isLord(p.getUUID()) && noble(p.serverLevel(), r.hall()) == null) {
            out.add(action("dream_dub", Component.translatable("dream.colonie.dub", r.fullName()),
                    Component.translatable("dream.colonie.dub.tip", a.goal())));
        }
        return out;
    }

    /** Une action de la fiche ; false si ce n'en est pas une. */
    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        NpcRecord r = npc.record();
        Ambition amb = r.ambition();
        if (a.startsWith("dream_give:")) {
            if (amb == null) return true;
            long want;
            try {
                want = Long.parseLong(a.substring("dream_give:".length()));
            } catch (NumberFormatException e) {
                return true;
            }
            long amount = Math.min(want, missing(amb));
            if (amount <= 0) return true;
            if (!Commerce.pay(p, amount)) {
                p.displayClientMessage(Component.translatable("dream.colonie.help.poor", amount), true);
                return true;
            }
            long day = NpcInteractions.today(p.serverLevel());
            amb.deposit(amount, day);
            amb.helped(p.getUUID(), amount, day);
            int delta = r.applyTrust(p.getUUID(), TrustEvent.ARGENT, Math.sqrt(amount) * 1.5, day);
            p.displayClientMessage(Component.translatable("dream.colonie.gift.coins", r.firstName(), amount, amb.describe(), missing(amb), delta), true);
            npc.showSheet(p);
            return true;
        }
        if (a.equals("dream_dub")) {
            ColonyData.Colony c = npc.colony();
            if (amb == null || amb.dream() != Dream.CHEVALIER || !ready(r, amb) || c == null || !c.isLord(p.getUUID())) return true;
            if (dub(p.serverLevel(), r, amb, null, c)) {
                r.applyTrust(p.getUUID(), TrustEvent.QUETE, 1.0, NpcInteractions.today(p.serverLevel()));
            }
            npc.showSheet(p);
            return true;
        }
        return false;
    }
}
