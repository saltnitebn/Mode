package fr.colonie.client;

import fr.colonie.player.Ability;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.EnumMap;
import java.util.Map;

/** Icône (objet vanilla) de chaque compétence active, pour l'interface. */
public final class AbilityIcons {
    private AbilityIcons() {}

    private static final Map<Ability, ItemStack> ICONS = new EnumMap<>(Ability.class);

    static {
        put(Ability.CHARGE, Items.IRON_BOOTS);
        put(Ability.PARRY, Items.SHIELD);
        put(Ability.WARCRY, Items.GOAT_HORN);
        put(Ability.WHIRLWIND, Items.IRON_SWORD);
        put(Ability.POWER_SHOT, Items.SPECTRAL_ARROW);
        put(Ability.VOLLEY, Items.ARROW);
        put(Ability.TRAP, Items.TRIPWIRE_HOOK);
        put(Ability.TRACKING, Items.SPYGLASS);
        put(Ability.FIREBALL, Items.FIRE_CHARGE);
        put(Ability.BARRIER, Items.AMETHYST_SHARD);
        put(Ability.LIGHT, Items.GLOWSTONE_DUST);
        put(Ability.BLINK, Items.ENDER_PEARL);
        put(Ability.HEAL, Items.GLISTERING_MELON_SLICE);
        put(Ability.BLESSING, Items.GOLDEN_APPLE);
        put(Ability.PURIFY, Items.MILK_BUCKET);
        put(Ability.GRACE, Items.TOTEM_OF_UNDYING);
        put(Ability.VANISH, Items.FERMENTED_SPIDER_EYE);
        put(Ability.BACKSTAB, Items.STONE_SWORD);
        put(Ability.PICKPOCKET, Items.GOLD_NUGGET);
        put(Ability.SMOKE, Items.GUNPOWDER);
        put(Ability.APPRAISE, Items.EMERALD);
        put(Ability.BARGAIN, Items.EMERALD_BLOCK);
        put(Ability.ELOQUENCE, Items.WRITABLE_BOOK);
        put(Ability.CARAVAN, Items.CHEST);
        put(Ability.REPAIR, Items.ANVIL);
        put(Ability.SHARPEN, Items.GRINDSTONE);
        put(Ability.IRON_SKIN, Items.IRON_CHESTPLATE);
        put(Ability.HAMMER_BLOW, Items.IRON_PICKAXE);
        put(Ability.GREEN_THUMB, Items.BONE_MEAL);
        put(Ability.HARVEST, Items.WHEAT);
        put(Ability.ENDURANCE, Items.BREAD);
        put(Ability.COMPANION, Items.BONE);
        put(Ability.CHARM, Items.POPPY);
        put(Ability.INSPIRATION, Items.NOTE_BLOCK);
        put(Ability.LULLABY, Items.MUSIC_DISC_CAT);
        put(Ability.RUMORS, Items.PAPER);
        put(Ability.AMBUSH, Items.SWEET_BERRIES);
        put(Ability.HOLDUP, Items.EMERALD);
        put(Ability.KNOCKOUT, Items.STICK);
        put(Ability.TERROR, Items.SKELETON_SKULL);
    }

    private static void put(Ability a, Item item) {
        ICONS.put(a, new ItemStack(item));
    }

    public static ItemStack of(Ability a) {
        return ICONS.getOrDefault(a, new ItemStack(Items.BARRIER));
    }

    /** Icône d'une classe de joueur. */
    public static ItemStack ofClass(fr.colonie.player.PlayerClass c) {
        return new ItemStack(switch (c) {
            case SWORDSMAN -> Items.IRON_SWORD;
            case ARCHER -> Items.BOW;
            case MAGE -> Items.BLAZE_ROD;
            case PRIEST -> Items.TOTEM_OF_UNDYING;
            case THIEF -> Items.TRIPWIRE_HOOK;
            case MERCHANT -> Items.EMERALD;
            case SMITH -> Items.ANVIL;
            case FARMER -> Items.WHEAT;
            case BARD -> Items.NOTE_BLOCK;
            case BRIGAND -> Items.IRON_AXE;
        });
    }

    /** Icône d'un métier de colon (null : sans métier). */
    public static ItemStack ofJob(@javax.annotation.Nullable fr.colonie.colony.JobType j) {
        if (j == null) return new ItemStack(Items.STICK);
        return new ItemStack(switch (j) {
            case LUMBERJACK -> Items.IRON_AXE;
            case MINER -> Items.IRON_PICKAXE;
            case FARMER -> Items.IRON_HOE;
            case SMITH -> Items.ANVIL;
            case COOK -> Items.BREAD;
            case GUARD -> Items.IRON_SWORD;
            case BUILDER -> Items.BRICKS;
        });
    }
}
