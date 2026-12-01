package fr.colonie.client;

import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Barre de mana et les 4 compétences actives, à droite de la barre d'objets : cases en bois (bord doré
 * quand la compétence est prête), voile sombre pendant la recharge, voile rouge s'il manque du mana.
 */
public final class AbilityHud {
    private AbilityHud() {}

    private static final int SLOT = 20;
    private static final int GAP = 2;

    public static void render(GuiGraphics g, float partialTick) {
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
        ColonieGui.bar(g, x0, y - 8, barW, 6, ratio, 0xFF7DB0FF, 0xFF2348A8);
        String mana = (int) p.mana() + "/" + (int) p.maxMana();
        g.blitSprite(ColonieGui.ICON_MANA, x0 + barW - font.width(mana) - 11, y - 19, 9, 9);
        g.drawString(font, mana, x0 + barW - font.width(mana), y - 18, 0xFFB4D0FF);

        for (int i = 0; i < 4; i++) {
            Ability a = c.abilities().get(i);
            int x = x0 + i * (SLOT + GAP);
            boolean noMana = p.mana() < a.manaCost();
            int cd = p.cooldown(i);
            ColonieGui.slot(g, x, y, cd <= 0 && !noMana);
            g.renderItem(AbilityIcons.of(a), x + 2, y + 2);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            if (noMana && cd <= 0) g.fill(x + 3, y + 3, x + SLOT - 3, y + SLOT - 3, 0x70A01818);
            if (cd > 0) {
                int total = Math.max(1, a.cooldownSeconds() * 20);
                int inner = SLOT - 6;
                int hh = Math.min(inner, (int) Math.ceil(inner * (double) cd / total));
                g.fill(x + 3, y + 3 + inner - hh, x + SLOT - 3, y + SLOT - 3, 0xA0000000);
                String s = String.valueOf((cd + 19) / 20);
                g.drawString(font, s, x + (SLOT - font.width(s)) / 2, y + 6, 0xFFFFFFFF);
            }
            String key = ColonieKeys.ABILITIES[i].getTranslatedKeyMessage().getString();
            if (key.length() > 2) key = key.substring(0, 2);
            int kw = font.width(key) + 3;
            g.fill(x - 1, y - 1, x - 1 + kw, y + 8, 0xE0301C0C);
            g.drawString(font, key, x + 1, y, 0xFFF2CF6A, false);
            g.pose().popPose();
        }
    }
}
