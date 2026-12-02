package fr.colonie.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Base des écrans du mod : fond sombre médiéval (dégradé et vignette, couleurs de {@link ColonieTheme})
 * à la place du flou vanilla, et pas de pause du jeu.
 */
public abstract class ColonieScreen extends Screen {
    protected ColonieScreen(Component title) {
        super(title);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fillGradient(0, 0, width, height, ColonieTheme.BACKDROP_TOP, ColonieTheme.BACKDROP_BOTTOM);
        int v = Math.max(16, height / 6);
        g.fillGradient(0, 0, width, v, ColonieTheme.alpha(ColonieTheme.DEEP, 0x70), ColonieTheme.alpha(ColonieTheme.DEEP, 0));
        g.fillGradient(0, height - v, width, height, ColonieTheme.alpha(ColonieTheme.DEEP, 0), ColonieTheme.alpha(ColonieTheme.DEEP, 0x70));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
