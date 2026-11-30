package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Forgeron : alimente son vrai fourneau (minerai brut + combustible) et récupère les lingots.
 * Le minerai vient de son sac, de son coffre ou du marché (le coffre du mineur, l'hôtel de ville).
 */
public class SmeltAction extends Action {
    private static final int SLOT_INPUT = 0;
    private static final int SLOT_FUEL = 1;
    private static final int SLOT_RESULT = 2;

    @Nullable
    private WorkSite.Seller seller;
    private boolean stocked;

    public SmeltAction(ColonistEntity npc) {
        super(npc);
    }

    /** Quelque chose à faire au fourneau ? */
    private static boolean furnaceNeedsVisit(ColonistEntity npc) {
        Container f = WorkSite.container(npc.level(), WorkSite.utility(npc, WorkSite.Utility.FURNACE));
        if (f == null) return false;
        return !f.getItem(SLOT_RESULT).isEmpty()
                || (f.getItem(SLOT_INPUT).isEmpty() && npc.count(JobRules::isSmeltableOre) > 0);
    }

    @Override
    public double score() {
        if (WorkSite.utility(npc, WorkSite.Utility.FURNACE) == null) return 0;
        if (furnaceNeedsVisit(npc)) return 0.5;
        Container f = WorkSite.container(npc.level(), WorkSite.utility(npc, WorkSite.Utility.FURNACE));
        if (f != null && f.getItem(SLOT_INPUT).isEmpty() && npc.count(JobRules::isSmeltableOre) == 0) {
            Container chest = WorkSite.ownChest(npc);
            if (chest != null && Economy.count(chest, JobRules::isSmeltableOre) > 0) return 0.45;
            if (WorkSite.findSeller(npc, JobRules::isSmeltableOre) != null) return 0.4;
        }
        return 0;
    }

    @Override
    public String key() {
        return "smelt";
    }

    @Override
    public void start() {
        if (npc.count(JobRules::isSmeltableOre) > 0) {
            stocked = true;
            return;
        }
        Container chest = WorkSite.ownChest(npc);
        if (chest != null && Economy.count(chest, JobRules::isSmeltableOre) > 0) {
            npc.storeItem(Economy.take(chest, JobRules::isSmeltableOre, 16));
            stocked = npc.count(JobRules::isSmeltableOre) > 0;
        }
        if (!stocked) seller = WorkSite.findSeller(npc, JobRules::isSmeltableOre);
    }

    @Override
    protected Status tick() {
        if (!stocked && seller != null) {
            if (!moveNear(seller.pos(), 2.5)) return ticks > 900 ? Status.FAILURE : Status.RUNNING;
            WorkSite.buy(npc, seller, JobRules::isSmeltableOre, 16);
            seller = null;
            stocked = true;
        }
        BlockPos fp = WorkSite.utility(npc, WorkSite.Utility.FURNACE);
        if (fp == null) return Status.FAILURE;
        if (!moveNear(fp, 2.5)) return ticks > 1200 ? Status.FAILURE : Status.RUNNING;
        Container f = WorkSite.container(npc.level(), fp);
        if (f == null) return Status.FAILURE;
        npc.swing(InteractionHand.MAIN_HAND);
        // récupérer les lingots
        ItemStack out = f.getItem(SLOT_RESULT);
        if (!out.isEmpty()) {
            npc.practice(out.getCount());
            npc.storeItem(out.copy());
            f.setItem(SLOT_RESULT, ItemStack.EMPTY);
        }
        // recharger
        moveInto(f, SLOT_INPUT, JobRules::isSmeltableOre);
        moveInto(f, SLOT_FUEL, JobRules::burns);
        f.setChanged();
        return Status.SUCCESS;
    }

    private void moveInto(Container f, int slot, java.util.function.Predicate<ItemStack> filter) {
        ItemStack cur = f.getItem(slot);
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (s.isEmpty() || !filter.test(s)) continue;
            if (cur.isEmpty()) {
                f.setItem(slot, s.copy());
                npc.getInventory().setItem(i, ItemStack.EMPTY);
                return;
            }
            if (ItemStack.isSameItemSameComponents(cur, s)) {
                int n = Math.min(cur.getMaxStackSize() - cur.getCount(), s.getCount());
                cur.grow(n);
                s.shrink(n);
                return;
            }
        }
    }
}
