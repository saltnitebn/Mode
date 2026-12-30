package fr.colonie.client;

import fr.colonie.colony.JobType;
import fr.colonie.core.network.AssignJobPayload;
import fr.colonie.core.network.NpcInfoPayload;
import fr.colonie.core.network.QuestActionPayload;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.skills.Skill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Fiche d'un PNJ : portrait et jauges (faim, confiance, santé) à gauche ; à droite des onglets : quêtes et
 * actions proposées, fiche (identité, travail, famille, goûts), compétences, souvenirs, et pour le seigneur
 * de la colonie, le choix du métier.
 */
public class NpcInfoScreen extends ColonieScreen {
    private enum Tab { QUESTS, ABOUT, SKILLS, MEMORIES, JOB }

    private static final int ROW = 21;

    private final NpcInfoPayload info;
    private Tab tab;
    private int scroll;
    private int contentHeight;

    private int w, h, x0, y0, lx, lw, rx, rw, tabY, cy, ch;

    public NpcInfoScreen(NpcInfoPayload info) {
        super(info.name());
        this.info = info;
        this.tab = info.quests().isEmpty() ? Tab.ABOUT : Tab.QUESTS;
    }

    private List<Tab> tabs() {
        List<Tab> t = new ArrayList<>();
        if (!info.quests().isEmpty()) t.add(Tab.QUESTS);
        t.add(Tab.ABOUT);
        t.add(Tab.SKILLS);
        if (!info.memories().isEmpty()) t.add(Tab.MEMORIES);
        if (info.canAssign()) t.add(Tab.JOB);
        return t;
    }

    private static Component tabLabel(Tab t, int quests) {
        return switch (t) {
            case QUESTS -> Component.translatable("screen.colonie.tab.quests", quests);
            case ABOUT -> Component.translatable("screen.colonie.tab.about");
            case SKILLS -> Component.translatable("screen.colonie.tab.skills");
            case MEMORIES -> Component.translatable("screen.colonie.tab.memories");
            case JOB -> Component.translatable("screen.colonie.tab.job");
        };
    }

