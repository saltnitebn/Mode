package fr.colonie.client;

import fr.colonie.ColonieMod;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.Tutorial;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Le tutoriel « Premiers pas » en haut à gauche : l'étape en cours, et pour une fabrication la vraie grille
 * de l'établi avec les objets (les planches changent de bois, comme dans le livre de recettes).
 * Touche H : masquer / afficher.
 */
public final class TutorialHud {
    private TutorialHud() {}

    public static boolean hidden;

    private static final int W = 150;
    private static final int PAD = 7;
    private static final int CELL = 20;

    /** Les autres blocs du mod, montrés tour à tour à l'étape « autres huttes ». */
    private static final String[] OTHERS = {"hut_lumberjack", "hut_miner", "hut_farmer", "hut_smith", "hut_cook", "hut_guard", "hut_merchant", "hut_artisan", "hut_breeder", "hut_healer", "cemetery"};

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (hidden || mc.player == null || mc.level == null || mc.options.hideGui || mc.player.isSpectator()) return;
        if (mc.screen != null || mc.getDebugOverlay().showDebugScreen()) return;
        PlayerProfile p = ClientHooks.profile();
        if (p.playerClass() == null) return; // choix de classe d'abord
        int step = p.tutorialStep();
        if (step < 0 || step >= Tutorial.DONE) return;
        Font font = mc.font;
        long ticks = mc.level.getGameTime();

        String recipe = switch (step) {
            case Tutorial.CRAFT_HALL -> "town_hall";
            case Tutorial.CRAFT_BUILDER -> "hut_builder";
            case Tutorial.OTHER_HUTS -> OTHERS[(int) (ticks / 50 % OTHERS.length)];
            default -> null;
        };
        ShapedRecipe shaped = recipe == null ? null : shaped(mc, recipe);
        Object[] args = step == Tutorial.PLACE_BUILDER ? new Object[]{fr.colonie.colony.ColonyData.radius()} : new Object[0];
        Component title = Component.translatable("tuto.colonie.title", step + 1, Tutorial.DONE);
        List<FormattedCharSequence> lines = font.split(Component.translatable("tuto.colonie.step." + step, args), W - 2 * PAD);
        Component under = shaped == null ? null : shaped.getResultItem(mc.level.registryAccess()).getHoverName();

        int h = PAD + 10 + 4 + lines.size() * 10 + 4;
        if (shaped != null) h += 3 * CELL + 4 + 10;
        h += 10 + PAD - 1;
        int x = 4, y = 4;

        g.pose().pushPose();
        g.pose().translate(0, 0, -50);
        ColonieGui.panel(g, x, y, W, h);
        int ty = y + PAD;
        g.drawString(font, title, x + PAD, ty, ColonieTheme.INK_TITLE, false);
        ty += 14;
        for (FormattedCharSequence l : lines) {
            g.drawString(font, l, x + PAD, ty, ColonieTheme.INK, false);
            ty += 10;
        }
        ty += 4;
        if (shaped != null) {
            int gx = x + PAD + 2;
            List<Ingredient> ing = shaped.getIngredients();
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    int sx = gx + c * CELL, sy = ty + r * CELL;
                    ColonieGui.slot(g, sx, sy, false);
                    if (r < shaped.getHeight() && c < shaped.getWidth()) {
                        ItemStack it = show(ing.get(r * shaped.getWidth() + c), ticks);
                        if (!it.isEmpty()) g.renderItem(it, sx + 2, sy + 2);
                    }
                }
            }
            int ax = gx + 3 * CELL + 8, ay = ty + CELL + 6;
            g.drawString(font, "→", ax, ay, ColonieTheme.INK, false);
            int rx = ax + 16;
            ColonieGui.slot(g, rx, ty + CELL, true);
            g.renderItem(shaped.getResultItem(mc.level.registryAccess()), rx + 2, ty + CELL + 2);
            ty += 3 * CELL + 4;
            g.drawString(font, under, x + PAD, ty, ColonieTheme.INK_GOLD, false);
            ty += 10;
        }
        String key = ColonieKeys.TUTORIAL.getTranslatedKeyMessage().getString();
        g.drawString(font, Component.translatable("tuto.colonie.hide", key), x + PAD, ty, ColonieTheme.INK_FAINT, false);
        g.pose().popPose();
    }

    private static ItemStack show(Ingredient ing, long ticks) {
        ItemStack[] items = ing.getItems();
        if (items.length == 0) return ItemStack.EMPTY;
        return items[(int) (ticks / 20 % items.length)];
    }

    @Nullable
    private static ShapedRecipe shaped(Minecraft mc, String id) {
        var holder = mc.level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, id));
        if (holder.isEmpty()) return null;
        Recipe<?> r = holder.get().value();
        return r instanceof ShapedRecipe s ? s : null;
    }
}
