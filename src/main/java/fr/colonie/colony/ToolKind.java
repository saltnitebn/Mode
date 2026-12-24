package fr.colonie.colony;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;

import java.util.List;

/** Familles d'outils de travail. Chaque famille liste ses variantes, de la plus simple à la meilleure. */
public enum ToolKind {
    NONE(List.of()),
    AXE(List.of(Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE)),
    PICKAXE(List.of(Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE)),
    HOE(List.of(Items.WOODEN_HOE, Items.STONE_HOE, Items.IRON_HOE)),
    SWORD(List.of(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD));

    private final List<Item> tiers;

    ToolKind(List<Item> tiers) {
        this.tiers = tiers;
    }

    public boolean matches(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return switch (this) {
            case NONE -> false;
            case AXE -> stack.is(ItemTags.AXES);
            case PICKAXE -> stack.is(ItemTags.PICKAXES);
            case HOE -> stack.is(ItemTags.HOES);
            case SWORD -> stack.is(ItemTags.SWORDS);
        };
    }

    /** Qualité d'un outil (0 : bois ou or, 1 : pierre, 2 : fer, 3 : diamant, 4 : netherite). */
    public static int quality(ItemStack stack) {
        return stack.getItem() instanceof TieredItem t ? (int) t.getTier().getAttackDamageBonus() : 0;
    }

    /** Variantes à fabriquer, de la meilleure à la plus simple. */
    public List<Item> craftTargets() {
        return tiers.reversed();
    }
}
