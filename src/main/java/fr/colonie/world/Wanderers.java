package fr.colonie.world;

import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Les gens qui ne vivent dans aucune ville (marchands des caravanes, bandits des forêts) n'existent « en vrai »
 * que près des joueurs ; loin d'eux, ils vivent sur le papier (leur fiche) et leurs services les font avancer.
 * Leurs corps ne sont jamais sauvegardés avec le monde : ils réapparaissent quand un joueur revient.
 * <p>
 * Rien ne se crée : ces gens sont de vrais habitants des villes (un sans-travail qui se fait marchand, un
 * garde du roi, un désespéré qui prend le maquis). Et personne n'apparaît ni ne disparaît sous les yeux d'un
 * joueur : les corps arrivent et s'en vont hors de vue.
 */
public final class Wanderers {
    private Wanderers() {}

    /** Fait apparaître le corps d'un PNJ (même identité que sa fiche). */
    @Nullable
    public static ColonistEntity spawn(ServerLevel level, NpcRecord rec, BlockPos at) {
        Entity old = level.getEntity(rec.id());
        if (old instanceof ColonistEntity c && c.isAlive()) return c;
        ColonistEntity npc = Reg.COLONIST.get().create(level);
        if (npc == null) return null;
        npc.setUUID(rec.id());
        npc.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
        if (!level.addFreshEntity(npc)) return null;
        npc.refreshName();
        return npc;
    }

    @Nullable
    public static ColonistEntity body(ServerLevel level, @Nullable UUID id) {
        if (id == null) return null;
        Entity e = level.getEntity(id);
        return e instanceof ColonistEntity c && c.isAlive() ? c : null;
    }

