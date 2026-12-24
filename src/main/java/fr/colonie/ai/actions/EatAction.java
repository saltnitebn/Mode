package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.population.Households;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Manger quand on a faim. On mange chez soi : celui qui a un foyer (la maison de sa famille, ou le refuge)
 * rentre à la maison, prend au garde-manger (le coffre de la maison) et mange là. S'il n'y a rien à la maison,
 * il va d'abord chercher de quoi manger (son coffre de travail, sinon le marché), rentre, mange, et range ce
 * qui reste au garde-manger pour toute la famille. Rien ne vient de nulle part : tout ce qui est mangé sort
 * d'un vrai coffre ou d'un vrai achat.
 * <p>
 * Sans foyer, on mange sur place, comme avant. Un colon affamé (faim ≤ 3) qui a déjà de quoi manger sur lui
 * mange tout de suite, sans attendre d'être rentré.
 */
public class EatAction extends Action {
    private enum Step { FETCH_CHEST, BUY, GO_HOME, EAT }

    @Nullable
    private WorkSite.Seller seller;
    private Step step = Step.EAT;
    /** Le garde-manger du foyer, ou null : on mange où l'on est. */
    @Nullable
    private BlockPos pantry;
    /** Nourriture prise ou achetée pendant ce repas : ce qui en reste va au garde-manger (pas la récolte du travail). */
    private int acquired;

