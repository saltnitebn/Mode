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
            if (WorkSite.findSeller(npc, JobRules::isSmeltableOre) != null && !ingotsCheaper(npc)) return 0.4;
        }
        return 0;
    }

    @Override
    public String key() {
        return "smelt";
    }

    private static final java.util.function.Predicate<ItemStack> COAL =
            st -> st.is(net.minecraft.world.item.Items.COAL) || st.is(net.minecraft.world.item.Items.CHARCOAL);

    /**
     * Le forgeron fait ses comptes : un lingot tout fait à l'échoppe coûte-t-il moins cher que le minerai brut
     * plus le charbon pour le fondre (un charbon fond huit minerais) ? Alors il achète les lingots.
     */
    private static boolean ingotsCheaper(ColonistEntity npc) {
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return false;
        WorkSite.Seller ingots = WorkSite.findSeller(npc, st -> st.is(net.minecraftforge.common.Tags.Items.INGOTS));
        WorkSite.Seller ore = WorkSite.findSeller(npc, JobRules::isSmeltableOre);
        if (ingots == null || ore == null) return false;
        double ingot = WorkSite.askingPrice(sl, ingots, sample(ingots.container(), st -> st.is(net.minecraftforge.common.Tags.Items.INGOTS)));
        double raw = WorkSite.askingPrice(sl, ore, sample(ore.container(), JobRules::isSmeltableOre));
        WorkSite.Seller coal = npc.count(JobRules::burns) > 0 ? null : WorkSite.findSeller(npc, COAL);
        double fuel = coal == null ? 0 : WorkSite.askingPrice(sl, coal, sample(coal.container(), COAL)) / 8.0;
        return ingot < raw + fuel;
    }

    private static ItemStack sample(Container c, java.util.function.Predicate<ItemStack> what) {
        for (int i = 0; i < c.getContainerSize(); i++) if (what.test(c.getItem(i))) return c.getItem(i);
        return ItemStack.EMPTY;
    }

    /** Pas de quoi chauffer le fourneau : il achète du charbon à l'échoppe (à défaut, du bois). */
    private void buyFuel(Container furnace) {
        if (npc.count(JobRules::burns) > 0 || !furnace.getItem(SLOT_FUEL).isEmpty()) return;
        WorkSite.Seller s = WorkSite.findSeller(npc, COAL);
        if (s != null) {
            WorkSite.buy(npc, s, COAL, 4);
            return;
        }
        s = WorkSite.findSeller(npc, st -> st.is(net.minecraft.tags.ItemTags.LOGS));
        if (s != null) WorkSite.buy(npc, s, st -> st.is(net.minecraft.tags.ItemTags.LOGS), 4);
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
            Container fc = WorkSite.container(npc.level(), WorkSite.utility(npc, WorkSite.Utility.FURNACE));
            if (fc != null) buyFuel(fc); // au même marché, de quoi fondre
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
