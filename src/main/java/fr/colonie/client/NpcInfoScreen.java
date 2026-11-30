package fr.colonie.client;

import fr.colonie.colony.JobType;
import fr.colonie.core.network.AssignJobPayload;
import fr.colonie.core.network.NpcInfoPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Fiche d'un PNJ : identité, travail, faim, personnalité, confiance, compétences, souvenirs
 * (défilement à la molette). Le seigneur de la colonie peut y choisir son métier.
 */
public class NpcInfoScreen extends Screen {
    private static final int PANEL_WIDTH = 270;
    private static final int LINE_HEIGHT = 10;
    private static final int PADDING = 8;
    private static final int JOB_ROW = 22;

    private final NpcInfoPayload info;
    private final List<Component> lines;
    private int scroll;

    public NpcInfoScreen(NpcInfoPayload info) {
        super(info.lines().isEmpty() ? Component.empty() : info.lines().get(0));
        this.info = info;
        this.lines = info.lines();
    }

    private int jobRows() {
        return info.canAssign() ? 2 : 0;
    }

    private int questRows() {
        return info.quests().size();
    }

    private int belowPanel() {
        return jobRows() * JOB_ROW + questRows() * JOB_ROW;
    }

    private int panelHeight() {
        return Math.min(height - 16 - belowPanel(), lines.size() * LINE_HEIGHT + PADDING * 2);
    }

    private int visibleLines() {
        return (panelHeight() - PADDING * 2) / LINE_HEIGHT;
    }

    private int top() {
        return (height - panelHeight() - belowPanel()) / 2;
    }

    @Override
    protected void init() {
        int qx = (width - PANEL_WIDTH) / 2;
        int qy = top() + panelHeight() + 4;
        for (int i = 0; i < info.quests().size(); i++) {
            fr.colonie.core.network.QuestOffer q = info.quests().get(i);
            String key = switch (q.state()) {
                case fr.colonie.core.network.QuestOffer.NEW -> "screen.colonie.quest_accept";
                case fr.colonie.core.network.QuestOffer.READY -> "screen.colonie.quest_turn_in";
                case fr.colonie.core.network.QuestOffer.ACTION -> "screen.colonie.action";
                default -> "screen.colonie.quest_in_progress";
            };
            Button b = Button.builder(Component.translatable(key, q.title()), btn -> {
                PacketDistributor.sendToServer(new fr.colonie.core.network.QuestActionPayload(info.entityId(), q.id(),
                        q.state() != fr.colonie.core.network.QuestOffer.NEW));
                onClose();
            }).bounds(qx, qy + i * JOB_ROW, PANEL_WIDTH, 18)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(q.tooltip())).build();
            addRenderableWidget(b);
        }
        if (!info.canAssign()) return;
        JobType[] jobs = JobType.values();
        int perRow = 4;
        int bw = (PANEL_WIDTH - (perRow - 1) * 2) / perRow;
        int x0 = (width - PANEL_WIDTH) / 2;
        int y0 = top() + panelHeight() + 4 + questRows() * JOB_ROW;
        for (int i = 0; i <= jobs.length; i++) {
            String id = i < jobs.length ? jobs[i].id() : "";
            Component label = i < jobs.length ? jobs[i].displayName() : Component.translatable("job.colonie.none");
            int x = x0 + (i % perRow) * (bw + 2);
            int y = y0 + (i / perRow) * JOB_ROW;
            addRenderableWidget(Button.builder(label, b -> {
                PacketDistributor.sendToServer(new AssignJobPayload(info.entityId(), id));
                onClose();
            }).bounds(x, y, bw, 18).build());
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int h = panelHeight();
        int x = (width - PANEL_WIDTH) / 2;
        int y = top();
        g.fill(x, y, x + PANEL_WIDTH, y + h, 0xD0201810);
        g.renderOutline(x, y, PANEL_WIDTH, h, 0xFFB08850);
        int visible = visibleLines();
        for (int i = 0; i < visible && i + scroll < lines.size(); i++) {
            g.drawString(font, lines.get(i + scroll), x + PADDING, y + PADDING + i * LINE_HEIGHT, 0xFFFFFF);
        }
        if (lines.size() > visible) {
            g.drawString(font, "↕", x + PANEL_WIDTH - 12, y + h - 12, 0xAAAAAA);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int max = Math.max(0, lines.size() - visibleLines());
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(dy)));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
