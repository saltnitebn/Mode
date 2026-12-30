package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.Farm;
import fr.colonie.colony.ToolKind;
import fr.colonie.colony.TownLife;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Fermier : récolte et replante ; laboure lui-même un champ de 5×5 à côté de son lieu de travail ;
 * sans graines, il en cherche dans les herbes hautes.
 */
public class FarmAction extends Action {
    private static final int FIELD_HALF = 2;

    private enum Task { HARVEST, PLANT, TILL, GATHER_SEEDS }

    private record Target(Task task, BlockPos pos) {}

    @Nullable
    private Target target;
    private int work;

    public FarmAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return find() != null ? 0.5 : 0;
    }

    @Override
    public String key() {
        return "farm";
    }

    @Override
    protected Status tick() {
        if (target == null) {
            target = find();
            work = 0;
            if (target == null) return ticks > 1 ? Status.SUCCESS : Status.FAILURE;
        }
        if (!moveNear(target.pos(), 2.5)) {
            if (moveTicks() > 900) target = null;
            return ticks > 1500 ? Status.SUCCESS : Status.RUNNING;
        }
        npc.getLookControl().setLookAt(Vec3.atCenterOf(target.pos()));
        if (++work % 6 == 0) npc.swing(InteractionHand.MAIN_HAND);
        if (work < 12 / npc.workEfficiency()) return Status.RUNNING;
        perform(target);
        target = null;
        return ticks > 900 ? Status.SUCCESS : Status.RUNNING;
    }

    private void perform(Target t) {
        if (!(npc.level() instanceof ServerLevel sl)) return;
        BlockPos p = t.pos();
        BlockState st = sl.getBlockState(p);
        switch (t.task()) {
            case HARVEST, GATHER_SEEDS -> {
                if (t.task() == Task.HARVEST && !(st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st))) return;
                for (ItemStack d : Block.getDrops(st, sl, p, null, npc, npc.getMainHandItem())) npc.storeItem(d);
                sl.destroyBlock(p, false, npc);
                npc.practice(t.task() == Task.HARVEST ? 2 : 0);
                if (t.task() == Task.HARVEST) plant(sl, p);
            }
            case PLANT -> plant(sl, p);
            case TILL -> {
                if (!npc.equipBest(ToolKind.HOE)) return;
                BlockPos ground = p.below();
                if (!sl.getBlockState(p).isAir()) sl.destroyBlock(p, false, npc); // herbe, fleurs
                sl.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
                sl.playSound(null, ground, SoundEvents.HOE_TILL, SoundSource.BLOCKS, 1f, 1f);
                npc.getMainHandItem().hurtAndBreak(1, npc, EquipmentSlot.MAINHAND);
                plant(sl, p);
            }
        }
    }

    private void plant(ServerLevel sl, BlockPos p) {
        if (!sl.getBlockState(p).isAir() || !(sl.getBlockState(p.below()).getBlock() instanceof FarmBlock)) return;
        Farm farm = Farm.of(npc.record());
        // la culture de cette parcelle ; à défaut, ce qu'il a sur lui
        if (farm != null && sow(sl, p, farm.seed(p))) return;
        sow(sl, p, null);
    }

    private boolean sow(ServerLevel sl, BlockPos p, @Nullable net.minecraft.world.item.Item wanted) {
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (wanted != null && !s.is(wanted)) continue;
            if (s.getItem() instanceof BlockItem bi && bi.getBlock() instanceof CropBlock crop
                    && crop.defaultBlockState().canSurvive(sl, p)) {
                sl.setBlockAndUpdate(p, crop.defaultBlockState());
                sl.playSound(null, p, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1f, 1f);
                s.shrink(1);
                return true;
            }
        }
        return false;
    }

    private boolean hasSeeds() {
        return npc.count(s -> s.getItem() instanceof BlockItem bi && bi.getBlock() instanceof CropBlock) > 0;
    }

    private static final String MEM_FIELD = "field";

    private BlockPos fieldCenter() {
        return field(npc);
    }

    /**
     * Centre du champ : le coin de 5×5 le plus cultivable à moins de 12 blocs du lieu de travail
     * (terre labourable ou déjà labourée, de préférence près de l'eau), pas sur le champ d'un autre fermier.
     * Choisi une fois, puis gardé.
     */
    public static BlockPos field(ColonistEntity npc) {
        Farm farm = Farm.of(npc.record());
        if (farm != null) return farm.post();
        Object cached = npc.brain().memory().get(MEM_FIELD);
        if (cached instanceof BlockPos p) return p;
        Level level = npc.level();
        BlockPos wp = npc.record().workplace() != null ? npc.record().workplace() : npc.blockPosition();
        if (TownLife.waitsForLand(npc)) return wp;
        // les champs des autres fermiers du coin : chacun le sien
        java.util.List<BlockPos> others = new java.util.ArrayList<>();
        for (ColonistEntity o : level.getEntitiesOfClass(ColonistEntity.class, new net.minecraft.world.phys.AABB(wp).inflate(32),
                o -> o != npc && o.record().job() == fr.colonie.colony.JobType.FARMER)) {
            if (o.brain().memory().get(MEM_FIELD) instanceof BlockPos f) others.add(f);
        }
        boolean hut = npc.record().hut() != null;
        BlockPos best = wp;
        int bestScore = -1;
        for (int dx = -12; dx <= 12; dx += 3) {
            for (int dz = -12; dz <= 12; dz += 3) {
                if (hut && Math.abs(dx) < 3 && Math.abs(dz) < 3) continue; // pas sur l'atelier
                int x = wp.getX() + dx;
                int z = wp.getZ() + dz;
                BlockPos c = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (npc.getTownHall() != null && c.distSqr(npc.getTownHall()) < 25) continue;
                boolean taken = false;
                for (BlockPos f : others) {
                    if (Math.max(Math.abs(f.getX() - x), Math.abs(f.getZ() - z)) < 2 * FIELD_HALF + 1) taken = true;
                }
                if (taken) continue;
                int score = 0;
                boolean water = false;
                for (int fx = -FIELD_HALF; fx <= FIELD_HALF; fx++) {
                    for (int fz = -FIELD_HALF; fz <= FIELD_HALF; fz++) {
                        int cx = x + fx;
                        int cz = z + fz;
                        BlockPos p = new BlockPos(cx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz), cz);
                        BlockState ground = level.getBlockState(p.below());
                        if (Math.abs(p.getY() - c.getY()) > 1) continue;
                        if (ground.getBlock() instanceof FarmBlock) score += 2;
                        else if (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT)) score++;
                    }
                }
                for (BlockPos q : BlockPos.betweenClosed(c.offset(-4, -2, -4), c.offset(4, 0, 4))) {
                    if (level.getFluidState(q).is(net.minecraft.tags.FluidTags.WATER)) {
                        water = true;
                        break;
                    }
                }
                if (water) score += 5;
                if (score > bestScore) {
                    bestScore = score;
                    best = c;
                }
            }
        }
        npc.brain().memory().put(MEM_FIELD, best);
        return best;
    }

    /**
     * Une culture qui pousse encore dans son champ (pour la soigner pendant la journée de travail), ou null.
     * Prise au hasard, pour qu'il aille de rang en rang.
     */
    @Nullable
    public static BlockPos tendable(ColonistEntity npc) {
        Level level = npc.level();
        BlockPos c = field(npc);
        java.util.List<BlockPos> found = new java.util.ArrayList<>();
        Farm farm = Farm.of(npc.record());
        for (BlockPos p : farm != null ? farm.cells()
                : BlockPos.betweenClosed(c.offset(-FIELD_HALF - 1, -2, -FIELD_HALF - 1), c.offset(FIELD_HALF + 1, 2, FIELD_HALF + 1))) {
            BlockState st = level.getBlockState(p);
            if (st.getBlock() instanceof CropBlock cb && !cb.isMaxAge(st)) found.add(p.immutable());
        }
        return found.isEmpty() ? null : found.get(npc.getRandom().nextInt(found.size()));
    }

    /** Soigner une culture (désherber, arroser) : de temps en temps elle gagne un stade de croissance. */
    public static void tend(ColonistEntity npc, BlockPos p) {
        if (!(npc.level() instanceof ServerLevel sl)) return;
        BlockState st = sl.getBlockState(p);
        if (!(st.getBlock() instanceof CropBlock cb) || cb.isMaxAge(st)) return;
        if (!fr.colonie.colony.Seasons.growingSeason(sl, p)) return; // l'hiver, soigner ne fait rien pousser dehors
        if (npc.getRandom().nextFloat() >= 0.35f * npc.workEfficiency()) return;
        sl.setBlock(p, cb.getStateForAge(cb.getAge(st) + 1), 2);
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                p.getX() + 0.5, p.getY() + 0.4, p.getZ() + 0.5, 3, 0.25, 0.15, 0.25, 0);
    }

    /** Le travail de sa ferme, au plus près : récolter, puis semer la terre nue, puis relabourer ce qui a été piétiné. */
    @Nullable
    private Target onFarm(Farm farm, Level level, boolean seeds, boolean hoe) {
        Target best = null;
        double bd = Double.MAX_VALUE;
        for (BlockPos p : farm.cells()) {
            BlockState st = level.getBlockState(p), ground = level.getBlockState(p.below());
            Task task = null;
            if (st.getBlock() instanceof CropBlock cb) {
                if (cb.isMaxAge(st)) task = Task.HARVEST;
            } else if (seeds && (st.isAir() || st.canBeReplaced() && st.getFluidState().isEmpty())) {
                if (ground.getBlock() instanceof FarmBlock && st.isAir()) task = Task.PLANT;
                else if (hoe && (ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT) || ground.getBlock() instanceof FarmBlock)) task = Task.TILL;
            }
            if (task == null) continue;
            double d = p.distSqr(npc.blockPosition()) + task.ordinal() * 10_000;
            if (d < bd) {
                bd = d;
                best = new Target(task, p);
            }
        }
        return best;
    }

    @Nullable
    private Target find() {
        Level level = npc.level();
        Farm farm = Farm.of(npc.record());
        if (farm == null && TownLife.waitsForLand(npc)) return null;
        BlockPos c = fieldCenter();
        if (farm != null && !level.hasChunksAt(c.offset(-12, 0, -12), c.offset(12, 0, 12))) return null;
        // l'hiver, on ne sème ni ne laboure un champ à ciel ouvert : les graines y gèleraient (une serre, oui)
        boolean sow = !(level instanceof ServerLevel sl) || fr.colonie.colony.Seasons.growingSeason(sl, c.above());
        boolean seeds = sow && hasSeeds();
        boolean hoe = npc.count(ToolKind.HOE::matches) > 0;
        Target plant = null;
        Target till = null;
        if (farm != null) return onFarm(farm, level, seeds, hoe);
        // champ et alentours proches : récolter d'abord
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos p = c.offset(dx, dy, dz);
                    BlockState st = level.getBlockState(p);
                    if (st.getBlock() instanceof CropBlock cb && cb.isMaxAge(st)) return new Target(Task.HARVEST, p);
                    if (seeds && plant == null && st.isAir() && level.getBlockState(p.below()).getBlock() instanceof FarmBlock) {
                        plant = new Target(Task.PLANT, p);
                    }
                }
            }
        }
        if (plant != null) return plant;
        if (seeds && hoe) {
            for (int dx = -FIELD_HALF; dx <= FIELD_HALF && till == null; dx++) {
                for (int dz = -FIELD_HALF; dz <= FIELD_HALF && till == null; dz++) {
                    int x = c.getX() + dx;
                    int z = c.getZ() + dz;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState ground = level.getBlockState(p.below());
                    BlockState above = level.getBlockState(p);
                    if ((ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT))
                            && (above.isAir() || (above.canBeReplaced() && above.getFluidState().isEmpty()))
                            && Math.abs(y - c.getY()) <= 2) {
                        till = new Target(Task.TILL, p);
                    }
                }
            }
            if (till != null) return till;
        }
        if (npc.count(s -> s.getItem() instanceof BlockItem bi && bi.getBlock() instanceof CropBlock) < 6) {
            // herbes hautes en surface, jusqu'à 24 blocs
            BlockPos best = null;
            double bestD = Double.MAX_VALUE;
            for (int dx = -24; dx <= 24; dx++) {
                for (int dz = -24; dz <= 24; dz++) {
                    int x = c.getX() + dx;
                    int z = c.getZ() + dz;
                    BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                    BlockState st = level.getBlockState(p);
                    if ((st.is(Blocks.SHORT_GRASS) || st.is(Blocks.TALL_GRASS) || st.is(Blocks.FERN)) && p.distSqr(c) < bestD) {
                        bestD = p.distSqr(c);
                        best = p;
                    }
                }
            }
            if (best != null) return new Target(Task.GATHER_SEEDS, best);
        }
        return null;
    }
}
