package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.skills.Skill;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Les caravanes de marchands : un marchand ambulant, son âne bâté et un ou deux gardes d'escorte font
 * l'aller-retour entre deux villes reliées par une route, en suivant la route. Loin des joueurs, elles avancent
 * sur le papier ; près d'eux, elles marchent pour de vrai (et les bandits peuvent les attaquer).
 */
public class Caravans extends SavedData {
    private static final String NAME = "colonie_caravans";
    /** Vitesse sur le papier, en blocs par seconde (à peu près le pas d'un marcheur). */
    private static final double SPEED = 2.2;
    /** Un joueur à moins de cette distance : la caravane apparaît. */
    private static final double SHOW = 96, HIDE = 150;

    /** Ânes des caravanes actuellement dans le monde (les autres, revenus d'une vieille sauvegarde, sont refusés). */
    static final Set<UUID> LIVE_DONKEYS = new HashSet<>();

    public static boolean isLiveDonkey(UUID id) {
        return LIVE_DONKEYS.contains(id);
    }

    public static final class Caravan {
        public int id;
        /** Lieux de départ et d'arrivée de la route (dans le sens « aller »). */
        public int from, to;
        /** Au retour : de {@code to} vers {@code from}. */
        public boolean back;
        /** Blocs parcourus sur le trajet en cours. */
        public double progress;
        public UUID merchant;
        public final List<UUID> escorts = new ArrayList<>();
        /** Valeur des marchandises (en émeraudes) : ce que les bandits peuvent voler. */
        public int goods;
        /** Repos à l'arrivée, jusqu'à ce moment (temps de jeu), ou 0 en route. */
        public long restUntil;
        /** Déjà attaquée sur ce trajet (les bandits ne frappent qu'une fois par voyage). */
        public boolean ambushed;

        transient List<BlockPos> path;
        transient double[] lengths;
        @Nullable
        public transient UUID donkey;
        public transient boolean live;

        public boolean resting() {
            return restUntil > 0;
        }

        public double total() {
            return lengths == null || lengths.length == 0 ? 0 : lengths[lengths.length - 1];
        }

        /** Point du trajet (sens du voyage) à {@code d} blocs du départ. */
        public BlockPos at(double d) {
            if (path == null || path.isEmpty()) return BlockPos.ZERO;
            double t = Math.max(0, Math.min(total(), back ? total() - d : d));
            int i = 0;
            while (i + 1 < lengths.length && lengths[i + 1] < t) i++;
            if (i + 1 >= path.size()) return path.get(path.size() - 1);
            BlockPos a = path.get(i), b = path.get(i + 1);
            double seg = lengths[i + 1] - lengths[i], f = seg <= 0 ? 0 : (t - lengths[i]) / seg;
            return new BlockPos((int) Math.round(a.getX() + (b.getX() - a.getX()) * f), 0,
                    (int) Math.round(a.getZ() + (b.getZ() - a.getZ()) * f));
        }

        /** Distance parcourue la plus proche de cette position (on cherche autour de la progression actuelle). */
        double project(double x, double z) {
            double best = progress, bestD = Double.MAX_VALUE;
            for (double d = Math.max(0, progress - 30); d <= Math.min(total(), progress + 40); d += 2) {
                BlockPos p = at(d);
                double dx = p.getX() + 0.5 - x, dz = p.getZ() + 0.5 - z, dd = dx * dx + dz * dz;
                if (dd < bestD) {
                    bestD = dd;
                    best = d;
                }
            }
            return best;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putInt("from", from);
            t.putInt("to", to);
            t.putBoolean("back", back);
            t.putDouble("progress", progress);
            t.putUUID("merchant", merchant);
            ListTag l = new ListTag();
            for (UUID u : escorts) {
                CompoundTag e = new CompoundTag();
                e.putUUID("id", u);
                l.add(e);
            }
            t.put("escorts", l);
            t.putInt("goods", goods);
            t.putLong("rest", restUntil);
            t.putBoolean("ambushed", ambushed);
            return t;
        }

        static Caravan load(CompoundTag t) {
            Caravan c = new Caravan();
            c.id = t.getInt("id");
            c.from = t.getInt("from");
            c.to = t.getInt("to");
            c.back = t.getBoolean("back");
            c.progress = t.getDouble("progress");
            c.merchant = t.getUUID("merchant");
            for (Tag raw : t.getList("escorts", Tag.TAG_COMPOUND)) c.escorts.add(((CompoundTag) raw).getUUID("id"));
            c.goods = t.getInt("goods");
            c.restUntil = t.getLong("rest");
            c.ambushed = t.getBoolean("ambushed");
            return c;
        }
    }

    private final List<Caravan> caravans = new ArrayList<>();
    private transient int clock;
    private int nextId = 1;
    /** Route (« a-b ») → jour avant lequel on ne remplace pas une caravane perdue. */
    private final Map<String, Long> lostUntil = new HashMap<>();

