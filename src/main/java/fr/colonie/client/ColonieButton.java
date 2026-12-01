package fr.colonie.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Bouton au style médiéval : planche de bois (texte clair) ou onglet de parchemin (texte à l'encre),
 * avec une icône facultative (objet ou petit sprite) à gauche.
 */
public class ColonieButton extends Button {
    public enum Kind { WOOD, TAB, TAB_SELECTED }

    private Kind kind;
    private ItemStack item = ItemStack.EMPTY;
    @Nullable
    private ResourceLocation icon;
    private boolean alignLeft;

    public ColonieButton(int x, int y, int w, int h, Component message, OnPress onPress, Kind kind) {
        super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
        this.kind = kind;
    }

    public static ColonieButton wood(int x, int y, int w, int h, Component message, OnPress onPress) {
        return new ColonieButton(x, y, w, h, message, onPress, Kind.WOOD);
    }

    public static ColonieButton tab(int x, int y, int w, int h, Component message, boolean selected, OnPress onPress) {
        return new ColonieButton(x, y, w, h, message, onPress, selected ? Kind.TAB_SELECTED : Kind.TAB);
    }

    public ColonieButton item(ItemStack stack) {
        this.item = stack;
        return this;
    }

    public ColonieButton icon(@Nullable ResourceLocation sprite) {
        this.icon = sprite;
        return this;
    }

    public ColonieButton left() {
        this.alignLeft = true;
        return this;
    }

    public ColonieButton tip(@Nullable Component text) {
        if (text != null && !text.getString().isEmpty()) setTooltip(Tooltip.create(text));
        return this;
    }

    public ColonieButton kind(Kind kind) {
        this.kind = kind;
        return this;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        boolean hot = active && isHoveredOrFocused();
        ResourceLocation sprite = switch (kind) {
            case WOOD -> !active ? ColonieGui.BUTTON_DISABLED : hot ? ColonieGui.BUTTON_HIGHLIGHTED : ColonieGui.BUTTON;
            case TAB -> hot ? ColonieGui.TAB_HIGHLIGHTED : ColonieGui.TAB;
            case TAB_SELECTED -> ColonieGui.TAB_SELECTED;
        };
        g.blitSprite(sprite, getX(), getY(), getWidth(), getHeight());

        int x = getX() + 4;
        int right = getX() + getWidth() - 4;
        if (!item.isEmpty()) {
            int iy = getY() + (getHeight() - 16) / 2;
            g.renderItem(item, getX() + 2, iy);
            x = getX() + 20;
        } else if (icon != null) {
            boolean iconOnly = getMessage().getString().isEmpty();
            int ix = iconOnly ? getX() + (getWidth() - 9) / 2 : getX() + 4;
            g.blitSprite(icon, ix, getY() + (getHeight() - 9) / 2, 9, 9);
            x = getX() + 16;
        }
        if (getMessage().getString().isEmpty()) return;
        boolean wood = kind == Kind.WOOD;
        int color = wood ? (active ? ColonieGui.ON_WOOD : ColonieGui.ON_WOOD_OFF)
                : (kind == Kind.TAB_SELECTED ? ColonieGui.INK_TITLE : ColonieGui.INK);
        Component text = wood ? getMessage() : ColonieGui.ink(getMessage());
        text = ColonieGui.ellipsize(font, text, right - x);
        int tw = font.width(text);
        int tx = alignLeft || (!item.isEmpty() || icon != null) && tw > (right - x) - 8 ? x : x + (right - x - tw) / 2;
        if (alignLeft) tx = x;
        int ty = getY() + (getHeight() - 8) / 2 + (kind == Kind.WOOD && hot ? 0 : 0);
        g.drawString(font, text, tx, ty, color, wood);
    }
}
