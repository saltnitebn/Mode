package fr.colonie.client;

import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.HallActionPayload;
import fr.colonie.core.network.HallScreenPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Le menu de l'hôtel de ville (clic droit) : les requêtes des habitants, avec leurs boutons (donner, accepter,
 * refuser), et en bas le grenier et la Table des plans. Le contenu vient du serveur ({@link HallScreenPayload}).
 */
public class HallScreen extends ColonieScreen {
    private static final int ROW = 33;
    private static final int BUTTON_W = 68;

    private HallScreenPayload data;
    private int scroll;
    private int w, h, x0, y0, ix, iw, listTop, listH, visibleRows;

    public HallScreen(HallScreenPayload data) {
        super(Component.translatable("container.colonie.town_hall"));
        this.data = data;
    }

    public BlockPos hall() {
        return data.hall();
    }

    /** Nouveau contenu après un bouton : la liste garde sa place. */
    public void update(HallScreenPayload data) {
        this.data = data;
        rebuildWidgets();
    }

    private void send(HallScreenPayload.Action a) {
        ColonieNetwork.toServer(new HallActionPayload(data.hall(), a.op(), a.arg()));
    }

    private ColonieButton button(int x, int y, int bw, int bh, HallScreenPayload.Action a) {
        ColonieButton b = ColonieButton.wood(x, y, bw, bh, a.label(), btn -> send(a)).tip(a.tip());
        b.active = a.active();
        return b;
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 410);
        h = Math.min(height - 10, 240);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        ix = x0 + 12;
        iw = w - 24;
        listTop = y0 + 44;
        int footerTop = y0 + h - 12 - 18;
        int room = footerTop - 16 - listTop; // la ligne du résultat, entre la liste et les boutons
        visibleRows = Math.max(1, (room - 6) / ROW);
        listH = visibleRows * ROW + 6;
        scroll = Math.max(0, Math.min(scroll, data.rows().size() - visibleRows));

        for (int i = 0; i < visibleRows && i + scroll < data.rows().size(); i++) {
            List<HallScreenPayload.Action> actions = data.rows().get(i + scroll).actions();
            int x = ix + iw - 8 - actions.size() * (BUTTON_W + 2);
            for (HallScreenPayload.Action a : actions) {
                addRenderableWidget(button(x, listTop + 3 + i * ROW + 8, BUTTON_W, 17, a));
                x += BUTTON_W + 2;
            }
        }
        int n = data.footer().size();
        int bw = n == 0 ? 0 : (iw - (n - 1) * 4) / n;
        for (int i = 0; i < n; i++) addRenderableWidget(button(ix + i * (bw + 4), footerTop, bw, 18, data.footer().get(i)));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        ColonieGui.inset(g, ix, listTop, iw, listH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, Component.translatable("hall.colonie.title", data.name()), width / 2, y0 - 6, 200);
        ColonieGui.ink(g, font, ColonieGui.ellipsize(font, data.status(), iw), ix, y0 + 18, ColonieGui.INK_SOFT);

        List<HallScreenPayload.Row> rows = data.rows();
        int open = 0;
        for (HallScreenPayload.Row r : rows) if (!r.settled()) open++;
        g.drawString(font, Component.translatable(data.camp() ? "hall.colonie.list.camp" : "hall.colonie.list", open), ix, listTop - 11,
                ColonieGui.INK_TITLE, false);
        if (rows.size() > visibleRows) {
            String more = (scroll + 1) + "–" + Math.min(rows.size(), scroll + visibleRows) + " / " + rows.size();
            g.drawString(font, more, ix + iw - font.width(more), listTop - 11, ColonieGui.INK_FAINT, false);
            int track = listH - 6;
            int thumb = Math.max(8, track * visibleRows / rows.size());
            int ty = listTop + 3 + (track - thumb) * scroll / Math.max(1, rows.size() - visibleRows);
            g.fill(ix + iw - 5, listTop + 3, ix + iw - 3, listTop + 3 + track, ColonieTheme.SCROLL_TRACK);
            g.fill(ix + iw - 5, ty, ix + iw - 3, ty + thumb, ColonieTheme.SCROLL_THUMB);
        }
        if (rows.isEmpty()) {
            ColonieGui.ink(g, font, Component.translatable("hall.colonie.none"), ix + 6, listTop + 8, ColonieGui.INK_SOFT);
        }
        for (int i = 0; i < visibleRows && i + scroll < rows.size(); i++) row(g, rows.get(i + scroll), i, mouseX, mouseY);

        if (!data.notice().getString().isEmpty()) {
            ColonieGui.ink(g, font, ColonieGui.ellipsize(font, data.notice(), iw), ix, listTop + listH + 4, ColonieGui.INK_TITLE);
        }
    }

    private void row(GuiGraphics g, HallScreenPayload.Row r, int i, int mouseX, int mouseY) {
        int ry = listTop + 3 + i * ROW;
        if (i % 2 == 1) g.fill(ix + 2, ry, ix + iw - 8, ry + ROW, ColonieTheme.ROW_SHADE);
        g.renderItem(r.icon(), ix + 5, ry + 9);
        int tx = ix + 26;
        int tw = ix + iw - 12 - r.actions().size() * (BUTTON_W + 2) - tx;
        int color = r.settled() ? ColonieGui.INK_FAINT : ColonieGui.INK;
        // un titre long prend deux lignes, et le détail une seule ; sinon l'inverse
        List<FormattedCharSequence> title = ColonieGui.wrap(font, r.title(), tw);
        List<FormattedCharSequence> detail = ColonieGui.wrap(font, r.detail(), tw);
        int titleLines = Math.min(2, title.size());
        int detailLines = Math.min(3 - titleLines, detail.size());
        int y = ry + (ROW - (titleLines + detailLines) * 10) / 2 + 1;
        for (int k = 0; k < titleLines; k++, y += 10) ColonieGui.ink(g, font, title.get(k), tx, y, color);
        for (int k = 0; k < detailLines; k++, y += 10) ColonieGui.ink(g, font, detail.get(k), tx, y, ColonieGui.INK_SOFT);
        // texte coupé : tout entier au survol
        boolean cut = title.size() > titleLines || detail.size() > detailLines;
        if (cut && mouseX >= ix + 2 && mouseX < tx + tw && mouseY >= ry && mouseY < ry + ROW) {
            setTooltipForNextRenderPass(font.split(r.title().copy().append("\n").append(r.detail()), 240));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double sx, double sy) {
        int before = scroll;
        scroll = Math.max(0, Math.min(Math.max(0, data.rows().size() - visibleRows), scroll - (int) Math.signum(sy)));
        if (before != scroll) rebuildWidgets();
        return true;
    }
}
