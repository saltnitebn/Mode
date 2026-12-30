package fr.colonie.world;

import fr.colonie.ColonieMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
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
 * ensuite arrondi (pas de marches dans les diagonales). Avant de poser, la route parcourt tout son trajet et
 * relève les hauteurs : la chaussée suit un profil sans marche brutale ({@link RoadProfile}), avec déblais,
 * remblais, et des ponts de planches sur l'eau et les ravins. Trois blocs de large, lanternes et pancartes de loin
 * en loin. Calcul en arrière-plan, pose par petits morceaux.
 * <p>
 * Le même travail sert à refaire un tronçon ({@code around}) quand un lieu vient d'être bâti dessus.
 */
final class RoadJob {
    private static final int CELL = 6;
    /** Demi-largeur de la chaussée, puis des talus de part et d'autre. */
    private static final double HALF = 1.6, BANK = 6.6;
    /** Au-delà de ce remblai, la chaussée passe sur un pont. */
    private static final int MAX_FILL = 3;
    /** Un bras de mer plus large que ceci ne se franchit pas (il n'y a pas de bateau dans le réseau). */
    private static final int MAX_SEA = 420;

    /** Où va la route : ses deux bouts, et le prolongement dans la rue de chaque lieu (ou null). */
    record Ends(BlockPos innerFrom, BlockPos from, BlockPos to, BlockPos innerTo) {}

    /** Tronçon à refaire autour d'un lieu : centre et rayon. */
    record Around(int site, int x, int z, int radius) {}

    /** Une case de la bande de route : le point de l'axe le plus proche, et sa distance. */
    private record Cell(int x, int z, int station, double d) {}

    final String id;
    private final Ends ends;
    private final int[] bounds;
    private final List<int[]> towns;
    private final Around around;
    private final RandomSource random;
    private CompletableFuture<List<BlockPos>> path;

    /** Axe de la route, un point par bloc. */
    private List<double[]> axis;
    private int first, last;
    private int[] ground, floor, deck;
    private boolean[] wet, fixed;
    private java.util.Set<Long> band;
    private final java.util.Set<Long> shared = new java.util.HashSet<>();
    private List<Cell> cells;
    private int phase, i, swept;
    private Terrain terrain;
    /** Chunks demandés en avance sur la route (générés en arrière-plan), dans l'ordre. */
    private final java.util.ArrayDeque<ChunkPos> held = new java.util.ArrayDeque<>();
    private final java.util.Set<Long> heldKeys = new java.util.HashSet<>();
    private int waited;

    private static final TicketType<ChunkPos> TICKET = TicketType.create("colonie_route", java.util.Comparator.comparingLong(ChunkPos::toLong));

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

    /** Relief déjà sondé, commun à toutes les routes d'un monde (touché seulement par le fil des tracés). */
    private static final Map<Long, int[]> PROBES = new HashMap<>();

    /** Nouveau monde : on oublie le relief du précédent. */
    static void forgetTerrain() {
        TRACER.execute(PROBES::clear);
    }

    /** {@code towns} : emprises (x0, z0, x1, z1) des lieux, que la route contourne ; {@code around} : null pour toute la route. */
    RoadJob(Site[] link, Ends ends, int[] bounds, List<int[]> towns, Around around) {
        this.id = RoadNetwork.id(link);
        this.ends = ends;
        this.bounds = bounds;
        this.towns = towns;
        this.around = around;
        this.random = RandomSource.create(link[0].seed ^ link[1].seed);
    }

    boolean partial() {
        return around != null;
    }

    /** Nom de la réfection dans le plan du monde. */
    String key() {
        return id + "@" + around.site;
    }

    /**
     * Calcule le tracé (en arrière-plan) et le garde dans le plan du monde : les caravanes et les pancartes s'en servent
     * bien avant que la route soit posée. Vrai quand c'est fait.
     */
    boolean trace(ServerLevel level) {
        if (path == null) startTrace(level);
        if (!path.isDone()) return false;
        if (path.join().size() >= 2 && WorldPlan.get(level).roadPath(id) == null) WorldPlan.get(level).setRoadPath(id, path.join());
        traced = true;
        return true;
    }

