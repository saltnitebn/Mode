package fr.colonie.world;

import fr.colonie.ColonieMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;

/**
 * Une route de terre entre deux lieux.
 * <p>
 * Le tracé est cherché sur le relief prévu (sans générer les chunks), par cases de 6 blocs : il contourne la mer
 * et les lacs, évite les pentes raides et ne franchit l'eau que sur de courtes distances (rivières). Il est
 * ensuite arrondi (pas de marches dans les diagonales). La route fait trois blocs de large ; sur l'eau, un pont
 * de planches avec garde-corps et piliers. Lanternes de loin en loin. Calcul en arrière-plan, pose par
 * petits morceaux.
 */
final class RoadJob {
    private static final int CELL = 6;

    final String id;
    private final RandomSource random;
    private final CompletableFuture<List<long[]>> path;
    /** Cases de la route dans l'ordre : x, z, distance à l'axe ×10, indice du point. */
    private List<long[]> cells;
    private int i;
    /** Chunks demandés en avance sur la route (générés en arrière-plan), dans l'ordre. */
    private final java.util.ArrayDeque<net.minecraft.world.level.ChunkPos> held = new java.util.ArrayDeque<>();
    private final java.util.Set<Long> heldKeys = new java.util.HashSet<>();
    private int waited;

    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> TICKET =
            net.minecraft.server.level.TicketType.create("colonie_route", java.util.Comparator.comparingLong(net.minecraft.world.level.ChunkPos::toLong));

    /**
     * Le calcul des tracés : un seul fil, de basse priorité, une route après l'autre. Auparavant chaque route
     * lançait sa recherche en même temps dans le réservoir commun de Java ; au premier démarrage, toutes ces
     * recherches (des centaines de milliers de sondages du relief) prenaient les cœurs du processeur au serveur,
     * d'où un gel de quelques secondes. Les routes se posent de toute façon l'une après l'autre.
     */
    private static final java.util.concurrent.ExecutorService TRACER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Colonie-routes");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    /** {@code towns} : emprises (x0, z0, x1, z1) du bourg et des villes, que la route contourne. */
    RoadJob(String id, ServerLevel level, BlockPos from, BlockPos to, long seed, int minX, int minZ, int maxX, int maxZ, List<int[]> towns) {
        this.id = id;
        this.random = RandomSource.create(seed);
        Terrain terrain = new Terrain(level);
        this.path = CompletableFuture.supplyAsync(() -> {
            try {
                long t0 = System.currentTimeMillis();
                List<long[]> r = trace(terrain, from, to, minX, minZ, maxX, maxZ, towns);
                ColonieMod.LOGGER.info("Route {} : tracé calculé en {} ms", id, System.currentTimeMillis() - t0);
                return r;
            } catch (Exception e) {
                ColonieMod.LOGGER.warn("Route {} : tracé impossible", id, e);
                return List.of();
            }
        }, TRACER);
    }

    // ---------------------------------------------------------------- tracé

    private record Node(int cx, int cz, double f) {}

