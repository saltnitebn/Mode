package fr.colonie.client;

import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.PlayerChoicePayload;
import fr.colonie.player.Gift;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Le don unique, juste après la classe : six cartes (trois par ligne), un clic pour en choisir une,
 * « Accepter ce don » pour confirmer. Définitif.
 */
public class GiftChoiceScreen extends ColonieScreen {
    private final Gift[] gifts = Gift.values();
    private int selected = -1;
    private int w, h, x0, y0, cw, ch;
    private ColonieButton accept;

    public GiftChoiceScreen() {
        super(Component.translatable("screen.colonie.gift_choice"));
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 460);
        h = Math.min(height - 10, 250);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        cw = (w - 28 - 2 * 8) / 3;
        ch = (h - 34 - 30 - 8) / 2;
        accept = addRenderableWidget(ColonieButton.wood(width / 2 - 70, y0 + h - 26, 140, 18,
                Component.translatable("screen.colonie.gift_accept"), b -> {
                    if (selected < 0) return;
                    ColonieNetwork.toServer(new PlayerChoicePayload("gift", gifts[selected].id()));
                    onClose();
                }));
        accept.active = selected >= 0;
    }

    private int cardX(int i) {
        return x0 + 14 + (i % 3) * (cw + 8);
    }

    private int cardY(int i) {
        return y0 + 34 + (i / 3) * (ch + 8);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, Component.translatable("screen.colonie.gift_choice"), width / 2, y0 - 6, 170);
        ColonieGui.inkCentered(g, font, Component.translatable("screen.colonie.gift_subtitle"), width / 2, y0 + 19, ColonieGui.INK_SOFT);
        for (int i = 0; i < gifts.length; i++) {
            Gift gift = gifts[i];
            int x = cardX(i), y = cardY(i);
            boolean hover = mouseX >= x && mouseX < x + cw && mouseY >= y && mouseY < y + ch;
            ColonieGui.inset(g, x, y, cw, ch);
            if (i == selected) {
                g.renderOutline(x - 1, y - 1, cw + 2, ch + 2, ColonieTheme.OLD_GOLD);
                g.renderOutline(x, y, cw, ch, ColonieTheme.OLD_GOLD);
            } else if (hover) {
                g.renderOutline(x, y, cw, ch, ColonieTheme.alpha(ColonieTheme.OLD_GOLD, 0x90));
            }
            ColonieGui.slot(g, x + 4, y + 4, i == selected);
            g.renderItem(gift.icon(), x + 6, y + 6);
            g.drawString(font, ColonieGui.ellipsize(font, gift.displayName().copy().withStyle(ChatFormatting.BOLD), cw - 30),
                    x + 27, y + 9, ColonieGui.INK_GOLD, false);
            List<FormattedCharSequence> lines = font.split(ColonieGui.ink(gift.description()), cw - 10);
            int ly = y + 25;
            for (FormattedCharSequence s : lines) {
                if (ly > y + ch - 9) break;
                g.drawString(font, s, x + 5, ly, ColonieGui.INK, false);
                ly += 9;
            }
            if (hover) setTooltipForNextRenderPass(font.split(gift.description(), 200));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (int i = 0; i < gifts.length; i++) {
            int x = cardX(i), y = cardY(i);
            if (mouseX >= x && mouseX < x + cw && mouseY >= y && mouseY < y + ch) {
                selected = i;
                if (accept != null) accept.active = true;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
