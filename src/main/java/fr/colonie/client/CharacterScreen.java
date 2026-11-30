package fr.colonie.client;

import fr.colonie.core.network.SpendTalentPayload;
import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.TalentEffect;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Fiche de personnage : classe, mana, talents (dépense des points), compétences actives, compétences. */
public class CharacterScreen extends Screen {
    private static final int H = 230;
    private static final int SKILLS_W = 140;
    private final Button[] plus = new Button[3];

    public CharacterScreen() {
        super(Component.translatable("screen.colonie.character"));
    }

    private int panelW() {
        return Math.min(width - 10, 440);
    }

    private int x0() {
        return (width - panelW()) / 2;
    }

    private int y0() {
        return (height - H) / 2;
    }

    @Override
    protected void init() {
        for (int i = 0; i < 3; i++) {
            int branch = i;
            plus[i] = addRenderableWidget(Button.builder(Component.literal("+"),
                    b -> PacketDistributor.sendToServer(new SpendTalentPayload(branch)))
                    .bounds(x0() + 8, y0() + 52 + i * 22, 16, 16).build());
        }
        refresh();
    }

    /** Appelé quand le serveur envoie un nouveau profil. */
    public void refresh() {
        PlayerProfile p = ClientHooks.profile();
        for (int i = 0; i < 3; i++) {
            if (plus[i] != null) plus[i].active = p.talentPoints() > 0 && p.talentRank(i) < TalentEffect.MAX_RANK;
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        PlayerProfile p = ClientHooks.profile();
        PlayerClass c = p.playerClass();
        int x = x0();
        int y = y0();
        int W = panelW();
        g.fill(x, y, x + W, y + H, 0xD0201810);
        g.renderOutline(x, y, W, H, 0xFFB08850);
        g.fill(x + W - SKILLS_W - 12, y + 6, x + W - SKILLS_W - 11, y + H - 6, 0x60B08850);
        if (c == null) return;

        g.drawString(font, c.displayName().copy().withStyle(ChatFormatting.BOLD), x + 8, y + 8, 0xFFD27F);
        g.drawString(font, Component.translatable("screen.colonie.mana", (int) p.mana(), (int) p.maxMana(),
                String.format("%.1f", p.manaRegen())), x + 8, y + 20, 0x9FC3FF);
        g.drawString(font, Component.translatable("screen.colonie.talent_points", p.talentPoints(),
                PlayerProfile.LEVELS_PER_POINT - p.earnedLevels() % PlayerProfile.LEVELS_PER_POINT), x + 8, y + 36, 0xE0A0FF);

        // talents
        for (int i = 0; i < 3; i++) {
            TalentEffect t = c.branches().get(i);
            int ty = y + 52 + i * 22;
            g.drawString(font, Component.literal("").append(t.displayName()).append(" " + p.talentRank(i) + "/" + TalentEffect.MAX_RANK),
                    x + 28, ty, 0xFFFFFF);
            g.drawString(font, t.describe(), x + 28, ty + 9, 0xA0A0A0);
        }

        // compétences actives
        int ay = y + 124;
        g.drawString(font, Component.translatable("screen.colonie.abilities").withStyle(ChatFormatting.UNDERLINE), x + 8, ay, 0xFFFFFF);
        for (int i = 0; i < 4; i++) {
            Ability a = c.abilities().get(i);
            int ly = ay + 12 + i * 22;
            g.renderItem(AbilityIcons.of(a), x + 8, ly);
            String key = ColonieKeys.ABILITIES[i].getTranslatedKeyMessage().getString();
            g.drawString(font, Component.literal("[" + key + "] ").append(a.displayName()), x + 28, ly, 0xFFE070);
            g.drawString(font, Component.translatable("screen.colonie.ability_cost", a.manaCost(), a.cooldownSeconds()),
                    x + 28, ly + 9, 0xA0A0A0);
        }

        // compétences
        int sx = x + W - SKILLS_W - 4;
        g.drawString(font, Component.translatable("npc.colonie.skills").withStyle(ChatFormatting.UNDERLINE), sx, y + 8, 0xFFFFFF);
        Skill[] skills = Skill.values();
        for (int i = 0; i < skills.length; i++) {
            Skill s = skills[i];
            int ly = y + 22 + i * 15;
            int lvl = p.level(s);
            g.drawString(font, s.displayName(), sx, ly, lvl >= 10 ? 0xFFFFFF : 0xB0B0B0);
            String lv = String.valueOf(lvl);
            g.drawString(font, lv, x + W - 8 - font.width(lv), ly, 0xFFD27F);
            long cur = Skill.xpForLevel(lvl);
            long next = Skill.xpForLevel(lvl + 1);
            double ratio = next <= cur ? 1 : (double) (p.skills().xp(s) - cur) / (next - cur);
            g.fill(sx, ly + 10, x + W - 8, ly + 11, 0xFF303030);
            g.fill(sx, ly + 10, sx + (int) ((x + W - 8 - sx) * ratio), ly + 11, 0xFF5FBF5F);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
