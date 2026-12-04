package fr.colonie.ai;

import fr.colonie.colony.JobType;
import fr.colonie.colony.ToolKind;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.common.Tags;

import javax.annotation.Nullable;

/** Ce qu'un colon garde sur lui (outil, un peu de nourriture, matières de son métier) plutôt que de le ranger. */
public final class JobRules {
    private JobRules() {}

    public static final int KEEP_FOOD = 6;

    /** Nourriture gardée sur soi : le cuisinier met presque tout son pain en vente. */
    public static int keepFood(@Nullable JobType job) {
        return job == JobType.COOK ? 2 : KEEP_FOOD;
    }

    public static boolean isFood(ItemStack s) {
        return s.has(DataComponents.FOOD) && !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE)
                && !s.is(Items.POISONOUS_POTATO);
    }

    public static boolean isFuel(ItemStack s) {
        return s.is(Items.COAL) || s.is(Items.CHARCOAL) || s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS);
    }

    public static boolean isSmeltableOre(ItemStack s) {
        return s.is(Tags.Items.RAW_MATERIALS);
    }

    /** Objets que le colon garde toujours (hors nourriture, gérée à part). */
    public static boolean keeps(@Nullable JobType job, ItemStack s) {
        // l'artisan vend coffres, établis et fourneaux (les siens sont déjà posés)
        if (s.is(Items.CRAFTING_TABLE) || s.is(Items.CHEST) || s.is(Items.FURNACE)) return job != JobType.ENGINEER && job != JobType.SMITH;
        if (job == null) return false;
        if (job.tool() != ToolKind.NONE && job.tool().matches(s)) return true;
        return switch (job) {
            case FARMER -> s.is(Tags.Items.SEEDS) || s.is(Items.CARROT) || s.is(Items.POTATO);
            case COOK -> s.is(Items.WHEAT);
            case SMITH -> isSmeltableOre(s) || s.is(Items.COAL) || s.is(Items.CHARCOAL) || s.is(Items.COBBLESTONE);
            // le bâtisseur garde ses matériaux de chantier (et les lingots des améliorations)
            case BUILDER -> s.getItem() instanceof net.minecraft.world.item.BlockItem || s.is(Items.IRON_INGOT) || s.is(Items.GOLD_INGOT);
            // l'artisan garde son bois, ses clous et ses roues pour les commandes
            case ARTISAN -> s.is(net.minecraft.tags.ItemTags.PLANKS) || s.is(Items.STICK) || s.is(Items.IRON_NUGGET)
                    || s.is(fr.colonie.core.Reg.WHEEL.get());
            default -> false;
        };
    }

    /**
     * Qui fabrique cet objet dans une ville où vivent ces métiers : l'artisan les objets du mod (charrettes, roues,
     * ateliers…), le forgeron le métal, l'ingénieur le reste. S'il manque le bon, un autre de ces trois s'en charge.
     */
    @Nullable
    public static JobType maker(net.minecraft.world.item.Item item, java.util.Set<JobType> present) {
        boolean mod = fr.colonie.ColonieMod.MODID.equals(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getNamespace());
        if (mod && present.contains(JobType.ARTISAN)) return JobType.ARTISAN;
        boolean metal = metalwork(item);
        if (metal && present.contains(JobType.SMITH)) return JobType.SMITH;
        if (!metal && present.contains(JobType.ENGINEER)) return JobType.ENGINEER;
        for (JobType j : new JobType[]{JobType.SMITH, JobType.ENGINEER, JobType.ARTISAN}) if (present.contains(j)) return j;
        return null;
    }

    /** Travail du forgeron : outils, armes, armures et lingots (le reste est pour l'ingénieur). */
    public static boolean metalwork(net.minecraft.world.item.Item item) {
        ItemStack s = new ItemStack(item);
        for (ToolKind k : ToolKind.values()) if (k != ToolKind.NONE && k.matches(s)) return true;
        return item instanceof net.minecraft.world.item.ArmorItem || s.is(Tags.Items.INGOTS) || s.is(Tags.Items.NUGGETS);
    }

    /** Fuel brûlé par le fourneau (pour ne pas y mettre n'importe quoi). */
    public static boolean burns(ItemStack s) {
        return isFuel(s) && s.getBurnTime(RecipeType.SMELTING) > 0;
    }
}
