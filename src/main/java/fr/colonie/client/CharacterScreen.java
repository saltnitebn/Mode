package fr.colonie.client;

import fr.colonie.core.network.SpendTalentPayload;
import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.TalentEffect;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Fiche de personnage (touche K) : à gauche la classe, le mana, les talents (dépense des points) et les
 * compétences actives ; à droite, sur un parchemin en creux, les 13 compétences avec leur barre d'XP.
 */
public class CharacterScreen extends ColonieScreen {
    private final ColonieButton[] plus = new ColonieButton[3];

    private int w, h, x0, y0, lx, lw, rx, rw, top;
    /** Hauteur de la bande « statut » (niveau, don, titre) sous le ruban. */
    private static final int STRIP = 28;
    private int titleX, titleW;

    public CharacterScreen() {
        super(Component.translatable("screen.colonie.character"));
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 440);
        h = Math.min(height - 10, 232 + STRIP);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        top = y0 + 22 + STRIP;
        lx = x0 + 14;
        lw = (int) ((w - 28) * 0.58);
        rx = lx + lw + 10;
        rw = x0 + w - 12 - rx;
        for (int i = 0; i < 3; i++) {
            int branch = i;
            plus[i] = addRenderableWidget(ColonieButton.wood(lx, talentY(i), 14, 14, Component.literal("+"),
                    b -> fr.colonie.core.network.ColonieNetwork.toServer(new SpendTalentPayload(branch))));
        }
        refresh();
    }

    private int talentY(int i) {
        return top + 36 + i * 22;
    }

    /** Appelé quand le serveur envoie un nouveau profil. */
    public void refresh() {
        PlayerProfile p = ClientHooks.profile();
        for (int i = 0; i < 3; i++) {
            if (plus[i] != null) plus[i].active = p.talentPoints() > 0 && p.talentRank(i) < TalentEffect.MAX_RANK;
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        ColonieGui.inset(g, rx, top, rw, y0 + h - 12 - top);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        PlayerProfile p = ClientHooks.profile();
        PlayerClass c = p.playerClass();
        if (c == null) return;
        ColonieGui.ribbon(g, font, c.displayName(), width / 2, y0 - 6, 150);
        // réputation de brigand, s'il y en a une
        int outlaw = fr.colonie.player.Outlaw.status(p);
        if (outlaw != fr.colonie.player.Outlaw.HONEST) {
            Component t = fr.colonie.player.Outlaw.title(outlaw);
            g.drawString(font, t, x0 + w - 14 - font.width(t), y0 + 9, outlaw == fr.colonie.player.Outlaw.BRIGAND ? 0xFF8E1A1A : 0xFFA0601A, false);
        }

        // statut : niveau du personnage, don, titre
        List<FormattedCharSequence> tip = null;
        int sy = y0 + 19;
        Component heroLv = Component.translatable("status.colonie.level", p.heroLevel());
        g.drawString(font, heroLv, lx, sy, ColonieGui.INK_TITLE, false);
        int lvW = font.width(heroLv);
        ColonieGui.thinBar(g, lx + lvW + 6, sy + 3, 60, 3,
                (p.earnedLevels() % PlayerProfile.LEVELS_PER_HERO_LEVEL) / (double) PlayerProfile.LEVELS_PER_HERO_LEVEL,
                ColonieTheme.XP_TOP, ColonieTheme.XP_BOTTOM);
        fr.colonie.player.Gift gift = p.gift();
        Component gl = Component.translatable("status.colonie.gift", gift == null ? Component.literal("—") : gift.displayName());
        int gx = lx + lvW + 76;
        g.drawString(font, gl, gx, sy, ColonieTheme.INK_XP, false);
        if (gift != null && mouseX >= gx && mouseX < gx + font.width(gl) && mouseY >= sy - 1 && mouseY < sy + 10) {
            tip = new ArrayList<>(font.split(gift.displayName().copy().withStyle(ChatFormatting.AQUA), 220));
            tip.addAll(font.split(gift.description(), 220));
        }
        fr.colonie.player.Title shown = p.shownTitle();
        Component tl = Component.translatable("status.colonie.title", shown == null ? Component.translatable("status.colonie.no_title")
                : shown.displayName());
        titleW = font.width(tl);
        titleX = x0 + w - 14 - titleW;
        boolean overTitle = mouseX >= titleX && mouseX < titleX + titleW && mouseY >= sy - 1 && mouseY < sy + 10;
        g.drawString(font, tl, titleX, sy, overTitle ? ColonieGui.INK_GOLD : 0xFF7A3E8E, false);
        if (overTitle) {
            tip = new ArrayList<>();
            if (shown != null) tip.addAll(font.split(shown.bonus(), 220));
            tip.addAll(font.split(Component.translatable("status.colonie.title_click", p.titles().size()).withStyle(ChatFormatting.GRAY), 220));
        }
        Component deeds = Component.translatable("status.colonie.deeds", p.kills(), p.dungeons(), p.questsDone());
        g.drawString(font, deeds, lx, sy + 11, ColonieGui.INK_SOFT, false);
        ColonieGui.divider(g, lx, sy + 22, w - 28);

        // mana
        int y = top;
        ColonieGui.icon(g, ColonieGui.ICON_MANA, lx, y);
        g.drawString(font, Component.translatable("screen.colonie.mana", (int) p.mana(), (int) p.maxMana(),
                String.format("%.1f", p.manaRegen())), lx + 13, y + 1, ColonieTheme.INK_XP, false);
        ColonieGui.bar(g, lx, y + 11, lw, 7, p.maxMana() <= 0 ? 0 : p.mana() / p.maxMana(), ColonieTheme.XP_TOP, ColonieTheme.XP_BOTTOM);

        // talents
        y = top + 23;
        ColonieGui.icon(g, ColonieGui.ICON_STAR, lx, y - 1);
        g.drawString(font, Component.translatable("screen.colonie.talent_points", p.talentPoints(),
                PlayerProfile.LEVELS_PER_POINT - p.earnedLevels() % PlayerProfile.LEVELS_PER_POINT), lx + 13, y, ColonieTheme.INK_TITLE, false);
        for (int i = 0; i < 3; i++) {
            TalentEffect t = c.branches().get(i);
            int ty = talentY(i);
            g.drawString(font, t.displayName(), lx + 19, ty, ColonieGui.INK, false);
            int pipX = lx + 19 + font.width(t.displayName()) + 5;
            for (int r = 0; r < TalentEffect.MAX_RANK; r++) {
                g.blitSprite(r < p.talentRank(i) ? ColonieGui.GEM : ColonieGui.GEM_EMPTY, pipX + r * 8, ty, 7, 7);
            }
            g.drawString(font, ColonieGui.ellipsize(font, ColonieGui.ink(t.describe()), lw - 19), lx + 19, ty + 10, ColonieGui.INK_SOFT, false);
        }

        // compétences actives (2 × 2)
        int ay = talentY(2) + 24;
        ColonieGui.divider(g, lx, ay, lw);
        ay += 8;
        g.drawString(font, Component.translatable("screen.colonie.abilities"), lx, ay, ColonieGui.INK_TITLE, false);
        ay += 11;
        int cellW = lw / 2;
        for (int i = 0; i < 4; i++) {
            Ability a = c.abilities().get(i);
            int ax = lx + (i % 2) * cellW;
            int cy = ay + (i / 2) * 23;
            ColonieGui.slot(g, ax, cy, false);
            g.renderItem(AbilityIcons.of(a), ax + 2, cy + 2);
            String key = ColonieKeys.ABILITIES[i].getTranslatedKeyMessage().getString();
            Component name = Component.literal("[" + key + "] ").append(a.displayName());
            g.drawString(font, ColonieGui.ellipsize(font, name, cellW - 26), ax + 23, cy + 2, ColonieGui.INK_GOLD, false);
            g.drawString(font, Component.translatable("screen.colonie.ability_cost_short", a.manaCost(), a.cooldownSeconds()),
                    ax + 23, cy + 11, ColonieGui.INK_SOFT, false);
            if (mouseX >= ax && mouseX < ax + cellW - 2 && mouseY >= cy && mouseY < cy + 20) {
                tip = new ArrayList<>(font.split(a.displayName().copy().withStyle(ChatFormatting.GOLD), 200));
                tip.addAll(font.split(a.description(), 200));
                tip.addAll(font.split(Component.translatable("screen.colonie.ability_cost", a.manaCost(), a.cooldownSeconds())
                        .withStyle(ChatFormatting.GRAY), 200));
            }
        }

        // compétences
        int insetH = y0 + h - 12 - top;
        g.drawString(font, Component.translatable("npc.colonie.skills"), rx + (rw - font.width(Component.translatable("npc.colonie.skills"))) / 2,
                top + 5, ColonieGui.INK_TITLE, false);
        Skill[] skills = Skill.values();
        int rowH = Math.max(11, Math.min(14, (insetH - 18) / skills.length));
        int sx = rx + 6;
        int sw = rw - 12;
        for (int i = 0; i < skills.length; i++) {
            Skill s = skills[i];
            int ly = top + 17 + i * rowH;
            int lvl = p.level(s);
            g.drawString(font, s.displayName(), sx, ly, lvl >= 10 ? ColonieGui.INK : ColonieGui.INK_SOFT, false);
            String lv = String.valueOf(lvl);
            g.drawString(font, lv, sx + sw - font.width(lv), ly, ColonieGui.INK_GOLD, false);
            long cur = Skill.xpForLevel(lvl);
            long next = Skill.xpForLevel(lvl + 1);
            double ratio = next <= cur ? 1 : (double) (p.skills().xp(s) - cur) / (next - cur);
            ColonieGui.thinBar(g, sx, ly + 9, sw, 2, ratio, ColonieTheme.XP_TOP, ColonieTheme.XP_BOTTOM);
        }
        if (tip != null) setTooltipForNextRenderPass(tip);
    }

    /** Clic sur le titre : on passe au suivant parmi ceux obtenus (puis « aucun »). */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int sy = y0 + 19;
        if (mouseX >= titleX && mouseX < titleX + titleW && mouseY >= sy - 1 && mouseY < sy + 10) {
            PlayerProfile p = ClientHooks.profile();
            List<fr.colonie.player.Title> owned = new ArrayList<>(p.titles());
            if (!owned.isEmpty()) {
                int i = owned.indexOf(p.shownTitle());
                String next = i + 1 < owned.size() ? owned.get(i + 1).id() : "";
                fr.colonie.core.network.ColonieNetwork.toServer(new fr.colonie.core.network.PlayerChoicePayload("title", next));
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