    private boolean traced;

    boolean traced() {
        return traced;
    }

    /** Pas de chemin par la terre (à demander une fois le tracé calculé). */
    boolean impossible() {
        return path.join().size() < 2;
    }

    /** Passe-t-elle (ou est-elle à refaire) à moins de {@code dist} blocs d'ici ? */
    boolean near(double x, double z, double dist) {
        if (around != null) return Math.hypot(around.x - x, around.z - z) < dist + around.radius;
        for (BlockPos p : path.join()) if (Math.hypot(p.getX() - x, p.getZ() - z) < dist) return true;
        return false;
    }

    // ---------------------------------------------------------------- tracé

    private void startTrace(ServerLevel level) {
        WorldPlan plan = WorldPlan.get(level);
        List<BlockPos> known = plan.roadPath(id);
        if (known != null && known.size() >= 2) {
            path = CompletableFuture.completedFuture(known);
            return;
        }
        if (around != null) { // rien à refaire : la route n'est pas encore tracée
            path = CompletableFuture.completedFuture(List.of());
            return;
        }
        // les routes déjà tracées : on les suit volontiers au lieu d'en ouvrir une autre à côté
        java.util.Set<Long> existing = new java.util.HashSet<>();
        for (List<BlockPos> p : plan.roadPaths()) {
            for (int j = 1; j < p.size(); j++) {
                BlockPos a = p.get(j - 1), b = p.get(j);
                int n = Math.max(1, (int) Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ()) / 2);
                for (int k = 0; k <= n; k++) {
                    existing.add(key(Math.floorDiv(a.getX() + (b.getX() - a.getX()) * k / n, CELL), Math.floorDiv(a.getZ() + (b.getZ() - a.getZ()) * k / n, CELL)));
                }
            }
        }
        Terrain terrain = new Terrain(level);
        path = CompletableFuture.supplyAsync(() -> {
            try {
                long t0 = System.currentTimeMillis();
                List<BlockPos> r = trace(terrain, ends, bounds[0], bounds[1], bounds[2], bounds[3], towns, existing);
                ColonieMod.LOGGER.info("Route {} : tracé calculé en {} ms", id, System.currentTimeMillis() - t0);
                return r;
            } catch (Exception e) {
                ColonieMod.LOGGER.warn("Route {} : tracé impossible", id, e);
                return List.of();
            }
        }, TRACER);
    }

    private record Node(int cx, int cz, double f) {}

    private static List<BlockPos> trace(Terrain t, Ends ends, int minX, int minZ, int maxX, int maxZ, List<int[]> towns, java.util.Set<Long> existing) {
        BlockPos from = ends.from, to = ends.to;
        int sx = Math.floorDiv(from.getX(), CELL), sz = Math.floorDiv(from.getZ(), CELL);
        int ex = Math.floorDiv(to.getX(), CELL), ez = Math.floorDiv(to.getZ(), CELL);
        Map<Long, int[]> probe = PROBES; // hauteur, eau (1 rivière ou lac, 2 mer)
        java.util.function.LongFunction<int[]> sample = k -> probe.computeIfAbsent(k, kk -> {
            long kv = kk;
            int x = (int) (kv >> 32) * CELL + CELL / 2, z = (int) kv * CELL + CELL / 2;
            int h = t.surface(x, z);
            int w = 0;
            if (h <= t.seaLevel() + 1 ? t.water(x, z, h) : Terrain.isWetBiome(t.biome(x, h, z))) {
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
        while (!open.isEmpty() && expanded < 300_000) {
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
                    boolean atEnd = Math.hypot(wx + 3 - from.getX(), wz + 3 - from.getZ()) < 12 || Math.hypot(wx + 3 - to.getX(), wz + 3 - to.getZ()) < 12;
                    if (nk != goal && !atEnd && insideTown(towns, wx + CELL / 2, wz + CELL / 2)) continue; // pas à travers les murs
                    int[] there = sample.apply(nk);
                    double step = (dx != 0 && dz != 0) ? 1.4142 : 1.0;
                    int dh = Math.abs(there[0] - here[0]);
                    // au-delà de la pente d'une route (deux blocs par case), un détour vaut mieux qu'un escalier
                    double cost = step * (1 + dh * 0.4) + Math.max(0, dh - 2.6 * step) * 4;
                    if (there[1] == 1) cost += 14; // une rivière : un pont, si on ne peut pas la contourner
                    else if (there[1] == 2) cost += 150; // la mer : on fait le tour, presque à tout prix
                    if (existing.contains(nk)) cost = step * 0.45; // une route passe déjà là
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
        if (sea * CELL > MAX_SEA) return List.of();
        pts.add(0, new double[]{from.getX(), from.getZ()});
        // lissage (Chaikin) : des courbes au lieu d'angles
        pts = curve(pts, 3);
        if (ends.innerFrom != null) pts.add(0, new double[]{ends.innerFrom.getX(), ends.innerFrom.getZ()});
        if (ends.innerTo != null) pts.add(new double[]{ends.innerTo.getX(), ends.innerTo.getZ()});
        // le tracé gardé dans le plan du monde (caravanes, pancartes, réfections) : un point tous les dix blocs environ
        List<BlockPos> way = new ArrayList<>();
        double since = 0;
        for (int j = 0; j < pts.size(); j++) {
            double[] p = pts.get(j);
            if (j > 0) since += Math.hypot(p[0] - pts.get(j - 1)[0], p[1] - pts.get(j - 1)[1]);
            boolean corner = j == 0 || j == pts.size() - 1 || (j == 1 && ends.innerFrom != null) || (j == pts.size() - 2 && ends.innerTo != null);
            if (!corner && since < 10) continue;
            way.add(new BlockPos((int) Math.floor(p[0]), 0, (int) Math.floor(p[1])));
            since = 0;
        }
        return way;
    }

    private static List<double[]> curve(List<double[]> pts, int rounds) {
        for (int it = 0; it < rounds; it++) {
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
        return pts;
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

    /** L'axe d'une route, un point par bloc, d'après le tracé gardé dans le plan du monde. */
    private static List<double[]> axisOf(List<BlockPos> way) {
        List<double[]> pts = new ArrayList<>();
        for (BlockPos p : way) pts.add(new double[]{p.getX() + 0.5, p.getZ() + 0.5});
        pts = curve(pts, 2);
        List<double[]> axis = new ArrayList<>();
        double carry = 0;
        for (int j = 0; j + 1 < pts.size(); j++) {
            double[] a = pts.get(j), b = pts.get(j + 1);
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
            double t = carry;
            for (; t < len; t += 1) axis.add(new double[]{a[0] + (b[0] - a[0]) * t / len, a[1] + (b[1] - a[1]) * t / len});
            carry = t - len;
        }
        axis.add(pts.get(pts.size() - 1));
        return axis;
    }

    /** Cases de chaussée des autres routes dans la bande de celle-ci : on s'y raccorde sans y toucher. */
    private void findShared(WorldPlan plan) {
        for (String other : plan.roadPathIds()) {
            // une route pas encore posée se raccordera à celle-ci, et non l'inverse
            if (other.equals(id) || !plan.roadBuilt(other)) continue;
            for (double[] p : axisOf(plan.roadPath(other))) {
                for (int cx = (int) Math.floor(p[0] - HALF); cx <= p[0] + HALF; cx++) {
                    for (int cz = (int) Math.floor(p[1] - HALF); cz <= p[1] + HALF; cz++) {
                        if (Math.hypot(cx + 0.5 - p[0], cz + 0.5 - p[1]) <= HALF && band.contains(key(cx, cz))) shared.add(key(cx, cz));
                    }
                }
            }
        }
    }

    /** Du tracé gardé à l'axe (un point par bloc), au tronçon à faire et aux cases de la bande. */
    private void prepare(List<BlockPos> way) {
        axis = axisOf(way);
        first = 0;
        last = axis.size() - 1;
        if (around != null) {
            first = Integer.MAX_VALUE;
            last = -1;
            for (int s = 0; s < axis.size(); s++) {
                if (Math.hypot(axis.get(s)[0] - around.x, axis.get(s)[1] - around.z) > around.radius) continue;
                first = Math.min(first, s);
                last = s;
            }
        }
        Map<Long, Cell> cellAt = new LinkedHashMap<>();
        for (int s = first; s <= last; s++) {
            double x = axis.get(s)[0], z = axis.get(s)[1];
            for (int cx = (int) Math.floor(x - BANK); cx <= x + BANK; cx++) {
                for (int cz = (int) Math.floor(z - BANK); cz <= z + BANK; cz++) {
                    double d = Math.hypot(cx + 0.5 - x, cz + 0.5 - z);
                    if (d > BANK) continue;
                    Cell old = cellAt.get(key(cx, cz));
                    if (old == null || d < old.d) cellAt.put(key(cx, cz), new Cell(cx, cz, s, d));
                }
            }
        }
        cells = new ArrayList<>(cellAt.values());
        band = cellAt.keySet();
        cells.sort(java.util.Comparator.comparingInt(Cell::station));
        int n = Math.max(0, last - first + 1);
        ground = new int[n];
        floor = new int[n];
        wet = new boolean[n];
        fixed = new boolean[n];
    }

    // ---------------------------------------------------------------- pose

    /** Avance jusqu'à l'échéance ; vrai quand la route est finie (ou impossible). */
    boolean run(ServerLevel level, long deadline) {
        return LandCare.quietly(() -> advance(level, deadline));
    }

    private boolean advance(ServerLevel level, long deadline) {
        if (path == null) startTrace(level);
        if (cells == null) {
            if (!path.isDone()) return false;
            List<BlockPos> way = path.join();
            if (way.size() < 2) {
                if (around == null) ColonieMod.LOGGER.info("Route {} : pas de chemin par la terre, pas de route", id);
                return true;
            }
            WorldPlan.get(level).setRoadPath(id, way);
            prepare(way);
            if (last < first) return true;
            findShared(WorldPlan.get(level));
            terrain = new Terrain(level);
            if (around == null) ColonieMod.LOGGER.info("Route {} : {} blocs, de {} à {}", id, axis.size(), way.get(0).toShortString(), way.get(way.size() - 1).toShortString());
        }
        if (phase == 0) { // relevé des hauteurs
            while (i < ground.length && System.nanoTime() < deadline) {
                double[] a = axis.get(first + i);
                int x = (int) Math.floor(a[0]), z = (int) Math.floor(a[1]);
                if (!ready(level, x, z, 1)) return false;
                measure(level, i, x, z);
                i++;
            }
            if (i < ground.length) return false;
            deck = RoadProfile.smooth(ground, floor, fixed);
            phase = 1;
            i = 0;
            release(level);
        }
        while (phase == 1 && i < cells.size() && System.nanoTime() < deadline) {
            Cell c = cells.get(i);
            if (!ready(level, c.x, c.z, (int) BANK * 2)) return false;
            i++;
            cell(level, c);
            // les arbres entamés par la tranchée, une centaine de pas derrière le chantier
            if (c.station - first >= swept + 48) sweep(level, swept + 24);
        }
        if (phase == 1 && i >= cells.size()) {
            while (swept < ground.length) sweep(level, swept + 24);
            for (int s = 0; s < ground.length; s++) furnish(level, s);
            SignPosts.alongRoad(level, this, first, last);
            release(level);
            phase = 2;
        }
        return phase == 2;
    }

    /** Vrai si le chunk (et ses voisins à {@code margin} blocs) est chargé ; sinon le demande, avec les suivants. */
    private boolean ready(ServerLevel level, int x, int z, int margin) {
        var source = level.getChunkSource();
        boolean ok = true;
        for (int cx = (x - margin) >> 4; cx <= (x + margin) >> 4; cx++) {
            for (int cz = (z - margin) >> 4; cz <= (z + margin) >> 4; cz++) ok &= source.getChunkNow(cx, cz) != null && heldKeys.contains(ChunkPos.asLong(cx, cz));
        }
        if (ok) {
            waited = 0;
            return true;
        }
        requestAhead(level, x, z);
        // on attend que le jeu les génère (sans geler la partie) ; au-delà d'une minute, on force
        if (++waited < 1200) return false;
        for (int cx = (x - margin) >> 4; cx <= (x + margin) >> 4; cx++) for (int cz = (z - margin) >> 4; cz <= (z + margin) >> 4; cz++) level.getChunk(cx, cz);
        waited = 0;
        return true;
    }

    /** Demande les prochains chunks de la route, et rend ceux qu'elle a dépassés. */
    private void requestAhead(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        int at = phase == 0 ? first + i : cells.get(Math.min(i, cells.size() - 1)).station;
        int added = 0;
        for (int s = Math.max(first, at - 8); s <= last && added < 48; s += 4) {
            int ax = (int) axis.get(s)[0], az = (int) axis.get(s)[1];
            for (int cx = (ax - 20) >> 4; cx <= (ax + 20) >> 4; cx++) {
                for (int cz = (az - 20) >> 4; cz <= (az + 20) >> 4; cz++) {
                    ChunkPos cp = new ChunkPos(cx, cz);
                    if (!heldKeys.add(cp.toLong())) continue;
                    // distance 0 : le chunk est chargé et complet, mais ne « tourne » pas (ni mobs, ni blocs qui poussent)
                    source.addRegionTicket(TICKET, cp, 0, cp);
                    held.addLast(cp);
                    added++;
                }
            }
        }
        while (held.size() > 200) {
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

    // ---- lecture du terrain

    private static boolean plant(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || (s.canBeReplaced() && s.getFluidState().isEmpty())
                || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM) || s.is(Blocks.BAMBOO)
                || s.is(Blocks.CACTUS) || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.PUMPKIN)
                || s.is(Blocks.MELON) || s.is(Blocks.BEE_NEST) || s.is(Blocks.LILY_PAD) || s.is(Blocks.SNOW) || s.is(Blocks.COCOA)
                || s.is(Blocks.MOSS_CARPET) || s.is(Blocks.PINK_PETALS) || s.is(Blocks.MANGROVE_ROOTS);
    }

    /** Ce que la route pose elle-même au-dessus du sol (garde-corps, lanternes). */
    private static boolean furniture(BlockState s) {
        return s.is(Blocks.SPRUCE_FENCE) || s.is(Blocks.LANTERN);
    }

    /** Le sol, l'eau ou l'ouvrage sous les arbres et les plantes. */
    static int surface(ServerLevel level, int x, int z) {
        // le chunk doit être chargé (sinon la hauteur lue est celle du fond du monde) ; il l'est déjà en principe
        level.getChunk(x >> 4, z >> 4);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
        while (m.getY() > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(m);
            if (s.isAir() || plant(s) || furniture(s)) m.move(Direction.DOWN);
            else break;
        }
        return m.getY();
    }

    private static boolean fluid(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return !s.getFluidState().isEmpty() || s.is(Blocks.ICE);
    }

    /** Terrain naturel, ou chaussée déjà posée : la route a le droit d'y toucher. */
    private static boolean natural(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.DIRT_PATH)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.CLAY) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.PACKED_ICE)
                || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.CALCITE)
                || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(BlockTags.COAL_ORES) || s.is(BlockTags.IRON_ORES) || s.is(BlockTags.COPPER_ORES);
    }

    private void measure(ServerLevel level, int s, int x, int z) {
        int y = surface(level, x, z);
        BlockPos p = new BlockPos(x, y, z);
        boolean water = fluid(level, p);
        boolean bridge = level.getBlockState(p).is(Blocks.SPRUCE_PLANKS);
        if (!water && builtUp(level.getBlockState(p), x, y, z)) y = terrain.surface(x, z) - 1; // une tour ou un toit : ce n'est pas le sol
        ground[s] = water ? y + 1 : y;
        fixed[s] = shared.contains(key(x, z)) && roadway(level.getBlockState(p));
        wet[s] = water || bridge;
        floor[s] = water || bridge && fluid(level, p.below()) ? ground[s] : RoadProfile.NONE;
    }

    /** De la pierre bien plus haut que le relief prévu : un bâtiment (de l'herbe, ce serait un remblai). */
    private boolean builtUp(BlockState top, int x, int y, int z) {
        return !top.is(BlockTags.DIRT) && !top.is(BlockTags.SAND) && !roadway(top) && y > terrain.surface(x, z) + 7;
    }

    /** Un bloc de chaussée posé par une route. */
    private static boolean roadway(BlockState s) {
        return s.is(Blocks.DIRT_PATH) || s.is(Blocks.GRAVEL) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.SPRUCE_PLANKS);
    }

    // ---- pose d'une case

    private void cell(ServerLevel level, Cell c) {
        int s = c.station - first;
        int y = surface(level, c.x, c.z);
        BlockPos top = new BlockPos(c.x, y, c.z);
        BlockState here = level.getBlockState(top);
        boolean water = fluid(level, top);
        if (roadway(here) && shared.contains(key(c.x, c.z))) return; // la chaussée d'une autre route
        if (!water && y > deck[s] + 6 && builtUp(here, c.x, y, c.z)) return;
        if (c.d > HALF) {
            if (!water && natural(here)) bank(level, c, y, deck[s]);
            return;
        }
        if (!water && !natural(here) && !here.is(Blocks.SPRUCE_PLANKS)) return; // déjà construit (rue, maison…) : on n'y touche pas
        if (here.is(Blocks.SPRUCE_PLANKS) && deck[s] - y <= MAX_FILL) return; // un pont déjà posé
        int d = water ? Math.max(deck[s], y + 1) : deck[s];
        boolean edge = c.d >= 1.1;
        if (water || d - y > MAX_FILL) {
            clearAbove(level, c.x, c.z, d, y);
            level.setBlock(top.atY(d), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
            if (edge) {
                level.setBlock(top.atY(d + 1), Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
                if (c.station % 7 == 0) {
                    BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(c.x, d - 1, c.z);
                    for (int k = 0; k < 40; k++, m.move(Direction.DOWN)) {
                        BlockState b = level.getBlockState(m);
                        if (!b.isAir() && !plant(b) && b.getFluidState().isEmpty()) break;
                        level.setBlock(m, Blocks.SPRUCE_LOG.defaultBlockState(), 2);
                    }
                }
            }
            return;
        }
        clearAbove(level, c.x, c.z, d, y);
        for (int k = Math.min(y, d - 1); k < d; k++) level.setBlock(top.atY(k), Blocks.DIRT.defaultBlockState(), 2);
        // sous la chaussée, jamais de vide (toit de grotte, trou)
        if (!level.getBlockState(top.atY(d - 1)).isSolid()) level.setBlock(top.atY(d - 1), Blocks.DIRT.defaultBlockState(), 2);
        int r = random.nextInt(12);
        level.setBlock(top.atY(d), (edge ? (r < 6 ? Blocks.COARSE_DIRT : Blocks.DIRT_PATH) : r < 9 ? Blocks.DIRT_PATH : r < 11 ? Blocks.GRAVEL : Blocks.COARSE_DIRT)
                .defaultBlockState(), 2);
    }

    /** Dégage le passage au-dessus de la chaussée : déblai, plantes, et l'arbre entier s'il est sur la route. */
    private void clearAbove(ServerLevel level, int x, int z, int d, int ground) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, 0, z);
        for (int y = d + 1; y <= Math.max(d, ground) + 32; y++) {
            BlockState s = level.getBlockState(m.setY(y));
            if (s.isAir()) continue;
            if (plant(s) || furniture(s) || natural(s)) level.setBlock(m, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    /** Le cimetière du bourg borde la route : on ne creuse pas dans les tombes (il est clos d'un muret). */
    private static boolean nearGraves(ServerLevel level, int x, int y, int z) {
        for (BlockPos p : BlockPos.betweenClosed(x - 5, y - 1, z - 5, x + 5, y + 3, z + 5)) if (level.getBlockState(p).is(Blocks.COBBLESTONE_WALL)) return true;
        return false;
    }

    /** Talus : le terrain rejoint la chaussée en pente au lieu d'un mur ou d'un fossé. */
    private void bank(ServerLevel level, Cell c, int y, int d) {
        int s = c.station - first;
        if (d - ground[s] > MAX_FILL || wet[s]) return; // le long d'un pont, rien
        int off = (int) Math.floor(c.d - HALF);
        int high = d + 1 + off, low = d - 1 - off;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(c.x, y, c.z);
        BlockState skin = level.getBlockState(m);
        if (roadway(skin)) return; // l'autre bord d'un lacet, une autre route
        if (!skin.is(BlockTags.SAND) && !skin.is(Blocks.SNOW_BLOCK)) skin = Blocks.GRASS_BLOCK.defaultBlockState();
        if ((y > high || y < low) && nearGraves(level, c.x, y, c.z)) return;
        if (y > high) {
            for (Direction dir : Direction.Plane.HORIZONTAL) { // un plan d'eau juste derrière : le talus sert de digue
                for (int k = high; k <= y; k++) if (fluid(level, new BlockPos(c.x + dir.getStepX(), k, c.z + dir.getStepZ()))) return;
            }
            clearAbove(level, c.x, c.z, high, y);
            level.setBlock(m.setY(high), skin, 2);
        } else if (y < low && low - y <= MAX_FILL) {
            clearAbove(level, c.x, c.z, low, y);
            for (int k = y; k < low; k++) level.setBlock(m.setY(k), Blocks.DIRT.defaultBlockState(), 2);
            level.setBlock(m.setY(low), skin, 2);
        }
    }

    /** Ménage sur un tronçon : arbres entamés, eau ouverte par la tranchée. */
    private void sweep(ServerLevel level, int end) {
        int a = first + swept, b = Math.min(last, first + end);
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (int s = a; s <= b; s++) {
            x0 = Math.min(x0, (int) axis.get(s)[0]);
            z0 = Math.min(z0, (int) axis.get(s)[1]);
            x1 = Math.max(x1, (int) axis.get(s)[0]);
            z1 = Math.max(z1, (int) axis.get(s)[1]);
        }
        swept = end;
        if (x1 < x0) return;
        LandCare.clearFloating(level, x0 - 12, z0 - 12, x1 + 12, z1 + 12);
        // l'eau : seulement tout près de la chaussée (une cascade voisine reste une cascade)
        LandCare.dry(level, x0 - 7, z0 - 7, x1 + 7, z1 + 7, (x, z) -> {
            for (int s = a; s <= b; s++) {
                if (!wet[s - first] && Math.abs(axis.get(s)[0] - x) < 5 && Math.abs(axis.get(s)[1] - z) < 5) return false;
            }
            return true;
        });
    }

    // ---- lanternes et pancartes

    /** Un point au bord de la route : {@code side} blocs à droite de l'axe (négatif : à gauche). */
    BlockPos beside(int station, double side) {
        double[] a = axis.get(Math.max(0, station - 2)), b = axis.get(Math.min(axis.size() - 1, station + 2)), at = axis.get(station);
        double dx = b[0] - a[0], dz = b[1] - a[1], len = Math.max(1e-6, Math.hypot(dx, dz));
        return new BlockPos((int) Math.floor(at[0] - dz / len * side), 0, (int) Math.floor(at[1] + dx / len * side));
    }

    BlockPos axisAt(int station) {
        return new BlockPos((int) Math.floor(axis.get(station)[0]), 0, (int) Math.floor(axis.get(station)[1]));
    }

    int length() {
        return axis.size();
    }

    /** Hauteur de la chaussée, ou null sur un pont ou hors du tronçon posé. */
    Integer deckAt(int station) {
        int s = station - first;
        if (s < 0 || s >= deck.length || wet[s] || deck[s] - ground[s] > MAX_FILL) return null;
        return deck[s];
    }

    private void furnish(ServerLevel level, int s) {
        int station = first + s;
        if (station % 40 != 20) return;
        Integer d = deckAt(station);
        if (d == null) return;
        BlockPos at = beside(station, station % 80 < 40 ? 2.6 : -2.6);
        int y = surface(level, at.getX(), at.getZ());
        BlockPos base = at.atY(y + 1);
        if (Math.abs(y - d) > 2 || !natural(level.getBlockState(base.below())) || !level.getBlockState(base).canBeReplaced() || fluid(level, base)) return;
        level.setBlock(base, Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
        level.setBlock(base.above(), Blocks.SPRUCE_FENCE.defaultBlockState(), 3);
        level.setBlock(base.above(2), Blocks.LANTERN.defaultBlockState(), 3);
    }
}
