package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.CraftPlanner;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.skills.Skill;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;

/**
 * « Obtenir un objet » : dans le sac → dans son coffre → l'acheter → le fabriquer
 * (récursivement : les ingrédients manquants deviennent des objets à obtenir, l'établi aussi)
 * → sinon passer commande à la colonie. Peut ensuite poser l'objet (coffre, établi, fourneau, table de métier).
 * Pour travailler (outil, table, chantier), il ne reste pas bloqué parce que l'échoppe n'a pas de bois : il va aussi chez
 * les autres habitants et au grenier, et s'il n'y a de bois nulle part, il ira couper un arbre.
 */
public class ObtainAction extends Action {
    private static final int MAX_DEPTH = 4;
    private static final int MAX_TICKS = 2400;
    /** Jusqu'à quand (temps du monde) il doit aller couper du bois lui-même, faute d'en trouver. */
    public static final String MEM_WOOD = "needWood";
    /** Pour un chantier, il emporte les matières premières par brassées, pas une par une. */
    private static final int ARMFUL = 32;

    private enum Kind { DONE, TAKE, BUY, CRAFT, PLACE_TABLE, PLACE_FINAL, FAIL }

    private record Step(Kind kind, @Nullable Item item, int count, @Nullable WorkSite.Seller seller,
                        @Nullable CraftPlanner.Craft craft) {
        static Step of(Kind k) {
            return new Step(k, null, 0, null, null);
        }
    }

    private final List<Item> targets;
    private final int count;
    private final boolean buyFinal;
    private final double score;
    private final String reason;
    @Nullable
    private final WorkSite.Utility placeAs;
    /** Il se fabrique sa table de métier (à poser). */
    private final boolean ownTable;
    /** Un chantier ou une réparation : les matières de l'hôtel de ville sont à lui, et le trésor paie le reste. */
    private final boolean townWork;
    /** Ce qu'il lui faut pour travailler : il cherche partout avant de renoncer. */
    private final boolean needed;
    /** Pour savoir si c'est le bois qui manque : on refait le calcul en supposant qu'il en a. */
    private boolean supposeWood;
    /** Les vendeurs déjà cherchés pendant ce calcul (vidé avant chaque nouvelle étape). */
    private final Map<Item, WorkSite.Seller> sellers = new java.util.HashMap<>();
    private Step step;
    private int stepTicks;
    /** L'objet visé en ce moment parmi les cibles (pour la fiche). */
    @Nullable
    private Item pursued;

    /**
     * @param targets   objets acceptés, du meilleur au plus simple
     * @param buyFinal  peut-on acheter directement l'objet final (non pour un artisan qui le produit)
     * @param placeAs   si non null, poser l'objet obtenu comme bloc utilitaire du colon
     */
    public ObtainAction(ColonistEntity npc, List<Item> targets, int count, boolean buyFinal, double score,
                        String reason, @Nullable WorkSite.Utility placeAs) {
        super(npc);
        this.targets = targets;
        this.count = count;
        this.buyFinal = buyFinal;
        this.score = score;
        this.reason = reason;
        this.placeAs = placeAs;
        this.ownTable = reason.equals("work_table");
        this.townWork = reason.equals("build_material") || reason.equals("repair_material") || reason.startsWith("site_");
        this.needed = townWork || ownTable || reason.equals("tool") || reason.equals("table");
    }

    @Override
    public double score() {
        return score;
    }

    @Override
    public String key() {
        return "obtain:" + reason;
    }

    @Override
    protected Status tick() {
        if (ticks > MAX_TICKS) return Status.FAILURE;
        if (step == null) {
            sellers.clear();
            step = next();
            stepTicks = 0;
        }
        stepTicks++;
        Boolean done = run(step);
        if (done == null) return Status.RUNNING;
        if (!done) {
            // il n'en a pas autant que voulu, mais de quoi avancer le chantier (la palissade, elle, se fera incomplète :
            // un succès lui ferait recommencer aussitôt, sans jamais ouvrir le chantier)
            if (townWork && !reason.startsWith("site_") && targets.stream().anyMatch(t -> npc.count(s -> s.is(t)) > 0)) return Status.SUCCESS;
            if (step.kind() == Kind.FAIL && needed && lacksWood()) {
                npc.brain().memory().put(MEM_WOOD, npc.level().getGameTime() + 6000);
            }
            // ni à vendre, ni de quoi le fabriquer : on le commande (le forgeron le fera et le vendra à l'échoppe)
            if (step.kind() == Kind.FAIL && orderable()) request();
            return Status.FAILURE;
        }
        if (step.kind() == Kind.DONE) {
            clearRequests();
            return Status.SUCCESS;
        }
        step = null; // étape suivante au prochain tick
        return Status.RUNNING;
    }

