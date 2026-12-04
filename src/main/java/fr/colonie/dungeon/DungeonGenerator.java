package fr.colonie.dungeon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Construit un donjon : une entrée en ruine à la surface, un escalier qui descend, une chaîne de salles
 * (monstres, coffres) reliées par des couloirs, et une grande salle du boss au bout.
 */
public final class DungeonGenerator {
    private DungeonGenerator() {}

    private static final int CELL = 16;
    private static final int ROOM_HALF = 4;
    private static final int ROOM_HEIGHT = 5;
    private static final int BOSS_HALF = 7;
    private static final int BOSS_HEIGHT = 7;
    private static final int FLAGS = 2;

    /** Résultat : entrée (surface) et centre de la salle du boss (au sol). */
    public record Layout(BlockPos entrance, BlockPos bossCenter) {}

    /** Cherche un emplacement en surface (pas dans l'eau) entre min et max blocs de l'origine. */
    public static BlockPos findSite(ServerLevel level, BlockPos origin, int min, int max, RandomSource random) {
        BlockPos best = null;
        for (int attempt = 0; attempt < 12; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            int dist = min + random.nextInt(Math.max(1, max - min + 1));
            int x = origin.getX() + (int) Math.round(Math.cos(angle) * dist);
            int z = origin.getZ() + (int) Math.round(Math.sin(angle) * dist);
            level.getChunk(x >> 4, z >> 4);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos p = new BlockPos(x, y, z);
            best = p;
            if (level.getFluidState(p.below()).isEmpty() && level.getFluidState(p).isEmpty()) return p;
        }
        return best;
    }

    /** Ancien appel : un donjon d'un seul étage (salle du boss au bout). */
    public static Layout generate(ServerLevel level, DungeonDef def, BlockPos surface, RandomSource random) {
        return generate(level, def, surface, random, true, def.rooms());
    }

    /**
     * Le premier étage : l'entrée en ruine, l'escalier, puis les salles. {@code boss} : la dernière salle est celle
     * du boss ; sinon c'est la salle de l'escalier vers l'étage suivant.
     */
    public static Layout generate(ServerLevel level, DungeonDef def, BlockPos surface, RandomSource random, boolean boss, int rooms) {
        Direction d = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        int minY = level.getMinBuildHeight() + 3;
        int depth = Math.max(0, Math.min(def.depth(), surface.getY() - 1 - minY - 1));

        // ---- entrée : arche en ruine + escalier ----
        Direction side = d.getClockWise();
        for (int s = -2; s <= 2; s += 4) {
            BlockPos pillar = surface.relative(side, s);
            for (int h = 0; h < 4; h++) {
                if (h == 3 && random.nextInt(3) == 0) break; // ruine : pilier ébréché
                level.setBlock(pillar.above(h), wall(def, random), FLAGS);
            }
        }
        for (int s = -2; s <= 2; s++) {
            if (random.nextInt(4) != 0) level.setBlock(surface.relative(side, s).above(4), wall(def, random), FLAGS);
        }
        BlockPos bottom = stairs(level, def, surface, d, depth, random);
        BlockPos end = rooms(level, def, bottom, d, random, rooms, boss, false);
        return new Layout(surface, end.above());
    }

    /** Profondeur d'un étage à l'autre. */
    public static final int FLOOR_DEPTH = 9;

    /**
     * L'étage suivant : un escalier qui s'enfonce depuis le bout de l'étage du dessus ({@code from}, au niveau des
     * pieds), puis de nouvelles salles. Les coffres des étages profonds sont plus riches.
     */
    public static Layout nextFloor(ServerLevel level, DungeonDef def, BlockPos from, RandomSource random, boolean boss, int rooms) {
        Direction d = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        BlockPos bottom = stairs(level, def, from, d, FLOOR_DEPTH, random);
        BlockPos end = rooms(level, def, bottom, d, random, rooms, boss, true);
        return new Layout(from, end.above());
    }