    private static List<long[]> trace(Terrain t, BlockPos from, BlockPos to, int minX, int minZ, int maxX, int maxZ, List<int[]> towns) {
        int sx = Math.floorDiv(from.getX(), CELL), sz = Math.floorDiv(from.getZ(), CELL);
        int ex = Math.floorDiv(to.getX(), CELL), ez = Math.floorDiv(to.getZ(), CELL);
        Map<Long, int[]> probe = new HashMap<>(); // hauteur, eau (1 rivière ou lac, 2 mer)
        java.util.function.LongFunction<int[]> sample = k -> probe.computeIfAbsent(k, kk -> {
            long kv = kk;
            int x = (int) (kv >> 32) * CELL + CELL / 2, z = (int) kv * CELL + CELL / 2;
            int h = t.surface(x, z);
            int w = 0;
            if (t.water(x, z, h)) {
                var b = t.biome(x, h, z);
                w = b.is(net.minecraft.tags.BiomeTags.IS_OCEAN) || b.is(net.minecraft.tags.BiomeTags.IS_DEEP_OCEAN) ? 2 : 1;
            }
            return new int[]{h, w};
        });
        Map<Long, Double> g = new HashMap<>();
        Map<Long, Long> parent = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        long start = key(sx, sz), goal = key(ex, ez);
        g.put(start, 0.0);
        open.add(new Node(sx, sz, 0));
        int expanded = 0;
        while (!open.isEmpty() && expanded < 150_000) {
            Node n = open.poll();
            long k = key(n.cx, n.cz);
            if (k == goal) break;
            double gk = g.getOrDefault(k, Double.MAX_VALUE);
            if (n.f - h(n.cx, n.cz, ex, ez) > gk + 1e-6) continue;
            expanded++;
            int[] here = sample.apply(k);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    int nx = n.cx + dx, nz = n.cz + dz;
                    int wx = nx * CELL, wz = nz * CELL;
                    if (wx < minX || wz < minZ || wx > maxX || wz > maxZ) continue;
                    long nk = key(nx, nz);
                    if (nk != goal && insideTown(towns, wx + CELL / 2, wz + CELL / 2)) continue; // pas à travers les murs
                    int[] there = sample.apply(nk);
                    double step = (dx != 0 && dz != 0) ? 1.4142 : 1.0;
                    int dh = Math.abs(there[0] - here[0]);
                    double cost = step * (1 + dh * 0.6 + (dh > 4 ? 6 : 0));
                    if (there[1] == 1) cost += 14; // une rivière : un pont, si on ne peut pas la contourner
                    else if (there[1] == 2) cost += 150; // la mer : on fait le tour, presque à tout prix
                    double ng = gk + cost;
                    if (ng < g.getOrDefault(nk, Double.MAX_VALUE)) {
                        g.put(nk, ng);
                        parent.put(nk, k);
                        open.add(new Node(nx, nz, ng + h(nx, nz, ex, ez)));
                    }
                }
            }
        }
        if (!parent.containsKey(goal)) return List.of();
        List<double[]> pts = new ArrayList<>();
        pts.add(new double[]{to.getX(), to.getZ()});
        int sea = 0, seaRun = 0;
        for (long k = parent.get(goal); k != start; k = parent.get(k)) {
            pts.add(0, new double[]{(int) (k >> 32) * CELL + CELL / 2.0, (int) k * CELL + CELL / 2.0});
            seaRun = sample.apply(k)[1] == 2 ? seaRun + 1 : 0;
            sea = Math.max(sea, seaRun);
        }
        // pas de pont sur la mer : au-delà d'un petit bras de mer, pas de route (le lieu est sur une autre île)
        if (sea * CELL > 40) return List.of();
        pts.add(0, new double[]{from.getX(), from.getZ()});
        // lissage (Chaikin) : des courbes au lieu d'angles
        for (int it = 0; it < 3; it++) {
            List<double[]> sm = new ArrayList<>();
            sm.add(pts.get(0));
            for (int j = 0; j + 1 < pts.size(); j++) {
                double[] a = pts.get(j), b = pts.get(j + 1);
                sm.add(new double[]{a[0] * 0.75 + b[0] * 0.25, a[1] * 0.75 + b[1] * 0.25});
                sm.add(new double[]{a[0] * 0.25 + b[0] * 0.75, a[1] * 0.25 + b[1] * 0.75});
            }
            sm.add(pts.get(pts.size() - 1));
            pts = sm;
        }
        // tracé épais : chaque case à moins de 1,6 bloc de l'axe
        Map<Long, long[]> cells = new LinkedHashMap<>();
        int index = 0;
        for (int j = 0; j + 1 < pts.size(); j++) {
            double[] a = pts.get(j), b = pts.get(j + 1);
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
            int steps = Math.max(1, (int) Math.ceil(len * 2));
            for (int s = 0; s < steps; s++) {
                double x = a[0] + (b[0] - a[0]) * s / steps, z = a[1] + (b[1] - a[1]) * s / steps;
                index++;
                for (int ox = -2; ox <= 2; ox++) {
                    for (int oz = -2; oz <= 2; oz++) {
                        int cx = (int) Math.floor(x) + ox, cz = (int) Math.floor(z) + oz;
                        double d = Math.hypot(cx + 0.5 - x, cz + 0.5 - z);
                        if (d > 1.6) continue;
                        long ck = key(cx, cz);
                        long[] c = cells.get(ck);
                        if (c == null) cells.put(ck, new long[]{cx, cz, Math.round(d * 10), index / 2});
                        else if (d * 10 < c[2]) c[2] = Math.round(d * 10);
                    }
                }
            }
        }
        return new ArrayList<>(cells.values());
    }

    private static boolean insideTown(List<int[]> towns, int x, int z) {
        for (int[] r : towns) if (x >= r[0] && x <= r[2] && z >= r[1] && z <= r[3]) return true;
        return false;
    }

    /** Distance à vol d'oiseau, un peu surestimée : la recherche file vers le but au lieu de tout explorer. */
    private static double h(int x, int z, int ex, int ez) {
        return 1.6 * Math.hypot(ex - x, ez - z);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    // ---------------------------------------------------------------- pose

    /** Avance jusqu'à l'échéance ; vrai quand la route est finie (ou impossible). */
    boolean run(ServerLevel level, long deadline) {
        if (cells == null) {
            if (!path.isDone()) return false;
            cells = path.join();
            if (cells.isEmpty()) {
                ColonieMod.LOGGER.info("Route {} : pas de chemin par la terre, pas de route", id);
                return true;
            }
            // le tracé, gardé pour les caravanes : un point près de l'axe tous les dix blocs environ
            List<BlockPos> way = new ArrayList<>();
            long last = -100;
            for (long[] c : cells) {
                if (c[2] <= 6 && c[3] >= last + 10) {
                    way.add(new BlockPos((int) c[0], 0, (int) c[1]));
                    last = c[3];
                }
            }
            long[] end = cells.get(cells.size() - 1);
            way.add(new BlockPos((int) end[0], 0, (int) end[1]));
            WorldPlan.get(level).setRoadPath(id, way);
            long[] a = cells.get(0), m = cells.get(cells.size() / 2), b = cells.get(cells.size() - 1);
            ColonieMod.LOGGER.info("Route {} : {} cases, de {} {} par {} {} à {} {}", id, cells.size(), a[0], a[1], m[0], m[1], b[0], b[1]);
        }
        var source = level.getChunkSource();
        while (i < cells.size() && System.nanoTime() < deadline) {
            long[] c = cells.get(i);
            int cx = (int) c[0] >> 4, cz = (int) c[1] >> 4;
            if (!source.hasChunk(cx, cz)) {
                requestAhead(level);
                // on attend que le jeu les génère (sans geler la partie) ; au-delà d'une minute, on force
                if (++waited < 1200) return false;
            }
            waited = 0;
            i++;
            cell(level, (int) c[0], (int) c[1], c[2] >= 11, c[3]);
        }
        if (i >= cells.size()) {
            release(level);
            return true;
        }
        return false;
    }

    /** Demande les prochains chunks de la route (une quarantaine), et rend ceux qu'elle a dépassés. */
    private void requestAhead(ServerLevel level) {
        var source = level.getChunkSource();
        int added = 0;
        for (int j = i; j < cells.size() && added < 40; j++) {
            long[] c = cells.get(j);
            var cp = new net.minecraft.world.level.ChunkPos((int) c[0] >> 4, (int) c[1] >> 4);
            if (heldKeys.add(cp.toLong())) {
                // distance 0 : le chunk est chargé et complet, mais ne « tourne » pas (ni mobs, ni blocs qui poussent) ;
                // à 1, chaque ticket faisait tourner 9 chunks, jusqu'à un millier autour de la route
                source.addRegionTicket(TICKET, cp, 0, cp);
                held.addLast(cp);
                added++;
            }
        }
        while (held.size() > 120) {
            var old = held.pollFirst();
            heldKeys.remove(old.toLong());
            source.removeRegionTicket(TICKET, old, 0, old);
        }
    }

    void release(ServerLevel level) {
        for (var cp : held) level.getChunkSource().removeRegionTicket(TICKET, cp, 0, cp);
        held.clear();
        heldKeys.clear();
    }

    private static int surface(ServerLevel level, int x, int z) {
        // le chunk doit être chargé (sinon la hauteur lue est celle du fond du monde) ; il l'est déjà en principe
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        while (m.getY() > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(m);
            if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.isAir() || (s.canBeReplaced() && s.getFluidState().isEmpty())) {
                m.move(Direction.DOWN);
            } else break;
        }
        return m.getY();
    }

    private void cell(ServerLevel level, int x, int z, boolean edge, long index) {
        int y = surface(level, x, z);
        BlockPos p = new BlockPos(x, y, z);
        BlockState s = level.getBlockState(p);
        int deck = y;
        if (!level.getFluidState(p).isEmpty() || s.is(Blocks.ICE)) {
            // pont (aussi sur une rivière gelée) : tablier de planches au-dessus de l'eau, garde-corps sur les bords, piliers de loin en loin
            deck = y + 1;
            BlockPos d = p.above();
            if (!level.getBlockState(d).isAir()) return;
            level.setBlock(d, Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
            if (edge) {
                level.setBlock(d.above(), Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
                if (index % 7 == 0) {
                    BlockPos.MutableBlockPos m = p.mutable();
                    for (int k = 0; k < 24 && !level.getFluidState(m).isEmpty(); k++, m.move(Direction.DOWN)) {
                        level.setBlock(m, Blocks.SPRUCE_LOG.defaultBlockState(), 2);
                    }
                }
            }
            return;
        } else if (s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.PODZOL) || s.is(Blocks.MUD) || s.is(Blocks.CLAY)
                || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.MYCELIUM)) {
            int r = random.nextInt(12);
            level.setBlock(p, (edge ? (r < 6 ? Blocks.COARSE_DIRT : Blocks.DIRT_PATH) : r < 9 ? Blocks.DIRT_PATH : r < 11 ? Blocks.GRAVEL : Blocks.COARSE_DIRT)
                    .defaultBlockState(), 2);
        } else {
            return; // déjà construit (rue d'un lieu…) : on n'y touche pas
        }
        for (int h = 1; h <= 8; h++) {
            BlockPos a = new BlockPos(x, deck + h, z);
            BlockState as = level.getBlockState(a);
            if (!as.isAir() && (as.canBeReplaced() || as.is(BlockTags.LEAVES) || as.is(BlockTags.LOGS) || as.is(Blocks.SNOW)) && as.getFluidState().isEmpty()) {
                level.setBlock(a, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        if (edge && index % 48 == 24 && random.nextInt(2) == 0) lantern(level, x, z);
    }

    private void lantern(ServerLevel level, int x, int z) {
        int y = surface(level, x, z);
        BlockPos base = new BlockPos(x, y + 1, z);
        if (!level.getFluidState(base.below()).isEmpty() || !level.getBlockState(base).isAir()) return;
        level.setBlock(base, Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
        level.setBlock(base.above(), Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
        level.setBlock(base.above(2), Blocks.LANTERN.defaultBlockState(), 3);
    }
}