    /** Le sol à cette verticale (le chunk doit être chargé). */
    public static BlockPos surface(ServerLevel level, int x, int z) {
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    /** Un sol sec ? (pas d'eau ni de lave à cet endroit) */
    public static boolean dry(ServerLevel level, BlockPos feet) {
        return level.getFluidState(feet).isEmpty() && level.getFluidState(feet.below()).isEmpty();
    }

    /** Un joueur (pas spectateur) à moins de {@code r} blocs à l'horizontale. */
    public static boolean playerNear(ServerLevel level, double x, double z, double r) {
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) continue;
            double dx = p.getX() - x, dz = p.getZ() - z;
            if (dx * dx + dz * dz < r * r) return true;
        }
        return false;
    }

    public static boolean playerNear(ServerLevel level, BlockPos pos, double r) {
        return playerNear(level, pos.getX() + 0.5, pos.getZ() + 0.5, r);
    }

    /** Une nouvelle pour tous les joueurs, d'un coup (réservé aux annonces qui ne sont pas des nouvelles du monde). */
    public static void news(ServerLevel level, Component msg) {
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) p.sendSystemMessage(msg);
    }

    /** Ceux qui voient ce qui se passe l'apprennent sur-le-champ ; à cette distance, on est témoin. */
    public static final int WITNESS = 160;

    /**
     * Une nouvelle arrivée à {@code at} : les joueurs témoins (à moins de {@link #WITNESS} blocs) l'apprennent tout de
     * suite ; pour les autres, elle devient une rumeur qui naît dans la ville la plus proche et voyage de ville en ville
     * (bouche-à-oreille, caravanes). On l'entend en passant dans une ville qui la connaît (voir
     * {@link fr.colonie.social.SocialLife}).
     */
    public static void news(ServerLevel level, BlockPos at, Component msg) {
        tellNear(level, at, WITNESS, msg);
        if (fr.colonie.core.ColonieConfig.NEWS_BY_RUMOR.get()) fr.colonie.social.SocialLife.rumor(level, at, msg);
        else {
            for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
                if (p.level() != level || p.blockPosition().distSqr(at) >= (double) WITNESS * WITNESS) p.sendSystemMessage(msg);
            }
        }
    }

    /** Un message pour les joueurs à moins de {@code r} blocs. */
    public static void tellNear(ServerLevel level, BlockPos at, double r, Component msg) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(at) < r * r) p.sendSystemMessage(msg);
        }
    }

    // ================================================================ hors de vue

    /** Aucun joueur ne voit cet endroit : personne à moins de 20 blocs, ni en vue directe à moins de 128. */
    public static boolean unseen(ServerLevel level, BlockPos p) {
        Vec3 target = new Vec3(p.getX() + 0.5, p.getY() + 1.5, p.getZ() + 0.5);
        for (ServerPlayer pl : level.players()) {
            if (pl.isSpectator()) continue;
            Vec3 eye = pl.getEyePosition();
            double d = eye.distanceToSqr(target);
            if (d < 20 * 20) return false;
            if (d > 128 * 128) continue;
            HitResult hit = level.clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, pl));
            if (hit.getType() == HitResult.Type.MISS) return false;
        }
        return true;
    }

    public static boolean unseen(ServerLevel level, Entity e) {
        return unseen(level, e.blockPosition());
    }

    /** Corps qui doivent s'en aller dès que plus personne ne les regarde. */
    private static final Set<UUID> FADING = new HashSet<>();

    /** Fait disparaître ce corps tout de suite s'il n'est pas vu, sinon dès qu'il ne le sera plus. */
    public static void fade(ServerLevel level, @Nullable ColonistEntity body) {
        if (body == null) return;
        if (unseen(level, body)) body.vanish();
        else FADING.add(body.getUUID());
    }

    /** Finalement, il reste : son corps n'a plus à s'en aller. */
    static void stay(ColonistEntity body) {
        FADING.remove(body.getUUID());
    }

    /** Une fois par seconde. */
    static void tickFading(ServerLevel level) {
        if (FADING.isEmpty()) return;
        for (UUID id : new ArrayList<>(FADING)) {
            ColonistEntity b = body(level, id);
            if (b == null) FADING.remove(id);
            else if (unseen(level, b) || !playerNear(level, b.getX(), b.getZ(), 150)) {
                b.vanish();
                FADING.remove(id);
            }
        }
    }

    // ================================================================ les gens des villes

    /**
     * Un habitant d'une ville de PNJ, adulte et sans travail, qui part (se faire marchand, escorter une caravane,
     * rejoindre les brigands). Son corps, s'il est là, s'en va hors de vue (sinon on en choisit un autre).
     * Les colonies des joueurs ne sont jamais touchées.
     *
     * @param hall   la ville (ou null : n'importe laquelle à moins de {@code maxDist} de {@code near})
     * @param prefer ordre de préférence (le premier est pris), ou null
     */
    @Nullable
    public static NpcRecord takeFromTown(ServerLevel level, @Nullable BlockPos hall, BlockPos near, double maxDist,
                                         @Nullable Comparator<NpcRecord> prefer) {
        return takeFromTown(level, hall, near, maxDist, prefer, r -> true);
    }

    @Nullable
    private static NpcRecord takeFromTown(ServerLevel level, @Nullable BlockPos hall, BlockPos near, double maxDist,
                                          @Nullable Comparator<NpcRecord> prefer, java.util.function.Predicate<NpcRecord> who) {
        fr.colonie.colony.ColonyData data = fr.colonie.colony.ColonyData.get(level);
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        List<NpcRecord> pool = new ArrayList<>();
        java.util.Map<BlockPos, Integer> size = new java.util.HashMap<>();
        for (NpcRecord r : fr.colonie.npc.NpcRegistry.get(level.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && r.hall() != null && r.caravan() == 0) size.merge(r.hall(), 1, Integer::sum);
        }
        for (NpcRecord r : fr.colonie.npc.NpcRegistry.get(level.getServer()).all()) {
            if (!free(r, now) || !who.test(r)) continue;
            if (size.getOrDefault(r.hall(), 0) < MIN_TOWN) continue; // une ville ne se vide pas pour autant
            if (hall != null ? !hall.equals(r.hall()) : r.hall().distSqr(new BlockPos(near.getX(), r.hall().getY(), near.getZ())) > maxDist * maxDist) continue;
            fr.colonie.colony.ColonyData.Colony c = data.colony(r.hall());
            if (c == null || !c.npcOwned) continue;
            Entity e = level.getEntity(r.id());
            if (e != null && !unseen(level, e.blockPosition())) continue;
            pool.add(r);
        }
        if (pool.isEmpty()) return null;
        if (prefer != null) pool.sort(prefer);
        else java.util.Collections.shuffle(pool, new java.util.Random(level.random.nextLong()));
        NpcRecord r = pool.get(0);
        if (level.getEntity(r.id()) instanceof ColonistEntity body) body.vanish();
        return r;
    }

    /**
     * Combien d'habitants de chaque ville de PNJ peuvent partir pour de bon (prendre le maquis) : des gens libres et
     * sans attaches, et jamais assez pour que la ville tombe sous les neuf dixièmes de sa population de départ. Les
     * naissances et les nouveaux venus font les recrues, pas le fonds de la ville.
     */
    static java.util.Map<BlockPos, Integer> surplus(ServerLevel level) {
        fr.colonie.colony.ColonyData data = fr.colonie.colony.ColonyData.get(level);
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        java.util.Map<BlockPos, Integer> size = new java.util.HashMap<>(), ready = new java.util.HashMap<>();
        for (NpcRecord r : fr.colonie.npc.NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.hall() == null) continue;
            size.merge(r.hall(), 1, Integer::sum);
            if (unattached(r, now)) ready.merge(r.hall(), 1, Integer::sum);
        }
        java.util.Map<BlockPos, Integer> out = new java.util.HashMap<>();
        ready.forEach((hall, n) -> {
            fr.colonie.colony.ColonyData.Colony c = data.colony(hall);
            if (c == null || !c.npcOwned) return;
            int people = size.get(hall);
            if (c.settlers <= 0) { // ville d'une ancienne sauvegarde : on part de ce qu'elle est aujourd'hui
                c.settlers = people;
                data.markDirty();
            }
            int spare = Math.min(n, people - Math.max(MIN_TOWN, (int) Math.ceil(c.settlers * 0.9)));
            if (spare > 0) out.put(hall, spare);
        });
        return out;
    }

    /** Libre de partir sans laisser personne derrière lui : ni conjoint, ni enfant à naître. */
    private static boolean unattached(NpcRecord r, long now) {
        return free(r, now) && r.partner() == null && !r.pregnant();
    }

    /**
     * Quelqu'un qui quitte sa ville pour de bon, pris dans une ville qui en a de trop ({@link #surplus}) à moins de
     * {@code maxDist} de {@code near}, ou null.
     */
    @Nullable
    static NpcRecord takeForGood(ServerLevel level, BlockPos near, double maxDist, @Nullable Comparator<NpcRecord> prefer) {
        java.util.Map<BlockPos, Integer> spare = surplus(level);
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        return spare.isEmpty() ? null : takeFromTown(level, null, near, maxDist, prefer,
                r -> spare.containsKey(r.hall()) && unattached(r, now));
    }

    /** On ne prend personne dans une ville de moins de tant d'habitants. */
    public static final int MIN_TOWN = 10;

    /** Libre de partir : vivant, adulte, sans métier (ou sans atelier), sans rang, pas déjà parti. */
    public static boolean free(NpcRecord r, long now) {
        // sans métier, ou simple journalier (un métier sans atelier à lui) ; jamais un garde de la ville
        boolean idle = r.job() == null || (r.hut() == null && r.job() != fr.colonie.colony.JobType.GUARD);
        return r.status() == NpcRecord.Status.VIVANT && r.hall() != null && idle
                && r.role() == fr.colonie.npc.NpcRole.NONE && r.attire() == 0 && r.caravan() == 0 && r.clan() == 0 && !r.fence() && r.hunting() == null && r.companion() == null
                && r.training() <= 0 && r.stage(now) == NpcRecord.LifeStage.ADULTE;
    }

    /**
     * À défaut d'un endroit hors de vue : le bord de la ville le plus loin des joueurs (à plus de 24 blocs), d'où il
     * arrivera à pied ; ou null.
     */
    @Nullable
    public static BlockPos edgeSpot(ServerLevel level, BlockPos hall, int radius) {
        BlockPos best = null;
        double bestD = 24 * 24;
        double turn = level.random.nextDouble() * Math.PI * 2;
        for (int i = 0; i < 16; i++) {
            double a = turn + i * Math.PI / 8;
            BlockPos p = new BlockPos(hall.getX() + (int) (Math.cos(a) * radius), hall.getY(), hall.getZ() + (int) (Math.sin(a) * radius));
            if (!level.isPositionEntityTicking(p)) continue;
            BlockPos s = surface(level, p.getX(), p.getZ());
            if (!fr.colonie.ai.WorkSite.standable(level, s) || Math.abs(s.getY() - hall.getY()) > 12) continue;
            double d = Double.MAX_VALUE;
            for (ServerPlayer pl : level.players()) if (!pl.isSpectator()) d = Math.min(d, pl.distanceToSqr(Vec3.atCenterOf(s)));
            if (d > bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }

    /** Un endroit libre dans la ville, hors de vue, où quelqu'un qui rentre peut réapparaître ; ou null. */
    @Nullable
    public static BlockPos homeSpot(ServerLevel level, BlockPos hall, int radius) {
        for (int i = 0; i < 12; i++) {
            double a = level.random.nextDouble() * Math.PI * 2, d = 6 + level.random.nextDouble() * Math.max(6, radius * 0.6);
            int x = hall.getX() + (int) (Math.cos(a) * d), z = hall.getZ() + (int) (Math.sin(a) * d);
            BlockPos p = new BlockPos(x, hall.getY(), z);
            if (!level.isPositionEntityTicking(p)) continue;
            BlockPos s = surface(level, x, z);
            if (!dry(level, s) || Math.abs(s.getY() - hall.getY()) > 12) continue;
            if (!level.getBlockState(s).getCollisionShape(level, s).isEmpty()) continue;
            if (unseen(level, s)) return s;
        }
        return null;
    }
}
