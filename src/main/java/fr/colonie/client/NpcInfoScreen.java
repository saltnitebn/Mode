package fr.colonie.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Fiche d'un PNJ : identité, personnalité, confiance, compétences, souvenirs. Défilement à la molette. */
public class NpcInfoScreen extends Screen {
    private static final int PANEL_WIDTH = 260;
    private static final int LINE_HEIGHT = 11;
    private static final int PADDING = 8;

    private final List<Component> lines;
    private int scroll;

    public NpcInfoScreen(List<Component> lines) {
        super(lines.isEmpty() ? Component.empty() : lines.get(0));
        this.lines = lines;
    }

    private int panelHeight() {
        return Math.min(height - 40, lines.size() * LINE_HEIGHT + PADDING * 2);
    }

    private int visibleLines() {
        return (panelHeight() - PADDING * 2) / LINE_HEIGHT;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int h = panelHeight();
        int x = (width - PANEL_WIDTH) / 2;
        int y = (height - h) / 2;
        g.fill(x, y, x + PANEL_WIDTH, y + h, 0xD0201810);
        g.renderOutline(x, y, PANEL_WIDTH, h, 0xFFB08850);
        int visible = visibleLines();
        for (int i = 0; i < visible && i + scroll < lines.size(); i++) {
            g.drawString(font, lines.get(i + scroll), x + PADDING, y + PADDING + i * LINE_HEIGHT, 0xFFFFFF);
        }
        if (lines.size() > visible) {
            g.drawString(font, "↕", x + PANEL_WIDTH - 12, y + h - 12, 0xAAAAAA);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int max = Math.max(0, lines.size() - visibleLines());
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(dy)));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
