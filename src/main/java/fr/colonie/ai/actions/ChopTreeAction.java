package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ToolKind;
import fr.colonie.construction.Guild;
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
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bûcheron : abat un arbre naturel près de son lieu de travail, bûche par bûche en partant du haut, puis replante
 * une pousse (sauf si sa table de métier dit de raser). Un ouvrier d'un autre métier qui ne trouve de bois nulle part
 * coupe aussi le sien (voir {@link ObtainAction}). Sans hache, il va trois fois moins vite. Il ne touche ni aux chantiers ni aux constructions.
 */
public class ChopTreeAction extends Action {
    private static final int RADIUS = 24;
    /** Temps pour couper une bûche à la hache (3 secondes), divisé par l'efficacité du bûcheron. */
    private static final int TICKS_PER_LOG = 60;
    public static final String MEM_TREE = "tree";
    private static final String SAVED_TREE = "colonieTree";
    private static final String MEM_SEARCH = "treeSearch";

    @Nullable
    private BlockPos base;
    private int work;
    /** L'arbre tel qu'il est maintenant (la prochaine bûche à couper est la dernière), ou null s'il faut le relire. */
    @Nullable
    private Tree tree;
    private int crack = -1;
    @Nullable
    private BlockPos crackAt;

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
        tree = null;
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel level)) return Status.FAILURE;
        if (base == null || !level.getBlockState(base).is(BlockTags.LOGS)) {
            forget();
            return base == null ? Status.FAILURE : Status.SUCCESS;
        }
        if (tree == null || !level.getBlockState(tree.logs().getLast()).is(BlockTags.LOGS)) {
            tree = collect(level, base);
            // un chantier ouvert entre-temps, ou une construction accolée : on n'y touche pas
            if (tree.built() || onSite(tree, Guild.sites(level, base))) return Status.FAILURE;
        }
        if (!closeToTree(tree) && !moveNear(base, 3.0)) return ticks > 900 ? Status.FAILURE : Status.RUNNING;
        npc.getNavigation().stop();
        boolean axe = npc.equipBest(ToolKind.AXE);
        BlockPos log = tree.logs().getLast();
        npc.getLookControl().setLookAt(log.getX() + 0.5, log.getY() + 0.5, log.getZ() + 0.5);
        if (++work % 8 == 0) npc.swing(InteractionHand.MAIN_HAND);
        double needed = TICKS_PER_LOG / npc.workEfficiency() * (axe ? 1 : 3);
        if (work < needed) {
            showCrack(level, log, (int) (work * 10 / needed));
            return Status.RUNNING;
        }
        BlockState state = level.getBlockState(log);
        cut(level, log, state, axe);
        work = 0;
        ticks = 0; // le délai d'abandon ne compte que le temps passé sans avancer
        tree = null;
        if (!log.equals(base)) return Status.RUNNING;
        if (!fr.colonie.ai.WorkTable.clearLand(npc)) replant(level, state); // consigne « raser » : il ne replante rien
        forget();
        return Status.SUCCESS;
    }

    @Override
    public void stop() {
        if (npc.level() instanceof ServerLevel level && crackAt != null) showCrack(level, crackAt, -1);
        super.stop();
    }

    /** Les fissures du bloc entaillé (-1 : plus rien). */
    private void showCrack(ServerLevel level, BlockPos pos, int stage) {
        if (stage == crack && pos.equals(crackAt)) return;
        crack = stage;
        crackAt = stage < 0 ? null : pos;
        level.destroyBlockProgress(npc.getId(), pos, stage);
    }

    /** Assez près d'un bloc de l'arbre pour le travailler (même perché dessus). */
    private boolean closeToTree(Tree tree) {
        for (BlockPos p : tree.logs()) {
            if (npc.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(p)) <= 4.5 * 4.5) return true;
        }
        return false;
    }

    /** Coupe une seule bûche et la ramasse. */
    private void cut(ServerLevel level, BlockPos log, BlockState state, boolean axe) {
        ItemStack tool = npc.getMainHandItem();
        if (!state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state)) {
            for (ItemStack d : Block.getDrops(state, level, log, level.getBlockEntity(log), npc, tool)) npc.storeItem(d);
        }
        showCrack(level, log, -1);
        level.destroyBlock(log, false, npc);
        if (axe) tool.hurtAndBreak(1, npc, EquipmentSlot.MAINHAND);
        npc.practice(1);
    }

    private void replant(ServerLevel level, BlockState baseState) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(baseState.getBlock());
        String name = key.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        Block sapling = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath(key.getNamespace(), name + "_sapling"))
                .orElse(Blocks.AIR);
        if (sapling != Blocks.AIR && level.getBlockState(base).isAir() && sapling.defaultBlockState().canSurvive(level, base)) {
            level.setBlock(base, sapling.defaultBlockState(), 3);
        }
    }

    /** L'arbre en cours, gardé aussi dans la sauvegarde : sans ses feuilles, un tronc entamé ne serait plus reconnu. */
    private void remember(BlockPos foot) {
        npc.brain().memory().put(MEM_TREE, foot);
        npc.getPersistentData().putLong(SAVED_TREE, foot.asLong());
    }

    private void forget() {
        npc.brain().memory().remove(MEM_TREE);
        npc.getPersistentData().remove(SAVED_TREE);
    }

    private static boolean onSite(Tree tree, List<BoundingBox> sites) {
        for (BoundingBox b : sites) for (BlockPos p : tree.logs()) if (b.isInside(p)) return true;
        return false;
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
            forget();
        }
    }

    private static final String MEM_BAD = "badTrees";

    // ---------- recherche d'arbres (mise en cache) ----------

    /** {@code logs} part du pied : enlever la dernière laisse toujours le reste d'un seul tenant. */
    record Tree(List<BlockPos> logs, boolean natural, boolean built) {}

    @Nullable
    private BlockPos findTree() {
        Level level = npc.level();
        Object cached = npc.brain().memory().get(MEM_TREE);
        if (cached instanceof BlockPos p && level.getBlockState(p).is(BlockTags.LOGS)) return p;
        if (npc.getPersistentData().contains(SAVED_TREE)) {
            BlockPos p = BlockPos.of(npc.getPersistentData().getLong(SAVED_TREE));
            if (level.isLoaded(p) && level.getBlockState(p).is(BlockTags.LOGS)) {
                npc.brain().memory().put(MEM_TREE, p);
                return p;
            }
        }
        long now = level.getGameTime();
        Object last = npc.brain().memory().get(MEM_SEARCH);
        if (last instanceof Long t && now - t < 200) return null;
        npc.brain().memory().put(MEM_SEARCH, now);
        BlockPos center = npc.record().workplace() != null ? npc.record().workplace() : npc.blockPosition();
        BlockPos best = search(level, center, RADIUS, 1);
        // plus d'arbre autour de sa coupe : il va plus loin dans les bois plutôt que de rester les bras croisés
        if (best == null) best = search(level, center, RADIUS * 2, 2);
        if (best != null) remember(best);
        return best;
    }

    /** Le pied d'arbre naturel le plus proche du bûcheron, à moins de {@code radius} blocs du centre (une colonne sur {@code step}). */
    @Nullable
    private BlockPos search(Level level, BlockPos center, int radius, int step) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        int tested = 0;
        List<BoundingBox> sites = level instanceof ServerLevel sl ? Guild.sites(sl, center) : List.of();
        // une colonne sur deux seulement : on décale d'une recherche à l'autre pour finir par les voir toutes
        int offX = step > 1 ? npc.getRandom().nextInt(step) : 0, offZ = step > 1 ? npc.getRandom().nextInt(step) : 0;
        for (int dx = offX - radius; dx <= radius; dx += step) {
            for (int dz = offZ - radius; dz <= radius; dz += step) {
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
                        if (d < bestD && tested++ < 40) {
                            Tree t = collect(level, foot);
                            if (t.natural() && !t.built() && !onSite(t, sites)) {
                                bestD = d;
                                best = foot;
                            }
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
        boolean built = false;
        while (!queue.isEmpty() && logs.size() < 160) {
            BlockPos cur = queue.poll();
            logs.add(cur);
            for (Direction d : Direction.values()) {
                BlockState n = level.getBlockState(cur.relative(d));
                if (n.getBlock() instanceof LeavesBlock && !n.getValue(LeavesBlock.PERSISTENT)) natural = true;
                if (construction(n)) built = true;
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
        return new Tree(logs, natural, built);
    }

    /** Un bloc de construction : le tronc qui le touche est une poutre ou un poteau, pas un arbre. */
    private static boolean construction(BlockState s) {
        return s.is(BlockTags.PLANKS) || s.is(BlockTags.STAIRS) || s.is(BlockTags.SLABS) || s.is(BlockTags.WALLS)
                || s.is(BlockTags.FENCES) || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.DOORS) || s.is(BlockTags.TRAPDOORS)
                || s.is(BlockTags.STONE_BRICKS) || s.is(BlockTags.WOOL) || s.is(BlockTags.IMPERMEABLE)
                || s.is(Blocks.COBBLESTONE) || s.is(Blocks.BRICKS) || s.is(Blocks.GLASS_PANE) || s.is(Blocks.SCAFFOLDING);
    }
}