    @Override
    public net.minecraft.network.chat.Component detail() {
        Item shown = pursued != null ? pursued : targets.get(0);
        net.minecraft.network.chat.MutableComponent c = shown.getDescription().copy();
        if (step != null && step.item() != null && step.item() != shown) {
            c.append(" → ").append(net.minecraft.network.chat.Component.translatable("step.colonie." + step.kind().name().toLowerCase()))
                    .append(" ").append(step.item().getDescription());
        } else if (step != null) {
            c.append(" → ").append(net.minecraft.network.chat.Component.translatable("step.colonie." + step.kind().name().toLowerCase()));
        }
        return c;
    }

    // ---------- planification ----------

    private Step next() {
        if (placeAs != null && WorkSite.utility(npc, placeAs) != null) return Step.of(Kind.DONE);
        if (ownTable && npc.record().hut() != null) return Step.of(Kind.DONE); // un atelier s'est libéré entre-temps
        for (Item t : targets) {
            if (npc.count(s -> s.is(t)) >= count) {
                return placeAs != null || ownTable ? Step.of(Kind.PLACE_FINAL) : Step.of(Kind.DONE);
            }
        }
        // 1) déjà disponible (coffre, marché), du meilleur au plus simple
        Container chest = WorkSite.ownChest(npc);
        for (Item t : targets) {
            if (stored(t, chest) > 0 || (buyFinal && seller(t) != null)) {
                Step s = stepFor(t, count, 0, buyFinal);
                if (s.kind() != Kind.FAIL) {
                    pursued = t;
                    return s;
                }
            }
        }
        // 2) sinon fabriquer : le meilleur objet dont toute la chaîne de fabrication est faisable
        for (Item t : targets) {
            if (!feasible(t, chest, 0)) continue;
            Step s = stepFor(t, count, 0, buyFinal);
            if (s.kind() != Kind.FAIL) {
                pursued = t;
                return s;
            }
        }
        // sa table : tout ou rien, il n'achète pas des planches s'il n'a pas de quoi la finir
        if (ownTable) return Step.of(Kind.FAIL);
        // 3) en dernier recours, le plus simple d'abord
        for (Item t : targets.reversed()) {
            Step s = stepFor(t, count, 0, buyFinal);
            if (s.kind() != Kind.FAIL) {
                pursued = t;
                return s;
            }
        }
        return Step.of(Kind.FAIL);
    }

    /**
     * La chaîne pour obtenir cet objet aboutit-elle ? (en stock, en vente, ou fabricable à partir
     * de choses elles-mêmes obtenables, ingrédient manquant par ingrédient manquant).
     */
    private boolean feasible(Item item, @Nullable Container chest, int depth) {
        if (available(item, chest) > 0) return true;
        if (seller(item) != null) return true;
        if (depth >= MAX_DEPTH) return false;
        CraftPlanner.Plan plan = CraftPlanner.plan(npc.level(), item, it -> available(it, chest), it -> seller(it) != null);
        if (plan.possible()) return true;
        if (plan.missing() == null) return false;
        for (Item m : plan.allMissing()) if (m == item || !feasible(m, chest, depth + 1)) return false;
        return true;
    }

    private int available(Item item, @Nullable Container chest) {
        if (supposeWood && new ItemStack(item).is(net.minecraft.tags.ItemTags.LOGS)) return 64;
        return npc.count(s -> s.is(item)) + stored(item, chest);
    }

    /** Ce qu'il peut prendre sans payer : son rangement et, pour un chantier ou sa table de métier, l'hôtel de ville. */
    private int stored(Item item, @Nullable Container chest) {
        int n = chest == null ? 0 : Economy.count(chest, s -> s.is(item));
        Container hall = hall();
        return hall == null ? n : n + Economy.count(hall, s -> s.is(item));
    }