    public static Caravans get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Caravans::new, Caravans::load, null), NAME);
    }

    public List<Caravan> all() {
        return caravans;
    }

    @Nullable
    public Caravan byId(int id) {
        for (Caravan c : caravans) if (c.id == id) return c;
        return null;
    }

    // ================================================================ vie des caravanes

    /** Une fois par seconde. */
    public static void tick(ServerLevel level) {
        WorldPlan plan = WorldPlan.get(level);
        if (!plan.planned()) return;
        Caravans data = get(level);
        if (++data.clock % 30 == 1) data.ensure(level, plan); // toutes les 30 secondes
        for (Caravan c : new ArrayList<>(data.caravans)) data.step(level, plan, c);
    }

    /** Une caravane sur chaque route entre deux lieux construits. */
    private void ensure(ServerLevel level, WorldPlan plan) {
        long day = level.getDayTime() / 24000L;
        for (Site[] link : ColonieWorld.roadLinks(plan)) {
            Site a = link[0], b = link[1];
            if (!a.built || !b.built || a.hall == null || b.hall == null) continue;
            String key = a.id + "-" + b.id;
            boolean exists = false;
            for (Caravan c : caravans) exists |= c.from == a.id && c.to == b.id;
            if (exists || lostUntil.getOrDefault(key, -1L) > day) continue;
            Caravan c = create(level, a, b);
            ColonieMod.LOGGER.info("Caravane {} : {} → {} ({} blocs)", c.id, a.name, b.name, (int) c.total());
        }
    }

    private Caravan create(ServerLevel level, Site a, Site b) {
        RandomSource rnd = level.random;
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        Caravan c = new Caravan();
        c.id = nextId++;
        c.from = a.id;
        c.to = b.id;
        NpcRecord m = reg.getOrCreate(level.getServer(), UUID.randomUUID(), rnd);
        m.setRole(NpcRole.TRADER);
        m.setCaravan(c.id);
        c.merchant = m.id();
        int n = 1 + rnd.nextInt(2);
        for (int i = 0; i < n; i++) c.escorts.add(hireEscort(level, c.id).id());
        c.goods = 15 + rnd.nextInt(30);
        path(level, WorldPlan.get(level), c);
        c.progress = rnd.nextDouble() * c.total() * 0.8; // déjà en route
        caravans.add(c);
        setDirty();
        return c;
    }

    private static NpcRecord hireEscort(ServerLevel level, int caravan) {
        RandomSource rnd = level.random;
        NpcRecord e = NpcRegistry.get(level.getServer()).getOrCreate(level.getServer(), UUID.randomUUID(), rnd);
        e.setJob(JobType.GUARD);
        e.setCaravan(caravan);
        e.skills().setLevel(Skill.COMBAT, 6 + rnd.nextInt(14));
        return e;
    }

    /** Le trajet : la route tracée si elle existe, sinon la ligne droite d'un lieu à l'autre. */
    private static void path(ServerLevel level, WorldPlan plan, Caravan c) {
        if (c.path != null) return;
        Site a = plan.byId(c.from), b = plan.byId(c.to);
        List<BlockPos> pts = plan.roadPath(c.from + "-" + c.to);
        if (pts == null || pts.size() < 2) {
            pts = new ArrayList<>();
            if (a != null && b != null) {
                double dx = b.center.getX() - a.center.getX(), dz = b.center.getZ() - a.center.getZ();
                double len = Math.max(1, Math.hypot(dx, dz));
                double s0 = a.radius() + 10, s1 = len - b.radius() - 10;
                for (double s = s0; s <= s1; s += 12) {
                    pts.add(new BlockPos((int) (a.center.getX() + dx * s / len), 0, (int) (a.center.getZ() + dz * s / len)));
                }
            }
            if (pts.size() < 2) pts = List.of(a == null ? BlockPos.ZERO : a.center, b == null ? BlockPos.ZERO : b.center);
        }
        c.path = pts;
        c.lengths = new double[pts.size()];
        for (int i = 1; i < pts.size(); i++) {
            BlockPos p = pts.get(i - 1), q = pts.get(i);
            c.lengths[i] = c.lengths[i - 1] + Math.hypot(q.getX() - p.getX(), q.getZ() - p.getZ());
        }
    }

    private void step(ServerLevel level, WorldPlan plan, Caravan c) {
        path(level, plan, c);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord mr = reg.find(c.merchant);
        if (mr == null || mr.status() != NpcRecord.Status.VIVANT) {
            lose(level, c);
            return;
        }
        c.escorts.removeIf(u -> {
            NpcRecord r = reg.find(u);
            return r == null || r.status() != NpcRecord.Status.VIVANT;
        });
        if (c.resting()) {
            if (level.getGameTime() < c.restUntil) return;
            // nouveau départ : marchandises achetées, escorte complétée
            c.restUntil = 0;
            c.back = !c.back;
            c.progress = 0;
            c.ambushed = false;
            c.goods = 15 + level.random.nextInt(30);
            while (c.escorts.size() < 1 + level.random.nextInt(2)) c.escorts.add(hireEscort(level, c.id).id());
            setDirty();
            return;
        }
        ColonistEntity m = Wanderers.body(level, c.merchant);
        if (m != null) {
            c.live = true;
            c.progress = c.project(m.getX(), m.getZ());
            followDonkey(level, c, m);
            if (!Wanderers.playerNear(level, m.getX(), m.getZ(), HIDE)) hide(level, c);
        } else {
            if (c.live) hide(level, c); // le marchand a disparu (chunk déchargé) : le reste de la caravane aussi
            c.progress += SPEED;
            BlockPos p = c.at(c.progress);
            Bandits.onCaravanPassing(level, c, p);
            if (!c.resting() && level.isPositionEntityTicking(p) && Wanderers.playerNear(level, p, SHOW)) show(level, c, p);
        }
        if (c.progress >= c.total() - 4) arrive(level, c);
        setDirty();
    }

    private void arrive(ServerLevel level, Caravan c) {
        hide(level, c);
        c.progress = c.total();
        c.restUntil = level.getGameTime() + 6000; // cinq minutes au marché
    }

    /** Le marchand est mort : la caravane est perdue ; une autre partira sur cette route dans deux jours. */
    private void lose(ServerLevel level, Caravan c) {
        hide(level, c);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (UUID u : c.escorts) {
            NpcRecord r = reg.find(u);
            if (r != null && r.status() == NpcRecord.Status.VIVANT) r.setStatus(NpcRecord.Status.PARTI, ColonieCalendar.get(level.getServer()).totalTicks());
        }
        caravans.remove(c);
        lostUntil.put(c.from + "-" + c.to, level.getDayTime() / 24000L + 2);
        setDirty();
        ColonieMod.LOGGER.info("Caravane {} perdue", c.id);
    }

    // ================================================================ en vrai

    private static void show(ServerLevel level, Caravan c, BlockPos p) {
        BlockPos at = Wanderers.surface(level, p.getX(), p.getZ());
        if (!Wanderers.dry(level, at)) return; // sur un pont ou un gué : un peu plus loin
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord mr = reg.find(c.merchant);
        if (mr == null || Wanderers.spawn(level, mr, at) == null) return;
        int k = 0;
        for (UUID u : c.escorts) {
            NpcRecord r = reg.find(u);
            if (r == null) continue;
            BlockPos e = Wanderers.surface(level, at.getX() + (k % 2 == 0 ? 2 : -2), at.getZ() + 1 + k);
            ColonistEntity body = Wanderers.spawn(level, r, Wanderers.dry(level, e) ? e : at);
            if (body != null) fr.colonie.colony.Ranks.equipGuard(body, fr.colonie.colony.Ranks.Rank.GUARD);
            k++;
        }
        c.donkey = spawnDonkey(level, c, at);
        c.live = true;
    }

    /** L'âne bâté, chargé de marchandises. */
    @Nullable
    private static UUID spawnDonkey(ServerLevel level, Caravan c, BlockPos at) {
        CompoundTag t = new CompoundTag();
        t.putString("id", "minecraft:donkey");
        t.putBoolean("ChestedHorse", true);
        t.putBoolean("Tame", true);
        ListTag items = new ListTag();
        RandomSource rnd = level.random;
        Item[] wares = {Items.WHITE_WOOL, Items.WHEAT, Items.LEATHER, Items.IRON_INGOT, Items.BREAD, Items.PAPER, Items.HONEY_BOTTLE, Items.SALMON};
        int slot = 2;
        if (c.goods > 0) {
            ItemStack em = new ItemStack(Items.EMERALD, Math.max(1, c.goods / 4));
            CompoundTag it = (CompoundTag) em.save(level.registryAccess());
            it.putByte("Slot", (byte) slot++);
            items.add(it);
            for (int i = 0; i < 3 + c.goods / 10 && slot < 17; i++) {
                ItemStack s = new ItemStack(wares[rnd.nextInt(wares.length)], 4 + rnd.nextInt(12));
                CompoundTag w = (CompoundTag) s.save(level.registryAccess());
                w.putByte("Slot", (byte) slot++);
                items.add(w);
            }
        }
        t.put("Items", items);
        UUID id = UUID.randomUUID();
        t.putUUID("UUID", id);
        LIVE_DONKEYS.add(id);
        Entity e = EntityType.loadEntityRecursive(t, level, en -> {
            BlockPos dp = Wanderers.surface(level, at.getX(), at.getZ() - 2);
            boolean free = Math.abs(dp.getY() - at.getY()) <= 2 && Wanderers.dry(level, dp)
                    && level.getBlockState(dp).getCollisionShape(level, dp).isEmpty()
                    && level.getBlockState(dp.above()).getCollisionShape(level, dp.above()).isEmpty();
            BlockPos where = free ? dp : at;
            en.moveTo(where.getX() + 0.5, where.getY(), where.getZ() + 0.5, 0f, 0f);
            return en;
        });
        if (e == null) {
            LIVE_DONKEYS.remove(id);
            return null;
        }
        e.addTag("colonie.caravan");
        e.setCustomName(net.minecraft.network.chat.Component.translatable("entity.colonie.caravan_donkey"));
        if (!level.addFreshEntity(e)) {
            LIVE_DONKEYS.remove(id);
            return null;
        }
        return id;
    }

    private static void followDonkey(ServerLevel level, Caravan c, ColonistEntity m) {
        if (c.donkey == null || !(level.getEntity(c.donkey) instanceof AbstractChestedHorse d) || !d.isAlive()) return;
        double dd = d.distanceToSqr(m);
        if (d.isInWall()) d.teleportTo(m.getX(), m.getY(), m.getZ());
        else if (dd > 20 * 20 && !Wanderers.playerNear(level, d.getX(), d.getZ(), 24)) d.teleportTo(m.getX(), m.getY(), m.getZ());
        else if (dd > 3 * 3) d.getNavigation().moveTo(m, 2.2);
    }

    /** Retour sur le papier : les corps disparaissent (sans mourir). */
    static void hide(ServerLevel level, Caravan c) {
        ColonistEntity m = Wanderers.body(level, c.merchant);
        if (m != null) m.vanish();
        for (UUID u : c.escorts) {
            ColonistEntity e = Wanderers.body(level, u);
            if (e != null) e.vanish();
        }
        if (c.donkey != null) {
            Entity d = level.getEntity(c.donkey);
            if (d != null) d.discard();
            LIVE_DONKEYS.remove(c.donkey);
            c.donkey = null;
        }
        c.live = false;
    }

    /** Les bandits ont pillé la caravane : plus de marchandises (et l'âne est vidé). */
    static int rob(ServerLevel level, Caravan c) {
        int g = c.goods;
        c.goods = 0;
        if (c.donkey != null && level.getEntity(c.donkey) instanceof AbstractChestedHorse d) {
            for (int i = 0; i < 15; i++) d.getSlot(500 + i).set(ItemStack.EMPTY);
        }
        get(level).setDirty();
        return g;
    }

    /** Nom pour les nouvelles : « la caravane de Pierre Lefort (Fonroche → Unterlinden) ». */
    public static net.minecraft.network.chat.Component describe(ServerLevel level, Caravan c) {
        WorldPlan plan = WorldPlan.get(level);
        Site a = plan.byId(c.back ? c.to : c.from), b = plan.byId(c.back ? c.from : c.to);
        NpcRecord m = NpcRegistry.get(level.getServer()).find(c.merchant);
        String who = m == null ? "?" : m.fullName();
        boolean vowel = !who.isEmpty() && "AEIOUYÉÈÊÂÎÔÛaeiouyéèêâîôû".indexOf(who.charAt(0)) >= 0;
        return net.minecraft.network.chat.Component.translatable(vowel ? "caravan.colonie.name_v" : "caravan.colonie.name", who,
                a == null ? "?" : a.name, b == null ? "?" : b.name);
    }

    /** Le prochain point où marcher, quelques blocs devant (au sol). */
    @Nullable
    public BlockPos nextStep(ServerLevel level, Caravan c) {
        path(level, WorldPlan.get(level), c);
        BlockPos p = c.at(c.progress + 14);
        if (!level.isLoaded(p)) return null;
        return Wanderers.surface(level, p.getX(), p.getZ());
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag l = new ListTag();
        for (Caravan c : caravans) l.add(c.save());
        tag.put("caravans", l);
        tag.putInt("next", nextId);
        CompoundTag lost = new CompoundTag();
        lostUntil.forEach(lost::putLong);
        tag.put("lost", lost);
        return tag;
    }

    public static Caravans load(CompoundTag tag, HolderLookup.Provider registries) {
        Caravans d = new Caravans();
        for (Tag raw : tag.getList("caravans", Tag.TAG_COMPOUND)) d.caravans.add(Caravan.load((CompoundTag) raw));
        d.nextId = Math.max(1, tag.getInt("next"));
        CompoundTag lost = tag.getCompound("lost");
        for (String k : lost.getAllKeys()) d.lostUntil.put(k, lost.getLong(k));
        return d;
    }
}
