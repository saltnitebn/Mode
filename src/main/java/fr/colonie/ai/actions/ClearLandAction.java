package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkTable;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;

/**
 * Bûcheron dont la table dit « raser » : il arrache les pousses, l'herbe et les buissons autour de son poste (les arbres,
 * il les abat sans replanter, voir {@link ChopTreeAction}). Les fleurs et les cultures restent. Ce qui tombe, il le garde.
 */
public class ClearLandAction extends Action {
    private static final int RADIUS = 24;
    /** Une demi-seconde par plante. */
    private static final int TICKS = 10;
    private static final String MEM_SEARCH = "weedSearch";

    @Nullable
    private BlockPos target;
    private int work;

    public ClearLandAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        if (!WorkTable.clearLand(npc)) return 0;
        long now = npc.level().getGameTime();
        // terrain net : il ne regarde de nouveau que toutes les 30 secondes
        if (npc.brain().memory().get(MEM_SEARCH) instanceof Long t && now - t < 600) return 0;
        if (find() != null) return 0.4;
        npc.brain().memory().put(MEM_SEARCH, now);
        return 0;
    }

    @Override
    public String key() {
        return "clear_land";
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel level) || !WorkTable.clearLand(npc)) return Status.SUCCESS;
        if (target == null || !weed(level.getBlockState(target))) {
            target = find();
            work = 0;
            if (target == null || ticks > 600) return Status.SUCCESS; // une fournée, puis il réfléchit à nouveau
        }
        if (!moveNear(target, 2.5)) return moveTicks() > 400 ? Status.FAILURE : Status.RUNNING;
        npc.getLookControl().setLookAt(target.getX() + 0.5, target.getY() + 0.3, target.getZ() + 0.5);
        if (++work % 5 == 0) npc.swing(InteractionHand.MAIN_HAND);
        if (work < TICKS / npc.workEfficiency()) return Status.RUNNING;
        BlockState state = level.getBlockState(target);
        for (ItemStack d : Block.getDrops(state, level, target, null, npc, ItemStack.EMPTY)) npc.storeItem(d);
        level.destroyBlock(target, false, npc);
        target = null;
        return Status.RUNNING;
    }

    /** Un terrain qu'il n'atteint pas : il regardera ailleurs plus tard. */
    @Override
    public void onFailure() {
        npc.brain().memory().put(MEM_SEARCH, npc.level().getGameTime());
    }

    static boolean weed(BlockState s) {
        return s.is(BlockTags.SAPLINGS) || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN)
                || s.is(Blocks.LARGE_FERN) || s.is(Blocks.DEAD_BUSH) || s.is(Blocks.SWEET_BERRY_BUSH);
    }

    /** La plante à arracher la plus proche de lui, autour de son poste. */
    @Nullable
    private BlockPos find() {
        Level level = npc.level();
        BlockPos c = npc.record().workplace() != null ? npc.record().workplace() : npc.blockPosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                int x = c.getX() + dx, z = c.getZ() + dz;
                double d = npc.distanceToSqr(x + 0.5, npc.getY(), z + 0.5);
                if (d >= bestD || !level.hasChunk(x >> 4, z >> 4)) continue;
                p.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (!weed(level.getBlockState(p))) continue;
                bestD = d;
                best = p.immutable();
            }
        }
        return best;
    }
}
