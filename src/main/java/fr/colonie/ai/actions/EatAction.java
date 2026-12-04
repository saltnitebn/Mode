package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/** Manger quand on a faim : son sac, sinon son coffre, sinon acheter à manger. */
public class EatAction extends Action {
    @Nullable
    private WorkSite.Seller seller;
    private boolean fromChest;

    public EatAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        float food = npc.record().food();
        if (food >= 12 || !foodAvailable()) return 0;
        return food <= 3 ? 0.95 : 0.4 + (12 - food) / 12 * 0.5;
    }

    /** De quoi manger quelque part (sac, coffre, marché) ? Sinon inutile d'interrompre le travail. */
    private boolean foodAvailable() {
        if (npc.count(JobRules::isFood) > 0) return true;
        Container chest = WorkSite.ownChest(npc);
        if (chest != null && Economy.count(chest, JobRules::isFood) > 0) return true;
        WorkSite.Seller seller = WorkSite.findSeller(npc, JobRules::isFood);
        return seller != null; // l'échoppe fait crédit à qui a faim ; ailleurs findSeller ne garde que ce qu'il peut payer
    }

    @Override
    public String key() {
        return "eat";
    }

    @Override
    public void start() {
        if (npc.count(JobRules::isFood) > 0) return;
        Container chest = WorkSite.ownChest(npc);
        if (chest != null && Economy.count(chest, JobRules::isFood) > 0) fromChest = true;
        else seller = WorkSite.findSeller(npc, JobRules::isFood);
    }

    @Override
    protected Status tick() {
        if (npc.count(JobRules::isFood) > 0) return eat();
        if (fromChest) {
            BlockPos chest = WorkSite.utility(npc, WorkSite.Utility.CHEST);
            if (chest == null) return Status.FAILURE;
            if (!moveNear(chest, 2.5)) return ticks > travelLimit(chest) ? Status.FAILURE : Status.RUNNING;
            Container c = WorkSite.container(npc.level(), chest);
            if (c == null) return Status.FAILURE;
            ItemStack got = Economy.take(c, JobRules::isFood, 4);
            if (got.isEmpty()) return Status.FAILURE;
            npc.storeItem(got);
            return Status.RUNNING;
        }
        if (seller != null) {
            if (!moveNear(seller.pos(), 2.5)) return ticks > travelLimit(seller.pos()) ? Status.FAILURE : Status.RUNNING;
            int bought = WorkSite.buy(npc, seller, JobRules::isFood, 4);
            seller = null;
            return bought > 0 ? Status.RUNNING : Status.FAILURE;
        }
        return Status.FAILURE;
    }

    private Status eat() {
        NpcRecord r = npc.record();
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (!JobRules.isFood(s)) continue;
            FoodProperties f = s.get(DataComponents.FOOD);
            r.setFood(r.food() + (f == null ? 2 : f.nutrition()));
            s.shrink(1);
            npc.playSound(SoundEvents.GENERIC_EAT, 0.6f, 1.0f);
            return r.food() >= 16 ? Status.SUCCESS : Status.RUNNING;
        }
        return Status.FAILURE;
    }
}
