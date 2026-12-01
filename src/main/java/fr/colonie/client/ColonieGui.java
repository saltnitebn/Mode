package fr.colonie.client;

import fr.colonie.ColonieMod;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Boîte à outils du style médiéval des écrans : cadre de parchemin et bois, zones en creux, ruban de titre,
 * séparateurs, jauges, icônes, et « encre » (textes sombres sans ombre, couleurs adaptées au parchemin).
 * Les sprites sont générés par {@code tools/gen_gui.py}.
 */
public final class ColonieGui {
    private ColonieGui() {}

    public static final ResourceLocation FRAME = sprite("frame");
    public static final ResourceLocation INSET = sprite("inset");
    public static final ResourceLocation RIBBON = sprite("ribbon");
    public static final ResourceLocation BUTTON = sprite("button");
    public static final ResourceLocation BUTTON_HIGHLIGHTED = sprite("button_highlighted");
    public static final ResourceLocation BUTTON_DISABLED = sprite("button_disabled");
    public static final ResourceLocation TAB = sprite("tab");
    public static final ResourceLocation TAB_HIGHLIGHTED = sprite("tab_highlighted");
    public static final ResourceLocation TAB_SELECTED = sprite("tab_selected");
    public static final ResourceLocation SLOT = sprite("slot");
    public static final ResourceLocation SLOT_GOLD = sprite("slot_gold");
    public static final ResourceLocation BAR = sprite("bar");
    public static final ResourceLocation DIVIDER = sprite("divider");
    public static final ResourceLocation GEM = sprite("gem");
    public static final ResourceLocation GEM_EMPTY = sprite("gem_empty");
    public static final ResourceLocation SPINE = sprite("spine");

    public static final ResourceLocation ICON_COIN = sprite("icon_coin");
    public static final ResourceLocation ICON_HEART = sprite("icon_heart");
    public static final ResourceLocation ICON_FOOD = sprite("icon_food");
    public static final ResourceLocation ICON_HOUSE = sprite("icon_house");
    public static final ResourceLocation ICON_QUEST_NEW = sprite("icon_quest_new");
    public static final ResourceLocation ICON_QUEST_READY = sprite("icon_quest_ready");
    public static final ResourceLocation ICON_QUEST_ACTIVE = sprite("icon_quest_active");
    public static final ResourceLocation ICON_ACTION = sprite("icon_action");
    public static final ResourceLocation ICON_CHECK = sprite("icon_check");
    public static final ResourceLocation ICON_BOX = sprite("icon_box");
    public static final ResourceLocation ICON_MANA = sprite("icon_mana");
    public static final ResourceLocation ICON_STAR = sprite("icon_star");
    public static final ResourceLocation ICON_CROWN = sprite("icon_crown");
    public static final ResourceLocation ICON_TRUST = sprite("icon_trust");
    public static final ResourceLocation ICON_SCROLL = sprite("icon_scroll");
    public static final ResourceLocation ICON_ARROW_UP = sprite("icon_arrow_up");
    public static final ResourceLocation ICON_CROSS = sprite("icon_cross");

    /** Encre principale, encre douce (descriptions), encre pâle (aides), titres rouge sombre, or bruni. */
    public static final int INK = 0xFF3E2914;
    public static final int INK_SOFT = 0xFF6A543B;
    public static final int INK_FAINT = 0xFF8E7A60;
    public static final int INK_TITLE = 0xFF7A2410;
    public static final int INK_GOLD = 0xFF8A5800;
    /** Texte clair sur le bois et le ruban. */
    public static final int ON_WOOD = 0xFFF6E7C4;
    public static final int ON_WOOD_OFF = 0xFFAFA290;
    public static final int ON_RIBBON = 0xFFFBE7AE;

    public static final int FRAME_BORDER = 8;
    public static final int RIBBON_H = 18;

