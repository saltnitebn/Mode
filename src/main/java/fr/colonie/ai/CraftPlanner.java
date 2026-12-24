package fr.colonie.ai;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Planification de fabrication avec les vraies recettes d'artisanat de Minecraft.
 * Pour un objet voulu, trouve une recette réalisable avec ce que le colon possède,
 * ou l'ingrédient qui manque (que le colon cherchera à obtenir à son tour).
 */
public final class CraftPlanner {
    private CraftPlanner() {}

    /** Une fabrication possible : la recette, les ingrédients choisis, et s'il faut un établi. */
    public record Craft(RecipeHolder<CraftingRecipe> recipe, Map<Item, Integer> uses, ItemStack result, boolean needsTable) {}

    /** Résultat : une fabrication possible maintenant, ou l'ingrédient manquant (et tous ceux de la recette), ou rien (pas de recette). */
    public record Plan(@Nullable Craft craft, @Nullable Item missing, int missingCount, Set<Item> allMissing) {
        public boolean possible() {
            return craft != null;
        }
    }

    private static RecipeManager cachedManager;
    private static Map<Item, List<RecipeHolder<CraftingRecipe>>> byResult = Map.of();

    private static Map<Item, List<RecipeHolder<CraftingRecipe>>> index(Level level) {
        RecipeManager rm = level.getRecipeManager();
        if (rm != cachedManager) {
            Map<Item, List<RecipeHolder<CraftingRecipe>>> map = new HashMap<>();
            for (RecipeHolder<CraftingRecipe> h : rm.getAllRecipesFor(RecipeType.CRAFTING)) {
                CraftingRecipe r = h.value();
                if (!(r instanceof ShapedRecipe) && !(r instanceof ShapelessRecipe)) continue;
                ItemStack out = r.getResultItem(level.registryAccess());
                if (out.isEmpty()) continue;
                map.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(h);
            }
            byResult = map;
            cachedManager = rm;
        }
        return byResult;
    }

    public static boolean hasRecipe(Level level, Item item) {
        return index(level).containsKey(item);
    }

    /**
     * @param available nombre d'exemplaires disponibles de chaque objet (inventaire + coffre du colon)
     */
    public static Plan plan(Level level, Item target, ToIntFunction<Item> available) {
        return plan(level, target, available, it -> false, true);
    }

    /**
     * @param elsewhere peut-on se procurer cet objet ailleurs (à vendre, au grenier) ? Entre plusieurs essences de bois,
     *                  on cherche alors celle qui existe en ville plutôt que du chêne à tout prix.
     */
    public static Plan plan(Level level, Item target, ToIntFunction<Item> available, Predicate<Item> elsewhere) {
        return plan(level, target, available, elsewhere, true);
    }

    /** Se fabrique-t-il avec des ingrédients qu'on a ou qu'on peut se procurer ailleurs ? */
    private static boolean nearby(Level level, Item item, ToIntFunction<Item> available, Predicate<Item> elsewhere) {
        for (RecipeHolder<CraftingRecipe> h : index(level).getOrDefault(item, List.of())) {
            boolean all = true;
            for (Ingredient ing : h.value().getIngredients()) {
                if (ing.isEmpty()) continue;
                boolean one = false;
                for (ItemStack o : ing.getItems()) one |= available.applyAsInt(o.getItem()) > 0 || elsewhere.test(o.getItem());
                all &= one;
            }
            if (all) return true;
        }
        return false;
    }

    private static Plan plan(Level level, Item target, ToIntFunction<Item> available, Predicate<Item> elsewhere, boolean lookahead) {
        List<RecipeHolder<CraftingRecipe>> recipes = index(level).get(target);
        if (recipes == null) return new Plan(null, null, 0, Set.of());
        Item bestMissing = null;
        int bestMissingCount = Integer.MAX_VALUE;
        int bestMissingKinds = Integer.MAX_VALUE;
        Set<Item> bestAll = Set.of();
        boolean bestReachable = false;
        for (RecipeHolder<CraftingRecipe> h : recipes) {
            CraftingRecipe r = h.value();
            NonNullList<Ingredient> ings = r.getIngredients();
            Map<Item, Integer> uses = new HashMap<>();
            Map<Item, Integer> missing = new HashMap<>();
            for (Ingredient ing : ings) {
                if (ing.isEmpty()) continue;
                ItemStack[] options = ing.getItems();
                if (options.length == 0) {
                    missing.put(null, 1);
                    continue;
                }
                Item chosen = null;
                for (ItemStack o : options) {
                    Item it = o.getItem();
                    if (available.applyAsInt(it) - uses.getOrDefault(it, 0) > 0) {
                        chosen = it;
                        break;
                    }
                }
                if (chosen != null) {
                    uses.merge(chosen, 1, Integer::sum);
                } else {
                    // on choisit l'option la plus accessible : d'abord une qu'on peut fabriquer tout de suite
                    // (ex. des planches de bouleau si on a du bouleau), sinon une qui a une recette
                    Item want = null;
                    if (lookahead) {
                        for (ItemStack o : options) {
                            if (plan(level, o.getItem(), available, elsewhere, false).possible()) {
                                want = o.getItem();
                                break;
                            }
                        }
                    }
                    for (int i = 0; want == null && lookahead && i < options.length; i++) {
                        if (elsewhere.test(options[i].getItem())) want = options[i].getItem();
                    }
                    for (int i = 0; want == null && lookahead && i < options.length; i++) {
                        if (nearby(level, options[i].getItem(), available, elsewhere)) want = options[i].getItem();
                    }
                    if (want == null) {
                        want = options[0].getItem();
                        for (ItemStack o : options) {
                            if (index(level).containsKey(o.getItem())) {
                                want = o.getItem();
                                break;
                            }
                        }
                    }
                    missing.merge(want, 1, Integer::sum);
                }
            }
            if (missing.containsKey(null)) continue;
            if (missing.isEmpty()) {
                ItemStack result = r.getResultItem(level.registryAccess()).copy();
                return new Plan(new Craft(h, uses, result, needsTable(r)), null, 0, Set.of());
            }
            // entre deux recettes, celle dont les ingrédients se trouvent (des bâtons de planches plutôt que de bambou)
            boolean reachable = lookahead;
            for (Item m : missing.keySet()) {
                reachable = reachable && (elsewhere.test(m) || plan(level, m, available, elsewhere, false).possible()
                        || nearby(level, m, available, elsewhere));
            }
            if (reachable == bestReachable ? missing.size() < bestMissingKinds : reachable) {
                bestReachable = reachable;
                Map.Entry<Item, Integer> first = missing.entrySet().iterator().next();
                bestMissing = first.getKey();
                bestMissingCount = first.getValue();
                bestMissingKinds = missing.size();
                bestAll = missing.keySet();
            }
        }
        return new Plan(null, bestMissing, bestMissing == null ? 0 : bestMissingCount, bestAll);
    }

    /** Recette trop grande pour les 2×2 de l'inventaire : il faut un établi. */
    public static boolean needsTable(CraftingRecipe r) {
        if (r instanceof ShapedRecipe s) return s.getWidth() > 2 || s.getHeight() > 2;
        int n = 0;
        for (Ingredient i : r.getIngredients()) if (!i.isEmpty()) n++;
        return n > 4;
    }
}
