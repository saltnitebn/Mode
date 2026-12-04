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
 * → sinon passer commande à la colonie. Peut ensuite poser l'objet (coffre, établi, fourneau).
 */
public class ObtainAction extends Action {
    private static final int MAX_DEPTH = 4;
    private static final int MAX_TICKS = 2400;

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
    }

    @Override
    public double score() {
        return score;
    }

    @Override
    public String key() {
        return "obtain:" + reason;
    }

    /** Atelier où l'on va passer commande (forgeron ou ingénieur), ou null. */
    @Nullable
    private BlockPos ordering;

    @Override
    protected Status tick() {
        if (ordering != null) {
            // on va voir l'artisan à son atelier pour lui commander l'objet
            if (!moveNear(ordering, 3.0) && ticks < MAX_TICKS + 900) return Status.RUNNING;
            if (npc.level() instanceof ServerLevel sl) {
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, npc.getX(), npc.getEyeY() + 0.3, npc.getZ(), 3, 0.3, 0.2, 0.3, 0);
            }
            npc.swing(InteractionHand.MAIN_HAND);
            request();
            return Status.FAILURE;
        }
        if (ticks > MAX_TICKS) return Status.FAILURE;
        if (step == null) {
            step = next();
            stepTicks = 0;
        }
        stepTicks++;
        Boolean done = run(step);
        if (done == null) return Status.RUNNING;
        if (!done) {
            if (step.kind() == Kind.FAIL && orderable()) {
                ordering = workshop();
                if (ordering != null) return Status.RUNNING;
                request();
            }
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
        for (Item t : targets) {
            if (npc.count(s -> s.is(t)) >= count) {
                return placeAs != null ? Step.of(Kind.PLACE_FINAL) : Step.of(Kind.DONE);
            }
        }
        // 1) déjà disponible (coffre, marché), du meilleur au plus simple
        Container chest = WorkSite.ownChest(npc);
        for (Item t : targets) {
            if ((chest != null && Economy.count(chest, s -> s.is(t)) > 0)
                    || (buyFinal && WorkSite.findSeller(npc, s -> s.is(t)) != null)) {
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
        if (WorkSite.findSeller(npc, s -> s.is(item)) != null) return true;
        if (depth >= MAX_DEPTH) return false;
        CraftPlanner.Plan plan = CraftPlanner.plan(npc.level(), item, it -> available(it, chest));
        if (plan.possible()) return true;
        return plan.missing() != null && plan.missing() != item && feasible(plan.missing(), chest, depth + 1);
    }

    private int available(Item item, @Nullable Container chest) {
        int n = npc.count(s -> s.is(item));
        if (chest != null) n += Economy.count(chest, s -> s.is(item));
        return n;
    }

    private Step stepFor(Item item, int n, int depth, boolean allowBuy) {
        int have = npc.count(s -> s.is(item));
        if (have >= n) return Step.of(Kind.DONE);
        Container chest = WorkSite.ownChest(npc);
        if (chest != null && Economy.count(chest, s -> s.is(item)) > 0) {
            return new Step(Kind.TAKE, item, n - have, null, null);
        }
        if (allowBuy) {
            WorkSite.Seller seller = WorkSite.findSeller(npc, s -> s.is(item));
            if (seller != null && (seller.owner() == null || npc.record().coins() >= Economy.price(new ItemStack(item)))) {
                return new Step(Kind.BUY, item, n - have, seller, null);
            }
        }
        if (depth >= MAX_DEPTH) return Step.of(Kind.FAIL);
        CraftPlanner.Plan plan = CraftPlanner.plan(npc.level(), item, it -> available(it, chest));
        if (plan.possible()) {
            CraftPlanner.Craft craft = plan.craft();
            for (Map.Entry<Item, Integer> e : craft.uses().entrySet()) {
                int inBag = npc.count(s -> s.is(e.getKey()));
                if (inBag < e.getValue()) return new Step(Kind.TAKE, e.getKey(), e.getValue() - inBag, null, null);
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
            case PLACE_FINAL -> place(placeAs);
        };
    }

    @Nullable
    private Boolean take(Step s) {
        BlockPos chestPos = WorkSite.utility(npc, WorkSite.Utility.CHEST);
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

    // ---------- commandes ----------

    /** Ce qu'on commande à un artisan quand on ne peut ni l'acheter ni le fabriquer soi-même. */
    private boolean orderable() {
        return reason.startsWith("tool") || reason.equals("chest") || reason.equals("furnace") || reason.equals("table");
    }

    private Item wanted() {
        return targets.size() >= 2 ? targets.get(targets.size() - 2) : targets.get(0);
    }

    /** L'atelier de l'artisan qui fera l'objet (forgeron pour le métal, ingénieur pour le reste), s'il n'est pas déjà commandé. */
    @Nullable
    private BlockPos workshop() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null) return null;
        ColonyData.Colony c = ColonyData.get(sl).colony(npc.getTownHall());
        Item wanted = wanted();
        if (c == null) return null;
        for (ColonyData.Request r : c.requests) if (r.item() == wanted && r.requester().equals(npc.getUUID())) return null;
        List<fr.colonie.npc.NpcRecord> people = WorkSite.members(sl, npc.getTownHall());
        java.util.Set<fr.colonie.colony.JobType> present = java.util.EnumSet.noneOf(fr.colonie.colony.JobType.class);
        for (fr.colonie.npc.NpcRecord r : people) if (r.job() != null && !r.id().equals(npc.getUUID())) present.add(r.job());
        fr.colonie.colony.JobType maker = fr.colonie.ai.JobRules.maker(wanted, present);
        BlockPos at = null;
        for (fr.colonie.npc.NpcRecord r : people) {
            BlockPos where = r.chest() != null ? r.chest() : r.workplace();
            if (where != null && !r.id().equals(npc.getUUID()) && r.job() == maker) at = where;
        }
        return at != null && at.distSqr(npc.blockPosition()) < 160 * 160 ? at : null;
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
