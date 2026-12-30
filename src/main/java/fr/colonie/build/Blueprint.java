package fr.colonie.build;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le plan d'un bâtiment, dans son orientation de référence : il occupe x ∈ [0, w), z ∈ [0, d) ;
 * y = 0 est le plancher (au niveau du sol) ; la façade (et la porte) est du côté z = 0, tournée vers le nord.
 * Le plan est ensuite tourné et posé par {@link Placer}.
 */
public final class Blueprint {
    public enum Use { HOUSE, WORKSHOP, HALL, FARM, CHURCH, TAVERN, GUILD_MERCHANT, GUILD_ADVENTURER, BANK, CASTLE, MARKET, WELL, FARMSTEAD,
        CEMETERY, DOCK, MINE, RUIN, BARRACKS, DORMITORY, DECOR }

    /** Repères pour le peuplement : où placer qui. */
    public enum MarkerKind { RESIDENT, WORKER, ROLE,
        /** Le texte d'un panneau du bâtiment (clé de traduction). */
        SIGN }

    public record Marker(MarkerKind kind, BlockPos pos, String data) {}

    public final String name;
    public final Use use;
    public final int w, h, d;
    public int doorX;
    /** Vrai : le volume au-dessus du plancher est vidé avant la pose (arbres, herbe). */
    public boolean clearAbove = true;
    /** Vrai : remplir sous le plancher jusqu'au sol (fondations). */
    public boolean foundation = true;
    public BlockState foundationBlock = Blocks.COBBLESTONE.defaultBlockState();
    final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    public final List<Marker> markers = new ArrayList<>();
    /** Métier de l'atelier, ou null. */
    public fr.colonie.colony.JobType job;

    public Blueprint(String name, Use use, int w, int h, int d) {
        this.name = name;
        this.use = use;
        this.w = w;
        this.h = h;
        this.d = d;
        this.doorX = w / 2;
    }

    public Map<BlockPos, BlockState> blocks() {
        return blocks;
    }

    // ---------------- primitives ----------------

    public Blueprint set(int x, int y, int z, BlockState s) {
        blocks.put(new BlockPos(x, y, z), s);
        return this;
    }

    public Blueprint set(int x, int y, int z, Block b) {
        return set(x, y, z, b.defaultBlockState());
    }

    public BlockState get(int x, int y, int z) {
        return blocks.get(new BlockPos(x, y, z));
    }

