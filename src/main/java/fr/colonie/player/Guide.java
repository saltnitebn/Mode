package fr.colonie.player;

import fr.colonie.ColonieMod;
import fr.colonie.core.ColonieConfig;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;

/**
 * Le « Guide du colon » : un livre donné à la première arrivée dans un monde (et sur demande avec
 * {@code /colonie guide}), qui explique comment fonder une colonie (les recettes : tutoriel et livre de recettes).
 * Les pages sont des clés de traduction : chacun le lit dans sa langue.
 */
public final class Guide {
    private Guide() {}

    static final int PAGES = 9;

    public static ItemStack book() {
        List<Filterable<Component>> pages = new ArrayList<>();
        for (int i = 1; i <= PAGES; i++) {
            Object[] args = switch (i) {
                case 3 -> new Object[]{ColonieConfig.FOUNDING_MIN_MEMBERS.get(), ColonieConfig.FOUNDING_PROVISIONS.get()};
                case 5 -> new Object[]{ColonieConfig.COLONY_RADIUS.get()};
                default -> new Object[0];
            };
            pages.add(Filterable.passThrough(Component.translatable("guide.colonie.page." + i, args)));
        }
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough("Guide du colon"), "Colonie", 0, pages, true));
        stack.set(DataComponents.CUSTOM_NAME, Component.translatable("guide.colonie.title"));
        return stack;
    }

    /** Donne le livre (dans l'inventaire, ou à ses pieds s'il est plein). */
    public static void give(ServerPlayer player) {
        ItemStack book = book();
        if (!player.getInventory().add(book)) player.drop(book, false);
    }

    /** À chaque connexion : recettes du mod dans le livre de recettes ; le guide, la première fois seulement. */
    static void onLogin(ServerPlayer player) {
        var mine = player.server.getRecipeManager().getRecipes().stream()
                .filter(r -> r.id().getNamespace().equals(ColonieMod.MODID)).toList();
        player.awardRecipes(mine);
        PlayerProfile p = PlayerData.get(player);
        if (!p.guideGiven()) {
            give(player);
            p.setGuideGiven(true);
            PlayerData.store(player);
            player.sendSystemMessage(Component.translatable("msg.colonie.guide_given"));
        }
    }
}
