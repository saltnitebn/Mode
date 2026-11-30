package fr.colonie.client;

import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerProfile;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Barre de mana et les 4 compétences actives, à droite de la barre d'objets. */
public final class AbilityHud {
    private AbilityHud() {}

    private static final int SLOT = 20;
    private static final int GAP = 2;

    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.player.isSpectator()) return;
        PlayerProfile p = ClientHooks.profile();
        PlayerClass c = p.playerClass();
        if (c == null) return;
        Font font = mc.font;
        int x0 = g.guiWidth() / 2 + 91 + 8;
        int y = g.guiHeight() - 22;

        // mana
        int barW = 4 * SLOT + 3 * GAP;
        float ratio = p.maxMana() <= 0 ? 0 : p.mana() / p.maxMana();
        g.fill(x0, y - 6, x0 + barW, y - 2, 0xC0101020);
        g.fill(x0, y - 6, x0 + (int) (barW * ratio), y - 2, 0xFF3A7BFF);
        String mana = (int) p.mana() + "/" + (int) p.maxMana();
        g.drawString(font, mana, x0 + barW - font.width(mana), y - 16, 0x9FC3FF);

        for (int i = 0; i < 4; i++) {
            Ability a = c.abilities().get(i);
            int x = x0 + i * (SLOT + GAP);
            boolean noMana = p.mana() < a.manaCost();
            g.fill(x, y, x + SLOT, y + SLOT, noMana ? 0xC0401010 : 0xC0202020);
            g.renderOutline(x, y, SLOT, SLOT, 0xFF8A6A3A);
            g.renderItem(AbilityIcons.of(a), x + 2, y + 2);
            int cd = p.cooldown(i);
            if (cd > 0) {
                int total = Math.max(1, a.cooldownSeconds() * 20);
                int h = Math.min(SLOT, (int) Math.ceil(SLOT * (double) cd / total));
                g.fill(x, y + SLOT - h, x + SLOT, y + SLOT, 0xA0000000);
                String s = String.valueOf((cd + 19) / 20);
                g.drawString(font, s, x + (SLOT - font.width(s)) / 2, y + 6, 0xFFFFFF);
            }
            String key = ColonieKeys.ABILITIES[i].getTranslatedKeyMessage().getString();
            if (key.length() > 2) key = key.substring(0, 2);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, key, x + 1, y + 1, 0xFFE070);
            g.pose().popPose();
        }
    }
}
