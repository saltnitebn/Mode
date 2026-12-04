package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.TownLife;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.skills.Skill;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Mule;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongPredicate;
import java.util.function.Predicate;

/**
 * L'élevage des bêtes de somme et de trait : ânes, mules et chevaux.
 * <p>
 * L'éleveur d'une ville tient un enclos dans un pré, à la sortie de la ville. Il y rassemble un couple de chevaux et un
 * couple d'ânes, pris parmi les bêtes sauvages du pays (il les apprivoise et les ramène). Avec du foin (de vrais
 * ballots, achetés au marché ou faits de blé), il les nourrit bien et les met en chaleur : le jeu fait naître le
 * poulain ou l'ânon, ou une mule s'il a marié un cheval et une ânesse. Les petits grandissent dans l'enclos.
 * <p>
 * Les bêtes en trop sont à vendre : quelques-unes restent dans l'enclos (on les voit), les autres passent à l'écurie
 * (une vraie bête mise de côté, sauvegardée telle quelle), pour qu'on puisse les vendre même quand personne n'est là.
 * Les marchands y achètent leur âne de bât, les compagnies de transport leur cheval de trait, les caravanes leur âne.
 * L'argent va à l'éleveur (qui paie l'impôt de la ville). Rien n'est créé de rien : chaque bête est née d'un couple
 * nourri de vrai foin, ou a été prise sauvage ; rien ne se perd : une bête rendue revient à l'écurie.
 */
public class Breeders extends SavedData {
    private static final String NAME = "colonie_breeders";
    /** Étiquette des bêtes d'un enclos (le maître est le propriétaire de la bête). */
    public static final String HERD = "colonie.herd";
    /** Rayon de l'enclos. */
    public static final int PEN = 9;
    /** Bêtes dans l'enclos, au plus (couples, petits et quelques bêtes à vendre). */
    public static final int PEN_MAX = 8;
    /** Bêtes à vendre laissées dans l'enclos (les autres vont à l'écurie). */
    private static final int SHOWN = 2;
    /** Places à l'écurie. */
    public static final int STABLE_MAX = 6;
    /** Rayon où l'éleveur cherche des bêtes sauvages, autour de l'hôtel de ville. */
    public static final int WILD_RADIUS = 128;
    /** Ballots de foin pour mettre un couple en chaleur (un par bête). */
    public static final int HAY_PER_PAIR = 2;

    /** Les bêtes qu'on élève. */
    public enum Kind {
        DONKEY(30), MULE(45), HORSE(60);

        /** Prix (en pièces) d'une bête adulte. */
        public final int price;

        Kind(int price) {
            this.price = price;
        }

        @Nullable
        public static Kind of(Entity e) {
            if (e instanceof Mule) return MULE;
            if (e instanceof Donkey) return DONKEY;
            if (e instanceof Horse) return HORSE;
            return null;
        }

        @Nullable
        static Kind of(CompoundTag t) {
            return switch (t.getString("id")) {
                case "minecraft:donkey" -> DONKEY;
                case "minecraft:mule" -> MULE;
                case "minecraft:horse" -> HORSE;
                default -> null;
            };
        }

        /** Les bêtes de bât (elles portent un coffre). */
        public boolean pack() {
            return this != HORSE;
        }
    }

    /** L'écurie d'un éleveur : les bêtes mises de côté, et l'emplacement de son enclos. */
    static final class Stable {
        BlockPos hall;
        @Nullable
        BlockPos pen;
        final List<CompoundTag> beasts = new ArrayList<>();
    }

    private final Map<UUID, Stable> stables = new HashMap<>();
    /** Pas encore trouvé de pré pour l'enclos : quand réessayer (temps du jeu). */
    private static final Map<UUID, Long> PEN_RETRY = new HashMap<>();

