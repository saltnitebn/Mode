package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ToolKind;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

import javax.annotation.Nullable;

/**
 * Mineur : creuse un escalier depuis son lieu de travail (30 blocs de profondeur), puis une galerie,
 * en ramassant les minerais proches. S'arrête devant l'eau ou la lave et repart dans une autre direction.
 * Il lui faut une pioche (les minerais ne tombent qu'avec le bon outil).
 */
public class MineAction extends Action {
    private static final int MINE_DEPTH = 30;
    private static final int FLAT_LENGTH = 40;
    private static final String MEM_ROT = "mineRotation";
    private static final String MEM_CYCLE = "mineCycle";

    @Nullable
    private BlockPos target;
    private int work;

    public MineAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        if (npc.count(ToolKind.PICKAXE::matches) == 0) return 0;
        if (npc.isMineDone()) rotate();
        return npc.isMineDone() ? 0 : 0.5;
    }

    @Override
    public String key() {
        return "mine";
    }

    /** Bloc inaccessible : on abandonne ce tunnel pour une autre direction. */
    @Override
    public void onFailure() {
        npc.setMineDone(true);
    }

    private void rotate() {
        int rot = (int) npc.brain().memory().getOrDefault(MEM_ROT, 0);
        if (rot >= 3) {
            // les quatre directions sont épuisées : nouvelle mine un peu plus loin
            int cycle = (int) npc.brain().memory().getOrDefault(MEM_CYCLE, 0);
            if (cycle >= 6) return;
            npc.brain().memory().put(MEM_CYCLE, cycle + 1);
            rot = -1;
        }
        npc.brain().memory().put(MEM_ROT, rot + 1);
        npc.setMineStep(0);
        npc.setMineDone(false);
    }

    @Override
    protected Status tick() {
        if (!npc.equip(ToolKind.PICKAXE::matches)) return Status.FAILURE;
        if (target == null) {
            target = findTarget();
            work = 0;
            if (target == null) return npc.isMineDone() ? Status.SUCCESS : Status.FAILURE;
        }
        Level level = npc.level();
        BlockState st = level.getBlockState(target);
        if (st.isAir() || !canBreak(level, target, st)) {
            target = null;
            return Status.RUNNING;
        }
        if (!moveNear(target, 4.0)) return ticks > 1500 ? Status.FAILURE : Status.RUNNING;
        npc.getLookControl().setLookAt(Vec3.atCenterOf(target));
        if (++work % 8 == 0) npc.swing(InteractionHand.MAIN_HAND);
        float hardness = st.getDestroySpeed(level, target);
        double needed = Math.max(6, Math.min(60, hardness * 12)) / npc.workEfficiency();
        if (work < needed) return Status.RUNNING;
        mine(target, st);
        target = null;
        // une fournée de blocs par action, puis on réfléchit à nouveau (faim, rangement…)
        return ticks > 600 ? Status.SUCCESS : Status.RUNNING;
    }

    private void mine(BlockPos p, BlockState st) {
        if (!(npc.level() instanceof ServerLevel sl)) return;
        ItemStack tool = npc.getMainHandItem();
        if (!st.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(st)) {
            for (ItemStack d : Block.getDrops(st, sl, p, sl.getBlockEntity(p), npc, tool)) npc.storeItem(d);
        }
        sl.destroyBlock(p, false, npc);
        tool.hurtAndBreak(1, npc, EquipmentSlot.MAINHAND);
        npc.practice(st.is(Tags.Blocks.ORES) ? 5 : 1);
    }

    @Override
    public net.minecraft.network.chat.Component detail() {
        return target == null ? null : net.minecraft.network.chat.Component.literal(target.toShortString());
    }

    // ---------- tunnel ----------

    /** Entrée de la mine : le lieu de travail, décalée de 6 blocs à chaque nouvelle mine. */
    private BlockPos workplace() {
        BlockPos wp = npc.record().workplace();
        if (wp == null) wp = npc.blockPosition();
        int cycle = (int) npc.brain().memory().getOrDefault(MEM_CYCLE, 0);
        return cycle == 0 ? wp : wp.offset((cycle % 2 == 0 ? 6 : -6) * ((cycle + 1) / 2), 0, (cycle % 3 - 1) * 6);
    }

    private Direction direction() {
        Direction base = Direction.NORTH;
        BlockPos hut = npc.record().hut();
        if (hut != null && npc.level().getBlockState(hut).getBlock() instanceof HutBlock) {
            base = npc.level().getBlockState(hut).getValue(HutBlock.FACING).getOpposite();
        } else if (npc.getTownHall() != null) {
            BlockPos d = workplace().subtract(npc.getTownHall());
            base = Direction.getNearest(d.getX(), 0, d.getZ());
            if (base.getAxis().isVertical()) base = Direction.NORTH;
        }
        int rot = (int) npc.brain().memory().getOrDefault(MEM_ROT, 0);
        for (int i = 0; i < rot; i++) base = base.getClockWise();
        return base;
    }

    private int maxDepth() {
        int floor = npc.level().getMinBuildHeight() + 6;
        return Math.max(2, Math.min(MINE_DEPTH, workplace().getY() - floor));
    }

    private BlockPos cell(int step) {
        int depth = Math.min(step, maxDepth());
        return workplace().relative(direction(), step + 2).below(depth);
    }

    private static boolean canBreak(Level level, BlockPos p, BlockState st) {
        if (st.isAir()) return false;
        float hardness = st.getDestroySpeed(level, p);
        if (hardness < 0 || hardness > 12) return false;
        if (level.getBlockEntity(p) != null) return false;
        return !(st.getBlock() instanceof HutBlock) && !st.is(Blocks.SPAWNER);
    }

    private static boolean nearFluid(Level level, BlockPos p) {
        if (!level.getFluidState(p).isEmpty()) return true;
        for (Direction d : Direction.values()) {
            if (!level.getFluidState(p.relative(d)).isEmpty()) return true;
        }
        return false;
    }

    @Nullable
    private BlockPos findTarget() {
        Level level = npc.level();
        // 1) dégager ce qui est tombé dans le tunnel déjà creusé (gravier, sable…)
        for (int i = 0; i < npc.getMineStep(); i++) {
            BlockPos c = cell(i);
            for (BlockPos p : new BlockPos[]{c.above(), c}) {
                BlockState st = level.getBlockState(p);
                if (!st.isAir() && st.getFluidState().isEmpty() && !st.getCollisionShape(level, p).isEmpty()
                        && canBreak(level, p, st)) {
                    return p;
                }
            }
        }
        ItemStack tool = npc.getMainHandItem();
        for (int guard = 0; guard < 8; guard++) {
            int n = npc.getMineStep();
            if (n > maxDepth() + FLAT_LENGTH) {
                npc.setMineDone(true);
                return null;
            }
            BlockPos c = cell(n);
            // minerais à portée du tunnel
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -1; dy <= 2; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        BlockPos p = c.offset(dx, dy, dz);
                        BlockState st = level.getBlockState(p);
                        if (st.is(Tags.Blocks.ORES) && canBreak(level, p, st) && !nearFluid(level, p)
                                && tool.isCorrectToolForDrops(st)) {
                            return p;
                        }
                    }
                }
            }
            // les cases du tunnel (de haut en bas)
            boolean clear = true;
            for (BlockPos p : new BlockPos[]{c.above(2), c.above(), c}) {
                BlockState st = level.getBlockState(p);
                if (st.isAir() || (st.getFluidState().isEmpty() && st.getCollisionShape(level, p).isEmpty())) continue;
                if (nearFluid(level, p) || !canBreak(level, p, st)) {
                    npc.setMineDone(true);
                    return null;
                }
                clear = false;
                return p;
            }
            if (clear) npc.setMineStep(n + 1);
        }
        return null;
    }
}