    @Nullable
    private Container hall() {
        return townWork || ownTable ? WorkSite.container(npc.level(), npc.getTownHall()) : null;
    }

    /** Qui lui en vend : l'échoppe d'abord ; s'il en a besoin pour travailler, les autres habitants et le grenier ensuite. */
    @Nullable
    private WorkSite.Seller seller(Item item) {
        if (sellers.containsKey(item)) return sellers.get(item);
        WorkSite.Seller s = WorkSite.findSeller(npc, st -> st.is(item));
        if (s == null && needed) s = WorkSite.lastResort(npc, st -> st.is(item), townWork);
        sellers.put(item, s);
        return s;
    }

    /** Avec du bois, y arriverait-il ? Alors c'est le bois qui manque (et il sait où en trouver : en forêt). */
    private boolean lacksWood() {
        Container chest = WorkSite.ownChest(npc);
        supposeWood = true;
        try {
            for (Item t : targets) if (feasible(t, chest, 0)) return true;
            return false;
        } finally {
            supposeWood = false;
        }
    }

    private Step stepFor(Item item, int n, int depth, boolean allowBuy) {
        int have = npc.count(s -> s.is(item));
        if (have >= n) return Step.of(Kind.DONE);
        Container chest = WorkSite.ownChest(npc);
        if (stored(item, chest) > 0) return takeStep(item, n - have, chest);
        if (allowBuy) {
            WorkSite.Seller seller = seller(item);
            if (seller != null && (seller.owner() == null || purse() >= Economy.price(new ItemStack(item)))) {
                return new Step(Kind.BUY, item, n - have, seller, null);
            }
        }
        if (depth >= MAX_DEPTH) return Step.of(Kind.FAIL);
        CraftPlanner.Plan plan = CraftPlanner.plan(npc.level(), item, it -> available(it, chest), it -> seller(it) != null);
        if (plan.possible()) {
            CraftPlanner.Craft craft = plan.craft();
            for (Map.Entry<Item, Integer> e : craft.uses().entrySet()) {
                int inBag = npc.count(s -> s.is(e.getKey()));
                if (inBag < e.getValue()) return takeStep(e.getKey(), e.getValue() - inBag, chest);
            }
            if (craft.needsTable() && WorkSite.utility(npc, WorkSite.Utility.TABLE) == null) {
                if (npc.count(s -> s.is(Items.CRAFTING_TABLE)) > 0) return Step.of(Kind.PLACE_TABLE);
                return stepFor(Items.CRAFTING_TABLE, 1, depth + 1, true);
            }
            return new Step(Kind.CRAFT, item, n, null, craft);
        }
        if (plan.missing() != null) {
            return stepFor(plan.missing(), plan.missingCount() + npc.count(s -> s.is(plan.missing())), depth + 1, true);
        }
        return Step.of(Kind.FAIL);
    }

    /** De quoi payer : sa bourse et, pour un chantier, le trésor de la ville. */
    private long purse() {
        ColonyData.Colony c = townWork ? npc.colony() : null;
        return Math.max(npc.record().coins(), c == null ? 0 : c.treasury);
    }

    /** Aller le prendre dans son rangement, sinon à l'hôtel de ville. */
    private Step takeStep(Item item, int n, @Nullable Container own) {
        int want = townWork ? Math.max(n, ARMFUL) : n;
        if (own != null && Economy.count(own, s -> s.is(item)) > 0) return new Step(Kind.TAKE, item, want, null, null);
        Container hall = hall();
        return new Step(Kind.TAKE, item, want, hall == null ? null : new WorkSite.Seller(npc.getTownHall(), hall, null), null);
    }

    // ---------- exécution ----------

    /** Exécute une étape : null = en cours, true = réussie, false = échouée. */
    @Nullable
    private Boolean run(Step s) {
        return switch (s.kind()) {
            case DONE -> true;
            case FAIL -> false;
            case TAKE -> take(s);
            case BUY -> buy(s);
            case CRAFT -> craft(s);
            case PLACE_TABLE -> place(WorkSite.Utility.TABLE);
            case PLACE_FINAL -> ownTable ? placeOwnTable() : place(placeAs);
        };
    }

