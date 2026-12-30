package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.TradeActionPayload;
import fr.colonie.core.network.TradeScreenPayload;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.player.Justice;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Le commerce au comptoir : un clic sur la balance (ou sur le coffre et le panneau de l'échoppe) ouvre l'écran
 * d'échange. Le marchand peut être en tournée : on paie dans sa bourse, on prend dans son coffre. Les prix et les
 * échanges eux-mêmes sont dans {@link Commerce}.
 */
public final class TradeMenu {
    private TradeMenu() {}

    private static final double REACH = 8;

    /** Clic sur la balance : l'écran d'échange, ou pourquoi l'échoppe est fermée. */
    public static void open(ServerPlayer p, BlockPos scale) {
        ServerLevel sl = p.serverLevel();
        BlockPos stall = Shops.stallOf(sl, scale);
        if (stall == null) {
            p.displayClientMessage(Component.translatable("msg.colonie.shop.no_counter"), false);
            return;
        }
        if (Shops.keeper(sl, stall) != null) {
            send(p, stall, Component.empty());
            return;
        }
        Component why = Shops.check(sl, stall);
        p.sendSystemMessage((why != null ? why : Component.translatable("msg.colonie.shop.closed")).copy().withStyle(ChatFormatting.YELLOW));
    }

    /** Envoie (ou met à jour) l'écran d'échange de ce comptoir. */
    public static void send(ServerPlayer p, BlockPos stall, Component notice) {
        ServerLevel sl = p.serverLevel();
        NpcRecord r = Shops.keeper(sl, stall);
        Container c = r == null ? null : WorkSite.container(sl, stall);
        if (c == null) return;
        if (Reputation.refuses(p, r)) {
            p.sendSystemMessage(Reputation.refusal(r));
            return;
        }
        fr.colonie.player.Tutorial.shopOpened(p);
        List<TradeScreenPayload.Line> buys = new ArrayList<>(), sells = new ArrayList<>();
        for (Trades.Ware w : Trades.wares(sl, r, c)) {
            if (buys.size() >= TradeScreenPayload.MAX_LINES) break;
            int unit = Commerce.buyPrice(p, r, r.hall(), w.sample());
            int many = Math.min(w.count(), Math.min(8, w.sample().getMaxStackSize()));
            buys.add(new TradeScreenPayload.Line(w.sample(), w.count(), BuiltInRegistries.ITEM.getKey(w.sample().getItem()).toString(),
                    many > 1 ? 1 : 0, unit, many, (long) unit * many));
        }
        var items = p.getInventory().items;
        for (int slot = 0; slot < items.size() && sells.size() < TradeScreenPayload.MAX_LINES; slot++) {
            ItemStack s = items.get(slot);
            if (s.isEmpty() || NpcInteractions.moneyValue(s) > 0 || Justice.isStolen(s) || !Trades.deals(sl, r, s)) continue;
            boolean seen = false;
            for (int k = 0; k < slot && !seen; k++) seen = ItemStack.isSameItemSameComponents(items.get(k), s);
            if (seen) continue;
            int have = Commerce.carried(p, s);
            double unit = Commerce.sellPrice(p, r, r.hall(), s);
            if (Math.floor(unit * have) < 1) continue; // une poignée de graines ne vaut pas une pièce
            // le petit lot : assez pour toucher au moins une pièce entière
            int few = Math.max(1, (int) Math.ceil(1 / unit - 1e-9));
            sells.add(new TradeScreenPayload.Line(s.copyWithCount(1), have, String.valueOf(slot),
                    few < have ? few : 0, (long) Math.floor(unit * few), have, (long) Math.floor(unit * have)));
        }
        Component status = Component.translatable("trade.colonie.status", Commerce.wallet(p), r.firstName(), r.coins(),
                (int) Math.round(Commerce.discount(p, r) * 100));
        ColonieNetwork.toPlayer(p, new TradeScreenPayload(stall, title(sl, r), status, notice, buys, sells));
    }

    private static Component title(ServerLevel sl, NpcRecord r) {
        ColonyData.Colony c = r.hall() == null ? null : ColonyData.get(sl).colony(r.hall());
        Component name = Trades.title(r).copy().append(" · ").append(r.firstName());
        return c == null ? name : name.copy().append(" · ").append(ColonyData.displayName(c));
    }

    /** Un bouton de l'écran : l'échange se fait, puis l'écran se met à jour. */
    public static void handle(ServerPlayer p, TradeActionPayload a) {
        ServerLevel sl = p.serverLevel();
        BlockPos stall = a.stall();
        if (!sl.isLoaded(stall) || stall.distToCenterSqr(p.position()) > REACH * REACH || a.count() < 1 || p.isSpectator()) return;
        NpcRecord r = Shops.keeper(sl, stall);
        Container c = r == null ? null : WorkSite.container(sl, stall);
        if (c == null) {
            p.sendSystemMessage(Component.translatable("msg.colonie.shop.closed").withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (Reputation.refuses(p, r)) {
            p.sendSystemMessage(Reputation.refusal(r));
            return;
        }
        Component notice = a.buy() ? buy(p, r, c, a) : sell(p, r, c, a);
        send(p, stall, notice == null ? Component.empty() : notice);
    }

    @Nullable
    private static Component buy(ServerPlayer p, NpcRecord r, Container c, TradeActionPayload a) {
        ResourceLocation id = ResourceLocation.tryParse(a.arg());
        return id == null || !BuiltInRegistries.ITEM.containsKey(id) ? null
                : Commerce.buy(p, r, c, BuiltInRegistries.ITEM.get(id), a.count());
    }

    @Nullable
    private static Component sell(ServerPlayer p, NpcRecord r, Container c, TradeActionPayload a) {
        int slot;
        try {
            slot = Integer.parseInt(a.arg());
        } catch (NumberFormatException e) {
            return null;
        }
        var items = p.getInventory().items;
        return slot < 0 || slot >= items.size() || items.get(slot).isEmpty() ? null
                : Commerce.sell(p, r, c, items.get(slot).copyWithCount(1), a.count());
    }
}
