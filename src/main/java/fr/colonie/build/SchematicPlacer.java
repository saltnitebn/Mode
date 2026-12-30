package fr.colonie.build;

import fr.colonie.ColonieMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/**
 * Pose une schématique (ou une partie : boîte x0..x1 × z0..z1) à l'identique, quelques milliers de blocs par
 * étape. Le coin (x0, 0, z0) de la zone va en {@code origin}, tourné de {@code rot}. L'air de la schématique
 * est posé aussi (il dégage le terrain), puis les colonnes qui flottent sont prolongées jusqu'au sol (terre,
 * pierre en dessous).
 */
public final class SchematicPlacer implements BuildTask {
    private static final int PER_STEP = 800;

    private final Schematic s;
    private final BlockPos origin;
    private final Rotation rot;
    private final int x0, z0, x1, z1;
    private final Consumer<SchematicPlacer> onDone;
    private int cursor;
    private boolean skirtDone;
    private int skirted;
    private int placed;

    public SchematicPlacer(Schematic s, BlockPos origin, Rotation rot, int x0, int z0, int x1, int z1, Consumer<SchematicPlacer> onDone) {
        this.s = s;
        this.origin = origin;
        this.rot = rot;
        this.x0 = Math.max(0, x0);
        this.z0 = Math.max(0, z0);
        this.x1 = Math.min(s.w, x1);
        this.z1 = Math.min(s.l, z1);
        this.onDone = onDone;
    }

    public Schematic schematic() {
        return s;
    }

    /** Position dans le monde d'un point de la schématique. */
    public BlockPos world(int x, int y, int z) {
        return origin.offset(Blueprint.rotate(new BlockPos(x - x0, y, z - z0), rot));
    }

    public boolean contains(int x, int z) {
        return x >= x0 && x < x1 && z >= z0 && z < z1;
    }

    public int x0() {
        return x0;
    }

    public int z0() {
        return z0;
    }

    public int x1() {
        return x1;
    }

    public int z1() {
        return z1;
    }

    private boolean flowerBeds;

    /** On ne cultive pas en ville : les potagers du modèle deviennent des massifs de fleurs. */
    public SchematicPlacer flowerBeds(boolean yes) {
        flowerBeds = yes;
        return this;
    }

    private static final Block[] FLOWERS = {Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER, Blocks.OXEYE_DAISY,
            Blocks.ALLIUM, Blocks.AZURE_BLUET, Blocks.RED_TULIP, Blocks.ORANGE_TULIP, Blocks.PINK_TULIP};

    private static BlockState flowers(BlockState st, int x, int z) {
        if (st.is(Blocks.FARMLAND)) return Blocks.GRASS_BLOCK.defaultBlockState();
        if (!(st.getBlock() instanceof CropBlock) && !(st.getBlock() instanceof StemBlock)
                && !(st.getBlock() instanceof AttachedStemBlock)) return st;
        // une couleur par massif, avec un peu d'herbe entre les fleurs
        int bed = Math.floorMod((x >> 3) * 31 + (z >> 3) * 17, FLOWERS.length);
        int spot = Math.floorMod(x * 7 + z * 13 + x * z, 6);
        return (spot == 0 ? Blocks.SHORT_GRASS : FLOWERS[spot == 1 ? (bed + 1) % FLOWERS.length : bed]).defaultBlockState();
    }

    @Override
    public boolean step(ServerLevel level) {
        int rw = x1 - x0, rl = z1 - z0;
        int total = rw * rl * s.h;
        int end = Math.min(total, cursor + PER_STEP);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (; cursor < end; cursor++) {
            int y = cursor / (rw * rl);
            int rem = cursor % (rw * rl);
            int z = z0 + rem / rw, x = x0 + rem % rw;
            BlockState st = s.get(x, y, z);
            if (st.is(Blocks.STRUCTURE_VOID)) continue;
            st = st.rotate(rot);
            if (flowerBeds) st = flowers(st, x, z);
            BlockPos w = world(x, y, z);
            p.set(w);
            if (st.isAir() && level.getBlockState(p).isAir()) continue;
            level.setBlock(p, st, 2 | 16);
            placed++;
            CompoundTag be = s.blockEntity(x, y, z);
            if (be != null) {
                BlockEntity e = level.getBlockEntity(p);
                if (e != null) {
                    try {
                        CompoundTag t = be.copy();
                        t.putInt("x", p.getX());
                        t.putInt("y", p.getY());
                        t.putInt("z", p.getZ());
                        e.loadWithComponents(t, level.registryAccess());
                        e.setChanged();
                    } catch (Exception ex) {
                        // données d'une autre version : le bloc reste, vide
                    }
                }
            }
        }
        if (cursor < total) return false;
        if (!skirtDone) {
            // quelques rangées par étape
            skirt(level, z0 + skirted, Math.min(z1, z0 + skirted + 8));
            skirted += 8;
            if (z0 + skirted < z1) return false;
            skirtDone = true;
            ColonieMod.LOGGER.debug("Schématique {} posée : {} blocs", s.name, placed);
            if (onDone != null) onDone.accept(this);
        }
        return true;
    }

    /** Sous les colonnes posées sur le vide (pente, ravin), on remblaie jusqu'au terrain. */
    private void skirt(ServerLevel level, int from, int to) {
        for (int z = from; z < to; z++) {
            for (int x = x0; x < x1; x++) {
                if (s.get(x, 0, z).isAir()) continue;
                BlockPos.MutableBlockPos p = world(x, -1, z).mutable();
                for (int d = 0; d < 40 && p.getY() > level.getMinBuildHeight(); d++, p.move(0, -1, 0)) {
                    BlockState here = level.getBlockState(p);
                    if (!here.isAir() && !here.canBeReplaced() && here.getFluidState().isEmpty()) break;
                    level.setBlock(p, (d < 3 ? Blocks.DIRT : Blocks.STONE).defaultBlockState(), 2);
                }
            }
        }
    }
}
