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

    /** Résultat : une fabrication possible maintenant, ou l'ingrédient manquant, ou rien (pas de recette). */
    public record Plan(@Nullable Craft craft, @Nullable Item missing, int missingCount) {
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
        return plan(level, target, available, Set.of(), true);
    }

    /**
     * @param onSale ce qui se vend en ville : à choisir de préférence s'il manque un ingrédient (dans une ville entourée
     *               d'acacias, des planches d'acacia et non des planches de chêne, que personne n'a)
     */
    public static Plan plan(Level level, Item target, ToIntFunction<Item> available, Set<Item> onSale) {
        return plan(level, target, available, onSale, true);
    }

    private static Plan plan(Level level, Item target, ToIntFunction<Item> available, Set<Item> onSale, boolean lookahead) {
        List<RecipeHolder<CraftingRecipe>> recipes = index(level).get(target);
        if (recipes == null) return new Plan(null, null, 0);
        Item bestMissing = null;
        int bestMissingCount = Integer.MAX_VALUE;
        int bestMissingKinds = Integer.MAX_VALUE;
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
                            if (plan(level, o.getItem(), available, onSale, false).possible()) {
                                want = o.getItem();
                                break;
                            }
                        }
                        // sinon une qui se vend, ou dont tous les ingrédients se vendent
                        for (int i = 0; i < options.length && want == null && !onSale.isEmpty(); i++) {
                            if (onSale.contains(options[i].getItem())) want = options[i].getItem();
                        }
                        for (int i = 0; i < options.length && want == null && !onSale.isEmpty(); i++) {
                            if (plan(level, options[i].getItem(), it -> onSale.contains(it) ? 64 : available.applyAsInt(it),
                                    onSale, false).possible()) want = options[i].getItem();
                        }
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
                return new Plan(new Craft(h, uses, result, needsTable(r)), null, 0);
            }
            if (missing.size() < bestMissingKinds) {
                Map.Entry<Item, Integer> first = missing.entrySet().iterator().next();
                bestMissing = first.getKey();
                bestMissingCount = first.getValue();
                bestMissingKinds = missing.size();
            }
        }
        return new Plan(null, bestMissing, bestMissing == null ? 0 : bestMissingCount);
    }

    /** Recette trop grande pour les 2×2 de l'inventaire : il faut un établi. */
    public static boolean needsTable(CraftingRecipe r) {
        if (r instanceof ShapedRecipe s) return s.getWidth() > 2 || s.getHeight() > 2;
        int n = 0;
        for (Ingredient i : r.getIngredients()) if (!i.isEmpty()) n++;
        return n > 4;
    }
}