    @Nullable
    private Boolean take(Step s) {
        BlockPos chestPos = s.seller() != null ? s.seller().pos() : WorkSite.utility(npc, WorkSite.Utility.CHEST);
        if (chestPos == null) return false;
        if (!moveNear(chestPos, 2.5)) return stepTicks > 900 ? false : null;
        Container c = WorkSite.container(npc.level(), chestPos);
        if (c == null) return false;
        ItemStack got = Economy.take(c, st -> st.is(s.item()), s.count());
        if (got.isEmpty()) return false;
        npc.storeItem(got);
        return true;
    }

    @Nullable
    private Boolean buy(Step s) {
        WorkSite.Seller seller = s.seller();
        if (!moveNear(seller.pos(), 2.5)) return stepTicks > 900 ? false : null;
        if (townWork && seller.owner() != null && npc.level() instanceof ServerLevel sl && npc.colony() != null
                && fr.colonie.construction.RepairAction.buyAt(npc, sl, npc.colony(), seller.pos(), st -> st.is(s.item()),
                        Math.max(s.count(), ARMFUL / 2)) > 0) return true;
        return WorkSite.buy(npc, seller, st -> st.is(s.item()), s.count()) > 0;
    }

    @Nullable
    private Boolean craft(Step s) {
        CraftPlanner.Craft craft = s.craft();
        if (craft.needsTable()) {
            BlockPos table = WorkSite.utility(npc, WorkSite.Utility.TABLE);
            if (table == null) return false;
            if (!moveNear(table, 2.5)) return stepTicks > 900 ? false : null;
            npc.getLookControl().setLookAt(table.getX() + 0.5, table.getY() + 0.5, table.getZ() + 0.5);
        }
        if (stepTicks % 6 == 0) npc.swing(InteractionHand.MAIN_HAND);
        if (stepTicks < 20) return null;
        for (Map.Entry<Item, Integer> e : craft.uses().entrySet()) {
            if (npc.count(st -> st.is(e.getKey())) < e.getValue()) return false;
        }
        for (Map.Entry<Item, Integer> e : craft.uses().entrySet()) {
            Item it = e.getKey();
            int left = e.getValue() - npc.remove(st -> st.is(it), e.getValue());
            if (left > 0 && npc.getMainHandItem().is(it)) npc.getMainHandItem().shrink(left);
        }
        npc.storeItem(craft.result().copy());
        if (npc.level() instanceof ServerLevel) npc.record().skills().addXp(Skill.FORGE, 1);
        return true;
    }

    @Nullable
    private Boolean place(@Nullable WorkSite.Utility u) {
        if (u == null) return false;
        BlockPos wp = npc.record().workplace();
        // on s'approche de son lieu de travail (16 blocs suffisent) ; s'il est inaccessible, on pose là où on est
        if (wp != null && stepTicks < 300 && !moveNear(wp, 16.0)) return null;
        return WorkSite.place(npc, u, stepTicks >= 300 ? npc.blockPosition() : null) != null;
    }

    @Nullable
    private Boolean placeOwnTable() {
        BlockPos wp = npc.record().workplace();
        if (wp != null && stepTicks < 300 && !moveNear(wp, 16.0)) return null;
        return fr.colonie.ai.WorkTable.placeOwn(npc, stepTicks >= 300 ? npc.blockPosition() : null);
    }

    // ---------- commandes ----------

    /** Ce qu'on commande à un artisan quand on ne peut ni l'acheter ni le fabriquer soi-même. */
    private boolean orderable() {
        return reason.startsWith("tool") || reason.equals("chest") || reason.equals("furnace") || reason.equals("table");
    }

    private Item wanted() {
        return targets.size() >= 2 ? targets.get(targets.size() - 2) : targets.get(0);
    }

    /** Échec : on passe commande à la colonie (l'artisan s'en chargera, on la lui achètera à son étal). */
    private void request() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null || !orderable()) return;
        Item wanted = wanted();
        ColonyData.get(sl).request(npc.getTownHall(), wanted, npc.getUUID(), sl.getGameTime());
    }

    private void clearRequests() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null) return;
        for (Item t : targets) ColonyData.get(sl).clearRequests(npc.getTownHall(), npc.getUUID(), t);
    }
}
