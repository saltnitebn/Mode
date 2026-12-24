package fr.colonie.client;

import fr.colonie.colony.JobType;
import fr.colonie.colony.block.WorkTableMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;

/**
 * La table de métier : à gauche l'ouvrier (ce qu'il fait, son outil, ce qui lui manque) et ses consignes, à droite
 * le rangement de la table au-dessus du sac du joueur.
 */
public class WorkTableScreen extends AbstractContainerScreen<WorkTableMenu> {
    private static final int PANEL_X = 10, PANEL_W = 108, BUTTON_H = 18;

    private ColonieButton replant, clear;

    public WorkTableScreen(WorkTableMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = WorkTableMenu.SLOTS_X + 9 * 18 + 10;
        imageHeight = WorkTableMenu.HOTBAR_Y + 18 + 9;
        titleLabelX = WorkTableMenu.SLOTS_X;
        titleLabelY = 7;
        inventoryLabelX = WorkTableMenu.SLOTS_X;
        inventoryLabelY = WorkTableMenu.BAG_Y - 10;
    }

    @Override
    protected void init() {
        super.init();
        WorkTableMenu.Info info = menu.info();
        int x = leftPos + PANEL_X, y = topPos + imageHeight - 10 - BUTTON_H;
        if (info.worker()) {
            addRenderableWidget(ColonieButton.wood(x, y, PANEL_W, BUTTON_H, Component.translatable("screen.colonie.table.sheet"),
                    b -> click(WorkTableMenu.SHEET)));
            y -= BUTTON_H + 3;
        }
        if (info.job() == JobType.BUILDER) {
            addRenderableWidget(ColonieButton.wood(x, y, PANEL_W, BUTTON_H, Component.translatable("screen.colonie.table.plans"),
                    b -> click(WorkTableMenu.PLANS)).icon(ColonieGui.ICON_SCROLL));
        }
        if (info.job() == JobType.LUMBERJACK) {
            clear = addRenderableWidget(ColonieButton.tab(x, y, PANEL_W, BUTTON_H, Component.translatable("screen.colonie.table.clear"),
                    false, b -> click(WorkTableMenu.CLEAR)).tip(Component.translatable("screen.colonie.table.clear.tip")));
            y -= BUTTON_H + 3;
            replant = addRenderableWidget(ColonieButton.tab(x, y, PANEL_W, BUTTON_H, Component.translatable("screen.colonie.table.replant"),
                    false, b -> click(WorkTableMenu.REPLANT)).tip(Component.translatable("screen.colonie.table.replant.tip")));
            clear.active = replant.active = info.lord();
        }
    }

    private void click(int button) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        showOrder();
    }

    /** La consigne en cours : cochée et mise en avant. */
    private void showOrder() {
        if (replant == null || clear == null) return;
        boolean razing = menu.clearLand();
        replant.kind(razing ? ColonieButton.Kind.TAB : ColonieButton.Kind.TAB_SELECTED).icon(razing ? null : ColonieGui.ICON_CHECK);
        clear.kind(razing ? ColonieButton.Kind.TAB_SELECTED : ColonieButton.Kind.TAB).icon(razing ? ColonieGui.ICON_CHECK : null);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        ColonieGui.panel(g, leftPos, topPos, imageWidth, imageHeight);
        ColonieGui.inset(g, leftPos + PANEL_X - 2, topPos + 8, PANEL_W + 4, imageHeight - 16);
        for (int i = 0; i < menu.slots.size(); i++) {
            var s = menu.slots.get(i);
            g.blitSprite(ColonieGui.SLOT, leftPos + s.x - 1, topPos + s.y - 1, 18, 18);
        }
        int y = topPos + 14;
        for (Component line : menu.info().lines()) {
            for (FormattedCharSequence part : ColonieGui.wrap(font, line, PANEL_W - 6)) {
                ColonieGui.ink(g, font, part, leftPos + PANEL_X + 3, y, ColonieGui.INK);
                y += 10;
            }
            y += 3;
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        ColonieGui.ink(g, font, title, titleLabelX, titleLabelY, ColonieGui.INK_TITLE);
        ColonieGui.ink(g, font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, ColonieGui.INK_TITLE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }
}
