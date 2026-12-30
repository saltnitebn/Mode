package fr.colonie.build;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Pose un plan dans le monde, par petites étapes (appelées à chaque tick tant qu'il reste du temps) :
 * dégagement au-dessus, fondations en dessous, blocs du plan, puis raccords (barrières, vitres, escaliers).
 */
public final class Placer implements BuildTask {
    private static final int FLAGS = 2;

    private final Blueprint bp;
    private final BlockPos origin;
    private final Rotation rot;
    private final Consumer<Placed> onDone;
    private int phase;
    private Iterator<Map.Entry<BlockPos, BlockState>> blockIt;
    private int column;
    private final List<BlockPos> shapes = new ArrayList<>();
    private int shapeIdx;

    /** Ce qui a été posé : plan, origine, rotation (pour retrouver les repères dans le monde). */
    public record Placed(Blueprint blueprint, BlockPos origin, Rotation rotation) {
        public BlockPos world(BlockPos local) {
            return origin.offset(Blueprint.rotate(local, rotation));
        }
    }

    public Placer(Blueprint bp, BlockPos origin, Rotation rot, Consumer<Placed> onDone) {
        this.bp = bp;
        this.origin = origin;
        this.rot = rot;
        this.onDone = onDone;
    }

    private BlockPos world(int x, int y, int z) {
        return origin.offset(Blueprint.rotate(new BlockPos(x, y, z), rot));
    }

    @Override
    public boolean step(ServerLevel level) {
        switch (phase) {
            case 0 -> {
                // dégagement et fondations, une colonne à la fois
                int total = bp.w * bp.d;
                int end = Math.min(total, column + 48);
                for (; column < end; column++) {
                    int x = column % bp.w, z = column / bp.w;
                    if (bp.clearAbove) {
                        for (int y = 1; y <= bp.h + 6; y++) {
                            BlockPos p = world(x, y, z);
                            if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                        }
                    }
                    if (bp.foundation) {
                        for (int y = 0; y >= -14; y--) {
                            BlockPos p = world(x, y, z);
                            BlockState s = level.getBlockState(p);
                            if (y < 0 && solidGround(s)) break;
                            if (y < 0 || bp.get(x, 0, z) == null) level.setBlock(p, bp.foundationBlock, FLAGS);
                        }
                    }
                }
                if (column >= total) {
                    phase = 1;
                    blockIt = bp.blocks.entrySet().iterator();
                }
                return false;
            }
            case 1 -> {
                int n = 0;
                while (blockIt.hasNext() && n++ < 600) {
                    Map.Entry<BlockPos, BlockState> e = blockIt.next();
                    BlockPos p = origin.offset(Blueprint.rotate(e.getKey(), rot));
                    BlockState s = e.getValue().rotate(level, p, rot);
                    level.setBlock(p, s, FLAGS | 16);
                    Block b = s.getBlock();
                    if (b instanceof FenceBlock || b instanceof IronBarsBlock || b instanceof WallBlock || b instanceof StairBlock) {
                        shapes.add(p);
                    }
                }
                if (!blockIt.hasNext()) phase = 2;
                return false;
            }
            case 2 -> {
                int end = Math.min(shapes.size(), shapeIdx + 400);
                for (; shapeIdx < end; shapeIdx++) {
                    BlockPos p = shapes.get(shapeIdx);
                    BlockState s = level.getBlockState(p);
                    BlockState updated = Block.updateFromNeighbourShapes(s, level, p);
                    if (updated != s) level.setBlock(p, updated, FLAGS | 16);
                }
                if (shapeIdx >= shapes.size()) {
                    phase = 3;
                    decorate(level);
                    onDone.accept(new Placed(bp, origin, rot));
                    return true;
                }
                return false;
            }
            default -> {
                return true;
            }
        }
    }

    /** Les textes des panneaux (repères SIGN du plan). */
    private void decorate(ServerLevel level) {
        for (Blueprint.Marker m : bp.markers) {
            BlockPos at = origin.offset(Blueprint.rotate(m.pos(), rot));
            if (m.kind() == Blueprint.MarkerKind.SIGN && level.getBlockEntity(at) instanceof SignBlockEntity be) {
                be.setText(new SignText().setMessage(1, Component.translatable(m.data() + ".1"))
                        .setMessage(2, Component.translatable(m.data() + ".2")).setHasGlowingText(true), true);
                be.setWaxed(true);
                be.setChanged();
            }
        }
    }

    static boolean solidGround(BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.canBeReplaced()) return false;
        return s.isSolid();
    }
}
