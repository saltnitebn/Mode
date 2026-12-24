package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.construction.Guild;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.List;

/** Bûcheron : replante les pousses ramassées en quinconce près de son lieu de travail (forêt durable). */
public class PlantSaplingsAction extends Action {
    @Nullable
    private BlockPos spot;

    public PlantSaplingsAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return npc.count(s -> s.is(ItemTags.SAPLINGS)) > 0 && findSpot() != null ? 0.35 : 0;
    }

    @Override
    public String key() {
        return "plant";
    }

    @Override
    public void start() {
        spot = findSpot();
    }

    @Override
    protected Status tick() {
        if (spot == null) return Status.FAILURE;
        if (!moveNear(spot, 3.0)) return ticks > 600 ? Status.FAILURE : Status.RUNNING;
        Level level = npc.level();
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (s.is(ItemTags.SAPLINGS) && s.getItem() instanceof BlockItem bi) {
                Block b = bi.getBlock();
                if (!b.defaultBlockState().canSurvive(level, spot)) return Status.FAILURE;
                level.setBlockAndUpdate(spot, b.defaultBlockState());
                level.playSound(null, spot, SoundEvents.GRASS_PLACE, SoundSource.BLOCKS, 1f, 1f);
                npc.swing(InteractionHand.MAIN_HAND);
                s.shrink(1);
                return Status.SUCCESS;
            }
        }
        return Status.FAILURE;
    }

    /** Un emplacement libre d'une grille de 5 blocs autour du lieu de travail, sans arbre ni pousse à côté. */
    @Nullable
    private BlockPos findSpot() {
        Level level = npc.level();
        BlockPos wp = npc.record().workplace() != null ? npc.record().workplace() : npc.blockPosition();
        List<BoundingBox> sites = level instanceof ServerLevel sl ? Guild.sites(sl, wp) : List.of();
        for (int r = 5; r <= 15; r += 5) {
            for (int dx = -r; dx <= r; dx += 5) {
                for (int dz = -r; dz <= r; dz += 5) {
                    int x = wp.getX() + dx;
                    int z = wp.getZ() + dz;
                    BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                    if (npc.getTownHall() != null && p.closerThan(npc.getTownHall(), 6)) continue;
                    if (!level.getBlockState(p).canBeReplaced() || !level.getFluidState(p).isEmpty()) continue;
                    if (!level.getBlockState(p.below()).is(net.minecraft.tags.BlockTags.DIRT)) continue;
                    boolean free = true;
                    for (BoundingBox b : sites) if (b.isInside(p)) free = false; // pas d'arbre au milieu d'un chantier
                    if (!free) continue;
                    for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, 0, -2), p.offset(2, 3, 2))) {
                        if (level.getBlockState(q).is(net.minecraft.tags.BlockTags.SAPLINGS)
                                || level.getBlockState(q).is(net.minecraft.tags.BlockTags.LOGS)) {
                            free = false;
                            break;
                        }
                    }
                    if (free) return p;
                }
            }
        }
        return null;
    }
}
