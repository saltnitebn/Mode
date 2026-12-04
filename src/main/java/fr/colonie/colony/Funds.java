package fr.colonie.colony;

import fr.colonie.npc.NpcRecord;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;

/**
 * Qui paie ? Toute récompense en argent sort d'une vraie caisse : le trésor d'une ville, puis la bourse d'un PNJ.
 * Une caisse vide ne paie pas : rien ne naît de rien.
 */
public final class Funds {
    private Funds() {
    }

    /** Retire jusqu'à {@code amount} pièces : au trésor de la ville d'abord, puis dans la bourse du PNJ. Retourne ce qui a été pris. */
    public static long withdraw(ServerLevel level, @Nullable ColonyData.Colony town, @Nullable NpcRecord payer, long amount) {
        if (amount <= 0) return 0;
        long got = 0;
        if (town != null && town.treasury > 0) {
            long t = Math.min(town.treasury, amount);
            town.treasury -= t;
            got += t;
            ColonyData.get(level).markDirty();
        }
        if (got < amount && payer != null && payer.coins() > 0) {
            long t = Math.min(payer.coins(), amount - got);
            payer.addCoins(-t);
            got += t;
        }
        return got;
    }

    /** Donne des pièces à un joueur : émeraudes (10) et pépites d'or (1), par piles de 64, ce qui ne rentre pas tombe à ses pieds. */
    public static void giveCoins(ServerPlayer p, long coins) {
        long em = coins / 10, nug = coins % 10;
        for (long left = em; left > 0; left -= 64) give(p, new ItemStack(Items.EMERALD, (int) Math.min(64, left)));
        if (nug > 0) give(p, new ItemStack(Items.GOLD_NUGGET, (int) nug));
    }

    private static void give(ServerPlayer p, ItemStack s) {
        if (!p.getInventory().add(s)) p.drop(s, false);
    }
}
