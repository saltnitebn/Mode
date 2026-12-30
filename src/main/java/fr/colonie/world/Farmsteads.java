package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Blueprint;
import fr.colonie.build.BuildTask;
import fr.colonie.build.FarmHouse;
import fr.colonie.build.Palette;
import fr.colonie.build.Placer;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Farm;
import fr.colonie.construction.ConstructionService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Les fermes hors les murs. À la naissance d'une ville ou d'un village, quelques familles de paysans cultivent
 * déjà la campagne, à une trentaine de blocs des dernières maisons : le terrain est cherché sur le relief prévu (sans
 * rien générer), à l'écart des routes et des autres lieux, puis seuls les chunks de chaque ferme sont chargés.
 */
public final class Farmsteads implements BuildTask {
    /** De la dernière maison (ou du rempart) au bord de la ferme la plus proche. */
    private static final int GAP = 30;
    /** Entre les centres de deux fermes ; du centre d'une ferme à l'axe d'une route. */
    private static final int APART = 34, CLOSE = 27, ROAD = 24;

    /** Un terrain possible : son centre, le côté de la ville, et sa note (plus bas = meilleur). */
    private record Spot(int x, int z, Direction front, double score) {}

    /** Combien de fermes dès le début du monde. */
    static int count(SiteKind kind) {
        return switch (kind) {
            case VILLE -> 4;
            case BOURG, VILLAGE, PORT, MINE -> 3;
            default -> 0; // l'abbaye et le hameau du château ont leurs jardins
        };
    }

    private final SettlementJob job;
    private final Site site;
    private final RandomSource random;
    private final List<Spot> open = new ArrayList<>();
    private List<Spot> probing;
    private Terrain terrain;
    /** Le terrain en cours : ses chunks, puis sa pose. */
    @Nullable
    private Spot spot;
    private List<ChunkPos> chunks = List.of();
    private int waited, done;
    @Nullable
    private Placer placer;

    Farmsteads(SettlementJob job) {
        this.job = job;
        this.site = job.site();
        this.random = RandomSource.create(site.seed ^ 0xFA12L);
    }

    @Override
    public boolean step(ServerLevel level) {
        int want = count(site.kind);
        if (want == 0 || job.hall == null) return true;
        if (probing == null) {
            terrain = new Terrain(level);
            probing = ring(level, site, random, 0);
            return false;
        }
        if (!probing.isEmpty()) { // un terrain sondé par étape : la partie ne gèle pas
            probe(probing.remove(probing.size() - 1));
            if (probing.isEmpty()) open.sort(Comparator.comparingDouble(Spot::score));
            return false;
        }
        if (placer != null) {
            if (placer.step(level)) placer = null;
            return false;
        }
        if (spot == null) {
            if (done < want && open.isEmpty() && !wide) { // montagne ou bord de mer : plus loin, un peu plus près, ou plus pentu
                wide = true;
                probing = ring(level, site, random, 45);
                probing.addAll(ring(level, site, random, -14));
                return false;
            }
            if (done >= want || open.isEmpty()) {
                if (done < want) ColonieMod.LOGGER.warn("{} : {} fermes sur {} (pas assez de terrain plat)", site.name, done, want);
                return true;
            }
            spot = open.remove(0);
            chunks = chunks(spot);
            for (ChunkPos cp : chunks) job.hold(level, cp);
            waited = 0;
        }
        boolean ready = true;
        for (ChunkPos cp : chunks) ready &= level.getChunkSource().getChunkNow(cp.x, cp.z) != null;
        if (!ready) {
            if (!job.canWait() || ++waited > 1200) for (ChunkPos cp : chunks) level.getChunk(cp.x, cp.z);
            else {
                job.waitForChunks();
                return false;
            }
        }
        Spot s = spot;
        spot = null;
        lay(level, s);
        return false;
    }

    /** Second tour, moins difficile, quand les alentours sont trop accidentés. */
    private boolean wide;

