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
        if (s.is(Items.CRAFTING_TABLE) || s.is(Items.CHEST) || s.is(Items.FURNACE)) return job != JobType.SMITH && job != JobType.ARTISAN;
        if (job == null) return false;
        if (WorkTable.isTableOf(job, s)) return true; // sa table de métier, à poser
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
            // l'éleveur garde le foin (et le blé dont il le fait) pour ses bêtes, et ses longes
            case BREEDER -> s.is(Items.HAY_BLOCK) || s.is(Items.WHEAT) || s.is(Items.LEAD);
            // le guérisseur garde ses herbes pour les remèdes
            case HEALER -> fr.colonie.health.Disease.anyHerb(s);
            default -> false;
        };
    }

    /**
     * Le grenier de la ville garde ce qui sert à tous : ni outils et armes de bois, de pierre ou d'or, ni nourriture
     * avariée. Ces objets restent dans le coffre (ou le sac) de leur propriétaire.
     */
    public static boolean granaryAccepts(ItemStack s) {
        if (s.getItem() instanceof net.minecraft.world.item.TieredItem) return ToolKind.quality(s) >= 2;
        return !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE) && !s.is(Items.POISONOUS_POTATO);
    }

    /**
     * Qui prend une commande dans une ville où vivent ces métiers : le forgeron les outils et tout ce qui est de métal,
     * l'artisan le reste (objets du mod, coffres, établis…). S'il manque l'un des deux, l'autre s'en charge.
     */
    @Nullable
    public static JobType maker(net.minecraft.world.item.Item item, java.util.Set<JobType> present) {
        boolean mod = fr.colonie.ColonieMod.MODID.equals(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getNamespace());
        boolean metal = !mod && fr.colonie.social.Trades.of(new ItemStack(item)) == fr.colonie.social.Trades.Goods.METAL;
        if (!metal && present.contains(JobType.ARTISAN)) return JobType.ARTISAN;
        if (present.contains(JobType.SMITH)) return JobType.SMITH;
        return present.contains(JobType.ARTISAN) ? JobType.ARTISAN : null;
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
