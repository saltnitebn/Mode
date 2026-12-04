package fr.colonie.npc;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.Tags;

import javax.annotation.Nullable;
import java.util.function.Predicate;

/** Familles d'objets qu'un PNJ peut aimer ou détester. */
public enum ItemCategory {
    NOURRITURE("food", s -> s.has(DataComponents.FOOD)),
    FLEURS("flowers", s -> s.is(ItemTags.FLOWERS)),
    BIJOUX("jewels", s -> s.is(Tags.Items.GEMS) || s.is(Items.GOLD_INGOT) || s.is(Items.GOLD_NUGGET)),
    LIVRES("books", s -> s.is(ItemTags.BOOKSHELF_BOOKS)),
    OUTILS("tools", s -> s.is(Tags.Items.TOOLS) && !s.is(ItemTags.SWORDS)),
    ARMES("weapons", s -> s.is(ItemTags.SWORDS) || s.is(Items.BOW) || s.is(Items.CROSSBOW)),
    BOISSONS("drinks", s -> s.is(Items.POTION) || s.is(Items.HONEY_BOTTLE) || s.is(Items.MILK_BUCKET)),
    MUSIQUE("music", s -> s.is(Tags.Items.MUSIC_DISCS) || s.is(Items.NOTE_BLOCK) || s.is(Items.JUKEBOX));

    private final String id;
    private final Predicate<ItemStack> test;

    ItemCategory(String id, Predicate<ItemStack> test) {
        this.id = id;
        this.test = test;
    }

    public String id() {
        return id;
    }

    public boolean matches(ItemStack stack) {
        return !stack.isEmpty() && test.test(stack);
    }

    public Component displayName() {
        return Component.translatable("category.colonie." + id);
    }

    @Nullable
    public static ItemCategory byId(String id) {
        for (ItemCategory c : values()) {
            if (c.id.equals(id)) return c;
        }
        return null;
    }
}
