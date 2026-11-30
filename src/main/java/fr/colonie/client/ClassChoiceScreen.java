package fr.colonie.client;

import fr.colonie.core.network.ChooseClassPayload;
import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.TalentEffect;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Écran de choix de classe (premier lancement). Le choix est définitif. */
public class ClassChoiceScreen extends Screen {
    private static final int LIST_W = 100;
    private static final int PANEL_W = 300;

    private PlayerClass selected = PlayerClass.SWORDSMAN;
    private boolean confirming;
    private Button chooseButton;

    public ClassChoiceScreen() {
        super(Component.translatable("screen.colonie.class_choice"));
    }

    private int left() {
        return (width - LIST_W - 8 - PANEL_W) / 2;
    }

    @Override
    protected void init() {
        int x = left();
        int y = 24;
        PlayerClass[] all = PlayerClass.values();
        for (int i = 0; i < all.length; i++) {
            PlayerClass c = all[i];
            addRenderableWidget(Button.builder(c.displayName(), b -> {
                selected = c;
                confirming = false;
                updateChooseLabel();
            }).bounds(x, y + i * 22, LIST_W, 20).build());
        }
        chooseButton = addRenderableWidget(Button.builder(Component.empty(), b -> choose())
                .bounds(x + LIST_W + 8, height - 28, PANEL_W, 20).build());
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
        PacketDistributor.sendToServer(new ChooseClassPayload(selected.id()));
        onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 8, 0xFFD27F);
        int x = left() + LIST_W + 8;
        int y = 24;
        int bottom = height - 32;
        g.fill(x, y, x + PANEL_W, bottom, 0xD0201810);
        g.renderOutline(x, y, PANEL_W, bottom - y, 0xFFB08850);

        List<FormattedCharSequence> lines = new ArrayList<>();
        int w = PANEL_W - 12;
        String base = "class.colonie." + selected.id();
        lines.addAll(font.split(selected.displayName().copy().withStyle(ChatFormatting.BOLD, ChatFormatting.GOLD), w));
        lines.addAll(font.split(Component.translatable(base + ".desc").withStyle(ChatFormatting.ITALIC), w));
        lines.add(FormattedCharSequence.EMPTY);
        lines.addAll(font.split(Component.translatable("screen.colonie.kit", Component.translatable(base + ".kit")), w));
        lines.add(FormattedCharSequence.EMPTY);
        lines.addAll(font.split(Component.translatable("screen.colonie.abilities").withStyle(ChatFormatting.UNDERLINE), w));
        for (Ability a : selected.abilities()) {
            lines.addAll(font.split(Component.literal("• ").append(a.displayName().copy().withStyle(ChatFormatting.YELLOW))
                    .append(" : ").append(a.description()), w));
        }
        lines.add(FormattedCharSequence.EMPTY);
        MutableComponent talents = Component.empty();
        for (int i = 0; i < 3; i++) {
            TalentEffect t = selected.branches().get(i);
            if (i > 0) talents.append(", ");
            talents.append(t.displayName());
        }
        lines.addAll(font.split(Component.translatable("screen.colonie.talents", talents), w));
        lines.addAll(font.split(Component.translatable("screen.colonie.colony_role", Component.translatable(base + ".colony")), w));

        int ly = y + 6;
        for (FormattedCharSequence line : lines) {
            if (ly > bottom - 10) break;
            g.drawString(font, line, x + 6, ly, 0xFFFFFF);
            ly += 9;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