    private static ResourceLocation sprite(String name) {
        return ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, name);
    }

    // ------------------------------------------------------------------ fonds

    public static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.blitSprite(FRAME, x, y, w, h);
    }

    public static void inset(GuiGraphics g, int x, int y, int w, int h) {
        g.blitSprite(INSET, x, y, w, h);
    }

    public static void slot(GuiGraphics g, int x, int y, boolean gold) {
        g.blitSprite(gold ? SLOT_GOLD : SLOT, x, y, 20, 20);
    }

    public static void icon(GuiGraphics g, ResourceLocation icon, int x, int y) {
        g.blitSprite(icon, x, y, 9, 9);
    }

    /** Ruban rouge centré en {@code cx}, avec le titre en lettres claires. Retourne sa largeur. */
    public static int ribbon(GuiGraphics g, Font font, Component title, int cx, int y, int minWidth) {
        int w = Math.max(minWidth, font.width(title) + 34);
        g.blitSprite(RIBBON, cx - w / 2, y, w, RIBBON_H);
        g.drawString(font, title, cx - font.width(title) / 2, y + 5, ON_RIBBON, true);
        return w;
    }

    /** Séparateur orné (avec une pierre dorée au milieu). */
    public static void divider(GuiGraphics g, int x, int y, int w) {
        g.blitSprite(DIVIDER, x, y, w, 5);
        g.blitSprite(GEM, x + w / 2 - 3, y - 1, 7, 7);
    }

    /** Jauge encadrée remplie de {@code frac} (0 à 1), dégradé de {@code top} à {@code bottom}. */
    public static void bar(GuiGraphics g, int x, int y, int w, int h, double frac, int top, int bottom) {
        g.blitSprite(BAR, x, y, w, h);
        int inner = w - 2;
        int fw = (int) Math.round(inner * Math.max(0, Math.min(1, frac)));
        if (fw > 0) {
            g.fillGradient(x + 1, y + 1, x + 1 + fw, y + h - 1, top, bottom);
            g.fill(x + 1, y + 1, x + 1 + fw, y + 2, 0x50FFFFFF);
        }
    }

    /** Jauge fine gravée dans le parchemin (XP des compétences). */
    public static void thinBar(GuiGraphics g, int x, int y, int w, int h, double frac, int top, int bottom) {
        g.fill(x, y, x + w, y + h, 0x38503010);
        g.fill(x, y + h, x + w, y + h + 1, 0x60FFF6DC);
        int fw = (int) Math.round(w * Math.max(0, Math.min(1, frac)));
        if (fw > 0) g.fillGradient(x, y, x + fw, y + h, top, bottom);
    }

    /** Jauge centrée (confiance de -100 à 100) : vers la droite en vert, vers la gauche en rouge. */
    public static void centeredBar(GuiGraphics g, int x, int y, int w, int h, int value, int max) {
        g.blitSprite(BAR, x, y, w, h);
        int mid = x + w / 2;
        int half = (w - 2) / 2;
        int fw = (int) Math.round(half * Math.min(1.0, Math.abs(value) / (double) max));
        if (value > 0) {
            g.fillGradient(mid, y + 1, mid + fw, y + h - 1, 0xFF7CC05A, 0xFF3E7A26);
        } else if (value < 0) {
            g.fillGradient(mid - fw, y + 1, mid, y + h - 1, 0xFFD8604C, 0xFF8A2418);
        }
        g.fill(mid, y, mid + 1, y + h, 0xFFE8D4A8);
    }

    // ------------------------------------------------------------------ texte

    /** Texte à l'encre (sans ombre). */
    public static void ink(GuiGraphics g, Font font, Component text, int x, int y, int color) {
        g.drawString(font, ink(text), x, y, color, false);
    }

    public static void ink(GuiGraphics g, Font font, FormattedCharSequence text, int x, int y, int color) {
        g.drawString(font, text, x, y, color, false);
    }

    public static void inkCentered(GuiGraphics g, Font font, Component text, int cx, int y, int color) {
        Component t = ink(text);
        g.drawString(font, t, cx - font.width(t) / 2, y, color, false);
    }

    /** Coupe un texte (déjà adapté au parchemin) en lignes de {@code width} pixels au plus. */
    public static List<FormattedCharSequence> wrap(Font font, Component text, int width) {
        List<FormattedCharSequence> out = new ArrayList<>(font.split(ink(text), width));
        if (out.isEmpty()) out.add(FormattedCharSequence.EMPTY);
        return out;
    }

    /** Raccourcit un texte trop long avec « … ». */
    public static Component ellipsize(Font font, Component text, int width) {
        if (font.width(text) <= width) return text;
        String s = font.plainSubstrByWidth(text.getString(), Math.max(0, width - font.width("…")));
        return Component.literal(s + "…").withStyle(text.getStyle());
    }

    /**
     * Recolore un texte pensé pour un fond sombre (jaune, gris, aqua…) avec des encres lisibles sur le
     * parchemin. Le gras, l'italique et le reste du style sont conservés.
     */
    public static Component ink(Component text) {
        MutableComponent out = Component.empty();
        text.visit((style, part) -> {
            if (!part.isEmpty()) out.append(Component.literal(part).withStyle(remap(style)));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    private static Style remap(Style style) {
        TextColor c = style.getColor();
        if (c == null) return style;
        return style.withColor(TextColor.fromRgb(inkColor(c.getValue())));
    }

    /** Couleur d'encre correspondant à une couleur de texte « écran sombre ». */
    public static int inkColor(int rgb) {
        rgb &= 0xFFFFFF;
        if (rgb == fmt(ChatFormatting.WHITE)) return INK & 0xFFFFFF;
        if (rgb == fmt(ChatFormatting.GRAY)) return INK_SOFT & 0xFFFFFF;
        if (rgb == fmt(ChatFormatting.DARK_GRAY)) return INK_FAINT & 0xFFFFFF;
        if (rgb == fmt(ChatFormatting.YELLOW)) return 0x8A5A00;
        if (rgb == fmt(ChatFormatting.GOLD)) return 0x94500A;
        if (rgb == fmt(ChatFormatting.GREEN)) return 0x2E6A1C;
        if (rgb == fmt(ChatFormatting.DARK_GREEN)) return 0x27561A;
        if (rgb == fmt(ChatFormatting.RED)) return 0xA4261A;
        if (rgb == fmt(ChatFormatting.DARK_RED)) return 0x7A1010;
        if (rgb == fmt(ChatFormatting.AQUA)) return 0x1C6672;
        if (rgb == fmt(ChatFormatting.DARK_AQUA)) return 0x1E5862;
        if (rgb == fmt(ChatFormatting.BLUE)) return 0x2A47A0;
        if (rgb == fmt(ChatFormatting.DARK_BLUE)) return 0x1E2C70;
        if (rgb == fmt(ChatFormatting.LIGHT_PURPLE)) return 0x7E2A7E;
        if (rgb == fmt(ChatFormatting.DARK_PURPLE)) return 0x5A1E6E;
        if (rgb == 0) return 0x000000;
        // autre couleur : assombrie si elle est claire
        int r = rgb >> 16 & 0xFF, gr = rgb >> 8 & 0xFF, b = rgb & 0xFF;
        double lum = (0.299 * r + 0.587 * gr + 0.114 * b) / 255.0;
        if (lum < 0.45) return rgb;
        double f = 0.42 / lum;
        return (int) (r * f) << 16 | (int) (gr * f) << 8 | (int) (b * f);
    }

    private static int fmt(ChatFormatting f) {
        Integer c = f.getColor();
        return c == null ? -1 : c;
    }
}
