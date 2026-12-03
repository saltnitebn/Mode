package fr.colonie.ai;

import fr.colonie.ai.actions.ChopTreeAction;
import fr.colonie.ai.actions.DepositAction;
import fr.colonie.ai.actions.EatAction;
import fr.colonie.ai.actions.FarmAction;
import fr.colonie.ai.actions.GateWatchAction;
import fr.colonie.ai.actions.GatherItemsAction;
import fr.colonie.ai.actions.HuntAction;
import fr.colonie.ai.actions.IdleAction;
import fr.colonie.ai.actions.MineAction;
import fr.colonie.ai.actions.ObtainAction;
import fr.colonie.ai.actions.PatrolAction;
import fr.colonie.ai.actions.PatrolRouteAction;
import fr.colonie.ai.actions.PlantSaplingsAction;
import fr.colonie.ai.actions.RestAction;
import fr.colonie.ai.actions.SmeltAction;
import fr.colonie.ai.actions.TrainAction;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Les actions qu'un colon peut envisager maintenant : ses besoins (manger, dormir, ranger,
 * avoir un outil, un coffre), son métier, et les commandes de la colonie.
 */
public final class Candidates {
    private Candidates() {}

    public static List<Action> of(ColonistEntity npc) {
        List<Action> list = new ArrayList<>();
        NpcRecord r = npc.record();
        JobType job = r.job();

        // les gens de passage : caravanes et bandits ne vivent que leur vie de voyageurs ou de brigands
        if (r.caravan() != 0) {
            list.add(new fr.colonie.ai.actions.TravelAction(npc));
            return list;
        }
        if (r.clan() != 0) {
            list.add(new fr.colonie.ai.actions.BanditAction(npc));
            return list;
        }
        if (r.hunting() != null) { // chasseur de primes : il ne fait que traquer (voir Bounties)
            list.add(new IdleAction(npc));
            return list;
        }
        list.add(new IdleAction(npc));
        if (job != JobType.GUARD || r.training() > 0) list.add(new RestAction(npc)); // les recrues dorment
        list.add(new EatAction(npc));
        if (npc.isChild()) return list; // les enfants jouent, mangent et dorment
        list.add(new DepositAction(npc));
        list.add(new GatherItemsAction(npc));

        // un coffre à soi pour ranger sa production
        // (dans une ville de PNJ, on porte sa production au grenier de l'hôtel de ville)
        ColonyData.Colony town = npc.colony();
        boolean npcTown = town != null && town.npcOwned;
        if (!npcTown && WorkSite.utility(npc, WorkSite.Utility.CHEST) == null && DepositAction.products(npc) > 0) {
            list.add(new ObtainAction(npc, List.of(Items.CHEST), 1, true,
                    npc.emptySlots() <= 4 ? 0.75 : 0.45, "chest", WorkSite.Utility.CHEST));
        }
        if (job == null) return list;

        // son outil de travail
        ToolKind tool = job.tool();
        if (tool != ToolKind.NONE && npc.count(tool::matches) == 0 && !npcTown) { // en ville de PNJ, la ville le fournit
            list.add(new ObtainAction(npc, tool.craftTargets(), 1, true, 0.7, "tool", null));
        }

        switch (job) {
            case LUMBERJACK -> {
                list.add(new ChopTreeAction(npc));
                list.add(new PlantSaplingsAction(npc));
            }
            case MINER -> list.add(new MineAction(npc));
            case FARMER -> {
                list.add(new FarmAction(npc));
                int seeds = npc.count(st -> st.is(Items.WHEAT_SEEDS));
                if (seeds < 6) {
                    list.add(new ObtainAction(npc, List.of(Items.WHEAT_SEEDS), seeds + 4, true, 0.55, "seeds", null));
                }
            }
            case GUARD -> {
                list.add(new PatrolAction(npc));
                list.add(new HuntAction(npc));
                // garde d'une ville : sa porte, sa ronde, ou l'entraînement des recrues
                list.add(new GateWatchAction(npc));
                list.add(new PatrolRouteAction(npc));
                list.add(new TrainAction(npc));
            }
            case COOK -> addCook(npc, list);
            case SMITH -> addSmith(npc, list);
            case BUILDER -> {
                list.add(new fr.colonie.construction.BuildAction(npc));
                // un matériau manque : le fabriquer, l'acheter, ou le commander
                ColonyData.Colony colony = npc.colony();
                if (colony != null && colony.project != null && colony.project.missing != null) {
                    Item m = colony.project.missing;
                    if (npc.count(fr.colonie.construction.ConstructionService.accepts(m)) == 0) {
                        int n = m.getDefaultMaxStackSize() == 1 ? 1 : Math.max(1, Math.min(64, colony.project.missingCount));
                        list.add(new ObtainAction(npc, fr.colonie.construction.ConstructionService.alternatives(m), n, true, 0.6,
                                "build_material", null));
                    } else {
                        colony.project.missing = null; // il l'a : retour au chantier
                    }
                }
            }
        }
        return list;
    }

    private static void addCook(ColonistEntity npc, List<Action> list) {
        int bread = npc.count(s -> s.is(Items.BREAD));
        Container chest = WorkSite.ownChest(npc);
        int stock = bread + (chest == null ? 0 : Economy.count(chest, s -> s.is(Items.BREAD)));
        if (stock >= 48) return; // assez de pain en réserve
        int wheat = npc.count(s -> s.is(Items.WHEAT)) + (chest == null ? 0 : Economy.count(chest, s -> s.is(Items.WHEAT)));
        boolean market = wheat < 3 && WorkSite.findSeller(npc, s -> s.is(Items.WHEAT)) != null;
        if (wheat >= 3 || market) {
            list.add(new ObtainAction(npc, List.of(Items.BREAD), bread + 1, false, 0.5, "cook", null));
        }
    }

    private static void addSmith(ColonistEntity npc, List<Action> list) {
        list.add(new SmeltAction(npc));
        // un fourneau, s'il y a du minerai à fondre
        if (WorkSite.utility(npc, WorkSite.Utility.FURNACE) == null
                && (npc.count(JobRules::isSmeltableOre) > 0 || WorkSite.findSeller(npc, JobRules::isSmeltableOre) != null)) {
            list.add(new ObtainAction(npc, List.of(Items.FURNACE), 1, true, 0.45, "furnace", WorkSite.Utility.FURNACE));
        }
        // les commandes de la colonie (outils demandés par les autres)
        ColonyData.Colony colony = npc.colony();
        if (colony == null) return;
        Container chest = WorkSite.ownChest(npc);
        for (ColonyData.Request req : colony.requests) {
            Item item = req.item();
            if (req.requester().equals(npc.getUUID())) continue;
            boolean inStock = npc.count(s -> s.is(item)) > 0 || (chest != null && Economy.count(chest, s -> s.is(item)) > 0);
            if (inStock) continue;
            list.add(new ObtainAction(npc, List.of(item), 1, false, 0.6, "order", null));
            break;
        }
    }
}
