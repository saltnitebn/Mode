package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Blueprint;
import fr.colonie.build.BuildTask;
import fr.colonie.build.Buildings;
import fr.colonie.build.BankHall;
import fr.colonie.build.GuildHalls;
import fr.colonie.build.Palette;
import fr.colonie.build.Placer;
import fr.colonie.build.SchematicPlacer;
import fr.colonie.build.Schematic;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.Reg;
import fr.colonie.dungeon.DungeonDef;
import fr.colonie.dungeon.DungeonGenerator;
import fr.colonie.dungeon.DungeonLoader;
import fr.colonie.dungeon.DungeonService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Le chantier d'un lieu : charger la zone, tracer la place et les rues, choisir les parcelles, poser les
 * bâtiments (par petites étapes), puis peupler. Exécuté quelques millisecondes par tick.
 */
public final class SettlementJob {
    private final Site site;
    private final RandomSource random;
    private final Deque<BuildTask> tasks = new ArrayDeque<>();
    private Palette palette;
    private final Set<Long> occupied = new HashSet<>();
    private final Set<Long> roads = new HashSet<>();
    private final List<long[]> lamps = new ArrayList<>();
    /** Bâtiments du dernier plan de ville qui n'ont pas trouvé de parcelle. */
    private final List<Blueprint> unplaced = new ArrayList<>();
    final List<Placer.Placed> placed = new ArrayList<>();
    BlockPos hall;
    private BlockPos center;

    public SettlementJob(Site site) {
        this.site = site;
        this.random = RandomSource.create(site.seed);
        tasks.add(loadArea());
        tasks.add(level -> {
            plan(level);
            return true;
        });
    }

    public Site site() {
        return site;
    }

    /** Vrai dès que le chantier a commencé à charger sa zone. */
    public boolean started() {
        return !held.isEmpty() || center != null;
    }

    /** Avance le chantier jusqu'à l'échéance. Vrai quand tout est fini. */
    public boolean run(ServerLevel level, long deadline) {
        return LandCare.quietly(() -> advance(level, deadline));
    }

    private boolean advance(ServerLevel level, long deadline) {
        sync = deadline == Long.MAX_VALUE;
        while (!tasks.isEmpty() && System.nanoTime() < deadline) {
            BuildTask t = tasks.peekFirst();
            boolean done;
            long t0 = System.nanoTime();
            try {
                done = t.step(level);
            } catch (Exception e) {
                ColonieMod.LOGGER.error("Chantier de {} : étape en échec", site.name, e);
                done = true;
            }
            if (done) tasks.pollFirst();
            long took = System.nanoTime() - t0;
            if (took > 20_000_000L) fr.colonie.core.Perf.add("étape " + t.getClass().getSimpleName().replaceAll("/.*", ""), took);
            if (waiting) {
                waiting = false;
                break;
            }
        }
        return tasks.isEmpty();
    }

    /** Chantier fait d'un coup (création du monde, arrêt du serveur) : on ne peut pas attendre le tick suivant. */
    private boolean sync;
    /** Une étape attend quelque chose (chunks en cours de génération) : on rend la main jusqu'au tick suivant. */
    private boolean waiting;

    // ================= zone =================

    /** Ticket qui garde les chunks du chantier chargés jusqu'à la fin. */
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> TICKET =
            net.minecraft.server.level.TicketType.create("colonie_chantier", Comparator.comparingLong(net.minecraft.world.level.ChunkPos::toLong));
    private final List<net.minecraft.world.level.ChunkPos> held = new ArrayList<>();

    /** Garde un chunk de plus jusqu'à la fin du chantier (les fermes, loin des murs). */
    void hold(ServerLevel level, net.minecraft.world.level.ChunkPos cp) {
        if (held.contains(cp)) return;
        level.getChunkSource().addRegionTicket(TICKET, cp, 1, cp);
        held.add(cp);
    }

    /** Peut-on attendre le tick suivant ? (non si le chantier est fait d'un coup) */
    boolean canWait() {
        return !sync;
    }

    void waitForChunks() {
        waiting = true;
    }

    /** Un terrain à part, mis à niveau et raccordé, sans agrandir la zone de ménage de la ville. */
    void terrace(ServerLevel level, int x0, int z0, int x1, int z1, int y, int margin) {
        int[] keep = worked;
        levelRect(level, x0, z0, x1, z1, y);
        blendAround(level, x0, z0, x1, z1, y, margin);
        worked = keep;
    }

    /** Libère les chunks du chantier. */
    public void release(ServerLevel level) {
        for (var cp : held) level.getChunkSource().removeRegionTicket(TICKET, cp, 1, cp);
        held.clear();
    }

