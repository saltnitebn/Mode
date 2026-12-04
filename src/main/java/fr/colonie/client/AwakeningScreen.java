package fr.colonie.client;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Le réveil, à la toute première arrivée : écran noir, quelques phrases qui apparaissent une à une (le
 * souvenir d'une autre vie, une voix venue d'ailleurs), puis le choix de la classe. Un clic ou une touche
 * fait avancer.
 */
public class AwakeningScreen extends ColonieScreen {
    private static final int LINES = 6;
    /** Temps entre deux phrases, en millisecondes. */
    private static final long STEP = 2200, FADE = 900;

    private long start;
    /** Phrases montrées d'avance par les clics. */
    private int skipped;

    public AwakeningScreen() {
        super(Component.translatable("screen.colonie.awakening"));
    }

    @Override
    protected void init() {
        if (start == 0) start = Util.getMillis();
    }

    private long elapsed() {
        return Util.getMillis() - start + skipped * STEP;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xFF000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        long t = elapsed();
        int lineH = 14;
        int total = 0;
        for (int i = 1; i <= LINES; i++) total += font.split(line(i), width - 80).size() * lineH + 8;
        int y = (height - total) / 2;
        for (int i = 1; i <= LINES; i++) {
            long since = t - (i - 1) * STEP;
            List<FormattedCharSequence> parts = font.split(line(i), width - 80);
            if (since > 0) {
                int a = (int) Math.min(255, since * 255 / FADE);
                int color = (i == 4 || i == 5) ? 0xBFE6FF : i == LINES ? 0xFFE6A8 : 0xD8D8D8;
                for (FormattedCharSequence s : parts) {
                    g.drawString(font, s, (width - font.width(s)) / 2, y, (Math.max(8, a) << 24) | color, false);
                    y += lineH;
                }
                y += 8;
            } else {
                y += parts.size() * lineH + 8;
            }
        }
        if (t > LINES * STEP) {
            int a = (int) (128 + 127 * Math.sin(Util.getMillis() / 300.0));
            Component c = Component.translatable("awakening.colonie.continue");
            g.drawString(font, c, (width - font.width(c)) / 2, height - 30, (Math.max(8, a) << 24) | 0x9A9A9A, false);
        }
    }

    private static Component line(int i) {
        return Component.translatable("awakening.colonie." + i);
    }

    private void next() {
        if (elapsed() > LINES * STEP) {
            Minecraft.getInstance().setScreen(new ClassChoiceScreen());
        } else {
            // montre tout de suite la phrase suivante
            long t = elapsed();
            long nextAt = ((t / STEP) + 1) * STEP;
            skipped += (int) Math.max(1, (nextAt - t + STEP - 1) / STEP);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        next();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            Minecraft.getInstance().setScreen(new ClassChoiceScreen());
            return true;
        }
        next();
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
