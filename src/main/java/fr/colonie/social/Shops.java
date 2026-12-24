package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.TownLife;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;

import javax.annotation.Nullable;

/**
 * Les vraies échoppes (voir {@code Buildings.shop}) : une boutique sur rue, un comptoir ouvert, un seul coffre de
 * marchandise. Un marchand qui tenait jusque-là un coffre posé n'importe où et qui obtient une échoppe (bâtie par la
 * guilde, libérée par un mort, ou d'une ville d'avant cette version) y déménage : tout son stock passe du vieux
 * coffre au coffre du comptoir, objet par objet. Rien n'est créé, rien n'est perdu : ce qui ne tient pas reste dans
 * l'ancien coffre, et il continue de vendre depuis l'ancien tant que le comptoir est plein.
 */
public final class Shops {
    private Shops() {}

    /** Distance au bloc de métier en deçà de laquelle un coffre est celui du comptoir. */
    private static final int COUNTER = 3;

    /**
     * Appelé régulièrement pour chaque marchand qui a une échoppe (bloc de métier). Dans la colonie d'un joueur
     * ({@code npcTown} faux), il ne prend que le coffre posé contre l'échoppe, voir {@link #offered}.
     */
    public static void moveIn(ColonistEntity npc, ServerLevel sl, boolean npcTown) {
        NpcRecord r = npc.record();
        BlockPos hut = r.hut();
        if (r.job() != JobType.MERCHANT || hut == null || !sl.isLoaded(hut)) return;
        BlockPos old = r.chest();
        if (atCounter(hut, old) && WorkSite.container(sl, old) != null) return; // déjà à son comptoir
        BlockPos counter = counter(sl, hut, r, npcTown);
        if (counter == null) return;
        Container to = WorkSite.container(sl, counter);
        if (to == null) return;
        if (old != null && !sl.isLoaded(old)) return; // son stock est loin : on ne déménage pas sans lui
        Container from = old != null ? WorkSite.container(sl, old) : null;
        if (from != null) {
            boolean left = false;
            for (int i = 0; i < from.getContainerSize(); i++) {
                ItemStack s = from.getItem(i);
                if (s.isEmpty()) continue;
                ItemStack rest = Economy.insert(to, s.copy());
                from.setItem(i, rest);
                if (!rest.isEmpty()) left = true;
            }
            from.setChanged();
            to.setChanged();
            // le comptoir est plein : il garde son ancien coffre pour le reste, et réessaiera plus tard
            if (left) return;
            // l'ancien étal ferme : son panneau (posé par la ville, sans objet) et ses images s'en vont
            StallDisplay.clear(sl, old);
            if (TownLife.isStallSign(sl, old.above())) sl.removeBlock(old.above(), false);
        }
        r.setChest(counter);
    }

    /** Le coffre du comptoir : le plus proche du bloc de métier, que personne d'autre ne tient. */
    @Nullable
    private static BlockPos counter(ServerLevel sl, BlockPos hut, NpcRecord self, boolean npcTown) {
        BlockPos best = null;
        for (BlockPos q : BlockPos.betweenClosed(hut.offset(-COUNTER, -1, -COUNTER), hut.offset(COUNTER, 1, COUNTER))) {
            if (!sl.getBlockState(q).is(Blocks.CHEST)) continue;
            if (best != null && q.distSqr(hut) >= best.distSqr(hut)) continue;
            if (held(sl, q.immutable(), self)) continue;
            if (!npcTown && !offered(sl, hut, q)) continue;
            best = q.immutable();
        }
        return best;
    }

    /** Ce coffre est-il celui du comptoir de cette échoppe ? */
    public static boolean atCounter(BlockPos hut, @Nullable BlockPos chest) {
        return chest != null && chest.distSqr(hut) <= COUNTER * COUNTER;
    }

    /**
     * Chez un joueur, un coffre voisin peut être le sien : le marchand ne met pas en vente les affaires du joueur.
     * Il ne prend qu'un coffre simple, posé contre l'échoppe, et vide (ou laissé par un marchand d'avant : son
     * panneau est encore dessus), qui n'est pas la boutique du joueur.
     */
    private static boolean offered(ServerLevel sl, BlockPos hut, BlockPos chest) {
        if (Math.abs(chest.getX() - hut.getX()) > 1 || Math.abs(chest.getZ() - hut.getZ()) > 1) return false;
        if (sl.getBlockState(chest).getValue(ChestBlock.TYPE) != ChestType.SINGLE) return false;
        if (PlayerShops.get(sl).at(chest) != null) return false;
        Container c = WorkSite.container(sl, chest);
        return c != null && (c.isEmpty() || TownLife.isStallSign(sl, chest.above()));
    }

    private static boolean held(ServerLevel sl, BlockPos chest, NpcRecord self) {
        for (NpcRecord o : NpcRegistry.get(sl.getServer()).all()) {
            if (o != self && o.status() == NpcRecord.Status.VIVANT && chest.equals(o.chest())) return true;
        }
        return false;
    }
}
