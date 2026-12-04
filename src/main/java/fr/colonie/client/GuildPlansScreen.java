package fr.colonie.client;

import fr.colonie.colony.JobType;
import fr.colonie.construction.BuildingType;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.GuildActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;

/**
 * La « Table des plans » de la Guilde des bâtisseurs (clic droit sur la hutte du bâtisseur) et le « Tableau des
 * requêtes » (Maj + clic droit sur l'hôtel de ville). À gauche, le catalogue ; à droite, le bâtiment choisi :
 * aperçu (taille, nombre de blocs), prix, matériaux, durée, effet en jeu, rang requis, et le bouton « Commander »
 * (grisé si le trésor ne suffit pas ou si le rang est trop bas). En bas : la file des commandes de la ville.
 */
public class GuildPlansScreen extends ColonieScreen {
    private static final int ROW = 18;

    private final CompoundTag data;
    private String tab;
    private static int selected = 0;
    private static int level = 1;
    private int scroll;
    private int w, h, x0, y0, ix, listW, listTop, listH, visibleRows, dx, dw, queueTop;

    public GuildPlansScreen(CompoundTag data) {
        super(Component.translatable("screen.colonie.guild_plans"));
        this.data = data;
        this.tab = data.getString("tab").isEmpty() ? "plans" : data.getString("tab");
    }

    private ListTag entries() {
        return data.getList("entries", Tag.TAG_COMPOUND);
    }

    private ListTag orders() {
        return data.getList("orders", Tag.TAG_COMPOUND);
    }

    private ListTag requests() {
        return data.getList("requests", Tag.TAG_COMPOUND);
    }

    @Nullable
    private static BuildingType type(CompoundTag t) {
        return BuildingType.byId(t.getString("type"));
    }

    @Nullable
    private static JobType job(CompoundTag t) {
        return t.contains("job") ? JobType.byName(t.getString("job")) : null;
    }

    private static Component name(CompoundTag t) {
        BuildingType bt = type(t);
        return bt == null ? Component.literal("?") : bt.displayName(job(t));
    }

    private static ItemStack icon(CompoundTag t) {
        BuildingType bt = type(t);
        return bt == null ? ItemStack.EMPTY : BuildOrdersScreen.icon(bt, job(t));
    }

    @Nullable
    private CompoundTag levelData(CompoundTag entry, int lvl) {
        for (Tag raw : entry.getList("levels", Tag.TAG_COMPOUND)) {
            CompoundTag lt = (CompoundTag) raw;
            if (lt.getInt("level") == lvl) return lt;
        }
        return null;
    }

    private void send(CompoundTag t) {
        t.putLong("hall", data.getLong("hall"));
        t.putString("tab", tab);
        ColonieNetwork.toServer(new GuildActionPayload(t));
    }

