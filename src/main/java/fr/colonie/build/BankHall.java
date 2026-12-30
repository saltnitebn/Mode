package fr.colonie.build;

import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import javax.annotation.Nullable;

/**
 * La banque : dessinée dans {@code tools/plans/banque.yaml} avec l'outil de construction, installée par
 * {@code tools/batir.py tools/plans/banque.yaml --face nord --installer}. Ici, on n'y lit que les repères :
 * la sonnette est le guichet (le banquier se tient derrière), le panneau de façade dit « Banque ».
 */
public final class BankHall {
    private BankHall() {}

    /** Le plan, ou null si le fichier manque (la ville se passe alors de banque : le maire tient le guichet). */
    @Nullable
    public static Blueprint blueprint(ServerLevel level) {
        Schematic s = Schematic.get("banque.schem", level.holderLookup(Registries.BLOCK));
        if (s == null) return null;
        Blueprint b = new Blueprint("banque", Blueprint.Use.BANK, s.w, s.h, s.l);
        for (int y = 0; y < s.h; y++) {
            for (int z = 0; z < s.l; z++) {
                for (int x = 0; x < s.w; x++) {
                    BlockState st = s.get(x, y, z);
                    if (st.isAir() || st.is(Blocks.STRUCTURE_VOID)) continue;
                    b.set(x, y, z, st);
                    if (st.is(Reg.RECEPTION_BELL.get())) {
                        BlockPos desk = new BlockPos(x, y - 1, z).relative(st.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
                        b.marker(Blueprint.MarkerKind.ROLE, desk.getX(), desk.getY(), desk.getZ(), "banker");
                    } else if (st.getBlock() instanceof WallSignBlock) {
                        b.marker(Blueprint.MarkerKind.SIGN, x, y, z, "sign.colonie.bank");
                    }
                }
            }
        }
        return b;
    }
}
