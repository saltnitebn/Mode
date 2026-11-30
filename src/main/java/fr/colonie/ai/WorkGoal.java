package fr.colonie.ai;

import fr.colonie.npc.ColonistEntity;
import fr.colonie.colony.JobType;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Cerveau d'un colon qui a un métier : cherche une tâche, s'y rend, travaille,
 * puis va ranger sa récolte à l'hôtel de ville.
 */
public class WorkGoal extends Goal {
    private enum State { SEARCH, TRAVEL, WORK, TO_STORAGE }

    private static final int TREE_RADIUS = 18;
    private static final int FARM_RADIUS = 12;
    private static final int MINE_DEPTH = 30;
    private static final int MINE_FLAT_LENGTH = 40;
    private static final int SEED_KEEP = 16;

    private final ColonistEntity c;
    private State state = State.SEARCH;
    private BlockPos target;
    private int progress;
    private int workTime;
    private int stateTicks;
    private int idleCooldown;
    private int failStreak;
    private int badClearTimer;
    private final Set<Long> bad = new HashSet<>();

    public WorkGoal(ColonistEntity colonist) {
        this.c = colonist;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return c.hasJob() && c.getTownHall() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        resetToSearch(0);
    }

    @Override
    public void stop() {
        c.getNavigation().stop();
    }

    private void resetToSearch(int cooldown) {
        state = State.SEARCH;
        target = null;
        progress = 0;
        stateTicks = 0;
        idleCooldown = cooldown;
    }

    @Override
    public void tick() {
        if (++badClearTimer > 2400) {
            bad.clear();
            badClearTimer = 0;
        }
        switch (state) {
            case SEARCH -> tickSearch();
            case TRAVEL -> tickTravel();
            case WORK -> tickWork();
            case TO_STORAGE -> tickStorage();
        }
    }

    // ================= recherche =================

    private void tickSearch() {
        if (idleCooldown > 0) {
            idleCooldown--;
            return;
        }
        if (c.emptySlots() <= 1) {
            startStorage();
            return;
        }
        BlockPos t = findTarget();
        if (t == null) {
            if (!c.inventoryIsEmpty() && !onlyKeepsSeeds()) {
                startStorage();
            } else {
                wanderNearHut();
                idleCooldown = 100;
            }
            return;
        }
        target = t;
        state = State.TRAVEL;
        stateTicks = 0;
        failStreak = 0;
        moveToWorkSite(t);
    }

    private boolean onlyKeepsSeeds() {
        if (c.getJob() != JobType.FARMER) return false;
        for (int i = 0; i < c.getInventory().getContainerSize(); i++) {
            ItemStack s = c.getInventory().getItem(i);
            if (!s.isEmpty() && !ColonistEntity.isSeed(s)) return false;
        }
        return true;
    }

    private void wanderNearHut() {
        BlockPos hut = c.getHut();
        if (hut == null) return;
        Vec3 p = LandRandomPos.getPosTowards(c, 6, 3, Vec3.atBottomCenterOf(hut));
        if (p != null) c.getNavigation().moveTo(p.x, p.y, p.z, 0.8);
    }

    private BlockPos findTarget() {
        JobType job = c.getJob();
        if (job == null || c.getHut() == null) return null;
        return switch (job) {
            case LUMBERJACK -> findTree();
            case MINER -> findMineTarget();
            case FARMER -> findFarmTarget();
        };
    }

    // ================= déplacement =================

