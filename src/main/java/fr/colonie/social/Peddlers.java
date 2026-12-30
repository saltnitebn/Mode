package fr.colonie.social;

import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.TownLife;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.Motivation;
import fr.colonie.npc.NpcRecord;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.entity.animal.horse.Mule;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le démarchage : les travailleurs des champs, des bois et des mines rangent leur production dans le coffre de leur
 * poste, hors de la ville, et rentrent chez eux le soir. Le marchand qui a un âne (ou une mule) va les trouver à leur
 * poste, leur propose un prix, marchande, charge sa bête, rentre et met la marchandise en vente dans son échoppe.
 * <p>
 * Rien n'y est créé ni perdu : l'âne est acheté à l'éleveur de la ville (voir Breeders) ou, faute d'éleveur, c'est
 * une bête sauvage des alentours que le marchand apprivoise ; il la bâte avec un vrai coffre ; les marchandises passent du coffre du poste au coffre de l'âne, puis à l'échoppe ; les pièces passent
 * de la bourse du marchand à celle du travailleur, qui paie l'impôt de la ville sur ce qu'il a gagné. Si l'âne meurt,
 * le jeu fait tomber son coffre et sa charge par terre.
 * <p>
 * Un marchand sans âne ne démarche pas : les travailleurs viennent alors vendre à l'échoppe, comme avant.
 */
public final class Peddlers {
    private Peddlers() {}

    /** Étiquette des bêtes de somme des marchands. */
    public static final String TAG = "colonie.pack";
    /** Places dans le coffre d'un âne ou d'une mule. */
    public static final int SLOTS = 15;
    /** Le marchand garde toujours ces pièces en poche (pour manger, pour l'imprévu). */
    public static final long RESERVE = 10;
    /** Un poste ne vaut le voyage qu'au-delà de cette valeur de marchandises (en pièces). */
    public static final int WORTH_TRIP = 24;
    /** Le poste est « hors de la ville » s'il est au-delà des dernières maisons plus cette marge. */
    private static final int OUTSIDE = 6;
    /** Rayon où le marchand cherche une bête sauvage à apprivoiser, autour de l'hôtel de ville. */
    public static final int WILD_RADIUS = 96;

    // ---------- la bête de somme ----------

    /** La bête de somme du marchand, si elle est là, vivante et bâtée ; null sinon (morte, partie, ou trop loin). */
    @Nullable
    public static AbstractChestedHorse pack(ServerLevel level, NpcRecord r) {
        UUID id = r.packAnimal();
        if (id == null) return null;
        Entity e = level.getEntity(id);
        return e instanceof AbstractChestedHorse d && d.isAlive() && d.hasChest() ? d : null;
    }

    /**
     * Vérifie que le marchand a toujours sa bête. Elle n'est oubliée que si l'endroit où on l'a vue pour la dernière
     * fois est chargé et qu'elle n'y est plus (morte, volée, ou débâtée par un joueur) : une bête dans un terrain non
     * chargé n'est pas perdue pour autant.
     */
    public static void check(ServerLevel level, NpcRecord r) {
        UUID id = r.packAnimal();
        if (id == null) return;
        Entity e = level.getEntity(id);
        if (e instanceof AbstractChestedHorse d && d.isAlive() && d.hasChest()) {
            r.setPackSeen(d.blockPosition().immutable());
            return;
        }
        BlockPos seen = r.packSeen();
        if (e != null || seen == null || level.isLoaded(seen)) {
            if (e != null) e.removeTag(TAG);
            r.setPackAnimal(null);
            r.setPackSeen(null);
        }
    }