    public Blueprint fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState s) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) set(x, y, z, s);
        return this;
    }

    public Blueprint fill(int x1, int y1, int z1, int x2, int y2, int z2, Block b) {
        return fill(x1, y1, z1, x2, y2, z2, b.defaultBlockState());
    }

    /** Murs d'un rectangle (de y1 à y2), sans l'intérieur. */
    public Blueprint walls(int x1, int z1, int x2, int z2, int y1, int y2, BlockState s) {
        for (int y = y1; y <= y2; y++) {
            for (int x = x1; x <= x2; x++) {
                set(x, y, z1, s);
                set(x, y, z2, s);
            }
            for (int z = z1; z <= z2; z++) {
                set(x1, y, z, s);
                set(x2, y, z, s);
            }
        }
        return this;
    }

    /** Poteaux (rondins) aux quatre coins. */
    public Blueprint corners(int x1, int z1, int x2, int z2, int y1, int y2, BlockState s) {
        fill(x1, y1, z1, x1, y2, z1, s);
        fill(x2, y1, z1, x2, y2, z1, s);
        fill(x1, y1, z2, x1, y2, z2, s);
        fill(x2, y1, z2, x2, y2, z2, s);
        return this;
    }

    /** Vide l'intérieur (air) entre deux coins. */
    public Blueprint air(int x1, int y1, int z1, int x2, int y2, int z2) {
        return fill(x1, y1, z1, x2, y2, z2, Blocks.AIR);
    }

    public static BlockState stairs(BlockState base, Direction facing, boolean upsideDown) {
        return base.setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, upsideDown ? Half.TOP : Half.BOTTOM);
    }

    public static BlockState slab(BlockState base, boolean top) {
        return base.setValue(SlabBlock.TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
    }

    /**
     * Toit à deux pans, faîte parallèle à l'axe X, au-dessus du rectangle (x1..x2, z1..z2), à partir de yBase.
     * Débord d'un bloc ; pignons remplis avec {@code gable}.
     */
    public Blueprint gableRoofX(int x1, int z1, int x2, int z2, int yBase, BlockState stairs, BlockState slab, BlockState gable) {
        int depth = z2 - z1 + 1;
        int layers = (depth + 1) / 2;
        for (int k = 0; k <= layers; k++) {
            int y = yBase + k;
            int zn = z1 - 1 + k, zs = z2 + 1 - k;
            if (zn > zs) break;
            for (int x = x1 - 1; x <= x2 + 1; x++) {
                if (zn == zs) {
                    set(x, y, zn, slab(slab, false));
                } else {
                    set(x, y, zn, stairs(stairs, Direction.SOUTH, false));
                    set(x, y, zs, stairs(stairs, Direction.NORTH, false));
                }
            }
            // pignons
            for (int z = zn + 1; z < zs; z++) {
                set(x1, y, z, gable);
                set(x2, y, z, gable);
                for (int x = x1 + 1; x < x2; x++) if (get(x, y, z) == null) set(x, y, z, Blocks.AIR.defaultBlockState());
            }
        }
        return this;
    }

    /** Toit à deux pans, faîte parallèle à l'axe Z. */
    public Blueprint gableRoofZ(int x1, int z1, int x2, int z2, int yBase, BlockState stairs, BlockState slab, BlockState gable) {
        int width = x2 - x1 + 1;
        int layers = (width + 1) / 2;
        for (int k = 0; k <= layers; k++) {
            int y = yBase + k;
            int xw = x1 - 1 + k, xe = x2 + 1 - k;
            if (xw > xe) break;
            for (int z = z1 - 1; z <= z2 + 1; z++) {
                if (xw == xe) {
                    set(xw, y, z, slab(slab, false));
                } else {
                    set(xw, y, z, stairs(stairs, Direction.EAST, false));
                    set(xe, y, z, stairs(stairs, Direction.WEST, false));
                }
            }
            for (int x = xw + 1; x < xe; x++) {
                set(x, y, z1, gable);
                set(x, y, z2, gable);
                for (int z = z1 + 1; z < z2; z++) if (get(x, y, z) == null) set(x, y, z, Blocks.AIR.defaultBlockState());
            }
        }
        return this;
    }

    /** Porte (deux moitiés) ouvrant vers le nord. */
    public Blueprint door(int x, int y, int z, Block door, Direction facing) {
        BlockState base = door.defaultBlockState().setValue(DoorBlock.FACING, facing);
        set(x, y, z, base.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(x, y + 1, z, base.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        return this;
    }

    /** Lit : la tête en (x, y, z), le pied vers {@code toFoot}. */
    public Blueprint bed(int x, int y, int z, Direction toFoot, Block bed) {
        Direction facing = toFoot.getOpposite(); // un lit « regarde » vers sa tête
        BlockState s = bed.defaultBlockState().setValue(BedBlock.FACING, facing);
        set(x, y, z, s.setValue(BedBlock.PART, BedPart.HEAD));
        set(x + toFoot.getStepX(), y, z + toFoot.getStepZ(), s.setValue(BedBlock.PART, BedPart.FOOT));
        markers.add(new Marker(MarkerKind.RESIDENT, new BlockPos(x, y, z), ""));
        return this;
    }

    public Blueprint marker(MarkerKind kind, int x, int y, int z, String data) {
        markers.add(new Marker(kind, new BlockPos(x, y, z), data));
        return this;
    }

    /** Nombre de lits. */
    public int beds() {
        int n = 0;
        for (Marker m : markers) if (m.kind == MarkerKind.RESIDENT) n++;
        return n;
    }

    // ---------------- rotation ----------------

    /** Position tournée d'un point local (même convention que les structures du jeu). */
    public static BlockPos rotate(BlockPos p, Rotation rot) {
        return switch (rot) {
            case NONE -> p;
            case CLOCKWISE_90 -> new BlockPos(-p.getZ(), p.getY(), p.getX());
            case CLOCKWISE_180 -> new BlockPos(-p.getX(), p.getY(), -p.getZ());
            case COUNTERCLOCKWISE_90 -> new BlockPos(p.getZ(), p.getY(), -p.getX());
        };
    }

    /** Rotation qui fait regarder la façade (nord) vers {@code facing}. */
    public static Rotation rotationFor(Direction facing) {
        return switch (facing) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }
}
