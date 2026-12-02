package fr.colonie.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Une route de terre entre deux lieux : trois blocs de large, elle suit le relief avec de légers lacets, coupe
 * les arbres sur son passage, franchit l'eau sur un pont de planches et porte une lanterne de loin en loin.
 * Construite par petits morceaux, en arrière-plan.
 */
final class RoadJob {
    final String id;
    private final List<long[]> points = new ArrayList<>();
    private final RandomSource random;
    private int i;

    RoadJob(String id, BlockPos from, BlockPos to, long seed) {
        this.id = id;
        this.random = RandomSource.create(seed);
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        double px = -dz / Math.max(1, len), pz = dx / Math.max(1, len);
        double ph1 = random.nextDouble() * 6.28, ph2 = random.nextDouble() * 6.28;
        long last = Long.MIN_VALUE;
        for (int t = 0; t <= (int) len; t++) {
            double f = t / Math.max(1, len);
            double bend = Math.sin(Math.PI * f) * (7 * Math.sin(t / 61.0 + ph1) + 3 * Math.sin(t / 23.0 + ph2));
            int x = (int) Math.round(from.getX() + dx * f + px * bend);
            int z = (int) Math.round(from.getZ() + dz * f + pz * bend);
            long k = ((long) x << 32) ^ (z & 0xffffffffL);
            if (k == last) continue;
            last = k;
            points.add(new long[]{x, z, t});
        }
    }

    /** Avance jusqu'à l'échéance ; vrai quand la route est finie. */
    boolean run(ServerLevel level, long deadline) {
        while (i < points.size() && System.nanoTime() < deadline) {
            long[] p = points.get(i);
            int x = (int) p[0], z = (int) p[1];
            long[] next = points.get(Math.min(points.size() - 1, i + 1));
            boolean alongX = Math.abs(next[0] - x) >= Math.abs(next[1] - z);
            for (int w = -1; w <= 1; w++) {
                cell(level, alongX ? x : x + w, alongX ? z + w : z);
            }
            if (p[2] % 44 == 22) lantern(level, alongX ? x : x + 2, alongX ? z + 2 : z);
            i++;
        }
        return i >= points.size();
    }

    private static int surface(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, y, z);
        while (m.getY() > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(m);
            if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.isAir() || (s.canBeReplaced() && s.getFluidState().isEmpty())) {
                m.move(Direction.DOWN);
            } else break;
        }
        return m.getY();
    }

    private void cell(ServerLevel level, int x, int z) {
        int y = surface(level, x, z);
        BlockPos p = new BlockPos(x, y, z);
        BlockState s = level.getBlockState(p);
        int deck = y;
        if (!level.getFluidState(p).isEmpty()) {
            // pont de planches juste au-dessus de l'eau
            deck = y + 1;
            level.setBlock(p.above(), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
        } else if (s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.PODZOL) || s.is(Blocks.MUD) || s.is(Blocks.CLAY)) {
            int r = random.nextInt(10);
            level.setBlock(p, (r < 7 ? Blocks.DIRT_PATH : r < 9 ? Blocks.GRAVEL : Blocks.COARSE_DIRT).defaultBlockState(), 2);
        } else {
            return; // déjà construit (rue d'un lieu, pont…) : on n'y touche pas
        }
        for (int h = 1; h <= 5; h++) {
            BlockPos a = new BlockPos(x, deck + h, z);
            BlockState as = level.getBlockState(a);
            if (!as.isAir() && (as.canBeReplaced() || as.is(BlockTags.LEAVES) || as.is(BlockTags.LOGS) || as.is(Blocks.SNOW)) && as.getFluidState().isEmpty()) {
                level.setBlock(a, Blocks.AIR.defaultBlockState(), 2);
            }
        }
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