    /** Une bête sauvage (âne ou mule) des alentours, que personne n'a apprivoisée ni attachée. */
    @Nullable
    public static AbstractChestedHorse wild(ServerLevel level, BlockPos hall, BlockPos from) {
        AbstractChestedHorse best = null;
        double bestD = Double.MAX_VALUE;
        for (AbstractChestedHorse d : level.getEntitiesOfClass(AbstractChestedHorse.class, new AABB(hall).inflate(WILD_RADIUS, 32, WILD_RADIUS),
                d -> (d instanceof Donkey || d instanceof Mule) && d.isAlive() && !d.isTamed() && !d.isBaby()
                        && !d.isLeashed() && !d.isVehicle() && d.getTags().isEmpty())) {
            double dd = d.distanceToSqr(from.getX(), from.getY(), from.getZ());
            if (dd < bestD) {
                bestD = dd;
                best = d;
            }
        }
        return best;
    }

    /** Le marchand apprivoise la bête et la bâte avec un coffre de son sac. */
    public static boolean tame(ColonistEntity merchant, AbstractChestedHorse d) {
        if (d.isTamed()) return false;
        return saddle(merchant, d);
    }

    /**
     * Le marchand bâte sa bête (sauvage qu'il vient d'apprivoiser, ou achetée à l'éleveur) avec un coffre de son sac
     * (une bête qui porte déjà un coffre le garde).
     */
    public static boolean saddle(ColonistEntity merchant, AbstractChestedHorse d) {
        if (!d.hasChest() && merchant.remove(s -> s.is(net.minecraft.world.item.Items.CHEST), 1) < 1) return false;
        d.setTamed(true);
        d.setOwnerUUID(merchant.getUUID());
        d.setChest(true);
        d.setPersistenceRequired();
        d.addTag(TAG);
        d.setCustomName(Component.translatable("entity.colonie.pack_donkey", merchant.record().firstName()));
        NpcRecord r = merchant.record();
        r.setPackAnimal(d.getUUID());
        r.setPackSeen(d.blockPosition().immutable());
        return true;
    }

    /** La bête suit son maître (au trot s'il s'éloigne). */
    public static void follow(ServerLevel level, net.minecraft.world.entity.animal.horse.AbstractHorse d, Entity master) {
        double dd = d.distanceToSqr(master);
        if (d.isInWall()) d.teleportTo(master.getX(), master.getY(), master.getZ());
        else if (dd > 24 * 24 && fr.colonie.world.Wanderers.unseen(level, d) && fr.colonie.world.Wanderers.unseen(level, master)) {
            d.teleportTo(master.getX(), master.getY(), master.getZ());
        } else if (dd > 3 * 3) d.getNavigation().moveTo(master, dd > 10 * 10 ? 1.6 : 1.1);
        else d.getNavigation().stop();
    }