    private BuildTask loadArea() {
        // tout le terrassement (pente de raccord comprise) doit tomber dans des chunks déjà chargés
        int r = site.radius() + (site.kind == SiteKind.CHATEAU ? 50 : site.kind == SiteKind.BOURG || site.template != null ? 48 : 20);
        int cx0 = (site.center.getX() - r) >> 4, cx1 = (site.center.getX() + r) >> 4;
        int cz0 = (site.center.getZ() - r) >> 4, cz1 = (site.center.getZ() + r) >> 4;
        List<net.minecraft.world.level.ChunkPos> chunks = new ArrayList<>();
        for (int x = cx0; x <= cx1; x++) for (int z = cz0; z <= cz1; z++) chunks.add(new net.minecraft.world.level.ChunkPos(x, z));
        int[] ticks = {0};
        return level -> {
            var source = level.getChunkSource();
            if (held.isEmpty()) {
                // on demande les chunks : le jeu les génère en arrière-plan, sans geler la partie
                for (var cp : chunks) {
                    source.addRegionTicket(TICKET, cp, 1, cp);
                    held.add(cp);
                }
            }
            int missing = 0;
            for (var cp : chunks) if (source.getChunkNow(cp.x, cp.z) == null) missing++; // hasChunk répond oui dès que le ticket est posé
            if (missing == 0) return true;
            if (sync || ++ticks[0] > 2400) {
                for (var cp : chunks) level.getChunk(cp.x, cp.z); // pas le temps d'attendre : on force
                return true;
            }
            waiting = true;
            return false;
        };
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    /** Hauteur du vrai sol (les troncs, feuilles et plantes ne comptent pas). */
    int ground(ServerLevel level, int x, int z) {
        // WORLD_SURFACE : la neige poudreuse compte (MOTION_BLOCKING passe au travers et la laisserait en place)
        int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        int min = level.getMinBuildHeight();
        while (p.getY() > min) {
            BlockState s = level.getBlockState(p);
            if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.isAir() || (s.canBeReplaced() && s.getFluidState().isEmpty())
                    || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK)
                    || s.is(Blocks.BAMBOO) || s.is(Blocks.CACTUS)) {
                p.move(0, -1, 0);
            } else break;
        }
        return p.getY();
    }

    boolean wet(ServerLevel level, int x, int z) {
        BlockPos p = new BlockPos(x, ground(level, x, z), z);
        return !level.getFluidState(p).isEmpty() || level.getBlockState(p).is(Blocks.ICE);
    }

    // ================= plan =================

    private void plan(ServerLevel level) {
        center = new BlockPos(site.center.getX(), ground(level, site.center.getX(), site.center.getZ()), site.center.getZ());
        if (site.kind != SiteKind.DONJON && wet(level, center.getX(), center.getZ())) {
            // centre dans l'eau : on cherche la terre ferme la plus proche
            outer:
            for (int rr = 4; rr <= 32; rr += 4) {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int x = center.getX() + d.getStepX() * rr, z = center.getZ() + d.getStepZ() * rr;
                    if (!wet(level, x, z) && !wet(level, x + d.getStepX() * 8, z + d.getStepZ() * 8)) {
                        center = new BlockPos(x, ground(level, x, z), z);
                        break outer;
                    }
                }
            }
        }
        palette = Palette.forBiome(level.getBiome(center), site.kind == SiteKind.VILLE);
        if (site.kind == SiteKind.BOURG) palette = gloomyPalette(palette);
        if (site.template != null) schematicCity(level); // construction faite à la main (ville, église, village)
        else byKind(level);
        cleanUp(level);
        tasks.add(new Farmsteads(this)); // les paysans vivent et cultivent hors des murs
        if (site.kind.populated) tasks.add(new Populator(this, site));
    }

    /** Emprise terrassée (x0, z0, x1, z1), élargie à chaque terrassement. */
    private int[] worked;

    private void worked(int x0, int z0, int x1, int z1) {
        worked = worked == null ? new int[]{x0, z0, x1, z1}
                : new int[]{Math.min(worked[0], x0), Math.min(worked[1], z0), Math.max(worked[2], x1), Math.max(worked[3], z1)};
    }

    /**
     * Le ménage après le terrassement et les bâtiments, par carrés : l'eau des bassins entaillés est refermée, les
     * morceaux d'arbres qui flottent sont enlevés.
     */
    private void cleanUp(ServerLevel level) {
        tasks.add(l -> {
            int r = site.radius() + 8;
            worked(center.getX() - r, center.getZ() - r, center.getX() + r, center.getZ() + r);
            Deque<BuildTask> squares = new ArrayDeque<>();
            for (int x = worked[0]; x <= worked[2]; x += 32) {
                for (int z = worked[1]; z <= worked[3]; z += 32) {
                    int ax = x, az = z, bx = Math.min(worked[2], x + 31), bz = Math.min(worked[3], z + 31);
                    squares.add(l2 -> {
                        LandCare.clearFloating(l2, ax, az, bx, bz);
                        LandCare.dry(l2, ax, az, bx, bz, this::builtOn);
                        return true;
                    });
                }
            }
            // juste après cette étape, avant l'arrivée des habitants
            tasks.pollFirst();
            while (!squares.isEmpty()) tasks.addFirst(squares.pollLast());
            tasks.addFirst(l2 -> true);
            return true;
        });
    }

    /** Une colonne bâtie (maison, puits, champ irrigué, ville faite à la main) : son eau est voulue. */
    private boolean builtOn(int x, int z) {
        if (occupied.contains(key(x, z))) return true;
        for (Placer.Placed p : placed) {
            BlockPos a = p.world(BlockPos.ZERO), b = p.world(new BlockPos(p.blueprint().w - 1, 0, p.blueprint().d - 1));
            if (x >= Math.min(a.getX(), b.getX()) && x <= Math.max(a.getX(), b.getX()) && z >= Math.min(a.getZ(), b.getZ()) && z <= Math.max(a.getZ(), b.getZ())) return true;
        }
        return templateArea != null && x >= templateArea[0] && z >= templateArea[1] && x <= templateArea[2] && z <= templateArea[3];
    }

    /** Emprise de la construction faite à la main, ou null. */
    private int[] templateArea;

    /** Lieu construit par le mod lui-même, selon son genre. */
    private void byKind(ServerLevel level) {
        switch (site.kind) {
            case BOURG -> startTown(level);
            case VILLE -> town(level, 8, 2, 4, true, cityQueue());
            case VILLAGE -> town(level, 4, 1, 2 + random.nextInt(3), false, villageQueue());
            case PORT -> town(level, 4, 1, 3, false, portQueue());
            case MINE -> town(level, 3, 1, 2, false, mineQueue());
            case ABBAYE -> town(level, 5, 1, 2, false, abbeyQueue());
            case CHATEAU -> castle(level);
            case RUINE -> ruins(level);
            case DONJON -> dungeon(level);
        }
    }

    // ================= bourg de départ =================

    /** Matériaux pauvres et sombres : épicéa et chêne noir, pierre moussue, rues de terre battue et de gravier. */
    private static Palette gloomyPalette(Palette base) {
        return new Palette(base.desert() ? "oak" : "spruce", "dark_oak", Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE,
                Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.MOSSY_STONE_BRICKS, Blocks.MOSSY_STONE_BRICK_STAIRS,
                base.snowy(), false);
    }

    /** Demi-côté de l'enceinte carrée du bourg. */
    private int wallHalf() {
        return site.radius() + 4;
    }

    /** Portes du bourg : une du côté de chaque ville reliée par la route. */
    private java.util.Set<Direction> gates = java.util.EnumSet.of(Direction.SOUTH);

    /**
     * Le bourg : petite ville pauvre derrière de hautes murailles (tours d'angle, porte à herse), rues de terre,
     * lanternes d'âme. On y apparaît ; elle ne montre pas encore les richesses des grandes villes.
     */
    private void startTown(ServerLevel level) {
        int S = wallHalf();
        // l'intérieur des remparts est mis à niveau, puis raccordé au terrain par une pente douce
        List<Integer> hs = new ArrayList<>();
        for (int x = -S; x <= S; x += 4) for (int z = -S; z <= S; z += 4) hs.add(ground(level, center.getX() + x, center.getZ() + z));
        hs.sort(Integer::compareTo);
        int target = hs.get(hs.size() / 2);
        levelRect(level, center.getX() - S - 3, center.getZ() - S - 3, center.getX() + S + 3, center.getZ() + S + 3, target);
        blendAround(level, center.getX() - S - 3, center.getZ() - S - 3, center.getX() + S + 3, center.getZ() + S + 3, target, 14);
        center = new BlockPos(center.getX(), target, center.getZ());
        // sol de bourg pauvre : herbe pelée, terre battue, boue
        for (int x = -S + 2; x <= S - 2; x++) {
            for (int z = -S + 2; z <= S - 2; z++) {
                int r = random.nextInt(100);
                if (r >= 45) continue;
                BlockState ground = (r < 18 ? Blocks.COARSE_DIRT : r < 28 ? Blocks.PODZOL : r < 38 ? Blocks.DIRT : Blocks.MUD).defaultBlockState();
                level.setBlock(new BlockPos(center.getX() + x, target, center.getZ() + z), ground, 2);
            }
        }
        gates = ColonieWorld.bourgGates(WorldPlan.get(level), site);
        // l'enceinte et ses tours occupent le terrain avant le placement des maisons
        for (int a = -S - 4; a <= S + 4; a++) {
            for (int t = -2; t <= 2; t++) {
                for (int side = 0; side < 4; side++) {
                    int x = side < 2 ? (side == 0 ? -S + t : S + t) : a;
                    int z = side < 2 ? a : (side == 2 ? -S + t : S + t);
                    occupied.add(key(center.getX() + x, center.getZ() + z));
                }
            }
        }
        for (int cx : new int[]{-S, S}) for (int cz : new int[]{-S, S})
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) occupied.add(key(center.getX() + cx + x, center.getZ() + cz + z));
        // rue de chaque porte, de la place jusque dehors (la route prend la suite)
        for (Direction gateDir : gates) {
            BlockPos from = center.relative(gateDir, 5);
            for (int t = 0; t <= S - 5 + 4; t++) {
                BlockPos c = from.relative(gateDir, t);
                for (int w = -1; w <= 1; w++) {
                    BlockPos q = c.relative(gateDir.getClockWise(), w);
                    markRoad(q.getX(), q.getZ());
                }
            }
        }
        tasks.add(clearInside(S - 2));
        List<Blueprint> queue = startQueue();
        Blueprint bank = BankHall.blueprint(level);
        if (bank != null) queue.add(2, bank); // près de la place, à côté de l'hôtel de ville et de la garde
        town(level, 4, 1, 4, true, queue);
        cemeteryOutside(level, S);
        tasks.add(wallTask());
        // la garde du bourg : un garde de chaque côté des portes, une ronde le long des murs
        tasks.add(l -> {
            ColonyData.Colony c = hall == null ? null : ColonyData.get(l).colony(hall);
            if (c != null) {
                c.garrison = GarrisonService.bourg(l, center, S, gates);
                ColonyData.get(l).markDirty();
            }
            return true;
        });
    }

    /**
     * Si le cimetière n'a pas trouvé de place dans l'enceinte, on le pose hors les murs, au bord de la route qui
     * sort d'une porte (comme les cimetières des villes d'autrefois) : le bourg a toujours ses tombes.
     */
    private void cemeteryOutside(ServerLevel level, int S) {
        for (Blueprint bp : unplaced) {
            if (bp.use != Blueprint.Use.CEMETERY) continue;
            List<Lot> outside = new ArrayList<>();
            for (Direction g : gates) {
                // la parcelle commence après le pied du rempart (S + 2) et s'étend sur 11 blocs le long de la route
                for (int t = S + 10; t <= S + 26; t += 2) {
                    BlockPos c = center.relative(g, t);
                    for (Direction side : new Direction[]{g.getClockWise(), g.getCounterClockWise()}) {
                        BlockPos door = c.relative(side, 2);
                        outside.add(new Lot(door, side.getOpposite(), Math.sqrt(door.distSqr(center))));
                    }
                }
            }
            outside.sort(Comparator.comparingDouble(Lot::dist));
            if (!tryPlace(level, bp, outside, 5, S + 34)) tryPlace(level, bp, outside, 9, S + 34);
        }
        unplaced.clear();
    }

    /** Abat les arbres dans l'enceinte (avant les maisons) : un bourg, pas une forêt. */
    private BuildTask clearInside(int half) {
        int[] x = {-half};
        return level -> {
            for (int n = 0; n < 6 && x[0] <= half; n++, x[0]++) {
                for (int z = -half; z <= half; z++) {
                    int wx = center.getX() + x[0], wz = center.getZ() + z;
                    int g = ground(level, wx, wz);
                    BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(wx, g + 1, wz);
                    for (int y = g + 1; y <= g + 34; y++) {
                        p.setY(y);
                        BlockState st = level.getBlockState(p);
                        if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.is(Blocks.VINE) || st.is(Blocks.BEE_NEST)
                                || st.is(Blocks.MUSHROOM_STEM) || st.is(Blocks.BROWN_MUSHROOM_BLOCK) || st.is(Blocks.RED_MUSHROOM_BLOCK)
                                || (!st.isAir() && st.canBeReplaced() && st.getFluidState().isEmpty())) {
                            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                        }
                    }
                }
            }
            return x[0] > half;
        };
    }

    private List<Blueprint> startQueue() {
        Palette p = palette;
        List<Blueprint> q = new ArrayList<>();
        q.add(Buildings.townHall(p, random, false));
        q.add(Buildings.workshop(p, random, JobType.GUARD));
        q.add(Buildings.tavern(p, random));
        // deux vraies échoppes sur la place : chaque marchand a sa boutique, son comptoir et son stock
        q.add(Buildings.shop(p, random));
        q.add(Buildings.shop(p, random));
        // la forge, elle aussi avec son comptoir : posée après les maisons, elle ne trouvait plus de place
        q.add(Buildings.workshop(p, random, JobType.SMITH));
        q.add(Buildings.workshop(p, random, JobType.LUMBERJACK));
        q.add(Buildings.church(p, random, false));
        // le cimetière près de l'église, avant les maisons : posé en dernier, il ne trouvait souvent plus de place
        // dans l'enceinte, et les morts d'avant le jour 1 n'avaient pas de tombes
        q.add(Buildings.cemetery(p, random));
        for (int i = 0; i < 11 + random.nextInt(3); i++) q.add(Buildings.house(p, random));
        q.add(Buildings.workshop(p, random, JobType.COOK));
        return q;
    }

    private BlockState wallStone() {
        int r = random.nextInt(100);
        Block b = r < 42 ? Blocks.COBBLESTONE : r < 68 ? Blocks.MOSSY_COBBLESTONE : r < 80 ? Blocks.STONE_BRICKS
                : r < 91 ? Blocks.CRACKED_STONE_BRICKS : Blocks.MOSSY_STONE_BRICKS;
        return b.defaultBlockState();
    }

    private record WallColumn(int x, int z, int top, boolean outer, Direction out, boolean crenel, boolean gate) {}

    /** Construit l'enceinte colonne par colonne (quelques dizaines par étape), puis les tours et la porte. */
    private BuildTask wallTask() {
        int S = wallHalf();
        int H = 9;
        List<int[]> ring = new ArrayList<>();
        for (int a = -S; a <= S; a++) {
            ring.add(new int[]{a, -S, 2});
            ring.add(new int[]{a, S, 3});
        }
        for (int a = -S + 1; a <= S - 1; a++) {
            ring.add(new int[]{-S, a, 1});
            ring.add(new int[]{S, a, 0});
        }
        int[] i = {0};
        int[] stage = {0};
        return level -> {
            if (stage[0] == 0) {
                int end = Math.min(ring.size(), i[0] + 40);
                for (; i[0] < end; i[0]++) {
                    int[] r = ring.get(i[0]);
                    Direction out = switch (r[2]) {
                        case 0 -> Direction.EAST;
                        case 1 -> Direction.WEST;
                        case 2 -> Direction.NORTH;
                        default -> Direction.SOUTH;
                    };
                    int along = (out.getAxis() == Direction.Axis.X) ? r[1] : r[0];
                    boolean gate = gates.contains(out) && Math.abs(along) <= 1;
                    // trois épaisseurs : extérieure (créneaux), milieu, intérieure
                    for (int t = -1; t <= 1; t++) {
                        int x = center.getX() + r[0] + out.getStepX() * t, z = center.getZ() + r[1] + out.getStepZ() * t;
                        column(level, x, z, H, t == 1, out, along % 2 == 0, gate);
                    }
                }
                if (i[0] < ring.size()) return false;
                stage[0] = 1;
                return false;
            }
            for (int cx : new int[]{-S, S}) for (int cz : new int[]{-S, S}) tower(level, center.getX() + cx, center.getZ() + cz, 3, H + 5);
            for (Direction gateDir : gates) {
                BlockPos gateMid = center.relative(gateDir, S);
                for (int s : new int[]{-4, 4}) {
                    BlockPos g = gateMid.relative(gateDir.getClockWise(), s);
                    tower(level, g.getX(), g.getZ(), 2, H + 4);
                }
                gate(level, gateMid, H, gateDir);
            }
            return true;
        };
    }

    private void column(ServerLevel level, int x, int z, int H, boolean outer, Direction out, boolean crenel, boolean gate) {
        int g = ground(level, x, z);
        int top = g + H;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, g - 2, z);
        for (int y = g - 2; y <= top + 4; y++) {
            p.setY(y);
            BlockState here = level.getBlockState(p);
            if (y <= top) {
                if (gate && y >= g + 1 && y <= g + 5) {
                    level.setBlock(p, y == g + 5 ? Blocks.IRON_BARS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
                } else if (gate && y == g) {
                    level.setBlock(p, Blocks.COBBLESTONE.defaultBlockState(), 2);
                } else {
                    level.setBlock(p, wallStone(), 2);
                }
            } else if (y == top + 1 && outer && crenel && !gate) {
                level.setBlock(p, wallStone(), 2);
            } else if (here.is(BlockTags.LEAVES) || here.is(BlockTags.LOGS) || (!here.isAir() && here.canBeReplaced())) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        // lierre sur la face extérieure, par endroits
        if (outer && !gate && random.nextInt(9) == 0) {
            int len = 2 + random.nextInt(5);
            BlockState vine = Blocks.VINE.defaultBlockState().setValue(net.minecraft.world.level.block.VineBlock.getPropertyForFace(out.getOpposite()), true);
            for (int k = 0; k < len; k++) {
                BlockPos v = new BlockPos(x + out.getStepX(), top - k, z + out.getStepZ());
                if (level.getBlockState(v).isAir()) level.setBlock(v, vine, 2);
            }
        }
    }

    /** Tour carrée creuse (rayon r), créneaux, lanterne d'âme, toiles d'araignée dans les coins. */
    private void tower(ServerLevel level, int cx, int cz, int r, int H) {
        int g = Integer.MAX_VALUE;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) g = Math.min(g, ground(level, cx + x, cz + z));
        int top = g + H;
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                boolean edge = Math.abs(x) == r || Math.abs(z) == r;
                int gg = ground(level, cx + x, cz + z);
                for (int y = Math.min(gg, g) - 2; y <= top + 1; y++) {
                    BlockPos p = new BlockPos(cx + x, y, cz + z);
                    if (y <= g || y == top || (edge && y < top)) level.setBlock(p, wallStone(), 2);
                    else if (y == top + 1 && edge && (x + z) % 2 == 0) level.setBlock(p, wallStone(), 2);
                    else if (y < top) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                    else if (y == top + 1) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                }
                if (edge && (x == 0 || z == 0) && Math.abs(x) + Math.abs(z) == r) {
                    // meurtrières
                    level.setBlock(new BlockPos(cx + x, g + H / 2, cz + z), Blocks.AIR.defaultBlockState(), 2);
                    level.setBlock(new BlockPos(cx + x, g + H / 2 + 1, cz + z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        for (int[] c : new int[][]{{-r + 1, -r + 1}, {r - 1, r - 1}}) {
            level.setBlock(new BlockPos(cx + c[0], top - 1, cz + c[1]), Blocks.COBWEB.defaultBlockState(), 2);
        }
        level.setBlock(new BlockPos(cx, top + 1, cz), Blocks.SOUL_LANTERN.defaultBlockState(), 3);
    }

    /** Porte : ouverture sous la herse, échelles vers le chemin de ronde côté ville. */
    private void gate(ServerLevel level, BlockPos mid, int H, Direction gateDir) {
        Direction in = gateDir.getOpposite();
        for (int s : new int[]{-2, 2}) {
            // contre la face intérieure des tours de la porte (à deux blocs, l'échelle partait du toit de la tour, dans le vide)
            BlockPos base = mid.relative(gateDir.getClockWise(), s).relative(in, 3);
            int g = center.getY();
            BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(net.minecraft.world.level.block.LadderBlock.FACING, in);
            for (int y = g + 1; y <= g + H + 4; y++) {
                BlockPos lp = new BlockPos(base.getX(), y, base.getZ());
                if (level.getBlockState(lp).isAir()) level.setBlock(lp, ladder, 2);
            }
        }
        BlockPos torchOut = mid.relative(gateDir, 2);
        int g = ground(level, torchOut.getX(), torchOut.getZ());
        for (int s : new int[]{-2, 2}) {
            BlockPos l = torchOut.relative(gateDir.getClockWise(), s).atY(g + 1);
            if (level.getBlockState(l).isAir()) {
                level.setBlock(l, palette.fence(), 3);
                level.setBlock(l.above(), Blocks.SOUL_LANTERN.defaultBlockState(), 3);
            }
        }
    }

    // ================= villes importées (schématiques) =================

    /** Schématiques déjà posées dont les lits accueillent des habitants. */
    final List<SchematicPlacer> schematicHomes = new ArrayList<>();

    /**
     * Ville faite à la main : posée à l'identique au niveau du terrain, puis un hôtel de ville dans une rue près
     * du centre, des habitants dans les lits, le prévôt et les maîtres des guildes.
     */
    private void schematicCity(ServerLevel level) {
        Templates.Piece piece = Templates.piece(site.template);
        Schematic s = piece == null ? null : Schematic.get(piece.file(), level.holderLookup(net.minecraft.core.registries.Registries.BLOCK));
        if (s == null) {
            site.template = null; // fichier manquant : le mod construit le lieu lui-même
            byKind(level);
            return;
        }
        int gy = s.groundLevel(piece.x0(), piece.z0(), piece.x1(), piece.z1());
        // sol de référence : médiane du terrain sur l'emprise
        List<Integer> hs = new ArrayList<>();
        for (int x = 0; x < piece.width(); x += 8) for (int z = 0; z < piece.length(); z += 8) {
            hs.add(ground(level, center.getX() - piece.width() / 2 + x, center.getZ() - piece.length() / 2 + z));
        }
        hs.sort(Integer::compareTo);
        int g = hs.isEmpty() ? center.getY() : hs.get(hs.size() / 2);
        BlockPos origin = new BlockPos(center.getX() - piece.width() / 2, g - gy, center.getZ() - piece.length() / 2);
        int rx0 = origin.getX(), rz0 = origin.getZ(), rx1 = origin.getX() + piece.width() - 1, rz1 = origin.getZ() + piece.length() - 1;
        templateArea = new int[]{rx0, rz0, rx1, rz1};
        // les deux guildes et la banque, chacune sur son terrain
        List<net.minecraft.world.level.levelgen.structure.BoundingBox> plots = new ArrayList<>();
        List<BuildTask> guilds = new ArrayList<>();
        List<Templates.Plot> halls = new ArrayList<>(Templates.guildPlots(piece.id()));
        Templates.Plot bank = Templates.bankPlot(piece.id());
        Blueprint bankHall = bank == null ? null : BankHall.blueprint(level);
        if (bankHall != null) halls.add(bank);
        for (Templates.Plot plot : halls) {
            Blueprint bp = plot == bank ? bankHall : plot.merchants() ? GuildHalls.merchants() : GuildHalls.adventurers();
            Rotation rot = Blueprint.rotationFor(plot.front());
            BlockPos far = Blueprint.rotate(new BlockPos(bp.w - 1, 0, bp.d - 1), rot);
            BlockPos corner = new BlockPos(origin.getX() + plot.x(), g, origin.getZ() + plot.z());
            BlockPos o = corner.offset(-Math.min(0, far.getX()), 0, -Math.min(0, far.getZ()));
            plots.add(new net.minecraft.world.level.levelgen.structure.BoundingBox(corner.getX() - 2, g - 1, corner.getZ() - 2,
                    corner.getX() + Math.abs(far.getX()) + 2, g + 30, corner.getZ() + Math.abs(far.getZ()) + 2));
            guilds.add(new Placer(bp, o, rot, p -> {
                placed.add(p);
                onPlaced(level, p);
            }));
        }
        tasks.add(new SchematicPlacer(s, origin, Rotation.NONE, piece.x0(), piece.z0(), piece.x1(), piece.z1(), schematicHomes::add)
                .flowerBeds(site.kind != SiteKind.ABBAYE && site.kind != SiteKind.CHATEAU));
        tasks.add(blending(rx0, rz0, rx1, rz1, g, 18));
        tasks.add(l0 -> {
            SchematicPlacer pl = schematicHomes.get(schematicHomes.size() - 1);
            BlockPos market = Templates.RING_CITY.equals(piece.id())
                    ? new BlockPos(origin.getX() + Templates.RING_CITY_MARKET[0], g, origin.getZ() + Templates.RING_CITY_MARKET[1]) : null;
            // l'hôtel de ville donne sur la place du marché, entre la porte du nord et la fontaine
            hall = market != null && level.getBlockState(market.offset(0, 1, -9)).isAir() ? market.offset(0, 1, -9) : findHallSpot(level, g);
            if (hall != null) {
                level.setBlock(hall, Reg.TOWN_HALL.get().defaultBlockState(), 3);
                ColonyData data = ColonyData.get(level);
                ColonyData.Colony c = data.addTownHall(hall, null);
                c.npcOwned = true;
                c.founded = true;
                c.name = site.name;
                c.siteId = site.id;
                data.setRadius(c, site.radius() + 8);
                if (market != null) {
                    int w = Templates.RING_CITY_MARKET_HALF[0], l = Templates.RING_CITY_MARKET_HALF[1];
                    c.market = new net.minecraft.world.level.levelgen.structure.BoundingBox(market.getX() - w, g - 4, market.getZ() - l, market.getX() + w, g + 12, market.getZ() + l);
                }
                int[] cp = s.centrePiece;
                int[] own = Templates.sanctuary(piece.id());
                if (own != null) cp = new int[]{own[0] - piece.x0(), own[1] - piece.z0(), own[2] - piece.x0(), own[3] - piece.z0()};
                if (cp != null) {
                    c.cathedral = new net.minecraft.world.level.levelgen.structure.BoundingBox(origin.getX() + cp[0], g - 4, origin.getZ() + cp[1],
                            origin.getX() + cp[2] - 1, g + s.h, origin.getZ() + cp[3] - 1);
                }
                TownStalls.build(level, pl, hall, market, palette, site.kind, plots, p -> placed.add(p));
            }
            return true;
        });
        tasks.addAll(guilds);
        if (site.country != null) tasks.add(l -> {
            quay(l, rx0 - 5, rz0 - 5, rx1 + 5, rz1 + 5);
            return true;
        });
        if (site.country != null) {
            int[] row = {rx0 - 40}; // les pentes de raccord aussi
            tasks.add(l -> {
                snow(l, rx0 - 40, rz0 - 40, rx1 + 40, rz1 + 40, row[0], row[0] + 7);
                row[0] += 8;
                return row[0] > rx1 + 40;
            });
        }
        if (Templates.RING_CITY.equals(piece.id())) {
            // ville du pape : la caserne (cour sur l'avenue de l'est), puis la garde (portes, rondes, recrues)
            BlockPos bo = new BlockPos(origin.getX() + Templates.RING_CITY_BARRACKS[0], g, origin.getZ() + Templates.RING_CITY_BARRACKS[1]);
            tasks.add(new Placer(Buildings.caserne(random), bo, Rotation.NONE, p -> {
                placed.add(p);
                onPlaced(level, p);
            }));
            BlockPos mid = new BlockPos(center.getX(), g, center.getZ());
            tasks.add(l -> {
                ColonyData.Colony c = hall == null ? null : ColonyData.get(l).colony(hall);
                if (c != null) {
                    c.garrison = GarrisonService.ringCity(l, mid, bo);
                    ColonyData.get(l).markDirty();
                }
                return true;
            });
        }
    }

    // ================= terrassement =================

    /** Met chaque colonne du rectangle à la hauteur {@code y} (remblai de terre ou déblai), herbe en surface. */
    void levelRect(ServerLevel level, int x0, int z0, int x1, int z1, int y) {
        worked(x0, z0, x1, z1);
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) setColumn(level, x, z, y);
    }

    /**
     * Raccorde un rectangle mis à la hauteur {@code y} au terrain naturel : sur {@code margin} blocs autour, la
     * hauteur passe doucement de {@code y} à celle du terrain (plus de falaises ni de socles qui flottent).
     */
    void blendAround(ServerLevel level, int x0, int z0, int x1, int z1, int y, int margin) {
        BuildTask t = blending(x0, z0, x1, z1, y, margin);
        while (!t.step(level)) { }
    }

    /** Le même raccord, par petites étapes (deux rangées à la fois) : fait d'un coup, il gelait la partie autour d'une ville. */
    private BuildTask blending(int x0, int z0, int x1, int z1, int y, int margin) {
        int reach = margin * 2;
        int[] at = {x0 - reach, x0 - reach - 6};
        return level -> {
            if (at[0] == x0 - reach) worked(x0 - reach, z0 - reach, x1 + reach, z1 + reach);
            if (at[0] <= x1 + reach) {
                blendRows(level, at[0], Math.min(x1 + reach, at[0] + 1), x0, z0, x1, z1, y, margin);
                at[0] += 2;
                return false;
            }
            clearMushrooms(level, at[1], z0 - reach - 6, Math.min(x1 + reach + 6, at[1] + 3), z1 + reach + 6);
            at[1] += 4;
            return at[1] > x1 + reach + 6;
        };
    }

    private void blendRows(ServerLevel level, int from, int to, int x0, int z0, int x1, int z1, int y, int margin) {
        int reach = margin * 2;
        for (int x = from; x <= to; x++) {
            for (int z = z0 - reach; z <= z1 + reach; z++) {
                int dx = x < x0 ? x0 - x : x > x1 ? x - x1 : 0;
                int dz = z < z0 ? z0 - z : z > z1 ? z - z1 : 0;
                if (dx == 0 && dz == 0) continue;
                // distance arrondie (coins en courbe) et un peu irrégulière (pas de lignes droites)
                double d = Math.hypot(dx, dz) + wobble(x, z) * 2.5;
                int natural = ground(level, x, z);
                // plus la différence de hauteur est grande, plus la pente est longue (au plus deux fois la marge)
                double m = Math.min(reach, Math.max(margin * 0.6, Math.abs(natural - y) * 2.2));
                if (d >= m + 1) continue;
                if (!level.getFluidState(new BlockPos(x, natural, z)).isEmpty() && natural < y) {
                    // l'eau voisine : on ne la remblaie qu'au bord immédiat
                    if (d > 3) continue;
                }
                double t = Math.max(0, d) / (m + 1);
                double s = t * t * (3 - 2 * t);
                int target = (int) Math.round(y + (natural - y) * s);
                if (target != natural) setColumn(level, x, z, target);
            }
        }
    }

    /** Champignons géants dont le pied a été coupé par le terrassement : on les enlève (sinon ils flottent). */
    private void clearMushrooms(ServerLevel level, int x0, int z0, int x1, int z1) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                for (int y = top; y > top - 36; y--) {
                    BlockState st = level.getBlockState(p.set(x, y, z));
                    if (st.is(Blocks.MUSHROOM_STEM) || st.is(Blocks.BROWN_MUSHROOM_BLOCK) || st.is(Blocks.RED_MUSHROOM_BLOCK)) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
    }

    /** Bruit doux entre -1 et 1 (deux ondes croisées), pour casser les lignes droites du terrassement. */
    private static double wobble(int x, int z) {
        return 0.6 * Math.sin(x * 0.21 + z * 0.07) * Math.cos(z * 0.17 - x * 0.05) + 0.4 * Math.sin((x + z) * 0.11 + 1.3);
    }

    /** Une colonne à la hauteur {@code y} : terre dessous, même surface qu'avant (herbe, sable, neige…). */
    private void setColumn(ServerLevel level, int x, int z, int y) {
        int g = ground(level, x, z);
        BlockPos top = new BlockPos(x, g, z);
        BlockState surface = level.getBlockState(top);
        BlockState skin = surface.is(Blocks.SAND) || surface.is(Blocks.RED_SAND) || surface.is(Blocks.PODZOL) || surface.is(Blocks.MYCELIUM)
                || surface.is(Blocks.SNOW_BLOCK) || surface.is(Blocks.MOSS_BLOCK) || surface.is(Blocks.COARSE_DIRT)
                ? surface : Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState fill = surface.is(Blocks.SAND) ? Blocks.SANDSTONE.defaultBlockState() : Blocks.DIRT.defaultBlockState();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, 0, z);
        if (g < y) {
            for (int k = g; k < y; k++) level.setBlock(p.setY(k), fill, 2);
        } else if (g > y) {
            for (int k = g; k > y; k--) level.setBlock(p.setY(k), Blocks.AIR.defaultBlockState(), 2);
        }
        // arbres et plantes au-dessus : dégagés
        for (int k = y + 1; k <= Math.max(g, y) + 14; k++) {
            BlockState st = level.getBlockState(p.setY(k));
            if (st.isAir()) continue;
            if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || (st.canBeReplaced() && st.getFluidState().isEmpty())) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        level.setBlock(p.setY(y), skin, 2);
    }

    /**
     * Une rue à ciel ouvert près du centre, pour l'hôtel de ville. D'abord de plain-pied avec la ville ({@code g}) : au
     * centre de la ville du pape, la première place « à ciel ouvert » est un toit de la cathédrale, et les habitants
     * vivaient tous là-haut, autour de leur mairie.
     */
    @javax.annotation.Nullable
    private BlockPos findHallSpot(ServerLevel level, int g) {
        BlockPos street = findHallSpot(level, g + 1, 3, 100);
        return street != null ? street : findHallSpot(level, center.getY(), 24, 60);
    }

    /** Une ville au bord de l'eau : la terre à nu face à l'eau devient un quai de pierre. */
    private static void quay(ServerLevel level, int x0, int z0, int x1, int z1) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    int sea = level.getHeight(Heightmap.Types.WORLD_SURFACE, nx, nz) - 1;
                    if (sea >= top || !level.getFluidState(p.set(nx, sea, nz)).is(net.minecraft.tags.FluidTags.WATER)) continue;
                    for (int y = top - 1; y >= sea - 3; y--) {
                        if (!level.getBlockState(p.set(x, y, z)).is(BlockTags.DIRT)) continue;
                        int mix = Math.floorMod(x * 7 + y * 13 + z * 5, 9);
                        level.setBlock(p, (mix == 0 ? Blocks.MOSSY_STONE_BRICKS : mix == 4 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS).defaultBlockState(), 2 | 16);
                    }
                }
            }
        }
    }

    /** Dans un pays enneigé, la neige couvre aussi la ville qu'on vient de bâtir (toits, prés et arbres ; pas les rues). */
    private static void snow(ServerLevel level, int x0, int z0, int x1, int z1, int from, int to) {
        for (int x = from; x <= Math.min(x1, to); x++) {
            for (int z = z0; z <= z1; z++) {
                BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
                if (!level.getBiome(p).value().coldEnoughToSnow(p)) continue;
                BlockState at = level.getBlockState(p), below = level.getBlockState(p.below());
                if (below.is(Blocks.DIRT_PATH) || below.is(Blocks.GRAVEL) || below.is(BlockTags.STONE_BRICKS) || below.is(Blocks.COBBLESTONE)
                        || below.is(BlockTags.BASE_STONE_OVERWORLD) && x >= x0 + 40 && x <= x1 - 40 && z >= z0 + 40 && z <= z1 - 40) continue;
                // herbes et fleurs disparaissent sous la neige ; ni culture, ni tapis, ni lanterne
                if (!at.isAir() && !(at.canBeReplaced() && at.getFluidState().isEmpty()) && !at.is(BlockTags.FLOWERS)) continue;
                if (at.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock) level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 2 | 16);
                BlockState snow = Blocks.SNOW.defaultBlockState();
                if (!snow.canSurvive(level, p)) continue;
                level.setBlock(p, snow, 2 | 16);
                if (below.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY)) {
                    level.setBlock(p.below(), below.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY, true), 2 | 16);
                }
            }
        }
    }

    @javax.annotation.Nullable
    private BlockPos findHallSpot(ServerLevel level, int height, int tolerance, int reach) {
        int cx = center.getX(), cz = center.getZ();
        for (int r = 0; r < reach; r += 2) {
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = cx + dx, z = cz + dz;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockPos at = new BlockPos(x, y, z);
                    BlockState below = level.getBlockState(at.below());
                    if (!below.isSolidRender(level, at.below()) || !level.getFluidState(at.below()).isEmpty()) continue;
                    if (!level.getBlockState(at).isAir() || !level.getBlockState(at.above()).isAir()) continue;
                    if (Math.abs(y - height) > tolerance) continue;
                    return at;
                }
            }
        }
        return null;
    }

    /** Lits (tête) d'une schématique posée, en coordonnées du monde. */
    static List<BlockPos> beds(SchematicPlacer pl, int max) {
        List<BlockPos> out = new ArrayList<>();
        Schematic s = pl.schematic();
        for (int y = 0; y < s.h && out.size() < max; y++) {
            for (int z = pl.z0(); z < pl.z1() && out.size() < max; z++) {
                for (int x = pl.x0(); x < pl.x1() && out.size() < max; x++) {
                    BlockState st = s.get(x, y, z);
                    if (st.getBlock() instanceof net.minecraft.world.level.block.BedBlock
                            && st.getValue(net.minecraft.world.level.block.BedBlock.PART) == net.minecraft.world.level.block.state.properties.BedPart.HEAD) {
                        out.add(pl.world(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    /** Point d'apparition : un coin de la place, à côté du puits. */
    @javax.annotation.Nullable
    public BlockPos spawnPoint(ServerLevel level) {
        if (center == null) return null;
        BlockPos p = center.offset(3, 0, 3);
        return new BlockPos(p.getX(), ground(level, p.getX(), p.getZ()) + 1, p.getZ());
    }

    // ---- files de bâtiments (ordre = priorité, les premiers sont près de la place) ----

    private List<Blueprint> villageQueue() {
        Palette p = palette;
        List<Blueprint> q = new ArrayList<>();
        q.add(Buildings.townHall(p, random, false));
        q.add(Buildings.workshop(p, random, JobType.LUMBERJACK));
        List<JobType> extra = new ArrayList<>(List.of(JobType.MINER, JobType.SMITH, JobType.COOK));
        for (int i = 0; i < 1 + random.nextInt(2); i++) q.add(Buildings.workshop(p, random, extra.remove(random.nextInt(extra.size()))));
        q.add(Buildings.shop(p, random)); // l'échoppe du village
        q.add(Buildings.workshop(p, random, JobType.GUARD));
        if (random.nextInt(10) < 4) q.add(Buildings.church(p, random, false));
        if (random.nextInt(10) < 3) q.add(Buildings.tavern(p, random));
        for (int i = 0; i < 5 + random.nextInt(4); i++) q.add(Buildings.house(p, random));
        q.add(Buildings.cemetery(p, random));
        return q;
    }

    private List<Blueprint> cityQueue() {
        Palette p = palette;
        List<Blueprint> q = new ArrayList<>();
        q.add(Buildings.townHall(p, random, true));
        q.add(GuildHalls.merchants());
        q.add(GuildHalls.adventurers());
        q.add(Buildings.church(p, random, false));
        q.add(Buildings.tavern(p, random));
        for (int i = 0; i < 3; i++) q.add(Buildings.shop(p, random)); // la rue des marchands, autour de la place
        for (JobType j : new JobType[]{JobType.SMITH, JobType.COOK, JobType.COOK,
                JobType.LUMBERJACK, JobType.MINER, JobType.BUILDER, JobType.BREEDER, JobType.HEALER}) {
            q.add(Buildings.workshop(p, random, j));
        }
        q.add(Buildings.dormitory(p, random, 4, Blocks.RED_BED, JobType.GUARD));
        for (int i = 0; i < 14 + random.nextInt(6); i++) q.add(Buildings.house(p, random));
        q.add(Buildings.cemetery(p, random));
        return q;
    }

    private List<Blueprint> portQueue() {
        Palette p = palette;
        List<Blueprint> q = new ArrayList<>();
        q.add(Buildings.townHall(p, random, false));
        q.add(Buildings.tavern(p, random));
        q.add(Buildings.workshop(p, random, JobType.COOK));
        q.add(Buildings.workshop(p, random, JobType.COOK));
        q.add(Buildings.shop(p, random)); // l'échoppe du port : ce que débarquent les caravanes
        q.add(Buildings.workshop(p, random, JobType.LUMBERJACK));
        q.add(Buildings.workshop(p, random, JobType.GUARD));
        q.add(Buildings.workshop(p, random, JobType.HEALER)); // la peste arrive par la mer
        for (int i = 0; i < 5 + random.nextInt(3); i++) q.add(Buildings.house(p, random));
        q.add(Buildings.cemetery(p, random));
        return q;
    }

    private List<Blueprint> mineQueue() {
        Palette p = palette;
        List<Blueprint> q = new ArrayList<>();
        q.add(Buildings.townHall(p, random, false));
        q.add(Buildings.mineEntrance(p, random));
        q.add(Buildings.workshop(p, random, JobType.MINER));
        q.add(Buildings.workshop(p, random, JobType.MINER));
        q.add(Buildings.workshop(p, random, JobType.SMITH));
        q.add(Buildings.workshop(p, random, JobType.COOK));
        q.add(Buildings.shop(p, random)); // le comptoir de la mine : vivres et outils contre le minerai
        for (int i = 0; i < 3 + random.nextInt(2); i++) q.add(Buildings.house(p, random));
        return q;
    }

    private List<Blueprint> abbeyQueue() {
        Palette p = palette;
        List<Blueprint> q = new ArrayList<>();
        q.add(Buildings.church(p, random, true));
        q.add(Buildings.cloister(p, random));
        q.add(Buildings.dormitory(p, random, 5, Blocks.WHITE_BED, JobType.FARMER));
        q.add(Buildings.workshop(p, random, JobType.COOK));
        q.add(Buildings.workshop(p, random, JobType.HEALER)); // l'infirmerie des moines
        q.add(Buildings.cemetery(p, random));
        for (int i = 0; i < 3; i++) q.add(Buildings.farm(p, random));
        return q;
    }

    // ---- disposition en rues ----

    private record Road(BlockPos start, Direction dir, int length, int half, boolean main) {}

    private record Lot(BlockPos door, Direction facing, double dist) {}

    private void town(ServerLevel level, int plaza, int roadHalf, int roadCount, boolean cross, List<Blueprint> queue) {
        int R = site.radius();
        // place
        for (int x = -plaza; x <= plaza; x++) for (int z = -plaza; z <= plaza; z++) markRoad(center.getX() + x, center.getZ() + z);
        // rues principales
        List<Direction> dirs = RoadNetwork.streetOrder(site);
        if (site.kind != SiteKind.BOURG) levelPlaza(level, plaza + 1); // le bourg est déjà mis à niveau
        List<Road> roadList = new ArrayList<>();
        BlockPos dockStart = null;
        for (int i = 0; i < Math.min(4, roadCount); i++) {
            Direction d = dirs.get(i);
            BlockPos start = center.relative(d, plaza + 1);
            int len = 0, wetRun = 0, before = center.getY();
            for (int t = 0; t < R - plaza; t++) {
                BlockPos c = start.relative(d, t);
                if (wet(level, c.getX(), c.getZ())) {
                    if (d == site.sea) {
                        dockStart = c;
                        break;
                    }
                    if (++wetRun > 4) break;
                } else wetRun = 0;
                int h = ground(level, c.getX(), c.getZ());
                if (site.kind != SiteKind.BOURG && t > 0 && Math.abs(h - before) > CLIFF) break;
                before = h;
                len = t + 1;
            }
            Road road = new Road(start, d, len, roadHalf, true);
            roadList.add(road);
            paintRoad(road);
            if (site.kind != SiteKind.BOURG) gradeRoad(level, road, center.getY());
            if (cross) {
                for (int at : new int[]{22, 44}) {
                    if (at >= len) continue;
                    BlockPos mid = start.relative(d, at);
                    for (Direction side : new Direction[]{d.getClockWise(), d.getCounterClockWise()}) {
                        Road c = new Road(mid.relative(side, roadHalf + 1), side, 26, roadHalf, false);
                        roadList.add(c);
                        paintRoad(c);
                        if (site.kind != SiteKind.BOURG) gradeRoad(level, c, ground(level, mid.getX(), mid.getZ()));
                    }
                }
            }
        }
        // parcelles candidates, des plus proches aux plus lointaines
        List<Lot> lots = new ArrayList<>();
        for (Road road : roadList) {
            for (int t = 1; t < road.length; t += 2) {
                BlockPos c = road.start.relative(road.dir, t);
                for (Direction side : new Direction[]{road.dir.getClockWise(), road.dir.getCounterClockWise()}) {
                    BlockPos door = c.relative(side, road.half + 1);
                    lots.add(new Lot(door, side.getOpposite(), Math.sqrt(door.distSqr(center))));
                }
            }
        }
        // façades de la place
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int o = -plaza + 2; o <= plaza - 2; o += 2) {
                BlockPos door = center.relative(d, plaza + 1).relative(d.getClockWise(), o);
                lots.add(new Lot(door, d.getOpposite(), Math.sqrt(door.distSqr(center)) - 3));
            }
        }
        lots.sort(Comparator.comparingDouble(Lot::dist));

        // puits sur la place (les échoppes sont les vraies, dans la file)
        Blueprint well = Buildings.well(palette);
        schedule(level, well, center.offset(-2, 0, -2), Rotation.NONE, ground(level, center.getX(), center.getZ()));
        boolean first = true;
        unplaced.clear();
        for (Blueprint bp : queue) {
            boolean ok = tryPlace(level, bp, lots, first ? 7 : slopeLimit(bp), R);
            if (!ok && first) ok = tryPlace(level, bp, lots, 30, R + 20);
            // le cimetière accepte une pente un peu plus forte plutôt que de manquer à la ville
            if (!ok && bp.use == Blueprint.Use.CEMETERY) ok = tryPlace(level, bp, lots, slopeLimit(bp) + 3, R);
            if (!ok) unplaced.add(bp);
            first = false;
        }
        if (dockStart != null) {
            Blueprint dock = Buildings.dock(palette, random);
            Rotation rot = Blueprint.rotationFor(site.sea.getOpposite());
            BlockPos origin = dockStart.subtract(Blueprint.rotate(new BlockPos(dock.doorX, 0, 0), rot));
            schedule(level, dock, origin, rot, level.getSeaLevel());
        }
        tasks.add(lampTask());
    }

    /** Une marche plus haute que ceci d'un bloc à l'autre arrête une rue. */
    private static final int CLIFF = 7;

    /** La place d'un village à la hauteur de son centre : ni bosse ni trou autour du puits. */
    private void levelPlaza(ServerLevel level, int half) {
        for (int x = -half; x <= half; x++) for (int z = -half; z <= half; z++) {
            int wx = center.getX() + x, wz = center.getZ() + z;
            if (!wet(level, wx, wz)) setColumn(level, wx, wz, center.getY());
        }
    }

    /** Une rue en pente douce depuis la hauteur {@code from} : les trous et grottes ouvertes sont comblés, les bosses rabotées. */
    private void gradeRoad(ServerLevel level, Road road, int from) {
        if (road.length < 2) return;
        int[] g = new int[road.length + 1], floor = new int[road.length + 1];
        g[0] = from;
        floor[0] = RoadProfile.NONE;
        for (int t = 0; t < road.length; t++) {
            BlockPos c = road.start.relative(road.dir, t);
            boolean w = wet(level, c.getX(), c.getZ());
            g[t + 1] = ground(level, c.getX(), c.getZ());
            floor[t + 1] = w ? g[t + 1] : RoadProfile.NONE;
        }
        int[] y = RoadProfile.smooth(g, floor);
        for (int t = 0; t < road.length; t++) {
            BlockPos c = road.start.relative(road.dir, t);
            for (int w = -road.half - 1; w <= road.half + 1; w++) {
                BlockPos p = c.relative(road.dir.getClockWise(), w);
                if (!wet(level, p.getX(), p.getZ())) setColumn(level, p.getX(), p.getZ(), y[t + 1]);
            }
        }
    }

    private int slopeLimit(Blueprint bp) {
        int extra = site.kind == SiteKind.MINE ? 2 : 0;
        return extra + switch (bp.use) {
            case FARM, CEMETERY -> 3;
            case CHURCH, GUILD_MERCHANT, GUILD_ADVENTURER, HALL, TAVERN -> 5;
            case MINE -> 12;
            default -> 4;
        };
    }

    /** Écart entre deux boutiques d'une même ville : des échoppes, mais pas partout. */
    private static final int SHOP_GAP = 11;
    private final List<BlockPos> shops = new ArrayList<>();

    private boolean shopNear(BlockPos at) {
        for (BlockPos s : shops) if (Math.hypot(s.getX() - at.getX(), s.getZ() - at.getZ()) < SHOP_GAP) return true;
        return false;
    }

    private boolean tryPlace(ServerLevel level, Blueprint bp, List<Lot> lots, int slope, int R) {
        for (Lot lot : lots) {
            Rotation rot = Blueprint.rotationFor(lot.facing);
            // la case devant la porte est la case de la parcelle
            BlockPos origin = lot.door.subtract(Blueprint.rotate(new BlockPos(bp.doorX, 0, -1), rot));
            if (Buildings.isShop(bp) && shopNear(origin)) continue;
            int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
            boolean ok = true;
            List<Integer> heights = new ArrayList<>();
            List<Long> cells = new ArrayList<>();
            for (int x = -1; x <= bp.w && ok; x++) {
                for (int z = 0; z <= bp.d && ok; z++) {
                    BlockPos w = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
                    long k = key(w.getX(), w.getZ());
                    if (occupied.contains(k) || roads.contains(k)) {
                        ok = false;
                        break;
                    }
                    double dx = w.getX() - center.getX(), dz = w.getZ() - center.getZ();
                    if (dx * dx + dz * dz > (double) (R + 6) * (R + 6)) {
                        ok = false;
                        break;
                    }
                    cells.add(k);
                    if (x >= 0 && x < bp.w && z < bp.d) {
                        if (bp.use != Blueprint.Use.DOCK && wet(level, w.getX(), w.getZ())) {
                            ok = false;
                            break;
                        }
                        int h = ground(level, w.getX(), w.getZ());
                        heights.add(h);
                        min = Math.min(min, h);
                        max = Math.max(max, h);
                    }
                }
            }
            if (!ok || heights.isEmpty() || max - min > slope) continue;
            occupied.addAll(cells);
            heights.sort(Integer::compareTo);
            int floor = heights.get(heights.size() / 2);
            if (bp.use == Blueprint.Use.MINE) floor = heights.get(0);
            markRoad(lot.door.getX(), lot.door.getZ());
            schedule(level, bp, origin, rot, floor);
            if (Buildings.isShop(bp)) shops.add(origin.immutable());
            return true;
        }
        return false;
    }

    private void schedule(ServerLevel level, Blueprint bp, BlockPos origin, Rotation rot, int floorY) {
        BlockPos o = new BlockPos(origin.getX(), floorY, origin.getZ());
        tasks.add(new Placer(bp, o, rot, p -> {
            placed.add(p);
            onPlaced(level, p);
        }));
    }

    /** Juste après la pose : l'hôtel de ville reçoit son rayon pour que les ateliers et le cimetière s'y rattachent. */
    private void onPlaced(ServerLevel level, Placer.Placed p) {
        if (p.blueprint().use == Blueprint.Use.BANK) {
            ColonyData.Colony c = hall == null ? null : ColonyData.get(level).colony(hall);
            for (Blueprint.Marker m : p.blueprint().markers) {
                if (c != null && m.kind() == Blueprint.MarkerKind.ROLE) c.bankDesk = p.world(m.pos());
            }
            ColonyData.get(level).markDirty();
        }
        boolean merchants = p.blueprint().use == Blueprint.Use.GUILD_MERCHANT;
        if (merchants || p.blueprint().use == Blueprint.Use.GUILD_ADVENTURER) {
            // la ville retient où se tient le maître : son successeur y travaillera aussi
            ColonyData.Colony c = hall == null ? null : ColonyData.get(level).colony(hall);
            for (Blueprint.Marker m : p.blueprint().markers) {
                if (c == null || !m.data().endsWith("_master")) continue;
                if (merchants) c.merchantGuild = p.world(m.pos());
                else c.adventurerGuild = p.world(m.pos());
                ColonyData.get(level).markDirty();
            }
        }
        for (var e : p.blueprint().blocks().entrySet()) {
            if (e.getValue().is(Reg.TOWN_HALL.get())) {
                hall = p.world(e.getKey());
                ColonyData data = ColonyData.get(level);
                ColonyData.Colony c = data.addTownHall(hall, null);
                c.npcOwned = true;
                c.founded = true;
                c.name = site.name;
                c.siteId = site.id;
                data.setRadius(c, site.radius() + 8);
            }
        }
        // les ateliers déjà posés avant l'hôtel de ville se rattachent d'eux-mêmes (rayon dynamique)
    }

    private void markRoad(int x, int z) {
        roads.add(key(x, z));
    }

    private void paintRoad(Road road) {
        for (int t = 0; t < road.length; t++) {
            BlockPos c = road.start.relative(road.dir, t);
            for (int w = -road.half; w <= road.half; w++) {
                BlockPos p = c.relative(road.dir.getClockWise(), w);
                markRoad(p.getX(), p.getZ());
            }
            if (road.main && t % 14 == 7) {
                BlockPos lamp = c.relative(road.dir.getClockWise(), road.half);
                lamps.add(new long[]{lamp.getX(), lamp.getZ()});
            }
        }
    }

    /** Pavage des rues et de la place, puis lampadaires. */
    private BuildTask lampTask() {
        List<Long> cells = new ArrayList<>(roads);
        int[] i = {0};
        return level -> {
            int end = Math.min(cells.size(), i[0] + 300);
            for (; i[0] < end; i[0]++) {
                long k = cells.get(i[0]);
                int x = (int) (k >> 32), z = (int) k;
                int y = ground(level, x, z);
                BlockPos p = new BlockPos(x, y, z);
                BlockState s = level.getBlockState(p);
                if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) {
                    // un arbre sur la rue : on le coupe jusqu'au sol
                    while ((s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)) && p.getY() > level.getMinBuildHeight()) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                        p = p.below();
                        s = level.getBlockState(p);
                    }
                    y = p.getY();
                }
                if (!level.getFluidState(p).isEmpty()) {
                    level.setBlock(p, palette.planks(), 2);
                } else if (s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)
                        || s.is(Blocks.SNOW_BLOCK) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.PODZOL)) {
                    Block road = site.kind == SiteKind.BOURG
                            ? switch (random.nextInt(6)) { case 0 -> Blocks.GRAVEL; case 1 -> Blocks.MUD; case 2 -> Blocks.COBBLESTONE; default -> Blocks.COARSE_DIRT; }
                            : random.nextInt(5) == 0 ? palette.pathAlt() : palette.path();
                    level.setBlock(p, road.defaultBlockState(), 2);
                }
                for (int h = 1; h <= 7; h++) {
                    BlockPos a = p.above(h);
                    BlockState as = level.getBlockState(a);
                    if (!as.isAir() && (as.canBeReplaced() || as.is(BlockTags.LEAVES) || as.is(BlockTags.LOGS) || as.is(Blocks.SNOW))) {
                        level.setBlock(a, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
            if (i[0] < cells.size()) return false;
            for (long[] l : lamps) {
                int x = (int) l[0], z = (int) l[1];
                int y = ground(level, x, z);
                BlockPos base = new BlockPos(x, y + 1, z);
                if (!level.getBlockState(base).isAir()) continue;
                level.setBlock(base, palette.fence(), 3);
                level.setBlock(base.above(), palette.fence(), 3);
                level.setBlock(base.above(2), (site.kind == SiteKind.BOURG ? Blocks.SOUL_LANTERN : Blocks.LANTERN).defaultBlockState(), 3);
            }
            return true;
        };
    }

    // ---- château ----

    private void castle(ServerLevel level) {
        Blueprint bp = Buildings.castle(palette, random);
        // la porte regarde la route qui mène au château
        Direction road0 = RoadNetwork.castleFront(WorldPlan.get(level), site);
        Direction front = road0 != null ? road0 : Direction.Plane.HORIZONTAL.getRandomDirection(random);
        Rotation rot = Blueprint.rotationFor(front);
        BlockPos origin = center.subtract(Blueprint.rotate(new BlockPos(bp.w / 2, 0, bp.d / 2), rot));
        List<Integer> hs = new ArrayList<>();
        for (int x = 0; x < bp.w; x += 3) for (int z = 0; z < bp.d; z += 3) {
            BlockPos w = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
            hs.add(ground(level, w.getX(), w.getZ()));
        }
        hs.sort(Integer::compareTo);
        int floor = hs.get(hs.size() / 2);
        for (int x = -1; x <= bp.w; x++) for (int z = -1; z <= bp.d; z++) {
            BlockPos w = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
            occupied.add(key(w.getX(), w.getZ()));
        }
        schedule(level, bp, origin, rot, floor);
        // route depuis la porte, et un hameau le long
        BlockPos gate = origin.offset(Blueprint.rotate(new BlockPos(bp.doorX, 0, -1), rot));
        // la rue du hameau s'arrête au pied d'une falaise
        int street = 0;
        for (int h = floor; street < 40; street++) {
            BlockPos c = gate.relative(front, street);
            int g = ground(level, c.getX(), c.getZ());
            if (street > 3 && Math.abs(g - h) > CLIFF) break;
            h = g;
        }
        Road road = new Road(gate, front, street, 1, true);
        paintRoad(road);
        gradeRoad(level, road, floor);
        List<Lot> lots = new ArrayList<>();
        for (int t = 6; t < street; t += 2) {
            BlockPos c = gate.relative(front, t);
            for (Direction side : new Direction[]{front.getClockWise(), front.getCounterClockWise()}) {
                BlockPos door = c.relative(side, 2);
                lots.add(new Lot(door, side.getOpposite(), t));
            }
        }
        for (Blueprint b : List.of(Buildings.house(palette, random), Buildings.house(palette, random),
                Buildings.farm(palette, random), Buildings.farm(palette, random))) {
            tryPlace(level, b, lots, slopeLimit(b), site.radius() + 40);
        }
        tasks.add(lampTask());
    }

    // ---- ruines, donjons ----

    private void ruins(ServerLevel level) {
        int n = 2 + random.nextInt(3);
        List<Lot> lots = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            int dx = random.nextInt(site.radius() * 2) - site.radius(), dz = random.nextInt(site.radius() * 2) - site.radius();
            lots.add(new Lot(center.offset(dx, 0, dz), Direction.Plane.HORIZONTAL.getRandomDirection(random), i));
        }
        for (int i = 0; i < n; i++) {
            Blueprint src = switch (random.nextInt(4)) {
                case 0 -> Buildings.church(palette, random, false);
                case 1 -> Buildings.townHall(palette, random, false);
                default -> Buildings.house(palette, random);
            };
            tryPlace(level, Buildings.ruin(src, random), lots, 8, site.radius() + 10);
        }
        tasks.add(level2 -> {
            for (Placer.Placed p : placed) {
                BlockPos chest = p.world(new BlockPos(1, 1, p.blueprint().d - 2));
                DungeonGenerator.chest(level2, chest, BuiltInLootTables.SIMPLE_DUNGEON, random);
            }
            if (!placed.isEmpty() && random.nextInt(2) == 0) {
                Placer.Placed p = placed.get(0);
                BlockPos sp = p.world(new BlockPos(p.blueprint().w / 2, 1, p.blueprint().d / 2));
                level2.setBlock(sp, Blocks.SPAWNER.defaultBlockState(), 2);
                if (level2.getBlockEntity(sp) instanceof SpawnerBlockEntity s) {
                    s.setEntityId(random.nextBoolean() ? net.minecraft.world.entity.EntityType.ZOMBIE
                            : net.minecraft.world.entity.EntityType.SKELETON, random);
                }
            }
            return true;
        });
    }

    private void dungeon(ServerLevel level) {
        List<DungeonDef> defs = new ArrayList<>(DungeonLoader.all());
        if (defs.isEmpty()) return;
        DungeonDef def = defs.stream().filter(d -> d.name().equals(site.name)).findFirst().orElse(defs.get(random.nextInt(defs.size())));
        tasks.add(l -> {
            DungeonService.createAt(l, def, center.above(), null);
            return true;
        });
    }

    // utilitaire pour les lampes suspendues (non utilisé par défaut)
    static BlockState hangingLantern() {
        return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
    }

    static List<Direction> horizontals() {
        return Arrays.asList(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    }
}
