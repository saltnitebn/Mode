package fr.colonie.client;

import fr.colonie.colony.JobType;
import fr.colonie.construction.BuildingType;
import fr.colonie.construction.Placement;
import fr.colonie.core.network.BuildOrderEditPayload;
import fr.colonie.core.network.BuildOrdersPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Ordres du bâtisseur : ce qu'il construit (en haut), la liste des ordres (monter, retirer), et une ligne
 * pour en ajouter un : genre de bâtiment, nombre, mode de placement.
 */
public class BuildOrdersScreen extends ColonieScreen {
    private static final int ROW = 18;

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
    private int scroll;

    private int w, h, x0, y0, ix, iw, statusTop, statusH, listTop, listH, addTop, visibleRows;

    public BuildOrdersScreen(BuildOrdersPayload data) {
        super(Component.translatable("screen.colonie.build_orders"));
        this.data = data;
    }

    static ItemStack icon(BuildingType t, JobType job) {
        return switch (t) {
            case HOUSE -> new ItemStack(Items.OAK_DOOR);
            case REFUGE -> new ItemStack(Items.RED_BED);
            case MANOR -> new ItemStack(Items.RED_BANNER);
            case WORKSHOP -> AbilityIcons.ofJob(job);
            case FARM -> new ItemStack(Items.WHEAT);
            case WELL -> new ItemStack(Items.WATER_BUCKET);
            case CEMETERY -> new ItemStack(Items.SKELETON_SKULL);
            case CHURCH -> new ItemStack(Items.BELL);
            case TAVERN -> new ItemStack(Items.BARREL);
            case STALL -> new ItemStack(Items.EMERALD);
            case BARRACKS -> new ItemStack(Items.SHIELD);
            case UPGRADE -> new ItemStack(Items.EXPERIENCE_BOTTLE);
            case FORGE -> new ItemStack(Items.ANVIL);
            case WALLS -> new ItemStack(Items.STONE_BRICK_WALL);
            case WATCHTOWER -> new ItemStack(Items.CROSSBOW);
            case CATHEDRAL -> new ItemStack(Items.BELL);
            case PORT -> new ItemStack(Items.OAK_BOAT);
        };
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
        fr.colonie.core.network.ColonieNetwork.toServer(new BuildOrderEditPayload(data.entityId(), op, index,
                BuildOrderEditPayload.spec(c.type().id, c.job() == null ? "" : c.job().id(), Placement.values()[placement].id), count));
    }

