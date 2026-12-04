package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bûcheron : abat un arbre naturel près de son lieu de travail et replante une pousse. Sans hache, il va trois fois moins vite. */
public class ChopTreeAction extends Action {
    private static final int RADIUS = 24;
    private static final String MEM_TREE = "tree";
    private static final String MEM_SEARCH = "treeSearch";

    @Nullable
    private BlockPos base;
    private int work;

    public ChopTreeAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return findTree() != null ? 0.5 : 0;
    }

    @Override
    public String key() {
        return "chop";
    }

    @Override
    public void start() {
        base = findTree();
    }

    @Override
    protected Status tick() {
        Level level = npc.level();
        if (base == null || !level.getBlockState(base).is(BlockTags.LOGS)) {
            npc.brain().memory().remove(MEM_TREE);
            return base == null ? Status.FAILURE : Status.SUCCESS;
        }
        Tree tree = collect(level, base);
        if (!closeToTree(tree) && !moveNear(base, 3.0)) return ticks > 900 ? Status.FAILURE : Status.RUNNING;
        npc.getNavigation().stop();
        boolean axe = npc.equip(ToolKind.AXE::matches);
        npc.getLookControl().setLookAt(base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
        if (++work % 8 == 0) npc.swing(InteractionHand.MAIN_HAND);
        double needed = Math.min(tree.logs().size(), 16) * 12 / npc.workEfficiency() * (axe ? 1 : 3);
        if (work < needed) return Status.RUNNING;
        fell(tree, axe);
        npc.brain().memory().remove(MEM_TREE);
        return Status.SUCCESS;
    }

    /** Assez près d'un bloc de l'arbre pour le travailler (même perché dessus). */
    private boolean closeToTree(Tree tree) {
        for (BlockPos p : tree.logs()) {
            if (npc.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(p)) <= 4.5 * 4.5) return true;
        }
        return false;
    }

    private void fell(Tree tree, boolean axe) {
        if (!(npc.level() instanceof ServerLevel sl)) return;
        BlockState baseState = sl.getBlockState(base);
        ItemStack tool = npc.getMainHandItem();
        List<BlockPos> logs = new ArrayList<>(tree.logs());
        logs.sort(Comparator.comparingInt(BlockPos::getY));
        for (BlockPos p : logs) {
            BlockState st = sl.getBlockState(p);
            if (!st.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(st)) {
                for (ItemStack d : Block.getDrops(st, sl, p, sl.getBlockEntity(p), npc, tool)) npc.storeItem(d);
            }
            if (p.equals(base)) sl.destroyBlock(p, false, npc);
            else sl.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            if (axe) tool.hurtAndBreak(1, npc, EquipmentSlot.MAINHAND);
        }
        npc.practice(logs.size());
        // replanter
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(baseState.getBlock());
        String name = key.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        Block sapling = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath(key.getNamespace(), name + "_sapling"))
                .orElse(Blocks.AIR);
        if (sapling != Blocks.AIR && sl.getBlockState(base).isAir() && sapling.defaultBlockState().canSurvive(sl, base)) {
            sl.setBlock(base, sapling.defaultBlockState(), 3);
        }
    }

    @Override
    public net.minecraft.network.chat.Component detail() {
        return base == null ? null : net.minecraft.network.chat.Component.literal(base.toShortString());
    }

    /** Un arbre qu'on n'a pas pu atteindre est ignoré pendant un moment. */
    @Override
    public void onFailure() {
        if (base != null) {
            @SuppressWarnings("unchecked")
            java.util.Set<BlockPos> bad = (java.util.Set<BlockPos>) npc.brain().memory()
                    .computeIfAbsent(MEM_BAD, k -> new java.util.HashSet<BlockPos>());
            bad.add(base);
            npc.brain().memory().remove(MEM_TREE);
        }
    }

    private static final String MEM_BAD = "badTrees";

    // ---------- recherche d'arbres (mise en cache) ----------

    record Tree(List<BlockPos> logs, boolean natural) {}

    @Nullable
    private BlockPos findTree() {
        Level level = npc.level();
        Object cached = npc.brain().memory().get(MEM_TREE);
        if (cached instanceof BlockPos p && level.getBlockState(p).is(BlockTags.LOGS)) return p;
        long now = level.getGameTime();
        Object last = npc.brain().memory().get(MEM_SEARCH);
        if (last instanceof Long t && now - t < 200) return null;
        npc.brain().memory().put(MEM_SEARCH, now);
        BlockPos center = npc.record().workplace() != null ? npc.record().workplace() : npc.blockPosition();
        BlockPos best = search(level, center, RADIUS, 1);
        // plus d'arbre autour de sa coupe : il va plus loin dans les bois plutôt que de rester les bras croisés
        if (best == null) best = search(level, center, RADIUS * 2, 2);
        if (best != null) npc.brain().memory().put(MEM_TREE, best);
        return best;
    }

    /** Le pied d'arbre naturel le plus proche du bûcheron, à moins de {@code radius} blocs du centre (une colonne sur {@code step}). */
    @Nullable
    private BlockPos search(Level level, BlockPos center, int radius, int step) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        int tested = 0;
        for (int dx = -radius; dx <= radius; dx += step) {
            for (int dz = -radius; dz <= radius; dz += step) {
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                if (step > 1 && !level.hasChunkAt(new BlockPos(x, center.getY(), z))) continue; // terrain pas chargé : on n'y va pas
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                for (int y = top - 1; y >= top - 3; y--) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (level.getBlockState(p).is(BlockTags.LOGS)) {
                        // descendre jusqu'au pied
                        BlockPos foot = p;
                        while (level.getBlockState(foot.below()).is(BlockTags.LOGS)) foot = foot.below();
                        if (!level.getBlockState(foot.below()).is(BlockTags.DIRT)) break;
                        Object bad = npc.brain().memory().get(MEM_BAD);
                        if (bad instanceof java.util.Set<?> set && set.contains(foot)) break;
                        double d = foot.distSqr(npc.blockPosition());
                        if (d < bestD && tested++ < 40 && collect(level, foot).natural()) {
                            bestD = d;
                            best = foot;
                        }
                        break;
                    }
                }
            }
        }
        return best;
    }

    static Tree collect(Level level, BlockPos start) {
        List<BlockPos> logs = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        boolean natural = false;
        while (!queue.isEmpty() && logs.size() < 160) {
            BlockPos cur = queue.poll();
            logs.add(cur);
            for (Direction d : Direction.values()) {
                BlockState n = level.getBlockState(cur.relative(d));
                if (n.getBlock() instanceof LeavesBlock && !n.getValue(LeavesBlock.PERSISTENT)) natural = true;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = cur.offset(dx, dy, dz);
                        if (!seen.contains(n) && level.getBlockState(n).is(BlockTags.LOGS)) {
                            seen.add(n);
                            queue.add(n);
                        }
                    }
                }
            }
        }
        return new Tree(logs, natural);
    }
}
