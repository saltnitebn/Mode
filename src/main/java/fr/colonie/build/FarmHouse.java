package fr.colonie.build;

import fr.colonie.colony.Farm;
import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.Property;

import javax.annotation.Nullable;
import java.util.List;

/**
 * La ferme hors les murs : dessinée dans {@code tools/plans/ferme.yaml} avec l'outil de construction, installée par
 * {@code tools/batir.py tools/plans/ferme.yaml --face nord --installer}. Le bois du plan (épicéa et chêne noir)
 * devient celui du pays, et chaque parcelle reçoit sa culture.
 */
public final class FarmHouse {
    private FarmHouse() {}

    public static final String NAME = "ferme";

    /**
     * Le plan. {@code crops} : la culture de chaque parcelle (ferme déjà en activité), ou null pour un chantier : la
     * terre est labourée mais nue (le fermier sème lui-même), et les murs sont en planches, que la ville sait fournir.
     */
    @Nullable
    public static Blueprint blueprint(Palette p, @Nullable List<Block> crops) {
        Schematic s = Schematic.get("ferme.schem", BuiltInRegistries.BLOCK.asLookup());
        if (s == null || s.w != Farm.W || s.l != Farm.D) return null;
        Blueprint b = new Blueprint(NAME, Blueprint.Use.FARMSTEAD, s.w, s.h, s.l);
        b.doorX = Farm.PATH_X;
        b.foundationBlock = Blocks.DIRT.defaultBlockState();
        for (int y = 0; y < s.h; y++) {
            for (int z = 0; z < s.l; z++) {
                for (int x = 0; x < s.w; x++) {
                    BlockState st = s.get(x, y, z);
                    if (st.isAir() || st.is(Blocks.STRUCTURE_VOID)) continue;
                    if (st.getBlock() instanceof CropBlock) {
                        if (crops == null) continue;
                        CropBlock crop = (CropBlock) crops.get(Farm.plot(x, z));
                        // des rangs à des âges différents : on ne récolte pas tout le même jour
                        st = crop.getStateForAge(Math.floorMod(x * 7 + z * 3, crop.getMaxAge() + 1));
                    } else if (crops == null && st.is(Blocks.CALCITE)) {
                        st = p.wall();
                    } else {
                        st = local(st, p);
                    }
                    b.set(x, y, z, st);
                    if (st.getBlock() instanceof BedBlock && st.getValue(BedBlock.PART) == BedPart.HEAD) {
                        b.marker(Blueprint.MarkerKind.RESIDENT, x, y, z, "");
                    } else if (st.is(Reg.HUT_FARMER.get())) {
                        b.job = fr.colonie.colony.JobType.FARMER;
                    }
                }
            }
        }
        return b;
    }

    /** Le même bloc dans le bois du pays, avec ses propriétés (sens, moitié…). */
    private static BlockState local(BlockState s, Palette p) {
        String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        String to = id.startsWith("dark_oak_") ? p.roofWood() + id.substring(8) : id.startsWith("spruce_") ? p.wood() + id.substring(6) : null;
        if (to == null) return s;
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(to));
        if (b == Blocks.AIR) return s;
        BlockState out = b.defaultBlockState();
        for (Property<?> prop : s.getProperties()) out = copy(s, out, prop);
        return out;
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState from, BlockState to, Property<T> p) {
        return to.hasProperty(p) ? to.setValue(p, from.getValue(p)) : to;
    }

    /** La place où l'on arrive : devant la porte de la cour. */
    public static BlockPos gate() {
        return new BlockPos(Farm.PATH_X, 0, -1);
    }
}