    @Override
    protected void init() {
        normalizeCount();
        w = Math.min(width - 12, 410);
        h = Math.min(height - 10, 234);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        ix = x0 + 12;
        iw = w - 24;
        statusTop = y0 + 33;
        statusH = Math.max(1, data.status().size()) * 10 + 8;
        listTop = statusTop + statusH + 15;
        addTop = y0 + h - 12 - 43;
        listH = Math.max(ROW + 6, addTop - 14 - listTop);
        visibleRows = Math.max(1, (listH - 6) / ROW);
        scroll = Math.max(0, Math.min(scroll, data.orders().size() - visibleRows));

        for (int i = 0; i < visibleRows && i + scroll < data.orders().size(); i++) {
            final int idx = i + scroll;
            int ry = listTop + 3 + i * ROW;
            if (idx > 0) addRenderableWidget(ColonieButton.wood(ix + iw - 36, ry, 16, 15, Component.empty(), b -> send(2, idx))
                    .icon(ColonieGui.ICON_ARROW_UP));
            addRenderableWidget(ColonieButton.wood(ix + iw - 19, ry, 16, 15, Component.empty(), b -> send(1, idx))
                    .icon(ColonieGui.ICON_CROSS));
        }

        // ligne « nouvel ordre »
        int ay = addTop + 1;
        int x = ix;
        addRenderableWidget(ColonieButton.wood(x, ay, 16, 18, Component.literal("◀"), b -> {
            choice--;
            rebuild();
        }));
        x += 17;
        int typeW = Math.max(110, iw - 17 - 17 - 16 - 46 - 16 - 104 - 6);
        Choice cur = current();
        addRenderableWidget(ColonieButton.wood(x, ay, typeW, 18, cur.type().displayName(cur.job()), b -> {
            choice++;
            rebuild();
        }).item(icon(cur.type(), cur.job())).left());
        x += typeW + 1;
        addRenderableWidget(ColonieButton.wood(x, ay, 16, 18, Component.literal("▶"), b -> {
            choice++;
            rebuild();
        }));
        x += 19;
        addRenderableWidget(ColonieButton.wood(x, ay, 16, 18, Component.literal("−"), b -> {
            count = current().type() == BuildingType.HOUSE && count == 1 ? -1 : count - 1;
            rebuild();
        }));
        x += 17;
        ColonieButton countBtn = addRenderableWidget(ColonieButton.wood(x, ay, 44, 18, countLabel(), b -> {})
                .kind(ColonieButton.Kind.TAB_SELECTED));
        countBtn.active = false;
        x += 45;
        addRenderableWidget(ColonieButton.wood(x, ay, 16, 18, Component.literal("+"), b -> {
            count = count < 0 ? 1 : count + 1;
            rebuild();
        }));
        x += 19;
        ColonieButton place = addRenderableWidget(ColonieButton.wood(x, ay, ix + iw - x, 18, Placement.values()[placement].displayName(), b -> {
            placement = (placement + 1) % Placement.values().length;
            rebuild();
        }));
        place.active = current().type() != BuildingType.UPGRADE;

        int half = (iw - 4) / 2;
        addRenderableWidget(ColonieButton.wood(ix, ay + 22, half, 18, Component.translatable("screen.colonie.add_order"), b -> send(0, -1))
                .icon(ColonieGui.ICON_CHECK));
        addRenderableWidget(ColonieButton.wood(ix + half + 4, ay + 22, iw - half - 4, 18,
                Component.translatable("screen.colonie.cancel_project"), b -> send(3, -1)).icon(ColonieGui.ICON_CROSS));
    }

    private void rebuild() {
        normalizeCount();
        rebuildWidgets();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        ColonieGui.inset(g, ix, statusTop, iw, statusH);
        ColonieGui.inset(g, ix, listTop, iw, listH);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, title, width / 2, y0 - 6, 190);

        g.drawString(font, Component.translatable("screen.colonie.orders.current"), ix, statusTop - 11, ColonieGui.INK_TITLE, false);
        int ly = statusTop + 5;
        for (Component c : data.status()) {
            ColonieGui.ink(g, font, ColonieGui.ellipsize(font, ColonieGui.ink(c), iw - 12), ix + 6, ly, ColonieGui.INK);
            ly += 10;
        }

        g.drawString(font, Component.translatable("screen.colonie.orders.list"), ix, listTop - 11, ColonieGui.INK_TITLE, false);
        if (data.orders().size() > visibleRows) {
            String more = (scroll + 1) + "–" + Math.min(data.orders().size(), scroll + visibleRows) + " / " + data.orders().size();
            g.drawString(font, more, ix + iw - font.width(more), listTop - 11, ColonieGui.INK_FAINT, false);
        }
        if (data.orders().isEmpty()) {
            ColonieGui.ink(g, font, Component.translatable("build.colonie.no_orders"), ix + 6, listTop + 7, ColonieGui.INK_SOFT);
        }
        for (int i = 0; i < visibleRows && i + scroll < data.orders().size(); i++) {
            int ry = listTop + 3 + i * ROW;
            if (i % 2 == 1) g.fill(ix + 2, ry - 1, ix + iw - 2, ry + ROW - 2, ColonieTheme.ROW_SHADE);
            Component line = ColonieGui.ink(data.orders().get(i + scroll));
            List<FormattedCharSequence> one = font.split(line, iw - 50);
            if (!one.isEmpty()) ColonieGui.ink(g, font, one.get(0), ix + 6, ry + 4, ColonieGui.INK);
        }

        g.drawString(font, Component.translatable("screen.colonie.orders.new"), ix, addTop - 11, ColonieGui.INK_TITLE, false);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double dx, double dy) {
        int before = scroll;
        scroll = Math.max(0, Math.min(Math.max(0, data.orders().size() - visibleRows), scroll - (int) Math.signum(dy)));
        if (before != scroll) rebuildWidgets();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
