package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkDay;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.population.Households;
import fr.colonie.time.Season;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Faire ses provisions pour l'hiver. À l'automne (et pendant l'hiver, si le garde-manger se vide), un colon qui a un
 * foyer et de quoi payer va, après sa journée de travail, acheter de la nourriture au marché et la range au
 * garde-manger de la maison, jusqu'à quelques rations par habitant.
 * <p>
 * Rien n'est créé : la nourriture sort de l'échoppe (ou du grenier) et le colon la paie de sa bourse. Plus toute
 * la ville fait ses stocks, plus les étals se vident et plus le prix monte : c'est la demande d'avant l'hiver.
 */
public class ProvisionAction extends Action {
    /** Rations par habitant qu'une famille veut avoir à la maison pour passer l'hiver. */
    private static final int PER_HEAD = 6;
    /** Ce qu'on achète en une fois. */
    private static final int BATCH = 8;

    private enum Step { BUY, GO_HOME }

    private Step step = Step.BUY;
    @Nullable
    private WorkSite.Seller seller;
    @Nullable
    private BlockPos pantry;
    private int bought;

    public ProvisionAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.isChild() || npc.getTownHall() == null) return 0;
        if (!Season.current(sl.getServer()).lean()) return 0;
        if (WorkDay.onDuty(npc) || WorkDay.night(sl)) return 0; // après le travail, avant la nuit
        return missing(sl) > 0 && npc.record().coins() > 0 ? 0.3 : 0;
    }

    /** Combien de rations manquent encore au garde-manger du foyer (0 sans foyer chargé). */
    private int missing(ServerLevel sl) {
        NpcRecord r = npc.record();
        if (r.house() == null || !sl.isLoaded(r.house())) return 0;
        int people = Math.max(1, Households.occupants(sl, npc.getTownHall(), r.house()).size());
        return people * PER_HEAD - Households.foodAtHome(sl, r);
    }

    @Override
    public String key() {
        return "provision";
    }

    @Override
    public void start() {
        step = Step.BUY;
        bought = 0;
        pantry = npc.record().house();
        seller = WorkSite.findSeller(npc, JobRules::isFood);
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || pantry == null) return Status.FAILURE;
        if (step == Step.BUY) {
            if (seller == null || seller.pos().equals(pantry)) return Status.FAILURE;
            if (!moveNear(seller.pos(), 2.5)) return ticks > travelLimit(seller.pos()) ? Status.FAILURE : Status.RUNNING;
            // seulement ce qu'il peut payer comptant : pas de crédit ni d'aumône pour faire des réserves
            ItemStack sample = sample(sl, seller);
            if (sample.isEmpty()) return Status.FAILURE;
            int price = WorkSite.askingPrice(sl, seller, sample);
            int want = (int) Math.min(Math.min(BATCH, missing(sl)), npc.record().coins() / Math.max(1, price));
            if (want <= 0) return Status.FAILURE;
            bought = WorkSite.buy(npc, seller, JobRules::isFood, want);
            seller = null;
            if (bought <= 0) return Status.FAILURE;
            step = Step.GO_HOME;
            return Status.RUNNING;
        }
        if (!moveNear(pantry, 2.5)) return ticks > travelLimit(pantry) ? Status.FAILURE : Status.RUNNING;
        Container c = WorkSite.container(sl, pantry);
        if (c == null) return Status.FAILURE;
        for (int i = 0; i < npc.getInventory().getContainerSize() && bought > 0; i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (!JobRules.isFood(s)) continue;
            int n = Math.min(bought, s.getCount());
            ItemStack rest = Economy.insert(c, s.split(n));
            bought -= n - rest.getCount();
            if (!rest.isEmpty()) s.grow(rest.getCount()); // garde-manger plein : il garde le reste sur lui
            npc.getInventory().setItem(i, s.isEmpty() ? ItemStack.EMPTY : s);
            if (!rest.isEmpty()) break;
        }
        return Status.SUCCESS;
    }

    /** Ce que ce vendeur lui servira (sa spécialité d'abord). */
    private static ItemStack sample(ServerLevel sl, WorkSite.Seller seller) {
        Container c = seller.container();
        NpcRecord owner = seller.owner() == null ? null : fr.colonie.npc.NpcRegistry.get(sl.getServer()).find(seller.owner());
        fr.colonie.social.Trades.Offer offer = owner == null ? null : WorkSite.offer(sl, owner, c, JobRules::isFood);
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (offer != null ? offer.goods().test(s) : JobRules.isFood(s)) return s;
        }
        return ItemStack.EMPTY;
    }
}
