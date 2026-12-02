package fr.colonie.client;

import fr.colonie.core.network.ChooseClassPayload;
import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.TalentEffect;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Choix de la classe (premier lancement) : à gauche la liste des classes, à droite une page de parchemin
 * qui présente la classe choisie (équipement, compétences actives, talents, rôle dans la colonie).
 * Le choix est définitif : il faut cliquer deux fois.
 */
public class ClassChoiceScreen extends ColonieScreen {
    private static final int LIST_W = 112;

    private static PlayerClass selected = PlayerClass.SWORDSMAN;
    private boolean confirming;
    private ColonieButton chooseButton;
    private int scroll;
    private int contentHeight;

    private int w, h, x0, y0, px, pw, pageTop, pageBottom;

    public ClassChoiceScreen() {
        super(Component.translatable("screen.colonie.class_choice"));
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 440);
        h = Math.min(height - 10, 240);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        px = x0 + 12 + LIST_W + 8;
        pw = x0 + w - 12 - px;
        pageTop = y0 + 22;
        pageBottom = y0 + h - 36;

        PlayerClass[] all = PlayerClass.values();
        int rowH = Math.max(14, Math.min(20, (h - 22 - 14) / all.length));
        for (int i = 0; i < all.length; i++) {
            PlayerClass c = all[i];
            addRenderableWidget(ColonieButton.tab(x0 + 12, pageTop + i * rowH, LIST_W, rowH - 1, c.displayName(), c == selected, b -> {
                selected = c;
                confirming = false;
                scroll = 0;
                rebuildWidgets();
            }).item(AbilityIcons.ofClass(c)).left());
        }
        chooseButton = addRenderableWidget(ColonieButton.wood(px, y0 + h - 32, pw, 20, Component.empty(), b -> choose()));
        updateChooseLabel();
    }

    private void updateChooseLabel() {
        chooseButton.setMessage(confirming
                ? Component.translatable("screen.colonie.confirm_class", selected.displayName()).withStyle(ChatFormatting.GOLD)
                : Component.translatable("screen.colonie.choose_class", selected.displayName()));
    }

    private void choose() {
        if (!confirming) {
            confirming = true;
            updateChooseLabel();
            return;
        }
        fr.colonie.core.network.ColonieNetwork.toServer(new ChooseClassPayload(selected.id()));
        onClose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        ColonieGui.inset(g, px, pageTop, pw, pageBottom - pageTop);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, title, width / 2, y0 - 6, 170);

        int cx = px + 8;
        int cw = pw - 20;
        g.enableScissor(px + 2, pageTop + 2, px + pw - 2, pageBottom - 2);
        int y = pageTop + 7 - scroll;
        String base = "class.colonie." + selected.id();

        // grande icône de la classe, en haut à droite de la page
        g.pose().pushPose();
        g.pose().translate(px + pw - 34, y - 2, 0);
        g.pose().scale(1.6f, 1.6f, 1f);
        g.renderItem(AbilityIcons.ofClass(selected), 0, 0);
        g.pose().popPose();

        g.drawString(font, selected.displayName().copy().withStyle(ChatFormatting.BOLD), cx, y, ColonieGui.INK_TITLE, false);
        y += 12;
        for (FormattedCharSequence l : ColonieGui.wrap(font, Component.translatable(base + ".desc").withStyle(ChatFormatting.ITALIC), cw - 30)) {
            ColonieGui.ink(g, font, l, cx, y, ColonieGui.INK_SOFT);
            y += 9;
        }
        y += 4;
        ColonieGui.divider(g, cx, y, cw);
        y += 9;
        y = paragraph(g, Component.translatable("screen.colonie.kit", Component.translatable(base + ".kit")), cx, y, cw);
        y += 4;
        ColonieGui.divider(g, cx, y, cw);
        y += 9;

        g.drawString(font, Component.translatable("screen.colonie.abilities"), cx, y, ColonieGui.INK_TITLE, false);
        y += 12;
        for (Ability a : selected.abilities()) {
            ColonieGui.slot(g, cx, y, false);
            g.renderItem(AbilityIcons.of(a), cx + 2, y + 2);
            g.drawString(font, a.displayName(), cx + 25, y + 1, ColonieGui.INK_GOLD, false);
            int ly = y + 11;
            List<FormattedCharSequence> desc = ColonieGui.wrap(font, a.description(), cw - 25);
            for (FormattedCharSequence l : desc) {
                ColonieGui.ink(g, font, l, cx + 25, ly, ColonieGui.INK_SOFT);
                ly += 9;
            }
            y = Math.max(y + 23, ly + 3);
        }
        y += 1;
        ColonieGui.divider(g, cx, y, cw);
        y += 9;
        MutableComponent talents = Component.empty();
        for (int i = 0; i < 3; i++) {
            TalentEffect t = selected.branches().get(i);
            if (i > 0) talents.append(", ");
            talents.append(t.displayName());
        }
        y = paragraph(g, Component.translatable("screen.colonie.talents", talents), cx, y, cw);
        y += 3;
        y = paragraph(g, Component.translatable("screen.colonie.colony_role", Component.translatable(base + ".colony")), cx, y, cw);
        contentHeight = y + scroll - pageTop + 6;
        g.disableScissor();

        int visible = pageBottom - pageTop;
        if (contentHeight > visible) {
            int track = visible - 8;
            int thumb = Math.max(12, track * visible / contentHeight);
            int ty = pageTop + 4 + (track - thumb) * scroll / Math.max(1, contentHeight - visible);
            g.fill(px + pw - 6, pageTop + 4, px + pw - 4, pageBottom - 4, ColonieTheme.SCROLL_TRACK);
            g.fill(px + pw - 6, ty, px + pw - 4, ty + thumb, ColonieTheme.SCROLL_THUMB);
        }
    }

    private int paragraph(GuiGraphics g, Component text, int x, int y, int w) {
        for (FormattedCharSequence l : ColonieGui.wrap(font, text, w)) {
            ColonieGui.ink(g, font, l, x, y, ColonieGui.INK);
            y += 9;
        }
        return y;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int max = Math.max(0, contentHeight - (pageBottom - pageTop));
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(dy) * 12));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
