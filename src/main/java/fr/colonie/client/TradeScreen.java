package fr.colonie.client;

import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.TradeActionPayload;
import fr.colonie.core.network.TradeScreenPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * L'écran d'échange d'une échoppe (clic droit sur la balance du comptoir) : à gauche ce que l'échoppe vend, à droite ce
 * qu'elle achète parmi ce que porte le joueur. Chaque bouton dit combien d'objets et pour combien de pièces.
 */
public class TradeScreen extends ColonieScreen {
    private static final int ROW = 22;
    private static final int GAP = 8;

    private TradeScreenPayload data;
    private final int[] scroll = new int[2];
    private int x0, y0, w, h, ix, colW, listTop, listH, rows;

    public TradeScreen(TradeScreenPayload data) {
        super(data.title());
        this.data = data;
    }

    public BlockPos stall() {
        return data.stall();
    }

    /** Après un échange : le stock et les bourses ont changé, les listes gardent leur place. */
    public void update(TradeScreenPayload data) {
        this.data = data;
        rebuildWidgets();
    }

    private List<TradeScreenPayload.Line> lines(int side) {
        return side == 0 ? data.buys() : data.sells();
    }

    private int colX(int side) {
        return ix + side * (colW + GAP);
    }

    private int buttonWidth() {
        return Math.max(44, Math.min(58, colW * 3 / 10));
    }

    @Override
    protected void init() {
        w = Math.min(width - 8, 430);
        h = Math.min(height - 12, 236);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 4;
        ix = x0 + 11;
        colW = (w - 22 - GAP) / 2;
        listTop = y0 + 42;
        rows = Math.max(1, (y0 + h - 26 - listTop - 6) / ROW);
        listH = rows * ROW + 6;
        int bw = buttonWidth();
        for (int side = 0; side < 2; side++) {
            List<TradeScreenPayload.Line> lines = lines(side);
            scroll[side] = Math.max(0, Math.min(scroll[side], lines.size() - rows));
            for (int i = 0; i < rows && i + scroll[side] < lines.size(); i++) {
                TradeScreenPayload.Line l = lines.get(i + scroll[side]);
                int y = listTop + 3 + i * ROW + 3;
                int right = colX(side) + colW - 8;
                if (l.many() > 0) button(side, l, l.many(), l.manyPrice(), right - bw, y, bw);
                if (l.few() > 0) button(side, l, l.few(), l.fewPrice(), right - 2 * bw - 2, y, bw);
            }
        }
    }

    private void button(int side, TradeScreenPayload.Line l, int n, long price, int x, int y, int bw) {
        boolean buy = side == 0;
        addRenderableWidget(ColonieButton.wood(x, y, bw, 16, Component.translatable("trade.colonie.button", n, price),
                        b -> ColonieNetwork.toServer(new TradeActionPayload(data.stall(), buy, l.arg(), n)))
                .tip(Component.translatable(buy ? "trade.colonie.buy.tip" : "trade.colonie.sell.tip", n, l.item().getHoverName(), price)));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        for (int side = 0; side < 2; side++) ColonieGui.inset(g, colX(side), listTop, colW, listH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, data.title(), width / 2, y0 - 6, 160);
        ColonieGui.ink(g, font, ColonieGui.ellipsize(font, data.status(), w - 22), ix, y0 + 16, ColonieGui.INK_SOFT);
        for (int side = 0; side < 2; side++) column(g, side, mouseX, mouseY);
        Component foot = data.notice().getString().isEmpty() ? Component.translatable("trade.colonie.coins") : data.notice();
        ColonieGui.ink(g, font, ColonieGui.ellipsize(font, foot, w - 22), ix, listTop + listH + 5,
                data.notice().getString().isEmpty() ? ColonieGui.INK_FAINT : ColonieGui.INK_TITLE);
    }

    private void column(GuiGraphics g, int side, int mouseX, int mouseY) {
        List<TradeScreenPayload.Line> lines = lines(side);
        int x = colX(side);
        g.drawString(font, Component.translatable(side == 0 ? "trade.colonie.buys" : "trade.colonie.sells"), x, listTop - 11,
                ColonieGui.INK_TITLE, false);
        if (lines.isEmpty()) {
            int y = listTop + 8;
            for (var l : ColonieGui.wrap(font, Component.translatable(side == 0 ? "trade.colonie.buys.none" : "trade.colonie.sells.none"), colW - 16)) {
                ColonieGui.ink(g, font, l, x + 7, y, ColonieGui.INK_SOFT);
                y += 10;
            }
            return;
        }
        if (lines.size() > rows) {
            int track = listH - 6, thumb = Math.max(8, track * rows / lines.size());
            int ty = listTop + 3 + (track - thumb) * scroll[side] / (lines.size() - rows);
            g.fill(x + colW - 5, listTop + 3, x + colW - 3, listTop + 3 + track, ColonieTheme.SCROLL_TRACK);
            g.fill(x + colW - 5, ty, x + colW - 3, ty + thumb, ColonieTheme.SCROLL_THUMB);
        }
        int bw = buttonWidth();
        for (int i = 0; i < rows && i + scroll[side] < lines.size(); i++) {
            TradeScreenPayload.Line l = lines.get(i + scroll[side]);
            int y = listTop + 3 + i * ROW;
            if (i % 2 == 1) g.fill(x + 2, y, x + colW - 7, y + ROW, ColonieTheme.ROW_SHADE);
            g.renderItem(l.item(), x + 5, y + 3);
            g.renderItemDecorations(font, l.item(), x + 5, y + 3, String.valueOf(l.count()));
            int buttons = (l.many() > 0 ? 1 : 0) + (l.few() > 0 ? 1 : 0);
            int tw = colW - 8 - buttons * (bw + 2) - 26;
            if (tw > 20) ColonieGui.ink(g, font, ColonieGui.ellipsize(font, l.item().getHoverName(), tw), x + 25, y + 7, ColonieGui.INK);
            if (mouseX >= x + 4 && mouseX < x + 25 + Math.max(0, tw) && mouseY >= y && mouseY < y + ROW) {
                g.renderTooltip(font, l.item(), mouseX, mouseY);
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double sx, double sy) {
        int side = mouseX < ix + colW + GAP / 2.0 ? 0 : 1;
        int before = scroll[side];
        scroll[side] = Math.max(0, Math.min(Math.max(0, lines(side).size() - rows), before - (int) Math.signum(sy)));
        if (before != scroll[side]) rebuildWidgets();
        return true;
    }
}