    /** Escalier de {@code depth} marches depuis {@code surface} ; renvoie le bas de l'escalier (au niveau des pieds). */
    private static BlockPos stairs(ServerLevel level, DungeonDef def, BlockPos surface, Direction d, int depth, RandomSource random) {
        Direction side = d.getClockWise();
        BlockState stair = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, d.getOpposite());
        for (int i = 0; i < depth; i++) {
            BlockPos step = surface.relative(d, i + 1).below(i + 1);
            for (int w = -2; w <= 2; w++) {
                for (int h = 0; h <= 5; h++) {
                    BlockPos p = step.relative(side, w).above(h);
                    boolean inner = Math.abs(w) <= 1 && h >= 1 && h <= 4;
                    if (inner) level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                    else if (h == 0) level.setBlock(p, Math.abs(w) <= 1 ? stair : wall(def, random), FLAGS);
                    else if (!level.getBlockState(p).isAir() || p.getY() < surface.getY()) level.setBlock(p, wall(def, random), FLAGS);
                }
            }
            if (i % 5 == 4) level.setBlock(step.above(4), def.light().defaultBlockState(), FLAGS);
        }
        return surface.relative(d, depth + 1).below(depth);
    }

    /** Les salles d'un étage, depuis le bas de l'escalier ; renvoie le centre (au sol) de la dernière. */
    private static BlockPos rooms(ServerLevel level, DungeonDef def, BlockPos bottom, Direction d, RandomSource random,
                                  int roomCount, boolean boss, boolean deep) {
        int floorY = bottom.getY() - 1;
        BlockPos first = new BlockPos(bottom.getX(), floorY, bottom.getZ()).relative(d, ROOM_HALF + 2);
        List<BlockPos> centers = new ArrayList<>();
        Set<Long> cells = new HashSet<>();
        centers.add(first);
        cells.add(cellKey(0, 0));
        int cx = 0, cz = 0;
        Direction dir = d;
        int rooms = Math.max(2, roomCount);
        for (int r = 1; r < rooms; r++) {
            Direction next = null;
            List<Direction> options = new ArrayList<>(List.of(dir, dir.getClockWise(), dir.getCounterClockWise()));
            java.util.Collections.shuffle(options, new java.util.Random(random.nextLong()));
            if (random.nextInt(2) == 0) options.add(0, dir); // préférence pour tout droit
            for (Direction o : options) {
                if (!cells.contains(cellKey(cx + o.getStepX(), cz + o.getStepZ()))) {
                    next = o;
                    break;
                }
            }
            if (next == null) break;
            cx += next.getStepX();
            cz += next.getStepZ();
            cells.add(cellKey(cx, cz));
            centers.add(centers.get(centers.size() - 1).relative(next, CELL));
            dir = next;
        }

        ROOMS.clear();
        for (int i = 0; i < centers.size(); i++) {
            boolean last = i == centers.size() - 1;
            boolean big = last && boss;
            room(level, def, centers.get(i), big ? BOSS_HALF : ROOM_HALF, big ? BOSS_HEIGHT : ROOM_HEIGHT, random);
        }
        // couloir de l'escalier à la première salle, puis entre les salles
        corridor(level, def, new BlockPos(bottom.getX(), floorY, bottom.getZ()), first, random);
        for (int i = 1; i < centers.size(); i++) corridor(level, def, centers.get(i - 1), centers.get(i), random);

        // ---- contenu ----
        for (int i = 0; i < centers.size() - 1; i++) {
            BlockPos c = centers.get(i);
            EntityType<?> mob = def.mobs().get(random.nextInt(def.mobs().size()));
            BlockPos spawner = c.above();
            level.setBlock(spawner, Blocks.SPAWNER.defaultBlockState(), FLAGS);
            if (level.getBlockEntity(spawner) instanceof SpawnerBlockEntity sbe) sbe.setEntityId(mob, random);
            if (i > 0 || random.nextBoolean()) {
                int sx = random.nextBoolean() ? 1 : -1, sz = random.nextBoolean() ? 1 : -1;
                chest(level, c.offset(sx * (ROOM_HALF - 1), 1, sz * (ROOM_HALF - 1)),
                        deep && random.nextInt(3) == 0 ? def.bossLoot() : def.loot(), random);
            }
            for (int k = 0; k < 3; k++) {
                BlockPos web = c.offset(random.nextInt(ROOM_HALF * 2 + 1) - ROOM_HALF, ROOM_HEIGHT, random.nextInt(ROOM_HALF * 2 + 1) - ROOM_HALF);
                if (level.getBlockState(web).isAir()) level.setBlock(web, Blocks.COBWEB.defaultBlockState(), FLAGS);
            }
        }
        BlockPos end = centers.get(centers.size() - 1);
        if (boss) {
            // piliers de la salle du boss
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    BlockPos base = end.offset(sx * 4, 1, sz * 4);
                    for (int h = 0; h < BOSS_HEIGHT; h++) level.setBlock(base.above(h), def.wall().defaultBlockState(), FLAGS);
                    level.setBlock(base.offset(sx, 0, 0), def.light().defaultBlockState(), FLAGS);
                }
            }
        } else {
            // salle de l'escalier : un cercle de pierre gravée marque l'endroit où le sol s'ouvrira
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    if (Math.abs(x) == 2 || Math.abs(z) == 2) level.setBlock(end.offset(x, 0, z), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), FLAGS);
                }
            }
        }
        ROOMS.clear();
        return end;
    }

    private static long cellKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static BlockState wall(DungeonDef def, RandomSource random) {
        return (random.nextInt(10) < 3 ? def.wallAlt() : def.wall()).defaultBlockState();
    }

    /** Une salle : sol, murs et plafond, intérieur vide, lumières aux coins. {@code center} est au niveau du sol. */
    private static void room(ServerLevel level, DungeonDef def, BlockPos center, int half, int height, RandomSource random) {
        ROOMS.add(new net.minecraft.world.level.levelgen.structure.BoundingBox(center.getX() - half, center.getY() + 1,
                center.getZ() - half, center.getX() + half, center.getY() + height, center.getZ() + half));
        for (int x = -half - 1; x <= half + 1; x++) {
            for (int z = -half - 1; z <= half + 1; z++) {
                for (int y = 0; y <= height + 1; y++) {
                    BlockPos p = center.offset(x, y, z);
                    boolean edge = Math.abs(x) == half + 1 || Math.abs(z) == half + 1 || y == height + 1;
                    if (y == 0) level.setBlock(p, def.floor().defaultBlockState(), FLAGS);
                    else if (edge) level.setBlock(p, wall(def, random), FLAGS);
                    else level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
        }
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                level.setBlock(center.offset(sx * half, 1, sz * half), def.light().defaultBlockState(), FLAGS);
            }
        }
    }

    /** Couloir (3 de large, 3 de haut) en L entre deux points au niveau du sol. */
    private static void corridor(ServerLevel level, DungeonDef def, BlockPos from, BlockPos to, RandomSource random) {
        BlockPos corner = new BlockPos(to.getX(), from.getY(), from.getZ());
        segment(level, def, from, corner, random);
        segment(level, def, corner, to, random);
    }

    private static void segment(ServerLevel level, DungeonDef def, BlockPos a, BlockPos b, RandomSource random) {
        int dx = Integer.signum(b.getX() - a.getX());
        int dz = Integer.signum(b.getZ() - a.getZ());
        if (dx == 0 && dz == 0) return;
        int len = Math.max(Math.abs(b.getX() - a.getX()), Math.abs(b.getZ() - a.getZ()));
        for (int i = 0; i <= len; i++) {
            BlockPos c = a.offset(dx * i, 0, dz * i);
            for (int w = -2; w <= 2; w++) {
                for (int h = 0; h <= 4; h++) {
                    BlockPos p = dx != 0 ? c.offset(0, h, w) : c.offset(w, h, 0);
                    if (insideRoom(p)) continue;
                    BlockState cur = level.getBlockState(p);
                    if (cur.is(Blocks.SPAWNER) || cur.getBlock() instanceof ChestBlock) continue;
                    boolean inner = Math.abs(w) <= 1 && h >= 1 && h <= 3;
                    if (inner) level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                    else if (h == 0) level.setBlock(p, def.floor().defaultBlockState(), FLAGS);
                    else if (!cur.is(def.wall()) && !cur.is(def.wallAlt()) && !cur.is(def.light())) level.setBlock(p, wall(def, random), FLAGS);
                }
            }
            if (i % 6 == 3 && !insideRoom(c.above(3))) level.setBlock(c.above(3), def.light().defaultBlockState(), FLAGS);
        }
    }

    /** Intérieurs des salles du donjon en cours de construction (un seul à la fois, sur le fil serveur). */
    private static final List<net.minecraft.world.level.levelgen.structure.BoundingBox> ROOMS = new ArrayList<>();

    private static boolean insideRoom(BlockPos p) {
        for (var box : ROOMS) if (box.isInside(p)) return true;
        return false;
    }

    public static void chest(ServerLevel level, BlockPos p, net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable> loot,
                             RandomSource random) {
        level.setBlock(p, Blocks.CHEST.defaultBlockState(), FLAGS);
        if (level.getBlockEntity(p) instanceof ChestBlockEntity chest) chest.setLootTable(loot, random.nextLong());
    }
}
