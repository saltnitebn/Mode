package fr.colonie.population;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.world.Bandits;
import fr.colonie.world.Caravans;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * L'héritage : à la mort d'un PNJ, rien ne disparaît. Sa bourse et ce qu'il n'avait pas encore rangé (production
 * faite loin des joueurs) vont, dans l'ordre :
 * <ol>
 *     <li>à son conjoint vivant ;</li>
 *     <li>sinon à ses enfants vivants, à parts égales ;</li>
 *     <li>sinon, pour un brigand, au butin de son clan ;</li>
 *     <li>sinon au trésor de sa ville (les objets au grenier de l'hôtel de ville) ;</li>
 *     <li>sinon, pour un marchand, à la bourse de sa caravane.</li>
 * </ol>
 * Ce qu'il portait sur lui tombe déjà par terre à sa mort (le sac du PNJ), on n'y touche pas ici.
 */
public final class Inheritance {
    private Inheritance() {
    }

    /** À appeler avant que le conjoint et le foyer ne soient effacés de la fiche du mort. */
    public static void settle(ServerLevel level, NpcRecord dead) {
        dead.dropAmbition(); // son épargne et ce qu'il avait réuni pour son rêve font partie de l'héritage
        fr.colonie.social.Debts.settleEstate(level, dead); // on paie d'abord ses dettes
        fr.colonie.social.Bank.settle(level, dead); // son compte à la banque, puis ses emprunts
        long coins = dead.coins();
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack s : dead.pending()) if (!s.isEmpty()) items.add(s.copy());
        if (coins <= 0 && items.isEmpty()) return;
        dead.addCoins(-coins);
        dead.pending().clear();

        List<NpcRecord> heirs = heirs(level, dead);
        if (!heirs.isEmpty()) {
            long part = coins / heirs.size(), rest = coins - part * heirs.size();
            for (int i = 0; i < heirs.size(); i++) {
                NpcRecord h = heirs.get(i);
                h.addCoins(part + (i == 0 ? rest : 0)); // le reste (division) à l'aîné de la liste
                if (i == 0) h.pending().addAll(items); // les objets d'un bloc : ils iront dans son coffre
            }
            ColonieMod.LOGGER.debug("Héritage de {} : {} pièces à {} héritier(s)", dead.fullName(), coins, heirs.size());
            return;
        }
        if (dead.clan() != 0 && Bandits.inherit(level, dead.clan(), coins, items)) return;

        ColonyData data = ColonyData.get(level);
        ColonyData.Colony town = dead.hall() == null ? null : data.colony(dead.hall());
        if (town != null) {
            town.treasury += coins;
            coins = 0;
            items = toGranary(level, town.hall, items);
            data.markDirty();
        }
        if (dead.caravan() != 0) {
            Caravans.Caravan car = Caravans.get(level).byId(dead.caravan());
            if (car != null) {
                car.purse += coins;
                coins = 0;
                Caravans.get(level).setDirty();
            }
        }
        if (coins > 0 || !items.isEmpty()) {
            // personne pour hériter : on garde tout sur la fiche plutôt que de le faire disparaître
            dead.addCoins(coins);
            dead.pending().addAll(items);
            ColonieMod.LOGGER.debug("Héritage de {} en attente : {} pièces, {} objets", dead.fullName(), coins, items.size());
        }
    }

    /** Conjoint vivant, sinon enfants vivants. */
    public static List<NpcRecord> heirs(ServerLevel level, NpcRecord dead) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        List<NpcRecord> out = new ArrayList<>();
        UUID p = dead.partner();
        NpcRecord partner = p == null ? null : reg.find(p);
        if (partner != null && partner.status() == NpcRecord.Status.VIVANT) {
            out.add(partner);
            return out;
        }
        for (NpcRecord r : reg.all()) {
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            if (dead.id().equals(r.mother()) || dead.id().equals(r.father())) out.add(r);
        }
        return out;
    }

    /** Range au grenier (coffre de l'hôtel de ville) ce qui rentre ; retourne ce qui reste. */
    private static List<ItemStack> toGranary(ServerLevel level, @Nullable BlockPos hall, List<ItemStack> items) {
        if (items.isEmpty() || hall == null || !level.isLoaded(hall) || !(level.getBlockEntity(hall) instanceof Container box)) {
            return items;
        }
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack s : items) {
            ItemStack rest = insert(box, s);
            if (!rest.isEmpty()) left.add(rest);
        }
        box.setChanged();
        return left;
    }

    /** Verse la pile dans le coffre (piles existantes d'abord, puis cases vides) ; retourne ce qui ne rentre pas. */
    public static ItemStack insert(Container box, ItemStack stack) {
        ItemStack add = stack.copy();
        for (int i = 0; i < box.getContainerSize() && !add.isEmpty(); i++) {
            ItemStack s = box.getItem(i);
            if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, add) && s.getCount() < s.getMaxStackSize()) {
                int k = Math.min(s.getMaxStackSize() - s.getCount(), add.getCount());
                s.grow(k);
                add.shrink(k);
            }
        }
        for (int i = 0; i < box.getContainerSize() && !add.isEmpty(); i++) {
            if (box.getItem(i).isEmpty() && box.canPlaceItem(i, add)) {
                box.setItem(i, add.copy());
                add = ItemStack.EMPTY;
            }
        }
        return add;
    }
}
