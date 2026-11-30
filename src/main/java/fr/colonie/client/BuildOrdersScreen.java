package fr.colonie.client;

import fr.colonie.colony.JobType;
import fr.colonie.construction.BuildingType;
import fr.colonie.construction.Placement;
import fr.colonie.core.network.BuildOrderEditPayload;
import fr.colonie.core.network.BuildOrdersPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Ordres du bâtisseur : ce qu'il construit, la liste des ordres (monter, retirer), et une ligne pour en
 * ajouter un : genre de bâtiment, nombre, mode de placement.
 */
public class BuildOrdersScreen extends Screen {
    private static final int W = 360;
    private static final int ROW = 20;

    private record Choice(BuildingType type, JobType job) {}

    private static final List<Choice> CHOICES = new ArrayList<>();

    static {
        for (BuildingType t : BuildingType.values()) {
            if (t.needsJob) for (JobType j : JobType.values()) CHOICES.add(new Choice(t, j));
            else CHOICES.add(new Choice(t, null));
        }
    }

    private static int choice = 0;
    private static int count = -1;
    private static int placement = 0;

    private final BuildOrdersPayload data;

    public BuildOrdersScreen(BuildOrdersPayload data) {
        super(Component.translatable("screen.colonie.build_orders"));
        this.data = data;
    }

    private int left() {
        return (width - W) / 2;
    }

    private int top() {
        return Math.max(8, (height - (40 + data.status().size() * 10 + data.orders().size() * ROW + 60)) / 2);
    }

    private int ordersTop() {
        return top() + 22 + data.status().size() * 10 + 6;
    }

    private Choice current() {
        return CHOICES.get(Math.floorMod(choice, CHOICES.size()));
    }

    private void normalizeCount() {
        BuildingType t = current().type();
        if (t == BuildingType.UPGRADE) count = Math.max(2, Math.min(3, count));
        else if (t == BuildingType.HOUSE) count = Math.max(-1, Math.min(20, count == 0 ? -1 : count));
        else count = Math.max(1, Math.min(20, count));
    }

    private Component countLabel() {
        BuildingType t = current().type();
        if (t == BuildingType.UPGRADE) return Component.translatable("build.colonie.level", count);
        if (count < 0) return Component.translatable("build.colonie.auto_short");
        return Component.literal("×" + count);
    }

    private void send(int op, int index) {
        Choice c = current();
        PacketDistributor.sendToServer(new BuildOrderEditPayload(data.entityId(), op, index,
                BuildOrderEditPayload.spec(c.type().id, c.job() == null ? "" : c.job().id(), Placement.values()[placement].id), count));
    }

    @Override
    protected void init() {
        normalizeCount();
        int x = left(), y = ordersTop();
        for (int i = 0; i < data.orders().size(); i++) {
            final int idx = i;
            int ry = y + i * ROW;
            if (i > 0) addRenderableWidget(Button.builder(Component.literal("▲"), b -> send(2, idx)).bounds(x + W - 42, ry, 20, 18).build());
            addRenderableWidget(Button.builder(Component.literal("✕"), b -> send(1, idx)).bounds(x + W - 20, ry, 20, 18).build());
        }
        int ay = y + data.orders().size() * ROW + 8;
        addRenderableWidget(Button.builder(Component.literal("◀"), b -> {
            choice--;
            rebuild();
        }).bounds(x, ay, 16, 18).build());
        addRenderableWidget(Button.builder(current().type().displayName(current().job()), b -> {
            choice++;
            rebuild();
        }).bounds(x + 18, ay, 136, 18).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), b -> {
            choice++;
            rebuild();
        }).bounds(x + 156, ay, 16, 18).build());
        addRenderableWidget(Button.builder(Component.literal("−"), b -> {
            count = current().type() == BuildingType.HOUSE && count == 1 ? -1 : count - 1;
            rebuild();
        }).bounds(x + 176, ay, 16, 18).build());
        addRenderableWidget(Button.builder(countLabel(), b -> {
        }).bounds(x + 194, ay, 44, 18).build()).active = false;
        addRenderableWidget(Button.builder(Component.literal("+"), b -> {
            count = count < 0 ? 1 : count + 1;
            rebuild();
        }).bounds(x + 240, ay, 16, 18).build());
        Button place = Button.builder(Placement.values()[placement].displayName(), b -> {
            placement = (placement + 1) % Placement.values().length;
            rebuild();
        }).bounds(x + 260, ay, 100, 18).build();
        place.active = current().type() != BuildingType.UPGRADE;
        addRenderableWidget(place);
        addRenderableWidget(Button.builder(Component.translatable("screen.colonie.add_order"), b -> send(0, -1))
                .bounds(x + W / 2 - 150, ay + 22, 148, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.colonie.cancel_project"), b -> send(3, -1))
                .bounds(x + W / 2 + 2, ay + 22, 148, 18).build());
    }

    private void rebuild() {
        normalizeCount();
        clearWidgets();
        init();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int x = left(), y = top();
        int h = ordersTop() - y + data.orders().size() * ROW + 56;
        g.fill(x - 8, y - 6, x + W + 8, y + h, 0xD0201810);
        g.renderOutline(x - 8, y - 6, W + 16, h + 6, 0xFFB08850);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = left(), y = top();
        g.drawString(font, title, x, y, 0xFFC040);
        int ly = y + 14;
        for (Component c : data.status()) {
            g.drawString(font, c, x, ly, 0xFFFFFF);
            ly += 10;
        }
        int oy = ordersTop();
        if (data.orders().isEmpty()) g.drawString(font, Component.translatable("build.colonie.no_orders"), x, oy + 5, 0xAAAAAA);
        for (int i = 0; i < data.orders().size(); i++) {
            g.drawString(font, font.substrByWidth(data.orders().get(i), W - 50).getString(), x, oy + i * ROW + 5, 0xFFFFFF);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