    @Override
    protected void init() {
        w = Math.min(width - 12, 440);
        h = Math.min(height - 10, 250);
        x0 = (width - w) / 2;
        y0 = (height - h) / 2 + 3;
        ix = x0 + 12;
        listW = 150;
        listTop = y0 + 48;
        queueTop = y0 + h - 12 - 3 * 14 - 6;
        listH = queueTop - 16 - listTop;
        visibleRows = Math.max(1, (listH - 6) / ROW);
        dx = ix + listW + 8;
        dw = x0 + w - 12 - dx;
        selected = Math.max(0, Math.min(selected, entries().size() - 1));

        // onglets
        addRenderableWidget(ColonieButton.tab(ix, y0 + 22, 110, 16, Component.translatable("screen.colonie.guild.tab.plans"),
                tab.equals("plans"), b -> {
                    tab = "plans";
                    rebuildWidgets();
                }));
        addRenderableWidget(ColonieButton.tab(ix + 112, y0 + 22, 130, 16, Component.translatable("screen.colonie.guild.tab.requests",
                requests().size()), tab.equals("requests"), b -> {
                    tab = "requests";
                    rebuildWidgets();
                }));

        if (tab.equals("requests")) initRequests();
        else initPlans();

        // la file des commandes : annuler, refaire un parchemin perdu
        boolean mine = data.getBoolean("mine");
        ListTag ord = orders();
        for (int i = 0; i < ord.size() && i < 3; i++) {
            CompoundTag o = ord.getCompound(i);
            int id = o.getInt("id");
            int ry = queueTop + 2 + i * 14;
            if (!mine) continue;
            addRenderableWidget(ColonieButton.wood(x0 + w - 12 - 16, ry, 16, 13, Component.empty(), b -> {
                CompoundTag t = new CompoundTag();
                t.putString("op", "cancel");
                t.putInt("id", id);
                send(t);
            }).icon(ColonieGui.ICON_CROSS).tip(Component.translatable("screen.colonie.guild.cancel")));
            if (o.getString("status").equals("paid") && !o.getBoolean("placed")) {
                addRenderableWidget(ColonieButton.wood(x0 + w - 12 - 34, ry, 16, 13, Component.empty(), b -> {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "scroll");
                    t.putInt("id", id);
                    send(t);
                }).icon(ColonieGui.ICON_SCROLL).tip(Component.translatable("screen.colonie.guild.scroll")));
            }
        }
    }

    private void initPlans() {
        ListTag ent = entries();
        scroll = Math.max(0, Math.min(scroll, ent.size() - visibleRows));
        for (int i = 0; i < visibleRows && i + scroll < ent.size(); i++) {
            final int idx = i + scroll;
            CompoundTag e = ent.getCompound(idx);
            int ry = listTop + 3 + i * ROW;
            addRenderableWidget(ColonieButton.wood(ix + 2, ry, listW - 4, ROW - 1,
                    ColonieGui.ellipsize(font, name(e), listW - 30), b -> {
                        selected = idx;
                        rebuildWidgets();
                    }).item(icon(e)).left().kind(idx == selected ? ColonieButton.Kind.TAB_SELECTED : ColonieButton.Kind.WOOD));
        }
        if (ent.isEmpty()) return;
        CompoundTag e = ent.getCompound(selected);
        // niveaux 1 à 3
        for (int lvl = 1; lvl <= 3; lvl++) {
            final int l = lvl;
            addRenderableWidget(ColonieButton.tab(dx + (lvl - 1) * 40, y0 + 46, 38, 15,
                    Component.translatable("screen.colonie.guild.level_short", lvl), level == lvl, b -> {
                        level = l;
                        rebuildWidgets();
                    }));
        }
        CompoundTag lt = levelData(e, level);
        ColonieButton order = addRenderableWidget(ColonieButton.wood(dx, queueTop - 16 - 20, dw, 18,
                Component.translatable("screen.colonie.guild.order"), b -> {
                    CompoundTag t = new CompoundTag();
                    t.putString("op", "order");
                    t.putString("type", e.getString("type"));
                    if (e.contains("job")) t.putString("job", e.getString("job"));
                    t.putInt("level", level);
                    send(t);
                }).icon(ColonieGui.ICON_CHECK));
        order.active = lt != null && !lt.contains("why");
        if (lt != null && lt.contains("why")) order.tip(Component.translatable(lt.getString("why")));
    }

    private void initRequests() {
        ListTag req = requests();
        for (int i = 0; i < req.size() && i < visibleRows / 2 + 1; i++) {
            CompoundTag r = req.getCompound(i);
            int id = r.getInt("id");
            int ry = listTop + 3 + i * (ROW * 2);
            ColonieButton yes = addRenderableWidget(ColonieButton.wood(x0 + w - 12 - 120, ry + 2, 58, 15,
                    Component.translatable("screen.colonie.guild.accept"), b -> {
                        CompoundTag t = new CompoundTag();
                        t.putString("op", "accept");
                        t.putInt("id", id);
                        send(t);
                    }).icon(ColonieGui.ICON_CHECK));
            yes.active = !r.contains("why");
            if (r.contains("why")) yes.tip(Component.translatable(r.getString("why")));
            addRenderableWidget(ColonieButton.wood(x0 + w - 12 - 60, ry + 2, 58, 15,
                    Component.translatable("screen.colonie.guild.refuse"), b -> {
                        CompoundTag t = new CompoundTag();
                        t.putString("op", "refuse");
                        t.putInt("id", id);
                        send(t);
                    }).icon(ColonieGui.ICON_CROSS)).active = data.getBoolean("mine");
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        ColonieGui.panel(g, x0, y0, w, h);
        if (tab.equals("plans")) {
            ColonieGui.inset(g, ix, listTop, listW, listH);
            ColonieGui.inset(g, dx - 2, listTop + 16, dw + 2, queueTop - 16 - 24 - listTop - 16);
        } else {
            ColonieGui.inset(g, ix, listTop, w - 24, listH);
        }
        ColonieGui.inset(g, ix, queueTop, w - 24, 3 * 14 + 4);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ColonieGui.ribbon(g, font, Component.translatable("screen.colonie.guild_plans.of", data.getString("town")), width / 2, y0 - 6, 220);
        // trésor, rang, bâtisseurs
        Component head = Component.translatable("screen.colonie.guild.head", data.getLong("treasury"),
                fr.colonie.construction.Guild.Rank.values()[Math.min(2, data.getInt("rank"))].displayName(), data.getInt("builders"));
        ColonieGui.ink(g, font, head, x0 + w - 12 - font.width(head), y0 + 26, ColonieGui.INK_SOFT);

        if (tab.equals("plans")) renderPlans(g);
        else renderRequests(g);

        // la file
        g.drawString(font, Component.translatable("screen.colonie.guild.queue", data.getInt("queue")), ix, queueTop - 11, ColonieGui.INK_TITLE, false);
        ListTag ord = orders();
        if (ord.isEmpty()) ColonieGui.ink(g, font, Component.translatable("screen.colonie.guild.queue_empty"), ix + 6, queueTop + 5, ColonieGui.INK_SOFT);
        for (int i = 0; i < ord.size() && i < 3; i++) {
            CompoundTag o = ord.getCompound(i);
            Component st = Component.translatable("guild.colonie.status." + o.getString("status"));
            Component line = Component.translatable("screen.colonie.guild.queue_line", i + 1,
                    Component.translatable("guild.colonie.order_name", name(o), o.getInt("level")), st, o.getInt("progress"),
                    Component.translatable("guild.colonie.payer." + o.getString("sponsor"), o.getString("sponsorName")));
            if (o.getBoolean("paused") && !o.getString("missing").isEmpty()) {
                line = line.copy().append(Component.translatable("screen.colonie.guild.missing", o.getString("missing")));
            } else if (o.getString("status").equals("paid") && !o.getBoolean("placed")) {
                line = line.copy().append(Component.translatable("screen.colonie.guild.to_place"));
            }
            ColonieGui.ink(g, font, ColonieGui.ellipsize(font, line, w - 24 - 50), ix + 6, queueTop + 5 + i * 14, ColonieGui.INK);
        }
    }

    private void renderPlans(GuiGraphics g) {
        ListTag ent = entries();
        if (ent.isEmpty()) return;
        CompoundTag e = ent.getCompound(selected);
        // le rang requis
        Component rank = fr.colonie.construction.Guild.Rank.values()[Math.min(2, e.getInt("rank"))].displayName();
        ColonieGui.ink(g, font, Component.translatable("screen.colonie.guild.rank_needed", rank), dx + 124, y0 + 50, ColonieGui.INK_SOFT);
        CompoundTag lt = levelData(e, level);
        int y = listTop + 22;
        int tx = dx + 4;
        // aperçu : l'icône et l'emprise
        g.renderItem(icon(e), tx, y);
        ColonieGui.ink(g, font, Component.translatable("guild.colonie.order_name", name(e), level), tx + 20, y, ColonieGui.INK_TITLE);
        if (lt == null) return;
        ColonieGui.ink(g, font, Component.translatable("screen.colonie.guild.preview", lt.getInt("w"), lt.getInt("d"), lt.getInt("h"),
                lt.getInt("blocks")), tx + 20, y + 10, ColonieGui.INK_SOFT);
        y += 24;
        int secs = lt.getInt("seconds");
        ColonieGui.ink(g, font, Component.translatable("screen.colonie.guild.cost", lt.getLong("cost"), secs / 60, secs % 60,
                String.format(java.util.Locale.ROOT, "%.1f", secs * 20 / 11000.0)), tx, y, ColonieGui.INK);
        y += 11;
        // l'effet en jeu
        BuildingType bt = type(e);
        Component effect = Component.translatable("guild.colonie.effect." + (bt == null ? "house" : bt.id))
                .append(Component.translatable("guild.colonie.effect.level" + level));
        for (FormattedCharSequence line : ColonieGui.wrap(font, effect, dw - 10)) {
            if (y > queueTop - 16 - 24 - 40) break;
            ColonieGui.ink(g, font, line, tx, y, ColonieGui.INK_SOFT);
            y += 10;
        }
        y += 3;
        // les matériaux
        ColonieGui.ink(g, font, Component.translatable("screen.colonie.guild.materials"), tx, y, ColonieGui.INK_TITLE);
        y += 10;
        int mx = tx;
        for (Tag raw : lt.getList("mats", Tag.TAG_COMPOUND)) {
            CompoundTag m = (CompoundTag) raw;
            ResourceLocation id = ResourceLocation.tryParse(m.getString("item"));
            Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
            if (item == null) continue;
            if (mx + 40 > dx + dw) {
                mx = tx;
                y += 18;
            }
            if (y > queueTop - 16 - 24 - 18) break;
            g.renderItem(new ItemStack(item), mx, y);
            g.drawString(font, "×" + m.getInt("n"), mx + 17, y + 5, ColonieGui.INK, false);
            mx += 40;
        }
        if (lt.contains("why")) {
            ColonieGui.ink(g, font, ColonieGui.ellipsize(font, Component.translatable(lt.getString("why")), dw - 4), dx,
                    queueTop - 16 - 30, 0xA03020);
        }
    }

    private void renderRequests(GuiGraphics g) {
        ListTag req = requests();
        if (req.isEmpty()) {
            ColonieGui.ink(g, font, Component.translatable("screen.colonie.guild.no_requests"), ix + 6, listTop + 7, ColonieGui.INK_SOFT);
            return;
        }
        for (int i = 0; i < req.size() && i < visibleRows / 2 + 1; i++) {
            CompoundTag r = req.getCompound(i);
            int ry = listTop + 3 + i * (ROW * 2);
            g.renderItem(icon(r), ix + 4, ry + 2);
            Component what = Component.translatable("screen.colonie.guild.request_line", r.getString("name"),
                    Component.translatable("guild.colonie.order_name", name(r), r.getInt("level")), r.getLong("cost"));
            ColonieGui.ink(g, font, ColonieGui.ellipsize(font, what, w - 24 - 150), ix + 24, ry + 3, ColonieGui.INK);
            ColonieGui.ink(g, font, ColonieGui.ellipsize(font, Component.translatable("guild.colonie.reason." + r.getString("reason")),
                    w - 24 - 150), ix + 24, ry + 14, ColonieGui.INK_SOFT);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double sx, double sy) {
        if (!tab.equals("plans")) return true;
        int before = scroll;
        scroll = Math.max(0, Math.min(Math.max(0, entries().size() - visibleRows), scroll - (int) Math.signum(sy)));
        if (before != scroll) rebuildWidgets();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