    /** Hors du démarchage, la bête reste près de l'échoppe (elle ne s'en va pas brouter au bout du monde). */
    public static void tend(ColonistEntity merchant, ServerLevel level) {
        NpcRecord r = merchant.record();
        if (r.job() != JobType.MERCHANT) {
            if (r.packAnimal() != null) release(level, r); // il a changé de métier : la bête retourne à l'état sauvage
            return;
        }
        check(level, r);
        AbstractChestedHorse d = pack(level, r);
        if (d == null || "peddle".equals(merchant.brain().currentKey())) return;
        BlockPos home = r.chest() != null ? r.chest() : merchant.blockPosition();
        if (d.blockPosition().distSqr(home) > 14 * 14) {
            d.getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 1.0);
        }
    }

    /** Le marchand renonce à sa bête (autre métier, mort) : elle reste où elle est, avec ce qu'elle porte. */
    public static void release(ServerLevel level, NpcRecord r) {
        Entity e = r.packAnimal() == null ? null : level.getEntity(r.packAnimal());
        if (e != null) e.removeTag(TAG);
        r.setPackAnimal(null);
        r.setPackSeen(null);
    }

    // ---------- coffres ----------

    public static ItemStack slot(AbstractChestedHorse d, int i) {
        return d.getSlot(500 + i).get();
    }

    public static void setSlot(AbstractChestedHorse d, int i, ItemStack s) {
        d.getSlot(500 + i).set(s);
    }

    /** Ce que porte la bête (nombre d'objets). */
    public static int load(AbstractChestedHorse d) {
        int n = 0;
        for (int i = 0; i < SLOTS; i++) n += slot(d, i).getCount();
        return n;
    }

    /** Places libres dans un coffre. */
    public static int free(Container c) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).isEmpty()) n++;
        return n;
    }

    /** Le coffre de la bête, recopié (pour savoir ce qui y tiendrait sans rien toucher). */
    private static SimpleContainer copy(AbstractChestedHorse d) {
        SimpleContainer c = new SimpleContainer(SLOTS);
        for (int i = 0; i < SLOTS; i++) c.setItem(i, slot(d, i).copy());
        return c;
    }

    /** Range une pile dans le coffre de la bête ; retourne ce qui n'a pas tenu. */
    public static ItemStack insert(AbstractChestedHorse d, ItemStack stack) {
        SimpleContainer c = copy(d);
        ItemStack rest = Economy.insert(c, stack);
        for (int i = 0; i < SLOTS; i++) setSlot(d, i, c.getItem(i));
        return rest;
    }

    /** Vide la bête dans l'échoppe, tant qu'il y a de la place. Retourne le nombre d'objets rangés. */
    public static int unload(AbstractChestedHorse d, Container stall) {
        int moved = 0;
        for (int i = 0; i < SLOTS; i++) {
            ItemStack s = slot(d, i);
            if (s.isEmpty()) continue;
            int before = s.getCount();
            ItemStack rest = Economy.insert(stall, s.copy());
            setSlot(d, i, rest);
            moved += before - rest.getCount();
        }
        stall.setChanged();
        return moved;
    }

    // ---------- les postes de travail ----------

    private static final Map<BlockPos, long[]> EXTENT = new HashMap<>();
    private static final Map<BlockPos, long[]> SERVED = new HashMap<>();

    /** Les dernières maisons de la ville (recalculé toutes les 30 secondes au plus). */
    private static int extent(ServerLevel level, ColonyData.Colony c) {
        long now = level.getGameTime();
        long[] e = EXTENT.get(c.hall);
        if (e == null || now - e[0] > 600) {
            e = new long[]{now, TownLife.extent(level, c)};
            EXTENT.put(c.hall, e);
        }
        return (int) e[1];
    }

    /** Ce coffre est-il un poste hors de la ville (aux bois, aux champs, à la mine) ? */
    public static boolean outside(ServerLevel level, ColonyData.Colony c, @Nullable BlockPos chest) {
        if (chest == null) return false;
        int r = extent(level, c) + OUTSIDE;
        return chest.distSqr(c.hall) > (double) r * r;
    }

    /**
     * Un marchand de la ville qui fait commerce de ces marchandises a-t-il une bête pour faire la tournée des postes ?
     * (recalculé toutes les 10 secondes ; {@code goods} null : n'importe quel marchand)
     */
    public static boolean served(ServerLevel level, BlockPos hall, @Nullable Trades.Goods goods) {
        long now = level.getGameTime();
        long[] s = SERVED.get(hall);
        if (s == null || now - s[0] > 200) {
            long kinds = 0; // un bit par rayon
            for (NpcRecord r : WorkSite.members(level, hall)) {
                if (r.job() == JobType.MERCHANT && r.packAnimal() != null && r.chest() != null) {
                    for (Trades.Goods g : Trades.deals(level, r)) kinds |= 1L << g.ordinal();
                }
            }
            s = new long[]{now, kinds};
            SERVED.put(hall, s);
        }
        return goods == null ? s[1] != 0 : (s[1] >> goods.ordinal() & 1) != 0;
    }

    /** Ce que produit surtout ce travailleur, null si rien de particulier. */
    @Nullable
    private static Trades.Goods product(JobType job) {
        return switch (job) {
            case LUMBERJACK -> Trades.Goods.WOOD;
            case MINER -> Trades.Goods.STONE;
            case FARMER -> Trades.Goods.FARM;
            default -> null;
        };
    }

    /**
     * Le travailleur garde-t-il sa production à son poste, pour le marchand qui passera ? Oui s'il a un coffre hors de
     * la ville, qu'il y reste de la place, et qu'un marchand de ce commerce a une bête de somme. Sinon il va vendre à
     * l'échoppe, comme avant (rien ne reste bloqué).
     */
    public static boolean keepsAtPost(ColonistEntity npc) {
        NpcRecord r = npc.record();
        if (r.job() == null || r.job() == JobType.MERCHANT || !(npc.level() instanceof ServerLevel sl)) return false;
        ColonyData.Colony c = npc.colony();
        BlockPos chest = r.chest();
        if (c == null || chest == null || !served(sl, c.hall, product(r.job())) || !outside(sl, c, chest)) return false;
        Container box = WorkSite.container(sl, chest);
        return box != null && free(box) >= 2;
    }

    /** Ce que le marchand peut acheter dans ce coffre : ni les outils du travailleur, ni ce qu'il garde, ni le volé. */
    public static boolean buyable(@Nullable JobType workerJob, ItemStack s) {
        return !s.isEmpty() && !JobRules.keeps(workerJob, s) && !fr.colonie.player.Justice.isStolen(s);
    }

    /** Valeur (au prix des colons) de ce qu'il y a à acheter dans le coffre d'un poste. */
    public static int stockValue(Container box, @Nullable JobType workerJob) {
        int v = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (buyable(workerJob, s)) v += Economy.price(s) * s.getCount();
        }
        return v;
    }

    /** La même valeur, en ne comptant que ce qui est du commerce de ce marchand. */
    public static int tradeValue(ServerLevel level, NpcRecord merchant, Container box, @Nullable JobType workerJob) {
        int v = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (buyable(workerJob, s) && Trades.deals(level, merchant, s)) v += Economy.price(s) * s.getCount();
        }
        return v;
    }

    // ---------- le marché conclu ----------

    /** Un lot : ce que le marchand emporterait (place du coffre et quantité), et sa valeur. */
    public record Lot(List<int[]> takes, int value) {}

    /**
     * Ce que le marchand peut emporter : ce qui tient dans le coffre de la bête et ce qu'il peut payer (au plus le
     * juste prix, en gardant sa réserve). D'abord ce qui est de son commerce ; s'il reste de la place, il débarrasse le
     * travailleur du reste, qu'il revendra en ville à l'échoppe qui convient.
     */
    public static Lot lot(ServerLevel level, NpcRecord merchant, AbstractChestedHorse d, Container box, @Nullable JobType workerJob, long budget) {
        SimpleContainer room = copy(d);
        Container stall = merchant.chest() == null ? null : WorkSite.container(level, merchant.chest());
        java.util.Map<net.minecraft.world.item.Item, Integer> got = new java.util.HashMap<>();
        List<int[]> takes = new ArrayList<>();
        int value = 0;
        for (int k = 0; k < 2 * box.getContainerSize(); k++) {
            int i = k % box.getContainerSize();
            ItemStack s = box.getItem(i);
            if (!buyable(workerJob, s) || Trades.deals(level, merchant, s) != k < box.getContainerSize()) continue;
            int unit = Math.max(1, Economy.price(s));
            int n = (int) Math.min(s.getCount(), (budget - value) / unit);
            // pas plus qu'il n'en écoulera, avec ce qu'il a déjà en magasin
            int have = stall == null ? 0 : Economy.count(stall, in -> in.is(s.getItem()));
            n = Math.min(n, Trades.stock(s) - have - got.getOrDefault(s.getItem(), 0));
            if (n <= 0) continue;
            ItemStack rest = Economy.insert(room, s.copyWithCount(n));
            n -= rest.getCount();
            if (n <= 0) continue;
            takes.add(new int[]{i, n});
            got.merge(s.getItem(), n, Integer::sum);
            value += unit * n;
        }
        return new Lot(takes, value);
    }

    /**
     * Le marchandage, tour après tour. Le marchand ouvre bas ; le travailleur demande plus que le juste prix ; chacun
     * cède un peu à chaque tour. Le marchand ne paie jamais plus que le juste prix (il revend un quart plus cher à
     * l'échoppe) ; le travailleur descend d'autant plus qu'il a besoin d'argent ou que son coffre déborde, et d'autant
     * moins qu'il tient à l'argent. Un bon marchand cède moins vite.
     */
    public static final class Haggle {
        public final int value;
        public final int merchantMax, workerMin;
        public int offer, ask;
        private final int merchantStep, workerStep;
        public int round;

        public Haggle(NpcRecord merchant, NpcRecord worker, Container box, int value) {
            this.value = value;
            double greed = worker.personality().weight(Motivation.ARGENT);
            double full = 1.0 - free(box) / (double) Math.max(1, box.getContainerSize());
            double min = 0.78 + 0.15 * greed - (full > 0.75 ? 0.15 : 0) - (worker.coins() < 16 ? 0.1 : 0);
            this.workerMin = (int) Math.round(value * Math.max(0.55, Math.min(0.98, min)));
            this.merchantMax = value;
            double skill = Math.min(1.0, merchant.level(Skill.COMMERCE) / 50.0);
            this.offer = (int) Math.round(value * (0.55 + 0.05 * (1 - skill)));
            this.ask = (int) Math.round(value * (1.15 + 0.1 * greed));
            this.merchantStep = Math.max(1, (int) Math.round(value * (0.10 - 0.04 * skill)));
            this.workerStep = Math.max(1, (int) Math.round(value * 0.09));
        }

        /** Un tour : le marchand monte, le travailleur descend. Retourne le prix conclu, -1 si on continue, -2 si rupture. */
        public int next() {
            round++;
            if (offer >= ask) return Math.max(workerMin, Math.min(merchantMax, (offer + ask) / 2));
            if (offer >= merchantMax && ask <= workerMin) return workerMin <= merchantMax ? (merchantMax + workerMin) / 2 : -2;
            offer = Math.min(merchantMax, offer + merchantStep);
            ask = Math.max(workerMin, ask - workerStep);
            if (offer >= ask) return Math.max(workerMin, Math.min(merchantMax, (offer + ask) / 2));
            return round >= 8 ? -2 : -1;
        }
    }

    /**
     * Le marché conclu : les objets passent du coffre du poste au coffre de la bête, le marchand paie le travailleur
     * au prix convenu (au prorata de ce qui a vraiment tenu), et le travailleur paie l'impôt de la ville en pièces.
     * Retourne la somme payée.
     */
    public static long settle(ServerLevel level, NpcRecord merchant, NpcRecord worker, AbstractChestedHorse d, Container box,
                              Lot lot, int price, @Nullable ColonyData.Colony colony) {
        int moved = 0;
        for (int[] t : lot.takes()) {
            ItemStack s = box.getItem(t[0]);
            if (!buyable(worker.job(), s)) continue;
            int n = Math.min(t[1], s.getCount());
            ItemStack part = s.copyWithCount(n);
            ItemStack rest = insert(d, part);
            int in = n - rest.getCount();
            s.shrink(in);
            moved += Math.max(1, Economy.price(part)) * in;
        }
        box.setChanged();
        if (moved <= 0) return 0;
        long pay = Math.min(merchant.coins(), Math.round((double) price * moved / Math.max(1, lot.value())));
        merchant.addCoins(-pay);
        worker.addCoins(pay);
        if (colony != null && colony.founded && colony.taxRate > 0) {
            long tax = Math.round(pay * colony.taxRate);
            if (tax > 0) {
                worker.addCoins(-tax);
                colony.treasury += tax;
                ColonyData.get(level).markDirty();
            }
        }
        merchant.skills().addXp(Skill.COMMERCE, 20 + moved / 4);
        return pay;
    }

    // ---------- paroles ----------

    /** Ce que dit un PNJ, entendu par les joueurs tout proches. */
    public static void say(ServerLevel level, ColonistEntity npc, Component text) {
        Component line = Component.translatable("talk.colonie.says",
                Component.literal(npc.record().fullName()).withStyle(ChatFormatting.YELLOW), text);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(npc) < 16 * 16) p.sendSystemMessage(line);
        }
    }
}