    private void probe(Spot s) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, sum = 0;
        for (int dx = -10; dx <= 10; dx += 10) {
            for (int dz = -10; dz <= 10; dz += 10) {
                int y = terrain.surface(s.x + dx, s.z + dz);
                if (terrain.water(s.x + dx, s.z + dz, y)) return;
                min = Math.min(min, y);
                max = Math.max(max, y);
                sum += y;
                if (max - min > (wide ? 20 : 9)) return;
            }
        }
        double climb = Math.abs(sum / 9.0 - job.hall.getY());
        if (climb > (wide ? 60 : 26)) return;
        int wet = wetWay(terrain, site, s.x, s.z, wide ? GAP + 104 : GAP + 50);
        if (wet > 2) return;
        open.add(new Spot(s.x, s.z, s.front, s.score + (max - min) * 6 + climb * 1.5 + wet * 15));
    }

    /** L'eau sur le chemin de la ville (un relevé tous les 6 blocs) : un ruisseau passe encore, pas un bras de mer (il n'y a pas de pont). */
    private static int wetWay(Terrain terrain, Site site, int fx, int fz, int reach) {
        double dx = site.center.getX() - fx, dz = site.center.getZ() - fz, l = Math.max(1, Math.hypot(dx, dz));
        int wet = 0;
        for (int d = 14; d <= reach && d < l && wet <= 2; d += 6) {
            int x = fx + (int) (dx / l * d), z = fz + (int) (dz / l * d);
            if (terrain.water(x, z, terrain.surface(x, z))) wet++;
        }
        return wet;
    }

    /** Terrasse le terrain, pose la ferme, et trace le chemin jusqu'à la ville. */
    private void lay(ServerLevel level, Spot s) {
        Rotation rot = Blueprint.rotationFor(s.front);
        BlockPos origin = origin(s, rot);
        int[] plots = Farm.mix(random);
        int[] f = new Farm(origin, rot, plots).footprint(1);
        List<Integer> hs = new ArrayList<>();
        for (int x = f[0]; x <= f[2]; x += 2) {
            for (int z = f[1]; z <= f[3]; z += 2) {
                if (job.wet(level, x, z)) return; // une mare que le relief prévu n'annonçait pas
                hs.add(job.ground(level, x, z));
            }
        }
        Collections.sort(hs);
        int y = hs.get(hs.size() / 2);
        BlockPos at = origin.atY(y);
        Palette palette = Palette.forBiome(level.getBiome(at), false);
        Blueprint bp = FarmHouse.blueprint(palette, Farm.crops(plots));
        if (bp == null) return;
        job.terrace(level, f[0], f[1], f[2], f[3], y, 8);
        Farm farm = new Farm(at, rot, plots);
        done++;
        open.removeIf(o -> Math.hypot(o.x - s.x, o.z - s.z) < (wide ? CLOSE : APART));
        placer = new Placer(bp, at, rot, p -> {
            job.placed.add(p);
            ColonyData data = ColonyData.get(level);
            ColonyData.Colony c = data.colony(job.hall);
            if (c != null) data.addFarm(c, farm);
            LandCare.clearFloating(level, f[0] - 16, f[1] - 16, f[2] + 16, f[3] + 16);
            LandCare.dry(level, f[0] - 16, f[1] - 16, f[2] + 16, f[3] + 16, (x, z) -> farm.contains(new BlockPos(x, y, z), 0));
            lane(level, farm.world(Farm.PATH_X, 0, -1), exit(level, site, s));
        });
    }

    private static BlockPos origin(Spot s, Rotation rot) {
        return new BlockPos(s.x, 0, s.z).subtract(Blueprint.rotate(new BlockPos(Farm.W / 2, 0, Farm.D / 2), rot));
    }

    /** Les chunks de la ferme, de ses talus, et du chemin vers la ville. */
    private List<ChunkPos> chunks(Spot s) {
        java.util.LinkedHashSet<ChunkPos> out = new java.util.LinkedHashSet<>();
        int r = 36;
        for (int x = (s.x - r) >> 4; x <= (s.x + r) >> 4; x++) for (int z = (s.z - r) >> 4; z <= (s.z + r) >> 4; z++) out.add(new ChunkPos(x, z));
        return List.copyOf(out);
    }

    // ---------------------------------------------------------------- où

    /** Les terrains possibles autour d'un lieu, en s'éloignant ; loin des routes, des portes et des autres lieux. */
    private static List<Spot> ring(ServerLevel level, Site site, RandomSource random, int from) {
        WorldPlan plan = WorldPlan.get(level);
        int[] f = RoadNetwork.footprint(site);
        double hx = (f[2] - f[0]) / 2.0, hz = (f[3] - f[1]) / 2.0;
        boolean square = site.kind == SiteKind.BOURG || site.template != null;
        List<Spot> out = new ArrayList<>();
        int turn = random.nextInt(10);
        for (int a = 0; a < 360; a += 10) {
            double t = Math.toRadians(a + turn), cos = Math.cos(t), sin = Math.sin(t);
            // au bord des murs dans cette direction (un village sans plan carré est rond)
            double edge = square ? Math.min(hx / Math.max(1e-6, Math.abs(cos)), hz / Math.max(1e-6, Math.abs(sin))) : site.radius();
            for (int d = from; d <= from + (from > 0 ? 54 : 36); d += 9) {
                double r = edge + GAP + 11 + d;
                int x = site.center.getX() + (int) Math.round(cos * r), z = site.center.getZ() + (int) Math.round(sin * r);
                Direction front = Math.abs(cos) >= Math.abs(sin) ? (cos > 0 ? Direction.WEST : Direction.EAST) : (sin > 0 ? Direction.NORTH : Direction.SOUTH);
                if (free(level, plan, site, x, z, from)) out.add(new Spot(x, z, front, d * 0.4 + random.nextInt(4)));
            }
        }
        return out;
    }

    private static boolean free(ServerLevel level, WorldPlan plan, Site site, int x, int z, int from) {
        var wb = level.getWorldBorder();
        if (x < wb.getMinX() + 48 || x > wb.getMaxX() - 48 || z < wb.getMinZ() + 48 || z > wb.getMaxZ() - 48) return false;
        // le long des sorties de la ville : la route, et parfois le cimetière
        int dx = x - site.center.getX(), dz = z - site.center.getZ();
        for (Direction g : exits(plan, site)) {
            int along = g.getStepX() * dx + g.getStepZ() * dz, across = Math.abs(g.getStepX() != 0 ? dz : dx);
            if (along > 0 && across < (site.kind == SiteKind.BOURG ? ROAD + 6 : ROAD)) return false;
        }
        for (Site o : plan.sites()) {
            if (o == site) continue;
            int[] f = RoadNetwork.footprint(o);
            if (x > f[0] - 26 && x < f[2] + 26 && z > f[1] - 26 && z < f[3] + 26) return false;
        }
        for (String id : plan.roadPathIds()) {
            List<BlockPos> path = plan.roadPath(id);
            for (int i = 1; path != null && i < path.size(); i++) if (distance(x, z, path.get(i - 1), path.get(i)) < ROAD) return false;
        }
        for (BlockPos hall : ColonyData.get(level).townHalls()) {
            for (Farm o : ColonyData.farms(hall)) if (Math.hypot(o.post().getX() - x, o.post().getZ() - z) < (from != 0 ? CLOSE : APART)) return false;
        }
        return true;
    }

    private static double distance(int x, int z, BlockPos a, BlockPos b) {
        double vx = b.getX() - a.getX(), vz = b.getZ() - a.getZ(), l = vx * vx + vz * vz;
        double t = l == 0 ? 0 : Math.max(0, Math.min(1, ((x - a.getX()) * vx + (z - a.getZ()) * vz) / l));
        return Math.hypot(a.getX() + t * vx - x, a.getZ() + t * vz - z);
    }

    /** Les côtés par où une route sort du lieu. */
    private static java.util.Set<Direction> exits(WorldPlan plan, Site site) {
        java.util.Set<Direction> out = java.util.EnumSet.noneOf(Direction.class);
        if (site.kind == SiteKind.BOURG) out.addAll(ColonieWorld.bourgGates(plan, site));
        for (Site[] l : RoadNetwork.links(plan)) {
            if (l[0] == site) out.add(RoadNetwork.entrance(plan, site, l[1]));
            else if (l[1] == site) out.add(RoadNetwork.entrance(plan, site, l[0]));
        }
        return out;
    }

    /** La sortie de la ville la plus proche de la ferme : son chemin y mène. */
    private static BlockPos exit(ServerLevel level, Site site, Spot s) {
        int[] f = RoadNetwork.footprint(site);
        BlockPos best = site.center;
        double bd = Double.MAX_VALUE;
        for (Direction g : exits(WorldPlan.get(level), site)) {
            BlockPos p = site.center.relative(g, (g.getAxis() == Direction.Axis.X ? f[2] - f[0] : f[3] - f[1]) / 2 + 6);
            double d = Math.hypot(p.getX() - s.x, p.getZ() - s.z);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /** Un chemin de terre battue, usé par les pas : il s'arrête à l'eau, à une construction ou aux terres pas encore chargées. */
    private static void lane(ServerLevel level, BlockPos from, BlockPos to) {
        int n = (int) Math.ceil(Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ()));
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= n; i++) {
            double t = n == 0 ? 0 : (double) i / n, bend = 3 * Math.sin(Math.PI * t) * Math.sin(i * 0.13);
            for (int w = 0; w < 2; w++) {
                int x = (int) Math.round(from.getX() + (to.getX() - from.getX()) * t + (Math.abs(to.getZ() - from.getZ()) > Math.abs(to.getX() - from.getX()) ? bend + w : 0));
                int z = (int) Math.round(from.getZ() + (to.getZ() - from.getZ()) * t + (Math.abs(to.getZ() - from.getZ()) > Math.abs(to.getX() - from.getX()) ? 0 : bend + w));
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) return;
                p.set(x, ConstructionService.ground(level, x, z), z);
                BlockState s = level.getBlockState(p), above = level.getBlockState(p.above());
                if (!s.getFluidState().isEmpty() || !ConstructionService.natural(s) && !s.is(Blocks.DIRT_PATH)) return;
                if (!s.is(BlockTags.DIRT) || !above.isAir() && !above.canBeReplaced()) continue;
                if (!above.isAir()) {
                    level.setBlock(p.above(2), level.getBlockState(p.above(2)).canBeReplaced() ? Blocks.AIR.defaultBlockState() : level.getBlockState(p.above(2)), 2);
                    level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 2);
                }
                level.setBlock(p, Blocks.DIRT_PATH.defaultBlockState(), 2);
            }
        }
    }

    /**
     * Dans une ville qui vit déjà : un terrain à vendre, assez plat pour bâtir sans terrasser, parmi les terres
     * chargées. L'origine est à la hauteur du sol. Null s'il n'y en a pas (ou pas encore de chargé).
     */
    @Nullable
    public static ConstructionService.Placed plot(ServerLevel level, ColonyData.Colony c) {
        Site site = WorldPlan.get(level).byId(c.siteId);
        if (site == null) return null;
        List<Spot> spots = ring(level, site, level.random, 0);
        spots.sort(Comparator.comparingDouble(Spot::score));
        Terrain terrain = new Terrain(level);
        for (Spot s : spots) {
            Rotation rot = Blueprint.rotationFor(s.front);
            BlockPos origin = origin(s, rot);
            Integer y = flat(level, new Farm(origin, rot, new int[4]).footprint(1));
            // de l'autre côté d'un bras de mer, ni le bâtisseur ni la famille n'arriveraient jamais
            if (y != null && wetWay(terrain, site, s.x, s.z, GAP + 50) <= 2) return new ConstructionService.Placed(origin.atY(y), rot);
        }
        return null;
    }

    /** Hauteur du sol si tout le rectangle est chargé, naturel, sec et presque plat ; sinon null. */
    @Nullable
    private static Integer flat(ServerLevel level, int[] f) {
        if (!level.hasChunksAt(f[0], f[1], f[2], f[3])) return null;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        List<Integer> hs = new ArrayList<>();
        for (int x = f[0]; x <= f[2]; x++) {
            for (int z = f[1]; z <= f[3]; z++) {
                int y = ConstructionService.ground(level, x, z);
                BlockState s = level.getBlockState(new BlockPos(x, y, z));
                if (!s.getFluidState().isEmpty() || !ConstructionService.natural(s)) return null;
                min = Math.min(min, y);
                max = Math.max(max, y);
                if (max - min > 3) return null;
                hs.add(y);
            }
        }
        Collections.sort(hs);
        return hs.get(hs.size() / 2);
    }
}