    public static Breeders get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Breeders::new, Breeders::load, null), NAME);
    }

    private Stable stable(NpcRecord breeder) {
        Stable s = stables.computeIfAbsent(breeder.id(), k -> new Stable());
        if (breeder.hall() != null && !breeder.hall().equals(s.hall)) {
            s.hall = breeder.hall();
            setDirty();
        }
        return s;
    }

    // ================================================================ l'enclos

    /** Le centre de l'enclos de cet éleveur (choisi une fois pour toutes, dans un pré, à la sortie de la ville). */
    @Nullable
    public static BlockPos pen(ServerLevel level, NpcRecord breeder) {
        Breeders d = get(level);
        Stable s = d.stable(breeder);
        if (s.pen != null) return s.pen;
        Long retry = PEN_RETRY.get(breeder.id());
        if (retry != null && level.getGameTime() < retry) return breeder.workplace();
        BlockPos hall = breeder.hall();
        ColonyData.Colony c = hall == null ? null : ColonyData.get(level).colony(hall);
        BlockPos p = c != null && level.isLoaded(c.hall) ? TownLife.pasture(level, c) : null;
        if (p == null) PEN_RETRY.put(breeder.id(), level.getGameTime() + 1200); // pré pas encore chargé : dans une minute
        if (p == null && c != null && !c.npcOwned) p = breeder.workplace(); // colonie du joueur : là où on l'a mis
        if (p == null) return breeder.workplace();
        s.pen = p.immutable();
        d.setDirty();
        return s.pen;
    }

    /** Les bêtes de l'enclos de cet éleveur (celles qu'on peut voir : terrain chargé). */
    public static List<AbstractHorse> herd(ServerLevel level, NpcRecord breeder, @Nullable BlockPos pen) {
        List<AbstractHorse> out = new ArrayList<>();
        if (pen == null || !level.isLoaded(pen)) return out;
        UUID me = breeder.id();
        for (AbstractHorse h : level.getEntitiesOfClass(AbstractHorse.class, new AABB(pen).inflate(PEN + 24, 16, PEN + 24),
                h -> h.isAlive() && h.getTags().contains(HERD) && me.equals(h.getOwnerUUID()))) {
            out.add(h);
        }
        return out;
    }

    /** Combien de bêtes de cette sorte l'éleveur a (enclos et écurie). */
    public static int count(ServerLevel level, NpcRecord breeder, List<AbstractHorse> herd, Kind kind) {
        int n = 0;
        for (AbstractHorse h : herd) if (Kind.of(h) == kind) n++;
        for (CompoundTag t : get(level).stable(breeder).beasts) if (Kind.of(t) == kind) n++;
        return n;
    }

    /**
     * Les reproducteurs, à ne pas vendre : deux bêtes adultes de chaque sorte (chevaux, ânes), toujours les mêmes.
     * Les mules ne font pas de petits : elles sont toutes à vendre.
     */
    static boolean breedingStock(AbstractHorse h, List<AbstractHorse> herd) {
        Kind k = Kind.of(h);
        if (k == null || k == Kind.MULE || h.isBaby()) return false;
        int older = 0; // rang de la bête parmi les adultes de sa sorte (ordre fixe, d'une partie à l'autre)
        for (AbstractHorse o : herd) {
            if (o == h || Kind.of(o) != k || o.isBaby()) continue;
            if (o.getUUID().compareTo(h.getUUID()) < 0) older++;
        }
        return older < 2;
    }

    /** Une bête à vendre : adulte, en bonne santé, et pas un des reproducteurs. */
    static boolean forSale(AbstractHorse h, List<AbstractHorse> herd) {
        return !h.isBaby() && !h.isVehicle() && !h.isLeashed() && !breedingStock(h, herd);
    }

    /** Marque une bête comme faisant partie de l'enclos de cet éleveur. */
    public static void adopt(AbstractHorse h, NpcRecord breeder) {
        h.setTamed(true);
        h.setOwnerUUID(breeder.id());
        h.setPersistenceRequired();
        h.addTag(HERD);
        h.setCustomName(Component.translatable("entity.colonie.herd_beast", breeder.firstName()));
    }

    /**
     * Toutes les cinq secondes : l'enclos. Les petits nés dans l'enclos et les bêtes d'un éleveur disparu sont
     * adoptés ; les bêtes qui s'éloignent reviennent ; les bêtes à vendre en trop passent à l'écurie.
     */
    public static void tend(ColonistEntity npc, ServerLevel level) {
        NpcRecord r = npc.record();
        if (r.job() != JobType.BREEDER) return;
        BlockPos pen = pen(level, r);
        if (pen == null || !level.isLoaded(pen)) return;
        if (r.hut() == null && !pen.equals(r.workplace())) r.setWorkplace(pen); // sa journée de travail, à l'enclos
        Breeders d = get(level);
        Stable st = d.stable(r);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        // les petits de l'enclos et les bêtes orphelines (l'éleveur est mort ou a changé de métier)
        for (AbstractHorse h : level.getEntitiesOfClass(AbstractHorse.class, new AABB(pen).inflate(PEN + 4, 8, PEN + 4),
                h -> h.isAlive() && Kind.of(h) != null && !h.isVehicle())) {
            boolean foal = h.isBaby() && h.getOwnerUUID() == null && h.getTags().isEmpty();
            boolean orphan = h.getTags().contains(HERD) && !r.id().equals(h.getOwnerUUID()) && !isBreeder(reg, h.getOwnerUUID());
            if (foal && !hasParentNear(level, h, r.id())) continue; // un poulain sauvage, avec sa mère sauvage
            if (foal || orphan) adopt(h, r);
        }
        List<AbstractHorse> herd = herd(level, r, pen);
        int shown = 0;
        for (AbstractHorse h : herd) {
            // l'enclos n'a pas de barrière : l'éleveur ramène celles qui s'éloignent
            if (h.blockPosition().distSqr(pen) > (double) PEN * PEN && !h.isLeashed() && !h.isVehicle()) {
                h.getNavigation().moveTo(pen.getX() + 0.5, pen.getY(), pen.getZ() + 0.5, 1.0);
            }
            if (!forSale(h, herd)) continue;
            if (++shown <= SHOWN || st.beasts.size() >= STABLE_MAX) continue;
            // à l'écurie (on ne la voit plus, mais elle est là, et on peut la vendre)
            if (fr.colonie.world.Wanderers.unseen(level, h)) d.stableAdd(st, h);
        }
    }

    private static boolean isBreeder(NpcRegistry reg, @Nullable UUID id) {
        NpcRecord o = id == null ? null : reg.find(id);
        return o != null && o.status() == NpcRecord.Status.VIVANT && o.job() == JobType.BREEDER;
    }

    /** Un adulte de l'enclos tout près (c'est son petit). */
    private static boolean hasParentNear(ServerLevel level, AbstractHorse foal, UUID breeder) {
        return !level.getEntitiesOfClass(AbstractHorse.class, foal.getBoundingBox().inflate(10),
                h -> !h.isBaby() && h.getTags().contains(HERD) && breeder.equals(h.getOwnerUUID())).isEmpty();
    }

    /** La bête entre à l'écurie : on la garde telle quelle (sauvegardée), elle quitte le pré. */
    private void stableAdd(Stable st, AbstractHorse h) {
        h.ejectPassengers();
        h.dropLeash(true, true);
        CompoundTag t = new CompoundTag();
        if (!h.save(t)) return;
        st.beasts.add(t);
        h.discard();
        setDirty();
    }

    // ================================================================ les bêtes sauvages

    /** Une bête sauvage (cheval ou âne adulte) des environs, que personne n'a apprivoisée. */
    @Nullable
    public static AbstractHorse wild(ServerLevel level, BlockPos hall, BlockPos from, Kind kind) {
        AbstractHorse best = null;
        double bestD = Double.MAX_VALUE;
        for (AbstractHorse h : level.getEntitiesOfClass(AbstractHorse.class, new AABB(hall).inflate(WILD_RADIUS, 32, WILD_RADIUS),
                h -> Kind.of(h) == kind && h.isAlive() && !h.isTamed() && !h.isBaby() && !h.isLeashed() && !h.isVehicle()
                        && h.getTags().isEmpty())) {
            double dd = h.distanceToSqr(from.getX(), from.getY(), from.getZ());
            if (dd < bestD) {
                bestD = dd;
                best = h;
            }
        }
        return best;
    }

    /** La sorte de bête qu'il faut encore attraper pour avoir un couple (null : il a ses couples). */
    @Nullable
    public static Kind missing(ServerLevel level, NpcRecord breeder, List<AbstractHorse> herd) {
        for (Kind k : new Kind[]{Kind.DONKEY, Kind.HORSE}) {
            int adults = 0;
            for (AbstractHorse h : herd) if (Kind.of(h) == k && !h.isBaby()) adults++;
            if (adults < 2) return k;
        }
        return null;
    }

    // ================================================================ la reproduction

    /**
     * Le couple à marier maintenant (deux adultes reposés, en bonne place), ou null. L'éleveur fait naître ce qui
     * manque le plus à vendre : des ânes, des mules (cheval et ânesse) ou des chevaux.
     */
    @Nullable
    public static AbstractHorse[] pair(ServerLevel level, NpcRecord breeder, List<AbstractHorse> herd) {
        if (herd.size() >= PEN_MAX && get(level).stable(breeder).beasts.size() >= STABLE_MAX) return null; // plus de place
        int babies = 0;
        for (AbstractHorse h : herd) if (h.isBaby()) babies++;
        if (babies >= 3) return null; // assez de petits à élever
        List<AbstractHorse> donkeys = new ArrayList<>(), horses = new ArrayList<>();
        for (AbstractHorse h : herd) {
            if (h.isBaby() || h.getAge() != 0 || h.isInLove() || h.isVehicle() || h.isLeashed()) continue;
            if (Kind.of(h) == Kind.DONKEY) donkeys.add(h);
            else if (Kind.of(h) == Kind.HORSE) horses.add(h);
        }
        List<Kind> order = new ArrayList<>(List.of(Kind.DONKEY, Kind.MULE, Kind.HORSE));
        order.sort(java.util.Comparator.comparingInt(k -> count(level, breeder, herd, k)));
        for (Kind k : order) {
            switch (k) {
                case DONKEY -> {
                    if (donkeys.size() >= 2) return new AbstractHorse[]{donkeys.get(0), donkeys.get(1)};
                }
                case HORSE -> {
                    if (horses.size() >= 2) return new AbstractHorse[]{horses.get(0), horses.get(1)};
                }
                case MULE -> {
                    if (!horses.isEmpty() && !donkeys.isEmpty()) return new AbstractHorse[]{horses.get(0), donkeys.get(0)};
                }
            }
        }
        return null;
    }

    /** Le couple a mangé son foin : bien nourri, il est en chaleur ; le jeu fera naître le petit. */
    public static void mate(AbstractHorse a, AbstractHorse b) {
        for (AbstractHorse h : new AbstractHorse[]{a, b}) {
            h.setHealth(h.getMaxHealth()); // une bête affaiblie ne s'accouple pas
            h.setInLove(null);
        }
    }

    // ================================================================ la vente

    /** Une bête à vendre : dans l'enclos (vivante, chargée) ou à l'écurie. */
    public record Offer(UUID breeder, Kind kind, int price, @Nullable UUID live, int stabled, BlockPos pen) {}

    /** Y a-t-il un éleveur dans cette ville ? */
    public static boolean hasBreeder(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return false;
        for (NpcRecord r : WorkSite.members(level, hall)) if (r.job() == JobType.BREEDER) return true;
        return false;
    }

    /** La bête la moins chère, parmi les sortes voulues, chez les éleveurs de cette ville, dans ce budget. */
    @Nullable
    public static Offer find(ServerLevel level, @Nullable BlockPos hall, Predicate<Kind> want, long budget) {
        if (hall == null) return null;
        Breeders d = get(level);
        Offer best = null;
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (r.job() != JobType.BREEDER) continue;
            Stable st = d.stable(r);
            BlockPos pen = st.pen != null ? st.pen : r.workplace() != null ? r.workplace() : hall;
            List<AbstractHorse> herd = herd(level, r, st.pen);
            for (AbstractHorse h : herd) {
                Kind k = Kind.of(h);
                if (k == null || !want.test(k) || k.price > budget || !forSale(h, herd)) continue;
                if (best == null || k.price < best.price()) best = new Offer(r.id(), k, k.price, h.getUUID(), -1, pen);
            }
            for (int i = 0; i < st.beasts.size(); i++) {
                Kind k = Kind.of(st.beasts.get(i));
                if (k == null || !want.test(k) || k.price > budget) continue;
                if (best == null || k.price < best.price()) best = new Offer(r.id(), k, k.price, null, i, pen);
            }
        }
        return best;
    }

    /**
     * Le marché conclu : l'acheteur paie (s'il le peut), l'éleveur reçoit l'argent et paie l'impôt de la ville. La
     * bête est retirée de l'enclos ou de l'écurie et rendue sauvegardée (pour une caravane ou une compagnie), ou
     * null si l'offre ne tient plus ou que l'acheteur n'a pas pu payer.
     */
    @Nullable
    public static CompoundTag buyTag(ServerLevel level, Offer o, UUID buyer, LongPredicate pay) {
        NpcRecord breeder = NpcRegistry.get(level.getServer()).find(o.breeder());
        if (breeder == null || breeder.status() != NpcRecord.Status.VIVANT) return null;
        Breeders d = get(level);
        Stable st = d.stable(breeder);
        CompoundTag t;
        AbstractHorse live = null;
        if (o.live() != null) {
            if (!(level.getEntity(o.live()) instanceof AbstractHorse h) || !h.isAlive() || !o.breeder().equals(h.getOwnerUUID())) return null;
            live = h;
            t = null;
        } else {
            if (o.stabled() < 0 || o.stabled() >= st.beasts.size() || Kind.of(st.beasts.get(o.stabled())) != o.kind()) return null;
            t = st.beasts.get(o.stabled());
        }
        if (!pay.test(o.price())) return null;
        settle(level, breeder, o.price());
        if (live != null) {
            live.ejectPassengers();
            live.dropLeash(true, false);
            release(live, buyer);
            t = new CompoundTag();
            live.save(t);
            live.discard();
        } else {
            st.beasts.remove(o.stabled());
            t = released(t, buyer);
        }
        d.setDirty();
        return t;
    }

    /** Comme {@link #buyTag}, mais la bête est là, vivante, près de {@code at} (pour un marchand de la ville). */
    @Nullable
    public static AbstractHorse buyLive(ServerLevel level, Offer o, UUID buyer, LongPredicate pay, BlockPos at) {
        if (o.live() != null) {
            // déjà dans le pré : on lui passe seulement la bride
            NpcRecord breeder = NpcRegistry.get(level.getServer()).find(o.breeder());
            if (breeder == null || !(level.getEntity(o.live()) instanceof AbstractHorse h) || !h.isAlive()
                    || !o.breeder().equals(h.getOwnerUUID()) || !pay.test(o.price())) return null;
            settle(level, breeder, o.price());
            release(h, buyer);
            return h;
        }
        CompoundTag t = buyTag(level, o, buyer, pay);
        return t == null ? null : spawn(level, t, at);
    }

    /** L'éleveur encaisse, et paie l'impôt de sa ville sur ce qu'il a gagné. */
    private static void settle(ServerLevel level, NpcRecord breeder, long price) {
        breeder.addCoins(price);
        breeder.skills().addXp(Skill.AGRICULTURE, 30);
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony colony = breeder.hall() == null ? null : data.colony(breeder.hall());
        if (colony != null && colony.founded && colony.taxRate > 0) {
            long tax = Math.round(price * colony.taxRate);
            if (tax > 0) {
                breeder.addCoins(-tax);
                colony.treasury += tax;
                data.markDirty();
            }
        }
    }

    /** La bête quitte l'enclos : elle est à son nouveau maître. */
    private static void release(AbstractHorse h, UUID buyer) {
        h.removeTag(HERD);
        h.setOwnerUUID(buyer);
        h.setTamed(true);
        h.setCustomName(null);
    }

    /** Même chose sur une bête sauvegardée. */
    private static CompoundTag released(CompoundTag t, UUID buyer) {
        CompoundTag c = t.copy();
        ListTag tags = c.getList("Tags", Tag.TAG_STRING);
        for (Iterator<Tag> it = tags.iterator(); it.hasNext(); ) if (HERD.equals(it.next().getAsString())) it.remove();
        c.put("Tags", tags);
        c.putUUID("Owner", buyer);
        c.putBoolean("Tame", true);
        c.remove("CustomName");
        return c;
    }

    /** Fait revenir dans le monde une bête sauvegardée (nouvel identifiant si l'ancien est encore pris). */
    @Nullable
    public static AbstractHorse spawn(ServerLevel level, CompoundTag t, BlockPos at) {
        CompoundTag c = t.copy();
        if (c.hasUUID("UUID") && level.getEntity(c.getUUID("UUID")) != null) c.putUUID("UUID", UUID.randomUUID());
        Entity e = EntityType.loadEntityRecursive(c, level, en -> {
            en.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, en.getYRot(), 0f);
            return en;
        });
        if (!(e instanceof AbstractHorse h)) return null;
        if (!level.addFreshEntity(h)) return null;
        return h;
    }

    /**
     * Une bête rendue (compagnie fermée, caravane finie) : elle revient à l'écurie d'un éleveur de la ville, ou, s'il
     * n'y en a pas, elle est lâchée près de l'hôtel de ville. Elle ne disparaît pas.
     */
    public static void giveBack(ServerLevel level, @Nullable BlockPos hall, CompoundTag t) {
        if (hall == null) return;
        Breeders d = get(level);
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (r.job() != JobType.BREEDER) continue;
            Stable st = d.stable(r);
            CompoundTag c = t.copy();
            ListTag tags = new ListTag();
            tags.add(net.minecraft.nbt.StringTag.valueOf(HERD));
            c.put("Tags", tags);
            c.putUUID("Owner", r.id());
            c.remove("CustomName");
            c.remove("Items"); // ce que portait son coffre est déjà compté ailleurs (la cargaison)
            st.beasts.add(c);
            d.setDirty();
            return;
        }
        d.pending.add(new Pending(hall, t));
        d.setDirty();
    }

    /** Une bête à lâcher près d'une ville, dès que le terrain est chargé. */
    private record Pending(BlockPos hall, CompoundTag beast) {}

    private final List<Pending> pending = new ArrayList<>();

    // ================================================================ toutes les 30 secondes

    /** Les écuries des éleveurs disparus passent à un autre éleveur de la ville, ou les bêtes sont lâchées. */
    public static void tick(ServerLevel level) {
        Breeders d = get(level);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (Iterator<Map.Entry<UUID, Stable>> it = d.stables.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Stable> e = it.next();
            if (isBreeder(reg, e.getKey())) continue;
            Stable st = e.getValue();
            it.remove();
            d.setDirty();
            if (st.hall != null) for (CompoundTag t : st.beasts) d.pending.add(new Pending(st.hall, t));
        }
        // une bête à rendre : à l'écurie d'un éleveur de la ville, sinon lâchée en ville quand on la voit
        for (Iterator<Pending> it = d.pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (p.hall() == null) {
                it.remove();
                continue;
            }
            if (hasBreeder(level, p.hall())) {
                it.remove();
                giveBack(level, p.hall(), p.beast());
                continue;
            }
            if (!level.isLoaded(p.hall())) continue;
            BlockPos at = fr.colonie.world.Wanderers.homeSpot(level, p.hall(), 20);
            if (at == null) continue;
            CompoundTag c = p.beast().copy();
            c.remove("Tags");
            c.remove("Owner");
            c.remove("CustomName");
            c.putBoolean("Tame", false);
            spawn(level, c, at);
            it.remove();
            d.setDirty();
            ColonieMod.LOGGER.debug("Bête rendue lâchée près de {}", p.hall());
        }
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag l = new ListTag();
        for (Map.Entry<UUID, Stable> e : stables.entrySet()) {
            Stable s = e.getValue();
            CompoundTag t = new CompoundTag();
            t.putUUID("breeder", e.getKey());
            if (s.hall != null) t.putLong("hall", s.hall.asLong());
            if (s.pen != null) t.putLong("pen", s.pen.asLong());
            ListTag b = new ListTag();
            b.addAll(s.beasts);
            t.put("beasts", b);
            l.add(t);
        }
        tag.put("stables", l);
        ListTag p = new ListTag();
        for (Pending x : pending) {
            CompoundTag t = new CompoundTag();
            t.putLong("hall", x.hall().asLong());
            t.put("beast", x.beast());
            p.add(t);
        }
        tag.put("pending", p);
        return tag;
    }

    public static Breeders load(CompoundTag tag, HolderLookup.Provider registries) {
        Breeders d = new Breeders();
        for (Tag raw : tag.getList("stables", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Stable s = new Stable();
            s.hall = t.contains("hall") ? BlockPos.of(t.getLong("hall")) : null;
            s.pen = t.contains("pen") ? BlockPos.of(t.getLong("pen")) : null;
            for (Tag b : t.getList("beasts", Tag.TAG_COMPOUND)) s.beasts.add((CompoundTag) b);
            d.stables.put(t.getUUID("breeder"), s);
        }
        for (Tag raw : tag.getList("pending", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            BlockPos hall = t.contains("hall") ? BlockPos.of(t.getLong("hall")) : null;
            if (hall != null) d.pending.add(new Pending(hall, t.getCompound("beast")));
        }
        return d;
    }
}
