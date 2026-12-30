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
import net.minecraft.world.item.ItemStack;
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
        if (r.caravan() == fr.colonie.social.Religion.PILGRIM) { // un pèlerin au sanctuaire : il prie à l'église
            list.add(new fr.colonie.ai.actions.PilgrimAction(npc));
            list.add(new IdleAction(npc));
            return list;
        }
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
        // un chantier de la Guilde des bâtisseurs : on s'arrête quelques secondes pour regarder
        if (npc.brain().memory().containsKey(fr.colonie.construction.SiteLife.WATCH)) {
            list.add(new fr.colonie.construction.WatchSiteAction(npc));
        }
        if (job != JobType.GUARD || r.training() > 0) list.add(new RestAction(npc)); // les recrues dorment
        list.add(new EatAction(npc));
        // la soirée : la taverne, ou la fête de la ville (enfants compris)
        list.add(new fr.colonie.ai.actions.EveningAction(npc));
        // malade : il garde le lit (le guérisseur vient à son chevet)
        if (r.sick()) list.add(new fr.colonie.ai.actions.SickAction(npc));
        // le dimanche et les jours saints : la messe à l'église (le prêtre la célèbre)
        list.add(new fr.colonie.ai.actions.MassAction(npc));
        if (npc.isChild()) return list; // les enfants jouent, mangent et dorment
        list.add(new fr.colonie.ai.actions.ProvisionAction(npc)); // à l'automne : les réserves pour l'hiver
        list.add(new DepositAction(npc));
        list.add(new fr.colonie.ai.actions.ResellAction(npc)); // ce qui n'est pas de sa spécialité va à l'échoppe qui le vend
        list.add(new GatherItemsAction(npc));
        // la journée de travail : à son poste, même quand il n'y a rien de pressé
        list.add(new fr.colonie.ai.actions.WorkShiftAction(npc));

        // un coffre à soi pour ranger sa production
        // (le forgeron en a toujours besoin ; le marchand, lui, n'a que le coffre de son comptoir, voir Shops)
        boolean shop = job == JobType.SMITH || job == JobType.ARTISAN || job == JobType.HEALER;
        // s'il va se faire sa table de métier, un coffre à part ne sert que si son sac déborde en attendant
        if (job != JobType.MERCHANT && WorkSite.utility(npc, WorkSite.Utility.CHEST) == null && (shop || DepositAction.products(npc) > 0)
                && (npc.emptySlots() <= 2 || !WorkTable.needsOwn(npc))) {
            list.add(new ObtainAction(npc, List.of(Items.CHEST), 1, true,
                    npc.emptySlots() <= 4 ? 0.75 : 0.45, "chest", WorkSite.Utility.CHEST));
        }
        if (job == null) return list;

        // pas d'atelier : il fabrique sa table de métier (son établi et son rangement) et la pose à son poste
        if (WorkTable.makesOwn(npc)) {
            Item table = WorkTable.item(job);
            if (table != null) list.add(new ObtainAction(npc, List.of(table), 1, true, 0.62, "work_table", null));
        }
        // du bois nulle part en ville pour ce qu'il doit fabriquer : il va couper un arbre lui-même
        if (job != JobType.LUMBERJACK && needsWood(npc)) list.add(new ChopTreeAction(npc));

        // son outil de travail
        ToolKind tool = job.tool();
        if (tool != ToolKind.NONE && npc.count(tool::matches) == 0) {
            list.add(new ObtainAction(npc, tool.craftTargets(), 1, true, 0.7, "tool", null));
        }

        // un meilleur outil dans son coffre : il l'échange contre le sien
        if (tool != ToolKind.NONE) list.add(new fr.colonie.ai.actions.TakeToolAction(npc, tool));

        switch (job) {
            case LUMBERJACK -> {
                list.add(new ChopTreeAction(npc));
                if (WorkTable.clearLand(npc)) list.add(new fr.colonie.ai.actions.ClearLandAction(npc));
                else list.add(new PlantSaplingsAction(npc));
            }
            case MINER -> list.add(new MineAction(npc));
            case FARMER -> {
                list.add(new FarmAction(npc));
                int seeds = npc.count(st -> st.is(Items.WHEAT_SEEDS));
                if (seeds < 6) {
                    list.add(new ObtainAction(npc, List.of(Items.WHEAT_SEEDS), seeds + 4, true, 0.55, "seeds", null));
                }
                // sa ferme a quatre parcelles : il se procure de quoi semer chacune
                fr.colonie.colony.Farm farm = fr.colonie.colony.Farm.of(npc.record());
                if (farm != null) for (Item seed : farm.seeds()) {
                    if (npc.count(st -> st.is(seed)) == 0) {
                        list.add(new ObtainAction(npc, List.of(seed), 1, true, 0.3, "seeds", null));
                        break;
                    }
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
            case ENGINEER -> { } // métier retiré : le maire lui en donne un autre
            case ARTISAN -> addArtisan(npc, list);
            case MERCHANT -> addMerchant(npc, list);
            case BREEDER -> addBreeder(npc, list);
            case HEALER -> addHealer(npc, list);
            case BUILDER -> {
                // réparer la ville (explosion, porte enfoncée…) passe avant les chantiers neufs
                list.add(new fr.colonie.construction.RepairAction(npc));
                addRepairMaterial(npc, list);
                list.add(new fr.colonie.construction.BuildAction(npc));
                // un matériau manque : le fabriquer, l'acheter, ou le commander
                ColonyData.Colony colony = npc.colony();
                addSiteKit(npc, colony, list);
                if (colony != null && colony.project != null && colony.project.missing != null) {
                    Item m = colony.project.missing;
                    if (npc.count(fr.colonie.construction.ConstructionService.accepts(m)) == 0) {
                        int n = m.getDefaultMaxStackSize() == 1 ? 1 : Math.max(1, Math.min(64, colony.project.missingCount));
                        list.add(new ObtainAction(npc, fr.colonie.construction.ConstructionService.alternatives(m), n, true, 0.6,
                                "build_material", null));
                        fr.colonie.construction.BuildAction.warnIfStuck(npc, colony);
                    } else {
                        colony.project.missing = null; // il l'a : retour au chantier
                    }
                }
            }
        }
        return list;
    }

    /** Doit-il couper son propre bois (voir {@link ObtainAction#MEM_WOOD}) ? Huit bûches lui suffisent, puis il s'y remet. */
    private static boolean needsWood(ColonistEntity npc) {
        if (!(npc.brain().memory().get(ObtainAction.MEM_WOOD) instanceof Long until)) return false;
        if (npc.level().getGameTime() < until && (npc.count(s -> s.is(net.minecraft.tags.ItemTags.LOGS)) < 8
                || npc.brain().memory().containsKey(ChopTreeAction.MEM_TREE))) { // l'arbre entamé, il le finit
            return WorkDay.workTime(npc.level()) && npc.emptySlots() > 1;
        }
        npc.brain().memory().remove(ObtainAction.MEM_WOOD);
        return false;
    }

    /**
     * Le marchand : la tournée des postes de travail avec son âne ; sans âne, en acheter un à l'éleveur, ou en
     * apprivoiser un sauvage des alentours (il lui faut un coffre pour le bâter).
     */
    private static void addMerchant(ColonistEntity npc, List<Action> list) {
        list.add(new fr.colonie.ai.actions.PeddleAction(npc));
        if (!fr.colonie.ai.actions.PackAnimalAction.wants(npc)) return;
        list.add(new fr.colonie.ai.actions.PackAnimalAction(npc));
        if (npc.count(s -> s.is(Items.CHEST)) == 0 && fr.colonie.ai.actions.PackAnimalAction.available(npc)) {
            list.add(new ObtainAction(npc, List.of(Items.CHEST), 1, true, 0.3, "pack_saddle", null));
        }
    }

    /**
     * L'éleveur : attraper ce qui manque à ses couples, et marier ses bêtes. Il lui faut du foin (un ballot par bête) :
     * il l'achète au marché, ou le fait de blé, quand un couple est prêt.
     */
    private static void addBreeder(ColonistEntity npc, List<Action> list) {
        list.add(new fr.colonie.ai.actions.BreedAction(npc));
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        int hay = fr.colonie.ai.actions.BreedAction.hay(npc);
        if (hay >= fr.colonie.social.Breeders.HAY_PER_PAIR) return;
        NpcRecord r = npc.record();
        net.minecraft.core.BlockPos pen = fr.colonie.social.Breeders.pen(sl, r);
        if (pen == null || !sl.isLoaded(pen)) return;
        if (fr.colonie.social.Breeders.pair(sl, r, fr.colonie.social.Breeders.herd(sl, r, pen)) == null) return;
        list.add(new ObtainAction(npc, List.of(Items.HAY_BLOCK), fr.colonie.social.Breeders.HAY_PER_PAIR, true, 0.42, "hay", null));
    }

    /**
     * Le guérisseur : la tournée des malades, la cueillette des herbes, et au marché les herbes qu'il ne trouve pas
     * autour de la ville (celles qu'un joueur ou une caravane y a vendues).
     */
    private static void addHealer(ColonistEntity npc, List<Action> list) {
        list.add(new fr.colonie.ai.actions.HealAction(npc));
        list.add(new fr.colonie.ai.actions.HerbAction(npc));
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        fr.colonie.health.Disease d = fr.colonie.health.Epidemics.outbreak(sl, npc.getTownHall());
        if (d == null) return; // il n'achète que quand une maladie est là : ses herbes, d'habitude, il les cueille
        Container chest = WorkSite.ownChest(npc);
        for (fr.colonie.health.Disease.Need n : d.remedy) {
            int have = npc.count(n::matches) + (chest == null ? 0 : Economy.count(chest, n::matches));
            if (have >= n.count() * 2) continue;
            if (WorkSite.findSeller(npc, n::matches) == null) continue;
            list.add(new ObtainAction(npc, n.items(), n.count() * 2, true, 0.55, "herbs_buy", null));
            return;
        }
    }

    /**
     * Guilde des bâtisseurs : avant d'ouvrir un chantier, le bâtisseur réunit des barrières pour la palissade et un
     * panneau (il les fabrique ou les achète, rien ne se crée). S'il n'y arrive pas, le chantier se fait sans.
     */
    private static void addSiteKit(ColonistEntity npc, @javax.annotation.Nullable ColonyData.Colony colony, List<Action> list) {
        if (colony == null || colony.project != null || !(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        fr.colonie.construction.ProjectOrder next = fr.colonie.construction.Guild.next(colony);
        if (next == null) return;
        fr.colonie.build.Blueprint bp = fr.colonie.construction.Guild.blueprint(sl, colony, next);
        if (bp == null) return;
        int fences = fr.colonie.construction.SiteLife.fencesFor(bp);
        java.util.function.Predicate<ItemStack> isFence = st -> st.is(net.minecraft.tags.ItemTags.WOODEN_FENCES);
        int have = npc.count(isFence);
        Container own = WorkSite.ownChest(npc), hall = WorkSite.container(sl, colony.hall);
        if (own != null) have += fr.colonie.colony.Economy.count(own, isFence);
        if (hall != null) have += fr.colonie.colony.Economy.count(hall, isFence);
        if (have < fences) {
            List<net.minecraft.world.item.Item> kinds = fr.colonie.construction.ConstructionService.alternatives(Items.OAK_FENCE);
            // le nombre demandé est celui qu'il doit porter à la fin : ce qu'il a déjà sur lui s'ajoute à ce qui manque
            int carried = kinds.stream().mapToInt(k -> npc.count(st -> st.is(k))).max().orElse(0);
            list.add(new ObtainAction(npc, kinds, carried + Math.min(64, fences - have), true, 0.58, "site_fences", null));
        }
        java.util.function.Predicate<ItemStack> isSign = st -> st.is(net.minecraft.tags.ItemTags.SIGNS);
        int signs = npc.count(isSign) + (own == null ? 0 : fr.colonie.colony.Economy.count(own, isSign))
                + (hall == null ? 0 : fr.colonie.colony.Economy.count(hall, isSign));
        if (signs == 0) list.add(new ObtainAction(npc, List.of(Items.OAK_SIGN, Items.SPRUCE_SIGN, Items.BIRCH_SIGN), 1, true, 0.57,
                "site_sign", null));
    }

    /** Il manque un matériau pour réparer la ville, qui se fabrique (planches, vitres…) : le fabriquer ou l'acheter. */
    private static void addRepairMaterial(ColonistEntity npc, List<Action> list) {
        ColonyData.Colony colony = npc.colony();
        if (colony == null || !(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        fr.colonie.construction.Repairs.Town town = fr.colonie.construction.Repairs.get(sl).town(colony.hall);
        if (town == null || town.missing == null) return;
        Item m = town.missing;
        if (npc.count(fr.colonie.construction.ConstructionService.accepts(m)) > 0) {
            town.missing = null; // il l'a : retour aux réparations
            return;
        }
        int n = m.getDefaultMaxStackSize() == 1 ? 1 : Math.max(1, Math.min(64, town.missingCount));
        list.add(new ObtainAction(npc, fr.colonie.construction.ConstructionService.alternatives(m), n, true, 0.6,
                "repair_material", null));
    }

    private static void addCook(ColonistEntity npc, List<Action> list) {
        int bread = npc.count(s -> s.is(Items.BREAD));
        Container chest = WorkSite.ownChest(npc);
        int stock = bread + (chest == null ? 0 : Economy.count(chest, s -> s.is(Items.BREAD)));
        if (stock >= breadStock(npc)) return; // assez de pain en réserve
        int wheat = npc.count(s -> s.is(Items.WHEAT)) + (chest == null ? 0 : Economy.count(chest, s -> s.is(Items.WHEAT)));
        boolean market = wheat < 3 && WorkSite.findSeller(npc, s -> s.is(Items.WHEAT)) != null;
        if (wheat >= 3 || market) {
            list.add(new ObtainAction(npc, List.of(Items.BREAD), bread + 1, false, 0.5, "cook", null));
        }
    }

    /** Le pain que le cuisinier tient prêt : c'est lui qui le vend à toute la ville (à partager entre les cuisiniers). */
    private static int breadStock(ColonistEntity npc) {
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel sl) || npc.getTownHall() == null) return 48;
        int people = 0, cooks = 0;
        for (NpcRecord r : WorkSite.members(sl, npc.getTownHall())) {
            people++;
            if (r.job() == JobType.COOK) cooks++;
        }
        return Math.max(48, Math.min(192, people * 4 / Math.max(1, cooks)));
    }

    private static void addSmith(ColonistEntity npc, List<Action> list) {
        list.add(new SmeltAction(npc));
        // un fourneau, s'il y a du minerai à fondre
        if (WorkSite.utility(npc, WorkSite.Utility.FURNACE) == null
                && (npc.count(JobRules::isSmeltableOre) > 0 || WorkSite.findSeller(npc, JobRules::isSmeltableOre) != null)) {
            list.add(new ObtainAction(npc, List.of(Items.FURNACE), 1, true, 0.45, "furnace", WorkSite.Utility.FURNACE));
        }
        orders(npc, list, JobType.SMITH);
        // il forge ce qui manque au marché (une pièce de chaque) : outils, puis armures de fer ; il les vend à son échoppe
        if (WorkSite.ownChest(npc) == null) return;
        for (ToolKind kind : new ToolKind[]{ToolKind.AXE, ToolKind.PICKAXE, ToolKind.HOE, ToolKind.SWORD}) {
            if (onMarket(npc, kind::matches)) continue;
            list.add(new ObtainAction(npc, kind.craftTargets(), 1, false, 0.35, "forge", null));
            return;
        }
        // les armures seulement s'il y a du fer à portée (le sien, ou à acheter)
        java.util.function.Predicate<net.minecraft.world.item.ItemStack> iron =
                s -> s.is(Items.IRON_INGOT) || s.is(Items.RAW_IRON) || s.is(Items.IRON_ORE) || s.is(Items.DEEPSLATE_IRON_ORE);
        if (!onMarket(npc, iron)) return;
        for (Item armor : new Item[]{Items.IRON_HELMET, Items.IRON_BOOTS, Items.IRON_LEGGINGS, Items.IRON_CHESTPLATE}) {
            if (onMarket(npc, s -> s.is(armor))) continue;
            list.add(new ObtainAction(npc, List.of(armor), 1, false, 0.3, "forge", null));
            return;
        }
    }

    /** L'objet est-il déjà quelque part à vendre (sur lui, son coffre, une échoppe ou l'étal d'un artisan) ? */
    private static boolean onMarket(ColonistEntity npc, java.util.function.Predicate<net.minecraft.world.item.ItemStack> what) {
        if (npc.count(what) > 0) return true;
        Container own = WorkSite.ownChest(npc);
        if (own != null && Economy.count(own, what) > 0) return true;
        return WorkSite.findSeller(npc, what) != null;
    }

    /**
     * L'artisan : un établi à son atelier, et les commandes des habitants pour les objets du mod (la charrette d'un
     * marchand qui a fait fortune, par exemple). Il ne fabrique rien d'avance : seulement ce qu'on lui demande.
     */
    private static void addArtisan(ColonistEntity npc, List<Action> list) {
        if (WorkSite.utility(npc, WorkSite.Utility.TABLE) == null) {
            list.add(new ObtainAction(npc, List.of(Items.CRAFTING_TABLE), 1, true, 0.6, "table", WorkSite.Utility.TABLE));
        }
        orders(npc, list, JobType.ARTISAN);
    }

    /**
     * Les commandes de la colonie (ce que personne n'a pu acheter ni fabriquer) : le forgeron fait les outils et
     * le métal, l'artisan tout le reste.
     */
    private static void orders(ColonistEntity npc, List<Action> list, JobType me) {
        ColonyData.Colony colony = npc.colony();
        if (colony == null || colony.requests.isEmpty() || !(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        // au forgeron les outils et le métal, à l'artisan le reste (charrettes, roues, coffres…)
        java.util.Set<JobType> present = java.util.EnumSet.of(me);
        for (NpcRecord r : WorkSite.members(sl, colony.hall)) if (r.job() != null) present.add(r.job());
        Container chest = WorkSite.ownChest(npc);
        for (ColonyData.Request req : colony.requests) {
            Item item = req.item();
            if (req.requester().equals(npc.getUUID())) continue;
            if (JobRules.maker(item, present) != me) continue;
            boolean inStock = npc.count(s -> s.is(item)) > 0 || (chest != null && Economy.count(chest, s -> s.is(item)) > 0);
            if (inStock) continue;
            list.add(new ObtainAction(npc, List.of(item), 1, false, 0.6, "order", null));
            break;
        }
    }
}