    private void moveTo(BlockPos p) {
        c.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.0);
    }

    /**
     * Le mineur ne vise pas le bloc plein à casser (le pathfinding échoue au fond d'un long tunnel)
     * mais la dernière case du tunnel déjà dégagée.
     */
    private void moveToWorkSite(BlockPos p) {
        if (c.getJob() == JobType.MINER && c.getMineStep() >= 1 && c.getHut() != null) {
            moveTo(mineCell(c.getMineStep() - 1));
        } else {
            moveTo(p);
        }
    }

    private double reach() {
        JobType job = c.getJob();
        if (job == JobType.MINER) return 5.0;
        if (job == JobType.LUMBERJACK) return 3.6;
        return 3.2;
    }

    private void tickTravel() {
        if (target == null || !isValidTarget(target)) {
            resetToSearch(5);
            return;
        }
        Vec3 center = Vec3.atCenterOf(target);
        c.getLookControl().setLookAt(center);
        double reach = reach();
        if (c.getEyePosition().distanceToSqr(center) <= reach * reach) {
            c.getNavigation().stop();
            state = State.WORK;
            progress = 0;
            // plus le colon est compétent, plus il travaille vite
            workTime = Math.max(4, (int) Math.round(workTicksFor(target) / c.workEfficiency()));
            return;
        }
        stateTicks++;
        if (c.getNavigation().isDone() && stateTicks % 20 == 0) {
            moveToWorkSite(target);
        }
        if (stateTicks > 500) {
            fail();
        }
    }

    private void fail() {
        if (target != null) bad.add(target.asLong());
        failStreak++;
        c.getNavigation().stop();
        if (c.getJob() == JobType.MINER && ++minerFails >= 3) {
            minerFails = 0;
            teleportMinerToTunnel();
        }
        resetToSearch(10);
    }

    private int minerFails;

    private void teleportMinerToTunnel() {
        BlockPos hut = c.getHut();
        if (hut == null) return;
        Direction dir = mineDirection();
        BlockPos p = hut.relative(dir, 1);
        Level level = c.level();
        for (int dy = 3; dy >= -3; dy--) {
            BlockPos q = p.above(dy);
            if (level.getBlockState(q).getCollisionShape(level, q).isEmpty()
                    && level.getBlockState(q.above()).getCollisionShape(level, q.above()).isEmpty()
                    && !level.getBlockState(q.below()).getCollisionShape(level, q.below()).isEmpty()) {
                c.teleportTo(q.getX() + 0.5, q.getY(), q.getZ() + 0.5);
                return;
            }
        }
    }

    // ================= travail =================

    private int workTicksFor(BlockPos p) {
        JobType job = c.getJob();
        Level level = c.level();
        if (job == JobType.LUMBERJACK) return 40;
        if (job == JobType.FARMER) return 15;
        BlockState st = level.getBlockState(p);
        float hardness = st.getDestroySpeed(level, p);
        return Math.max(10, Math.min(60, (int) (hardness * 10)));
    }

    private void tickWork() {
        if (target == null || !isValidTarget(target)) {
            resetToSearch(5);
            return;
        }
        Vec3 center = Vec3.atCenterOf(target);
        double reach = reach() + 1.5;
        if (c.getEyePosition().distanceToSqr(center) > reach * reach) {
            state = State.TRAVEL;
            stateTicks = 0;
            return;
        }
        c.getLookControl().setLookAt(center);
        if (progress % 8 == 0) c.swing(InteractionHand.MAIN_HAND);
        if (++progress >= workTime) {
            BlockPos t = target;
            perform(t);
            resetToSearch(8);
        }
    }

    private boolean isValidTarget(BlockPos p) {
        Level level = c.level();
        BlockState st = level.getBlockState(p);
        JobType job = c.getJob();
        if (job == null) return false;
        return switch (job) {
            case LUMBERJACK -> st.is(BlockTags.LOGS);
            case MINER -> !st.isAir() && st.getFluidState().isEmpty() && canBreak(level, p, st);
            case FARMER -> isMatureCrop(st) || (st.isAir() && level.getBlockState(p.below()).getBlock() instanceof FarmBlock && c.hasSeeds());
        };
    }

    private void perform(BlockPos p) {
        JobType job = c.getJob();
        if (job == null) return;
        switch (job) {
            case LUMBERJACK -> fellTree(p);
            case MINER -> mineBlock(p);
            case FARMER -> farm(p);
        }
    }

    private void breakAndCollect(BlockPos p, boolean fx) {
        Level level = c.level();
        if (!(level instanceof ServerLevel sl)) return;
        BlockState st = level.getBlockState(p);
        List<ItemStack> drops = Block.getDrops(st, sl, p, level.getBlockEntity(p), c, c.getJob().toolStack());
        if (fx) {
            level.destroyBlock(p, false, c);
        } else {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
        }
        for (ItemStack d : drops) c.storeItem(d);
    }

    // ================= bûcheron =================

    private record Tree(List<BlockPos> logs, boolean natural) {}

    private Tree collectTree(Level level, BlockPos start) {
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
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = cur.offset(dx, dy, dz);
                        if (seen.contains(n)) continue;
                        if (level.getBlockState(n).is(BlockTags.LOGS)) {
                            seen.add(n);
                            queue.add(n);
                        }
                    }
                }
            }
        }
        return new Tree(logs, natural);
    }

    private BlockPos findTree() {
        Level level = c.level();
        BlockPos hut = c.getHut();
        List<BlockPos> bases = new ArrayList<>();
        for (int dx = -TREE_RADIUS; dx <= TREE_RADIUS; dx++) {
            for (int dz = -TREE_RADIUS; dz <= TREE_RADIUS; dz++) {
                for (int dy = -4; dy <= 5; dy++) {
                    BlockPos p = hut.offset(dx, dy, dz);
                    if (bad.contains(p.asLong())) continue;
                    if (level.getBlockState(p).is(BlockTags.LOGS) && level.getBlockState(p.below()).is(BlockTags.DIRT)) {
                        bases.add(p);
                    }
                }
            }
        }
        bases.sort(Comparator.comparingDouble(p -> p.distSqr(c.blockPosition())));
        int tested = 0;
        for (BlockPos p : bases) {
            if (tested++ >= 12) break;
            if (collectTree(level, p).natural()) return p;
            bad.add(p.asLong());
        }
        return null;
    }

    private void fellTree(BlockPos base) {
        Level level = c.level();
        Tree tree = collectTree(level, base);
        BlockState baseState = level.getBlockState(base);
        List<BlockPos> logs = new ArrayList<>(tree.logs());
        logs.sort(Comparator.comparingInt(BlockPos::getY));
        for (BlockPos p : logs) {
            breakAndCollect(p, p.equals(base));
        }
        c.practice(logs.size());
        // le bûcheron replante une pousse
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(baseState.getBlock());
        String name = key.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        Block sapling = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath(key.getNamespace(), name + "_sapling")).orElse(Blocks.AIR);
        if (sapling != Blocks.AIR && level.getBlockState(base).isAir() && sapling.defaultBlockState().canSurvive(level, base)) {
            level.setBlock(base, sapling.defaultBlockState(), 3);
        }
    }

    // ================= mineur =================

    private Direction mineDirection() {
        BlockPos hut = c.getHut();
        if (hut != null) {
            BlockState st = c.level().getBlockState(hut);
            if (st.getBlock() instanceof HutBlock) {
                return st.getValue(HutBlock.FACING).getOpposite();
            }
        }
        return Direction.NORTH;
    }

    private BlockPos mineCell(int step) {
        BlockPos hut = c.getHut();
        int depth = Math.min(step, maxDepth());
        return hut.relative(mineDirection(), step + 1).below(depth);
    }

    private int maxDepth() {
        BlockPos hut = c.getHut();
        int floor = c.level().getMinBuildHeight() + 6;
        return Math.max(2, Math.min(MINE_DEPTH, hut.getY() - floor));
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

    private BlockPos findMineTarget() {
        if (c.isMineDone()) return null;
        Level level = c.level();
        for (int guard = 0; guard < 8; guard++) {
            int n = c.getMineStep();
            if (n > maxDepth() + MINE_FLAT_LENGTH) {
                c.setMineDone(true);
                return null;
            }
            BlockPos cell = mineCell(n);

            // 1. minerais proches du tunnel
            BlockPos ore = null;
            double oreD = Double.MAX_VALUE;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        BlockPos p = cell.offset(dx, dy, dz);
                        if (bad.contains(p.asLong())) continue;
                        BlockState st = level.getBlockState(p);
                        if (st.is(Tags.Blocks.ORES) && canBreak(level, p, st) && !nearFluid(level, p) && oreInReach(n, p)) {
                            double d = p.distSqr(c.blockPosition());
                            if (d < oreD) {
                                oreD = d;
                                ore = p;
                            }
                        }
                    }
                }
            }
            if (ore != null) return ore;

            // 2. cases du tunnel (haut vers bas)
            BlockPos[] cells = {cell.above(2), cell.above(), cell};
            boolean allClear = true;
            for (BlockPos p : cells) {
                BlockState st = level.getBlockState(p);
                if (st.isAir() || (st.getFluidState().isEmpty() && st.getCollisionShape(level, p).isEmpty())) continue;
                if (nearFluid(level, p) || !canBreak(level, p, st)) {
                    c.setMineDone(true); // eau, lave ou obstacle : on s'arrête
                    return null;
                }
                if (bad.contains(p.asLong())) {
                    allClear = false;
                    continue;
                }
                return p;
            }
            if (allClear) c.setMineStep(n + 1);
            else return null;
        }
        return null;
    }

    /** Un minerai n'est visé que s'il est à portée depuis la dernière case dégagée du tunnel. */
    private boolean oreInReach(int step, BlockPos ore) {
        if (step < 1) return true;
        Vec3 eye = Vec3.atBottomCenterOf(mineCell(step - 1)).add(0, 1.62, 0);
        double r = reach() - 0.3;
        return eye.distanceToSqr(Vec3.atCenterOf(ore)) <= r * r;
    }

    private void mineBlock(BlockPos p) {
        Level level = c.level();
        BlockState st = level.getBlockState(p);
        if (!canBreak(level, p, st)) return;
        boolean ore = st.is(Tags.Blocks.ORES);
        breakAndCollect(p, true);
        c.practice(ore ? 5 : 1);
        minerFails = 0;
    }

    // ================= fermier =================

    private static boolean isMatureCrop(BlockState st) {
        return st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st);
    }

    private BlockPos findFarmTarget() {
        Level level = c.level();
        BlockPos hut = c.getHut();
        boolean seeds = c.hasSeeds();
        BlockPos bestHarvest = null;
        BlockPos bestPlant = null;
        double hd = Double.MAX_VALUE;
        double pd = Double.MAX_VALUE;
        for (int dx = -FARM_RADIUS; dx <= FARM_RADIUS; dx++) {
            for (int dz = -FARM_RADIUS; dz <= FARM_RADIUS; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos p = hut.offset(dx, dy, dz);
                    if (bad.contains(p.asLong())) continue;
                    BlockState st = level.getBlockState(p);
                    double d = p.distSqr(c.blockPosition());
                    if (isMatureCrop(st)) {
                        if (d < hd) {
                            hd = d;
                            bestHarvest = p;
                        }
                    } else if (seeds && st.isAir() && level.getBlockState(p.below()).getBlock() instanceof FarmBlock) {
                        if (d < pd) {
                            pd = d;
                            bestPlant = p;
                        }
                    }
                }
            }
        }
        return bestHarvest != null ? bestHarvest : bestPlant;
    }

    private void farm(BlockPos p) {
        Level level = c.level();
        BlockState st = level.getBlockState(p);
        if (isMatureCrop(st)) {
            breakAndCollect(p, true);
            c.practice(2);
            return;
        }
        int slot = c.findSeedSlot();
        if (slot < 0 || !st.isAir()) return;
        ItemStack seed = c.getInventory().getItem(slot);
        if (seed.getItem() instanceof BlockItem bi) {
            BlockState crop = bi.getBlock().defaultBlockState();
            if (crop.canSurvive(level, p)) {
                level.setBlock(p, crop, 3);
                level.playSound(null, p, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1.0f, 1.0f);
                seed.shrink(1);
                c.swing(InteractionHand.MAIN_HAND);
            }
        }
    }

    // ================= rangement =================

    private void startStorage() {
        state = State.TO_STORAGE;
        stateTicks = 0;
        BlockPos hall = c.getTownHall();
        if (hall != null) moveTo(hall);
    }

    private void tickStorage() {
        BlockPos hall = c.getTownHall();
        if (hall == null) {
            resetToSearch(40);
            return;
        }
        Vec3 center = Vec3.atCenterOf(hall);
        stateTicks++;
        if (c.getEyePosition().distanceToSqr(center) <= 3.6 * 3.6) {
            c.getNavigation().stop();
            deposit(hall);
            resetToSearch(20);
            return;
        }
        if (c.getNavigation().isDone() && stateTicks % 20 == 0) moveTo(hall);
        if (stateTicks > 1200) {
            // coincé : retour express
            Level level = c.level();
            BlockPos up = hall.above();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = hall.relative(d);
                if (level.getBlockState(q).getCollisionShape(level, q).isEmpty()) {
                    up = q;
                    break;
                }
            }
            c.teleportTo(up.getX() + 0.5, up.getY(), up.getZ() + 0.5);
        }
    }

    private void deposit(BlockPos hallPos) {
        Level level = c.level();
        if (!(level.getBlockEntity(hallPos) instanceof TownHallBlockEntity hall)) return;
        boolean farmer = c.getJob() == JobType.FARMER;
        int keep = 0;
        for (int i = 0; i < c.getInventory().getContainerSize(); i++) {
            ItemStack s = c.getInventory().getItem(i);
            if (s.isEmpty()) continue;
            if (farmer && ColonistEntity.isSeed(s) && keep < SEED_KEEP) {
                int kept = Math.min(s.getCount(), SEED_KEEP - keep);
                keep += kept;
                ItemStack extra = s.copyWithCount(s.getCount() - kept);
                c.getInventory().setItem(i, s.copyWithCount(kept));
                if (!extra.isEmpty()) {
                    ItemStack rest = hall.insert(extra);
                    if (!rest.isEmpty()) c.getInventory().getItem(i).grow(rest.getCount());
                }
                continue;
            }
            c.getInventory().setItem(i, hall.insert(s));
        }
        if (farmer && keep == 0) {
            ItemStack seeds = hall.takeSeeds(SEED_KEEP);
            if (!seeds.isEmpty()) c.storeItem(seeds);
        }
        level.playSound(null, hallPos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.8f, 1.0f);
    }
}
