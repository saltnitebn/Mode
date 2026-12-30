package fr.colonie.client;

import fr.colonie.ColonieMod;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.Tutorial;
import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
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
 * Pendant la visite de la ville, une flèche montre où aller.
 * Touche H : masquer / afficher ; Maj + H : passer.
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
        CompoundTag hint = p.tutorialHint();
        String quest = hint.getString("quest"), name = hint.getString("name");
        boolean colony = step >= Tutorial.CRAFT_HALL;
        Component title = colony
                ? Component.translatable("tuto.colonie.title.colony", step - Tutorial.CRAFT_HALL + 1, Tutorial.DONE - Tutorial.CRAFT_HALL)
                : Component.translatable("tuto.colonie.title", step + 1, Tutorial.CRAFT_HALL);
        String key = "tuto.colonie.step." + step;
        if (step == Tutorial.ACCEPT && quest.isEmpty()) key += ".any";
        if (step == Tutorial.DELIVER && hint.getBoolean("ready")) key += ".ready";
        if (step == Tutorial.GUILD && p.playerClass() == fr.colonie.player.PlayerClass.MERCHANT) key += ".merchant";
        Object[] args = switch (step) {
            case Tutorial.ACCEPT, Tutorial.DELIVER -> new Object[]{quest, name};
            case Tutorial.GUILD -> new Object[]{fr.colonie.social.Guilds.JOIN_COST};
            case Tutorial.JOURNAL -> new Object[]{ColonieKeys.JOURNAL.getTranslatedKeyMessage(), name};
            case Tutorial.PLACE_BUILDER -> new Object[]{fr.colonie.colony.ColonyData.radius()};
            default -> new Object[0];
        };
        List<FormattedCharSequence> lines = font.split(Component.translatable(key, args), W - 2 * PAD);
        List<Component> checks = checks(hint.getIntArray("found"));
        Component under = shaped == null ? null : shaped.getResultItem(mc.level.registryAccess()).getHoverName();

        int h = PAD + 10 + 4 + lines.size() * 10 + 4;
        if (shaped != null) h += 3 * CELL + 4 + 10;
        h += checks.size() * 10 + (checks.isEmpty() ? 0 : 4);
        if (hint.contains("pos")) h += 14;
        h += 20 + PAD - 1;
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
        for (Component c : checks) {
            g.drawString(font, c, x + PAD, ty, ColonieTheme.INK, false);
            ty += 10;
        }
        if (!checks.isEmpty()) ty += 4;
        if (hint.contains("pos")) {
            pointer(g, font, mc.player, BlockPos.of(hint.getLong("pos")), name, x + PAD, ty);
            ty += 14;
        }
        Component hideKey = ColonieKeys.TUTORIAL.getTranslatedKeyMessage();
        g.drawString(font, Component.translatable("tuto.colonie.hide", hideKey), x + PAD, ty, ColonieTheme.INK_FAINT, false);
        g.drawString(font, Component.translatable(colony ? "tuto.colonie.end" : "tuto.colonie.skip", hideKey), x + PAD, ty + 10, ColonieTheme.INK_FAINT, false);
        g.pose().popPose();
    }

    /** Dans la fiche d'un habitant : le bouton de cette quête est-il celui que le tutoriel demande ? */
    public static boolean wants(fr.colonie.core.network.QuestOffer q) {
        PlayerProfile p = ClientHooks.profile();
        int step = p.tutorialStep();
        if (hidden || p.playerClass() == null || step > Tutorial.DELIVER) return false;
        if (q.state() == fr.colonie.core.network.QuestOffer.READY) return step == Tutorial.DELIVER;
        return step < Tutorial.DELIVER && q.state() == fr.colonie.core.network.QuestOffer.NEW
                && q.title().getString().equals(p.tutorialHint().getString("quest"));
    }

    /** Ce qu'il faut pour fonder la colonie, coché au fur et à mesure. */
    private static List<Component> checks(int[] f) {
        if (f.length < 5) return List.of();
        return List.of(check(f[0] >= f[1], Component.translatable("tuto.colonie.found.people", f[0], f[1])),
                check(f[2] > 0, Component.translatable("tuto.colonie.found.builder")),
                check(f[3] >= f[4], Component.translatable("tuto.colonie.found.food", f[3], f[4])));
    }

    private static Component check(boolean ok, Component what) {
        return Component.literal(ok ? "✔ " : "✘ ").withStyle(ok ? ChatFormatting.DARK_GREEN : ChatFormatting.DARK_RED).append(what);
    }

    /** Une flèche qui tourne avec le regard, le nom de la cible et sa distance. */
    private static void pointer(GuiGraphics g, Font font, LocalPlayer player, BlockPos to, String name, int x, int y) {
        double dx = to.getX() + 0.5 - player.getX(), dz = to.getZ() + 0.5 - player.getZ();
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        float angle = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90) - player.getYRot();
        g.pose().pushPose();
        g.pose().translate(x + 6, y + 4, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(angle));
        g.pose().scale(0.5f, 0.5f, 1); // plus fin, pour rester net une fois tourné
        int ink = ColonieTheme.INK_TITLE | 0xFF000000;
        for (int i = 0; i < 9; i++) g.fill(-i, i - 10, i + 1, i - 9, ink); // la pointe
        g.fill(-3, -1, 4, 10, ink); // la tige
        g.pose().popPose();
        Component far = Component.translatable("tuto.colonie.distance", dist);
        Component who = ColonieGui.ellipsize(font, Component.literal(name), W - 2 * PAD - 20 - font.width(far));
        g.drawString(font, who, x + 16, y, ColonieTheme.INK_GOLD, false);
        g.drawString(font, far, x + 20 + font.width(who), y, ColonieTheme.INK, false);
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
