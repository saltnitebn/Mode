package fr.colonie.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** Journal de quêtes (touche J) : quêtes en cours, avancement, titre et renommée. Défilement à la molette. */
public class JournalScreen extends Screen {
    private static final int PANEL_WIDTH = 320;
    private static final int LINE_HEIGHT = 10;
    private static final int PADDING = 10;

    private final List<Component> source;
    private final List<FormattedCharSequence> lines = new ArrayList<>();
    private int scroll;

    public JournalScreen(List<Component> source) {
        super(Component.translatable("quest.colonie.journal"));
        this.source = source;
    }

    @Override
    protected void init() {
        lines.clear();
        for (Component c : source) {
            List<FormattedCharSequence> split = font.split(c, PANEL_WIDTH - PADDING * 2);
            if (split.isEmpty()) lines.add(FormattedCharSequence.EMPTY);
            else lines.addAll(split);
        }
        scroll = Math.min(scroll, maxScroll());
    }

    private int panelHeight() {
        return Math.min(height - 20, lines.size() * LINE_HEIGHT + PADDING * 2);
    }

    private int visible() {
        return (panelHeight() - PADDING * 2) / LINE_HEIGHT;
    }

    private int maxScroll() {
        return Math.max(0, lines.size() - visible());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int h = panelHeight();
        int x = (width - PANEL_WIDTH) / 2;
        int y = (height - h) / 2;
        g.fill(x, y, x + PANEL_WIDTH, y + h, 0xE0281E14);
        g.renderOutline(x, y, PANEL_WIDTH, h, 0xFFC8A060);
        int n = visible();
        for (int i = 0; i < n && i + scroll < lines.size(); i++) {
            g.drawString(font, lines.get(i + scroll), x + PADDING, y + PADDING + i * LINE_HEIGHT, 0xFFFFFF);
        }
        if (maxScroll() > 0) g.drawString(font, "↕", x + PANEL_WIDTH - 12, y + h - 12, 0xAAAAAA);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(dy) * 2));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (ColonieKeys.JOURNAL.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