    @Nullable
    private LivingEntity entity() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        Entity e = mc.level.getEntity(info.entityId());
        return e instanceof LivingEntity le ? le : null;
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 420);
        h = Math.min(height - 10, 234);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        lx = x0 + 12;
        lw = 104;
        rx = lx + lw + 10;
        rw = x0 + w - 12 - rx;
        tabY = y0 + 28;
        cy = tabY + 14;
        ch = y0 + h - 11 - cy;

        // onglets : largeur naturelle, réduite si la place manque
        List<Tab> tabs = tabs();
        int[] widths = new int[tabs.size()];
        int total = 0;
        for (int i = 0; i < tabs.size(); i++) {
            widths[i] = font.width(tabLabel(tabs.get(i), info.quests().size())) + 14;
            total += widths[i] + 2;
        }
        double k = total > rw ? (rw - 2.0 * tabs.size()) / (total - 2.0 * tabs.size()) : 1;
        int tx = rx;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            int tw = (int) (widths[i] * k);
            addRenderableWidget(ColonieButton.tab(tx, tabY, tw, 15, tabLabel(t, info.quests().size()), t == tab, b -> {
                tab = t;
                scroll = 0;
                rebuildWidgets();
            }));
            tx += tw + 2;
        }

        if (tab == Tab.QUESTS) {
            contentHeight = info.quests().size() * ROW + 8;
            for (int i = 0; i < info.quests().size(); i++) {
                QuestOffer q = info.quests().get(i);
                int by = cy + 5 + i * ROW - scroll;
                if (by < cy + 2 || by + 18 > cy + ch - 2) continue;
                String key = switch (q.state()) {
                    case QuestOffer.NEW -> "screen.colonie.quest_accept";
                    case QuestOffer.READY -> "screen.colonie.quest_turn_in";
                    case QuestOffer.ACTION -> "screen.colonie.action";
                    default -> "screen.colonie.quest_in_progress";
                };
                ResourceLocation icon = switch (q.state()) {
                    case QuestOffer.NEW -> ColonieGui.ICON_QUEST_NEW;
                    case QuestOffer.READY -> ColonieGui.ICON_QUEST_READY;
                    case QuestOffer.ACTION -> ColonieGui.ICON_ACTION;
                    default -> ColonieGui.ICON_QUEST_ACTIVE;
                };
                addRenderableWidget(ColonieButton.wood(rx + 5, by, rw - 16, 18, Component.translatable(key, q.title()), b -> {
                    fr.colonie.core.network.ColonieNetwork.toServer(new QuestActionPayload(info.entityId(), q.id(), q.state() != QuestOffer.NEW));
                    onClose();
                }).icon(icon).left().tip(q.tooltip()));
            }
        } else if (tab == Tab.JOB) {
            JobType[] jobs = JobType.values();
            int bw = (rw - 16) / 2;
            for (int i = 0; i <= jobs.length; i++) {
                JobType j = i < jobs.length ? jobs[i] : null;
                String id = j == null ? "" : j.id();
                Component label = j == null ? Component.translatable("job.colonie.none") : j.displayName();
                int bx = rx + 5 + (i % 2) * (bw + 4);
                int by = cy + 17 + (i / 2) * ROW;
                addRenderableWidget(ColonieButton.wood(bx, by, bw, 19, label, b -> {
                    fr.colonie.core.network.ColonieNetwork.toServer(new AssignJobPayload(info.entityId(), id));
                    onClose();
                }).item(j == null ? new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK) : j.icon()).left());
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        ColonieGui.inset(g, lx, tabY, lw, 94);
        ColonieGui.inset(g, rx, cy, rw, ch);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, info.name(), width / 2, y0 - 6, 150);
        // premiers pas : le bouton à cliquer clignote, avec un mot pour le dire
        for (int i = 0; tab == Tab.QUESTS && i < info.quests().size(); i++) {
            int row = cy + 5 + i * ROW - scroll;
            if (!TutorialHud.wants(info.quests().get(i)) || row < cy + 2 || row + 18 > cy + ch - 2) continue;
            int a = (int) (150 + 105 * Math.sin(net.minecraft.Util.getMillis() / 220.0));
            g.renderOutline(rx + 3, row - 2, rw - 12, 22, ColonieTheme.alpha(0xFFD24A, a));
            g.renderOutline(rx + 4, row - 1, rw - 14, 20, ColonieTheme.alpha(0xFFD24A, a));
            g.drawString(font, Component.translatable("tuto.colonie.click"), rx + 7, cy + ch - 13, ColonieGui.INK_SOFT, false);
            break;
        }
        ColonieGui.inkCentered(g, font, ColonieGui.ellipsize(font, info.subtitle(), w - 30), x0 + w / 2, y0 + 16, ColonieGui.INK_SOFT);

        // portrait
        LivingEntity e = entity();
        if (e != null) {
            ColonistRenderer.portrait = true;
            try {
                InventoryScreen.renderEntityInInventoryFollowsMouse(g, lx + 2, tabY + 2, lx + lw - 2, tabY + 92,
                        e.isBaby() ? 52 : 36, 0.0625f, mouseX, mouseY, e);
            } finally {
                ColonistRenderer.portrait = false;
            }
        }

        // jauges
        int by = tabY + 99;
        int food = Math.max(0, info.food());
        ColonieGui.icon(g, ColonieGui.ICON_FOOD, lx, by);
        g.drawString(font, Component.translatable("screen.colonie.bar.food", food, 20), lx + 12, by + 1, ColonieGui.INK, false);
        ColonieGui.bar(g, lx, by + 11, lw, 6, food / 20.0, food < 6 ? ColonieTheme.DANGER_TOP : ColonieTheme.FOOD_TOP, food < 6 ? ColonieTheme.DANGER_BOTTOM : ColonieTheme.FOOD_BOTTOM);
        by += 21;
        ColonieGui.icon(g, ColonieGui.ICON_TRUST, lx, by);
        g.drawString(font, Component.translatable("screen.colonie.bar.trust_title"), lx + 12, by + 1, ColonieGui.INK, false);
        Component level = ColonieGui.ink(info.trustLabel());
        g.drawString(font, level, lx + lw - font.width(level), by + 1, ColonieGui.INK, false);
        ColonieGui.centeredBar(g, lx, by + 11, lw, 6, info.trust(), 100);
        if (mouseX >= lx && mouseX < lx + lw && mouseY >= by && mouseY < by + 18) {
            setTooltipForNextRenderPass(font.split(Component.translatable("npc.colonie.trust", info.trust(), info.trustLabel()), 220));
        }
        by += 21;
        if (e != null) {
            ColonieGui.icon(g, ColonieGui.ICON_HEART, lx, by);
            g.drawString(font, Component.translatable("screen.colonie.bar.health", Math.round(e.getHealth()), Math.round(e.getMaxHealth())),
                    lx + 12, by + 1, ColonieGui.INK, false);
            ColonieGui.bar(g, lx, by + 11, lw, 6, e.getHealth() / Math.max(1f, e.getMaxHealth()), ColonieTheme.DANGER_TOP, ColonieTheme.DANGER_BOTTOM);
        }

        // contenu de l'onglet
        int x = rx + 7;
        int cw = rw - 18;
        switch (tab) {
            case ABOUT -> drawLines(g, info.about(), x, cw);
            case MEMORIES -> drawLines(g, info.memories(), x, cw);
            case SKILLS -> drawSkills(g, x, cw);
            case JOB -> ColonieGui.ink(g, font, Component.translatable("screen.colonie.job_hint"), x, cy + 6, ColonieGui.INK_TITLE);
            case QUESTS -> {
                if (info.quests().isEmpty()) ColonieGui.ink(g, font, Component.translatable("screen.colonie.no_quests"), x, cy + 6, ColonieGui.INK_SOFT);
            }
        }
        drawScrollbar(g);
    }

    private void drawLines(GuiGraphics g, List<Component> lines, int x, int cw) {
        g.enableScissor(rx + 2, cy + 2, rx + rw - 2, cy + ch - 2);
        int y = cy + 6 - scroll;
        for (Component c : lines) {
            for (FormattedCharSequence l : ColonieGui.wrap(font, c, cw)) {
                ColonieGui.ink(g, font, l, x, y, ColonieGui.INK);
                y += 10;
            }
            y += 1;
        }
        contentHeight = y + scroll - cy + 4;
        g.disableScissor();
    }

    private void drawSkills(GuiGraphics g, int x, int cw) {
        g.enableScissor(rx + 2, cy + 2, rx + rw - 2, cy + ch - 2);
        List<Skill> skills = new ArrayList<>(List.of(Skill.values()));
        skills.sort(Comparator.comparingLong(this::xp).reversed());
        int y = cy + 6 - scroll;
        for (Skill s : skills) {
            long xp = xp(s);
            int lvl = Skill.levelForXp(xp);
            long cur = Skill.xpForLevel(lvl);
            long next = Skill.xpForLevel(lvl + 1);
            g.drawString(font, s.displayName(), x, y, lvl >= 10 ? ColonieGui.INK : ColonieGui.INK_SOFT, false);
            String lv = String.valueOf(lvl);
            g.drawString(font, lv, x + cw - font.width(lv), y, ColonieGui.INK_GOLD, false);
            ColonieGui.thinBar(g, x, y + 9, cw, 2, next <= cur ? 1 : (double) (xp - cur) / (next - cur), ColonieTheme.XP_TOP, ColonieTheme.XP_BOTTOM);
            y += 15;
        }
        contentHeight = y + scroll - cy + 2;
        g.disableScissor();
    }

    private long xp(Skill s) {
        int i = s.ordinal();
        return i < info.skillXp().size() ? info.skillXp().get(i) : 0;
    }

    private void drawScrollbar(GuiGraphics g) {
        if (tab == Tab.JOB || contentHeight <= ch) return;
        int track = ch - 8;
        int thumb = Math.max(12, track * ch / contentHeight);
        int ty = cy + 4 + (track - thumb) * scroll / Math.max(1, contentHeight - ch);
        g.fill(rx + rw - 6, cy + 4, rx + rw - 4, cy + ch - 4, ColonieTheme.SCROLL_TRACK);
        g.fill(rx + rw - 6, ty, rx + rw - 4, ty + thumb, ColonieTheme.SCROLL_THUMB);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int max = Math.max(0, contentHeight - ch);
        int before = scroll;
        int step = tab == Tab.QUESTS ? ROW : 12;
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(dy) * step));
        if (tab == Tab.QUESTS && scroll != before) rebuildWidgets();
        return true;
    }

    private int openTicks;

    /** Tant que la fiche est ouverte, il reste là à écouter. */
    @Override
    public void tick() {
        super.tick();
        if (openTicks++ % 60 == 0) tell("talk");
    }

    @Override
    public void removed() {
        super.removed();
        tell("bye");
    }

    private void tell(String kind) {
        if (Minecraft.getInstance().getConnection() == null) return; // déconnecté, fiche encore ouverte
        fr.colonie.core.network.ColonieNetwork.toServer(
                new fr.colonie.core.network.PlayerChoicePayload(kind, String.valueOf(info.entityId())));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
