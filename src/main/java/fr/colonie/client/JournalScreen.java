package fr.colonie.client;

import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.JournalPayload;
import fr.colonie.core.network.QuestActionPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Journal de quêtes (touche J), présenté comme un livre ouvert : page de gauche, la liste des quêtes en
 * cours puis la renommée, le titre et les guildes ; page de droite, la quête choisie (objectifs, où la
 * rendre, récompenses) avec un bouton pour l'abandonner.
 */
public class JournalScreen extends ColonieScreen {
    private static final int ENTRY_H = 17;
    private static int selected;

    private JournalPayload data;
    private boolean confirmAbandon;
    private int listScroll;
    private int rightScroll;
    private int rightHeight;
    private int footerScroll;
    private int footerHeight;

    private int w, h, x0, y0, lx, lw, rx, rw, top, bottom, listRows, footerTop;

    public JournalScreen(JournalPayload data) {
        super(Component.translatable("quest.colonie.journal"));
        this.data = data;
    }

    /** Nouveau contenu envoyé par le serveur (après un abandon, par exemple). */
    public void update(JournalPayload data) {
        this.data = data;
        confirmAbandon = false;
        rightScroll = 0;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 440);
        h = Math.min(height - 10, 234);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        top = y0 + 22;
        bottom = y0 + h - 12;
        lx = x0 + 14;
        lw = w / 2 - 26;
        rx = x0 + w / 2 + 12;
        rw = x0 + w - 14 - rx;
        int n = data.quests().size();
        if (n > 0) selected = Math.max(0, Math.min(selected, n - 1));
        listRows = Math.max(1, Math.min(n, 6));
        footerTop = top + 13 + Math.max(1, listRows) * ENTRY_H + 6;
        listScroll = Math.max(0, Math.min(listScroll, n - listRows));

        for (int i = 0; i < listRows && i + listScroll < n; i++) {
            int idx = i + listScroll;
            JournalPayload.Entry e = data.quests().get(idx);
            addRenderableWidget(ColonieButton.tab(lx, top + 13 + i * ENTRY_H, lw, ENTRY_H - 2, e.title(), idx == selected, b -> {
                selected = idx;
                confirmAbandon = false;
                rightScroll = 0;
                rebuildWidgets();
            }).icon(e.ready() ? ColonieGui.ICON_QUEST_READY : ColonieGui.ICON_QUEST_ACTIVE).left());
        }
        if (n > 0 && data.quests().get(selected).canAbandon()) {
            Component label = Component.translatable(confirmAbandon ? "screen.colonie.journal.abandon_confirm" : "screen.colonie.journal.abandon");
            if (confirmAbandon) label = label.copy().withStyle(ChatFormatting.GOLD);
            int bw = Math.min(rw, font.width(label) + 24);
            addRenderableWidget(ColonieButton.wood(rx + rw - bw, bottom - 17, bw, 16, label, b -> {
                if (!confirmAbandon) {
                    confirmAbandon = true;
                    rebuildWidgets();
                    return;
                }
                ColonieNetwork.toServer(new QuestActionPayload(ColonieNetwork.ABANDON, data.quests().get(selected).id(), false));
            }).icon(ColonieGui.ICON_CROSS));
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        g.blitSprite(ColonieGui.SPINE, x0 + w / 2 - 10, y0 + 7, 20, h - 14);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, title, width / 2, y0 - 6, 170);

        // ---- page de gauche
        g.drawString(font, Component.translatable("screen.colonie.journal.active"), lx, top, ColonieGui.INK_TITLE, false);
        int n = data.quests().size();
        if (n == 0) {
            int y = top + 14;
            for (FormattedCharSequence l : ColonieGui.wrap(font, Component.translatable("screen.colonie.journal.none"), lw)) {
                ColonieGui.ink(g, font, l, lx, y, ColonieGui.INK_SOFT);
                y += 9;
            }
        } else if (n > listRows) {
            String more = (listScroll + 1) + "–" + Math.min(n, listScroll + listRows) + " / " + n;
            g.drawString(font, more, lx + lw - font.width(more), top, ColonieGui.INK_FAINT, false);
        }
        ColonieGui.divider(g, lx, footerTop - 6, lw);
        g.enableScissor(lx - 2, footerTop, lx + lw + 2, bottom);
        int y = footerTop + 2 - footerScroll;
        g.drawString(font, Component.translatable("screen.colonie.journal.status"), lx, y, ColonieGui.INK_TITLE, false);
        y += 11;
        for (Component c : data.footer()) {
            for (FormattedCharSequence l : ColonieGui.wrap(font, c, lw)) {
                ColonieGui.ink(g, font, l, lx, y, ColonieGui.INK);
                y += 9;
            }
            y += 2;
        }
        for (FormattedCharSequence l : ColonieGui.wrap(font, Component.translatable("screen.colonie.journal.help"), lw)) {
            ColonieGui.ink(g, font, l, lx, y, ColonieGui.INK_FAINT);
            y += 9;
        }
        footerHeight = y + footerScroll - footerTop;
        g.disableScissor();

        // ---- page de droite
        if (n == 0) return;
        JournalPayload.Entry e = data.quests().get(selected);
        int rBottom = e.canAbandon() ? bottom - 20 : bottom;
        g.enableScissor(rx - 2, top - 2, rx + rw + 2, rBottom);
        y = top - rightScroll;
        for (FormattedCharSequence l : ColonieGui.wrap(font, e.title().copy().withStyle(ChatFormatting.BOLD), rw)) {
            g.drawString(font, l, rx, y, ColonieGui.INK_TITLE, false);
            y += 10;
        }
        if (e.ready()) {
            ColonieGui.icon(g, ColonieGui.ICON_CHECK, rx, y);
            g.drawString(font, Component.translatable("screen.colonie.journal.ready"), rx + 12, y + 1, ColonieTheme.INK_TRUST, false);
            y += 12;
        }
        y += 2;
        ColonieGui.divider(g, rx, y, rw);
        y += 9;
        for (Component c : e.lines()) {
            for (FormattedCharSequence l : ColonieGui.wrap(font, c, rw)) {
                ColonieGui.ink(g, font, l, rx, y, ColonieGui.INK);
                y += 9;
            }
            y += 3;
        }
        rightHeight = y + rightScroll - top;
        g.disableScissor();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int step = -(int) Math.signum(dy);
        if (mouseX >= rx) {
            int visible = (data.quests().isEmpty() || !data.quests().get(selected).canAbandon() ? bottom : bottom - 20) - top;
            rightScroll = Math.max(0, Math.min(Math.max(0, rightHeight - visible), rightScroll + step * 12));
        } else if (mouseY < footerTop - 6) {
            int before = listScroll;
            listScroll = Math.max(0, Math.min(Math.max(0, data.quests().size() - listRows), listScroll + step));
            if (before != listScroll) rebuildWidgets();
        } else {
            footerScroll = Math.max(0, Math.min(Math.max(0, footerHeight - (bottom - footerTop)), footerScroll + step * 12));
        }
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
