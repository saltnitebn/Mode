package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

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

    /** Appelé régulièrement pour chaque marchand qui a une échoppe (bloc de métier). */
    public static void moveIn(ColonistEntity npc, ServerLevel sl) {
        NpcRecord r = npc.record();
        BlockPos hut = r.hut();
        if (r.job() != JobType.MERCHANT || hut == null || !sl.isLoaded(hut)) return;
        BlockPos old = r.chest();
        if (old != null && old.distSqr(hut) <= COUNTER * COUNTER) return; // déjà à son comptoir
        BlockPos counter = counter(sl, hut, r);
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
            if (sl.getBlockState(old.above()).is(BlockTags.STANDING_SIGNS)) sl.removeBlock(old.above(), false);
        }
        r.setChest(counter);
    }

    /** Le coffre du comptoir : le plus proche du bloc de métier, que personne d'autre ne tient. */
    @Nullable
    private static BlockPos counter(ServerLevel sl, BlockPos hut, NpcRecord self) {
        BlockPos best = null;
        for (BlockPos q : BlockPos.betweenClosed(hut.offset(-COUNTER, -1, -COUNTER), hut.offset(COUNTER, 1, COUNTER))) {
            if (!sl.getBlockState(q).is(Blocks.CHEST)) continue;
            if (best != null && q.distSqr(hut) >= best.distSqr(hut)) continue;
            if (held(sl, q.immutable(), self)) continue;
            best = q.immutable();
        }
        return best;
    }

    private static boolean held(ServerLevel sl, BlockPos chest, NpcRecord self) {
        for (NpcRecord o : NpcRegistry.get(sl.getServer()).all()) {
            if (o != self && o.status() == NpcRecord.Status.VIVANT && chest.equals(o.chest())) return true;
        }
        return false;
    }
}
