package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Blueprint;
import fr.colonie.build.Buildings;
import fr.colonie.build.Palette;
import fr.colonie.build.Placer;
import fr.colonie.build.SchematicPlacer;
import fr.colonie.colony.JobType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Les échoppes des villes faites à la main (schématiques), qui n'ont pas d'atelier du mod : de vraies échoppes, du même
 * modèle que partout ({@link Buildings#marketStall}), espacées. Dans la ville du pape, d'abord celles des bas-côtés de la
 * cathédrale, adossées aux murs ; ailleurs, les places dégagées près du centre.
 */
final class TownStalls {
    private TownStalls() {}

    private static final List<JobType> CITY = List.of(JobType.MERCHANT, JobType.COOK, JobType.SMITH, JobType.MERCHANT,
            JobType.ARTISAN, JobType.COOK, JobType.MERCHANT);
    private static final List<JobType> VILLAGE = List.of(JobType.MERCHANT, JobType.COOK, JobType.SMITH);

    /**
     * Emplacements dans la cathédrale, comptés depuis le coin de ses murs ({@code centrePiece}) : colonne du fond de l'échoppe et milieu, façade vers la nef.
     * Entre deux piliers, contre le mur extérieur : la nef et le passage des bas-côtés restent libres.
     */
    private static final int[][] CATHEDRAL = {{16, 25, 1}, {50, 25, -1}, {16, 35, 1}, {50, 35, -1}, {16, 80, 1}, {50, 80, -1}};
    /** Écart minimal entre deux échoppes de plein air. */
    private static final int GAP = 14;

    /** Pose les échoppes de cette ville ; chacune est signalée à {@code placed} (le peuplement y fait naître le vendeur). */
    static void build(ServerLevel level, SchematicPlacer pl, BlockPos hall, int ground, Palette palette, SiteKind kind,
                      List<BoundingBox> reserved, Consumer<Placer.Placed> placed) {
        List<JobType> jobs = new ArrayList<>(kind == SiteKind.VILLE ? CITY : kind == SiteKind.VILLAGE ? VILLAGE : List.of());
        List<BlockPos> taken = new ArrayList<>();
        int[] cp = pl.schematic().centrePiece;
        if (cp != null) {
            for (int[] slot : CATHEDRAL) {
                if (jobs.isEmpty()) break;
                Direction front = slot[2] > 0 ? Direction.EAST : Direction.WEST;
                BlockPos floor = floor(level, pl.world(cp[0] + slot[0], 0, cp[1] + slot[1]), ground);
                if (floor == null) continue;
                // le fond du plan (z = 3) contre le mur, son milieu (x = 2) au milieu de la travée
                Rotation rot = Blueprint.rotationFor(front);
                BlockPos origin = floor.subtract(Blueprint.rotate(new BlockPos(2, 0, 3), rot));
                if (!free(level, origin, rot, 0)) continue;
                put(level, Buildings.marketStall(palette, jobs.remove(0), false), origin, rot, placed);
                taken.add(origin);
            }
        }
        int inside = taken.size();
        for (int r = 4; r < 70 && !jobs.isEmpty(); r += 2) {
            for (int dx = -r; dx <= r && !jobs.isEmpty(); dx += 2) {
                for (int dz = -r; dz <= r && !jobs.isEmpty(); dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = hall.getX() + dx, z = hall.getZ() + dz;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                    if (Math.abs(y + 1 - hall.getY()) > 3) continue;
                    BlockPos origin = new BlockPos(x, y, z);
                    boolean near = false;
                    for (BlockPos t : taken) near |= Math.hypot(t.getX() - x, t.getZ() - z) < GAP;
                    for (BoundingBox b : reserved) near |= b.inflatedBy(4).isInside(x, b.minY(), z);
                    if (near) continue;
                    for (Direction front : Direction.Plane.HORIZONTAL) {
                        Rotation rot = Blueprint.rotationFor(front);
                        if (!open(level, origin, rot)) continue;
                        put(level, Buildings.marketStall(palette, jobs.remove(0), false), origin, rot, placed);
                        taken.add(origin);
                        break;
                    }
                }
            }
        }
        ColonieMod.LOGGER.info("Échoppes posées : {} (dont {} dans la cathédrale), {} sans place", taken.size(), inside, jobs.size());
    }

    private static void put(ServerLevel level, Blueprint bp, BlockPos origin, Rotation rot, Consumer<Placer.Placed> placed) {
        Placer p = new Placer(bp, origin, rot, placed);
        for (int i = 0; i < 50 && !p.step(level); i++) ; // une vingtaine de blocs : posée d'un coup
    }

    /** Le sol (bloc plein sous de l'air) de cette colonne, près de la hauteur du sol de la ville. */
    @Nullable
    private static BlockPos floor(ServerLevel level, BlockPos col, int around) {
        for (int d = 0; d <= 8; d++) {
            for (int s = -1; s <= 1; s += 2) {
                BlockPos p = new BlockPos(col.getX(), around + d * s, col.getZ());
                if (solid(level, p) && level.getBlockState(p.above()).isAir() && level.getBlockState(p.above(2)).isAir()) return p;
            }
        }
        return null;
    }

    private static boolean solid(ServerLevel level, BlockPos p) {
        BlockState st = level.getBlockState(p);
        return st.isFaceSturdy(level, p, Direction.UP) && st.getFluidState().isEmpty();
    }

    /** La place est-elle libre et de plain-pied ? L'échoppe, deux rangs devant pour les clients, et {@code margin} autour. */
    private static boolean free(ServerLevel level, BlockPos origin, Rotation rot, int margin) {
        for (int x = -margin; x < 5 + margin; x++) {
            for (int z = -2; z < 4 + margin; z++) {
                BlockPos p = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
                if (!solid(level, p)) return false;
                boolean body = x >= 0 && x < 5 && z >= 0 && z < 4;
                for (int y = 1; y <= (body ? 5 : 2); y++) if (!level.getBlockState(p.above(y)).isAir()) return false;
            }
        }
        return true;
    }

    /** Une place de plein air : libre, sous le ciel, et l'on passe tout autour. */
    private static boolean open(ServerLevel level, BlockPos origin, Rotation rot) {
        if (!free(level, origin, rot, 1)) return false;
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 4; z++) {
                BlockPos p = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) != p.getY() + 1) return false;
            }
        }
        return true;
    }
}