    public EatAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        float food = npc.record().food();
        if (food >= 12 || !foodAvailable()) return 0;
        return food <= 3 ? 0.95 : 0.4 + (12 - food) / 12 * 0.5;
    }

    /** De quoi manger quelque part (sac, maison, coffre, marché) ? Sinon inutile d'interrompre le travail. */
    private boolean foodAvailable() {
        if (npc.count(this::meal) > 0) return true;
        if (npc.level() instanceof ServerLevel sl && Households.foodAtHome(sl, npc.record()) > 0) return true;
        Container chest = WorkSite.ownChest(npc);
        if (chest != null && Economy.count(chest, this::meal) > 0) return true;
        return market() != null; // l'échoppe fait crédit à qui a faim ; ailleurs findSeller ne garde que ce qu'il peut payer
    }

    /** Où acheter à manger : l'échoppe ; quand elle n'a plus rien et qu'il a vraiment faim, un habitant ou le grenier. */
    @Nullable
    private WorkSite.Seller market() {
        WorkSite.Seller s = WorkSite.findSeller(npc, this::meal);
        return s == null && npc.record().food() <= 6 ? WorkSite.lastResort(npc, this::meal, false) : s;
    }

    @Override
    public String key() {
        return "eat";
    }

    /** Ce qui se mange : pas ce que le colon garde pour son métier (les baies du guérisseur sont un remède). */
    private boolean meal(ItemStack s) {
        return JobRules.isFood(s) && WorkSite.reserve(npc.record().job(), s) == 0;
    }

    @Override
    public void start() {
        seller = null;
        acquired = 0;
        NpcRecord r = npc.record();
        pantry = r.house() != null && npc.level().isLoaded(r.house()) ? r.house() : null;
        boolean carrying = npc.count(this::meal) > 0;
        if (carrying && (pantry == null || r.food() <= 3)) {
            step = Step.EAT; // affamé, ou sans maison : on mange tout de suite
            return;
        }
        if (carrying || (pantry != null && npc.level() instanceof ServerLevel sl && Households.foodAtHome(sl, r) > 0)) {
            step = Step.GO_HOME; // rentrer manger (ce qu'on a sur soi, ou au garde-manger)
            return;
        }
        Container chest = WorkSite.ownChest(npc);
        if (chest != null && Economy.count(chest, this::meal) > 0) {
            step = Step.FETCH_CHEST;
            return;
        }
        seller = market();
        step = Step.BUY;
    }

    @Override
    protected Status tick() {
        switch (step) {
            case FETCH_CHEST -> {
                BlockPos chest = WorkSite.utility(npc, WorkSite.Utility.CHEST);
                if (chest == null) return Status.FAILURE;
                if (!moveNear(chest, 2.5)) return ticks > travelLimit(chest) ? Status.FAILURE : Status.RUNNING;
                Container c = WorkSite.container(npc.level(), chest);
                if (c == null) return Status.FAILURE;
                ItemStack got = Economy.take(c, this::meal, 4);
                if (got.isEmpty()) return Status.FAILURE;
                acquired += got.getCount();
                npc.storeItem(got);
                next(pantry != null ? Step.GO_HOME : Step.EAT);
                return Status.RUNNING;
            }
            case BUY -> {
                if (seller == null) return Status.FAILURE;
                if (!moveNear(seller.pos(), 2.5)) return ticks > travelLimit(seller.pos()) ? Status.FAILURE : Status.RUNNING;
                int bought = WorkSite.buy(npc, seller, this::meal, 4);
                seller = null;
                if (bought <= 0) return Status.FAILURE;
                acquired += bought;
                next(pantry != null ? Step.GO_HOME : Step.EAT);
                return Status.RUNNING;
            }
            case GO_HOME -> {
                if (pantry == null) {
                    next(Step.EAT);
                    return Status.RUNNING;
                }
                boolean starving = npc.record().food() <= 3 && npc.count(this::meal) > 0;
                if (!starving && !moveNear(pantry, 2.5)) {
                    if (ticks <= travelLimit(pantry)) return Status.RUNNING;
                    // impossible de rentrer : on mange où l'on est ce qu'on a sur soi
                    pantry = null;
                    next(Step.EAT);
                    return Status.RUNNING;
                }
                if (npc.count(this::meal) == 0) {
                    Container c = WorkSite.container(npc.level(), pantry);
                    ItemStack got = c == null ? ItemStack.EMPTY : Economy.take(c, this::meal, 4);
                    if (got.isEmpty()) return Status.FAILURE; // la famille a tout mangé entre-temps
                    acquired += got.getCount();
                    npc.storeItem(got);
                }
                next(Step.EAT);
                return Status.RUNNING;
            }
            default -> {
                return eat();
            }
        }
    }

    private void next(Step s) {
        step = s;
    }

    private Status eat() {
        NpcRecord r = npc.record();
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (!meal(s)) continue;
            FoodProperties f = s.get(DataComponents.FOOD);
            r.setFood(r.food() + (f == null ? 2 : f.nutrition()));
            s.shrink(1);
            if (acquired > 0) acquired--;
            npc.playSound(SoundEvents.GENERIC_EAT, 0.6f, 1.0f);
            if (r.food() < 16) return Status.RUNNING;
            storeLeftovers();
            return Status.SUCCESS;
        }
        return Status.FAILURE;
    }

    /**
     * Rassasié à la maison : ce qui reste du repas (pris au coffre ou acheté) va au garde-manger de la famille.
     * La récolte qu'un fermier porte pour son travail, elle, reste dans son sac.
     */
    private void storeLeftovers() {
        if (pantry == null || acquired <= 0 || npc.distanceToSqr(Vec3.atCenterOf(pantry)) > 4 * 4) return;
        Container c = WorkSite.container(npc.level(), pantry);
        if (c == null) return;
        for (int i = 0; i < npc.getInventory().getContainerSize() && acquired > 0; i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (!meal(s)) continue;
            int n = Math.min(acquired, s.getCount());
            ItemStack moved = s.split(n);
            ItemStack rest = Economy.insert(c, moved);
            acquired -= n - rest.getCount();
            if (!rest.isEmpty()) s.grow(rest.getCount()); // coffre plein : on garde le reste sur soi
            npc.getInventory().setItem(i, s.isEmpty() ? ItemStack.EMPTY : s);
            if (!rest.isEmpty()) break;
        }
    }
}
