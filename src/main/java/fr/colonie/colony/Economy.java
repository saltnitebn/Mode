package fr.colonie.colony;

import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TieredItem;
import net.minecraftforge.common.Tags;

import java.util.function.Predicate;

/** Prix des objets et manipulation des coffres (achats, dépôts, taxes). */
public final class Economy {
    private Economy() {}

    /** Prix unitaire (en pièces) d'un objet entre colons. */
    public static int price(ItemStack stack) {
        Item item = stack.getItem();
        if (item == Items.DIAMOND) return 40;
        // le travail de l'artisan : bois, fer et façon
        if (item == fr.colonie.core.Reg.CART.get()) return 60;
        if (item == fr.colonie.core.Reg.COACH.get()) return 150;
        if (item == fr.colonie.core.Reg.WAGON.get()) return 140;
        if (item == fr.colonie.core.Reg.CHARIOT.get()) return 320;
        if (item == fr.colonie.core.Reg.FOURGON.get()) return 700;
        if (item == fr.colonie.core.Reg.WHEEL.get()) return 8;
        if (item == Items.EMERALD) return 10;
        if (stack.is(Tags.Items.INGOTS)) return item == Items.GOLD_INGOT ? 9 : 6;
        if (stack.is(Tags.Items.RAW_MATERIALS)) return 4;
        if (item == Items.COAL || item == Items.CHARCOAL) return 2;
        if (item instanceof TieredItem tiered) {
            return switch (tiered.getTier().getUses() / 100) {
                case 0 -> 3;        // bois, or
                case 1 -> 5;        // pierre
                default -> 15;      // fer et mieux
            };
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food != null) return Math.max(1, food.nutrition() / 2);
        if (stack.is(ItemTags.LOGS)) return 2;
        if (stack.is(Tags.Items.SEEDS)) return 1;
        return 1;
    }

    // ---------- conteneurs ----------

    public static int count(Container c, Predicate<ItemStack> filter) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (filter.test(s)) n += s.getCount();
        }
        return n;
    }

    /** Retire jusqu'à {@code max} objets correspondant au filtre ; retourne ce qui a été retiré (une seule sorte d'objet). */
    public static ItemStack take(Container c, Predicate<ItemStack> filter, int max) {
        ItemStack out = ItemStack.EMPTY;
        for (int i = 0; i < c.getContainerSize() && (out.isEmpty() || out.getCount() < max); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty() || !filter.test(s)) continue;
            if (!out.isEmpty() && !ItemStack.isSameItemSameComponents(out, s)) continue;
            int n = Math.min(s.getCount(), max - out.getCount());
            if (out.isEmpty()) out = s.copyWithCount(n);
            else out.grow(n);
            s.shrink(n);
            c.setItem(i, s.isEmpty() ? ItemStack.EMPTY : s);
        }
        if (!out.isEmpty()) c.setChanged();
        return out;
    }

    /** Range une pile ; retourne ce qui n'a pas pu être rangé. */
    public static ItemStack insert(Container c, ItemStack stack) {
        ItemStack rest = stack.copy();
        for (int i = 0; i < c.getContainerSize() && !rest.isEmpty(); i++) {
            ItemStack slot = c.getItem(i);
            if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, rest) && c.canPlaceItem(i, rest)) {
                int moved = Math.min(slot.getMaxStackSize() - slot.getCount(), rest.getCount());
                if (moved > 0) {
                    slot.grow(moved);
                    rest.shrink(moved);
                }
            }
        }
        for (int i = 0; i < c.getContainerSize() && !rest.isEmpty(); i++) {
            if (c.getItem(i).isEmpty() && c.canPlaceItem(i, rest)) {
                int moved = Math.min(rest.getMaxStackSize(), rest.getCount());
                c.setItem(i, rest.copyWithCount(moved));
                rest.shrink(moved);
            }
        }
        c.setChanged();
        return rest;
    }

    /** Part d'une pile prélevée en taxe : arrondi aléatoire pour être juste même sur de petites quantités. */
    public static int taxShare(int count, double rate, net.minecraft.util.RandomSource random) {
        double exact = count * rate;
        int whole = (int) exact;
        return whole + (random.nextDouble() < exact - whole ? 1 : 0);
    }
}
