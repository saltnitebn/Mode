package fr.colonie.colony;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.build.Blueprint;
import fr.colonie.construction.BuildOrder;
import fr.colonie.construction.ConstructionService;
import fr.colonie.construction.Guild;
import fr.colonie.construction.Project;
import fr.colonie.construction.Repairs;
import fr.colonie.core.Reg;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.HallActionPayload;
import fr.colonie.core.network.HallScreenPayload;
import fr.colonie.core.network.HallScreenPayload.Action;
import fr.colonie.core.network.HallScreenPayload.Row;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.social.Ambitions;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Le menu de l'hôtel de ville (clic droit) : toutes les requêtes des habitants au même endroit, au lieu du chat.
 * <ul>
 *   <li>les matériaux qui manquent au chantier et aux réparations, les outils que personne n'a pu fournir : un bouton
 *   prend dans l'inventaire du joueur ce qu'il faut et le range au grenier, où l'habitant vient se servir ;</li>
 *   <li>les bâtiments demandés (Guilde des bâtisseurs) : accepter ou refuser ;</li>
 *   <li>ce qui bloque un ordre de construction ou un rêve ;</li>
 *   <li>pour un camp : ce qu'il manque pour fonder la colonie.</li>
 * </ul>
 * Rien n'est gardé ici : la liste est relue dans l'état de la ville à chaque ouverture.
 */
public final class HallMenu {
    private HallMenu() {}

    /** Entre deux rappels « nouvelle requête » (au-dessus de la barre d'objets), par ville. */
    private static final long PING_TICKS = 1200;
    private static final Map<BlockPos, Long> PINGED = new HashMap<>();

    /** Un objet attendu au grenier : pour qui, pourquoi, combien il en faut et combien y sont déjà. */
    private record Supply(String key, Item item, Predicate<ItemStack> accepts, int needed, int stored, Component title, Component why,
                          Component waiting) {
        int remaining() {
            return Math.max(0, needed - stored);
        }
    }

    // ================================================================ les requêtes

    private static List<Supply> supplies(ServerLevel level, ColonyData.Colony c) {
        List<Supply> out = new ArrayList<>();
        Container granary = WorkSite.container(level, c.hall);
        Component builder = builderName(level, c);
        Project p = c.project;
        if (p != null && p.stuck(level.getGameTime())) { // pas ce qu'il est encore en train de chercher ou de fabriquer
            out.add(supply(granary, "site", p.missing, ConstructionService.accepts(p.missing), p.missingCount, builder,
                    material(p.missing, Component.translatable("hall.colonie.why.site", p.type.displayName(p.job)))));
        }
        Repairs.Town t = Repairs.get(level).town(c.hall);
        if (t != null && t.missing != null) {
            out.add(supply(granary, "repair", t.missing, ConstructionService.accepts(t.missing), t.missingCount, builder,
                    material(t.missing, Component.translatable("hall.colonie.why.repair"))));
        }
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (ColonyData.Request r : c.requests) {
            NpcRecord who = reg.find(r.requester());
            if (who == null || who.status() != NpcRecord.Status.VIVANT) continue;
            Item item = r.item();
            out.add(supply(granary, "tool/" + r.requester(), item, s -> s.is(item), 1, Component.literal(who.fullName()),
                    who.job() == null ? Component.translatable("hall.colonie.why.tool")
                            : Component.translatable("hall.colonie.why.tool_job", who.job().displayName())));
        }
        if (p != null && p.fencesMissing > 0) {
            out.add(supply(granary, "fence", Items.OAK_FENCE, ConstructionService.accepts(Items.OAK_FENCE), p.fencesMissing, builder,
                    Component.translatable("hall.colonie.why.fence")));
        }
        return out;
    }

    /** Précise quand un autre bois ou une autre couleur fait aussi l'affaire (voir {@link ConstructionService#accepts}). */
    private static Component material(Item item, MutableComponent why) {
        return ConstructionService.alternatives(item).size() > 1 ? why.append(Component.translatable("hall.colonie.any_kind")) : why;
    }

    private static Supply supply(Container granary, String kind, Item item, Predicate<ItemStack> accepts, int needed, Component who, Component why) {
        int n = Math.max(1, needed);
        int stored = granary == null ? 0 : Economy.count(granary, accepts);
        return new Supply(kind + "|" + BuiltInRegistries.ITEM.getKey(item), item, accepts, n, stored,
                Component.translatable("hall.colonie.needs", who, Math.max(1, n - stored), item.getDescription()), why,
                Component.translatable("hall.colonie.stored", who));
    }

    private static Component builderName(ServerLevel level, ColonyData.Colony c) {
        for (NpcRecord r : WorkSite.members(level, c.hall)) if (r.job() == JobType.BUILDER) return Component.literal(r.fullName());
        return JobType.BUILDER.displayName();
    }

    private static List<Row> rows(ServerPlayer sp, ColonyData.Colony c) {
        ServerLevel level = sp.serverLevel();
        boolean lord = c.isLord(sp.getUUID());
        List<Row> rows = new ArrayList<>();
        List<Row> settled = new ArrayList<>();
        if (!c.founded) founding(level, c, rows);
        // un chantier ou des dégâts, mais plus personne pour s'en occuper
        if (c.founded && !Repairs.hasBuilder(level, c.hall) && (c.project != null || Guild.next(c) != null || !Repairs.get(level).pending(c.hall).isEmpty())) {
            rows.add(new Row(JobType.BUILDER.icon(), Component.translatable("hall.colonie.no_builder"),
                    Component.translatable("hall.colonie.no_builder.why"), false, List.of()));
        }
        // ce qui manque et qu'on peut apporter
        for (Supply s : supplies(level, c)) {
            if (s.remaining() == 0) {
                settled.add(new Row(new ItemStack(s.item), s.title, s.waiting, true, List.of()));
                continue;
            }
            int give = Math.min(s.remaining(), carried(sp, s.accepts));
            rows.add(new Row(new ItemStack(s.item), s.title, s.why, false, List.of(new Action("give", s.key,
                    give > 0 ? Component.translatable("hall.colonie.give", give) : Component.translatable("hall.colonie.give_none"),
                    Component.translatable(give > 0 ? "hall.colonie.give.tip" : "hall.colonie.give_none.tip"), give > 0))));
        }
        // les bâtiments demandés
        for (Guild.Request r : c.guildRequests) {
            if (!Guild.stillAsks(level, r)) continue;
            Blueprint bp = ConstructionService.blueprint(level, c, r.type, r.job, Guild.seedFor(c, r.type, r.job), r.level);
            long cost = bp == null ? 0 : Guild.cost(bp, r.level);
            String why = !lord ? "guild.colonie.refuse.not_yours" : bp == null ? "guild.colonie.refuse.unknown"
                    : Guild.refusal(level, c, r.type, r.job, r.level, cost);
            String id = String.valueOf(r.id);
            rows.add(new Row(r.type.icon(r.job), Component.translatable("hall.colonie.building", r.requesterName,
                    r.level > 1 ? Component.translatable("guild.colonie.order_name", r.type.displayName(r.job), r.level) : r.type.displayName(r.job)),
                    Component.translatable("hall.colonie.building.why", Component.translatable("guild.colonie.reason." + r.reason), cost), false,
                    List.of(new Action("accept", id, Component.translatable("screen.colonie.guild.accept"),
                                    why == null ? Component.translatable("hall.colonie.accept.tip", cost) : Component.translatable(why), why == null),
                            new Action("refuse", id, Component.translatable("screen.colonie.guild.refuse"),
                                    Component.translatable(lord ? "hall.colonie.refuse.tip" : "guild.colonie.refuse.not_yours"), lord))));
        }
        // les fermiers qui demandent un prêt
        rows.addAll(fr.colonie.social.Bank.asks(sp, c));
        // ce qui bloque le bâtisseur
        long day = NpcInteractions.today(level);
        for (BuildOrder o : c.orders) {
            if (o.blockedUntil <= day || ConstructionService.done(level, c, o)) continue;
            rows.add(new Row(o.type.icon(o.job), Component.translatable("hall.colonie.no_room", builderName(level, c), o.type.displayName(o.job)),
                    Component.translatable("hall.colonie.no_room.why", o.placement.displayName()), false, List.of()));
        }
        // les rêves qui attendent le seigneur
        for (Ambitions.Plea p : Ambitions.pleas(level, c)) {
            rows.add(new Row(new ItemStack(p.icon()), Component.translatable("hall.colonie.dream", p.who().fullName(), p.what()), p.detail(), false, List.of()));
        }
        rows.addAll(settled);
        return rows.size() > HallScreenPayload.MAX_ROWS ? rows.subList(0, HallScreenPayload.MAX_ROWS) : rows;
    }

    /** Un camp : les conditions de fondation qui ne sont pas encore remplies. */
    private static void founding(ServerLevel level, ColonyData.Colony c, List<Row> rows) {
        Founding.Progress f = Founding.progress(level, c);
        if (f.members() < f.membersNeeded()) {
            rows.add(new Row(new ItemStack(Items.PLAYER_HEAD), Component.translatable("hall.colonie.camp.members", f.members(), f.membersNeeded()),
                    Component.translatable("hall.colonie.camp.members.why"), false, List.of()));
        }
        if (!f.builder()) {
            rows.add(new Row(new ItemStack(Reg.HUT_BUILDER_ITEM.get()), Component.translatable("hall.colonie.camp.builder"),
                    Component.translatable("hall.colonie.camp.builder.why"), false, List.of()));
        }
        if (f.provisions() < f.provisionsNeeded()) {
            rows.add(new Row(new ItemStack(Items.BREAD), Component.translatable("hall.colonie.camp.food", f.provisions(), f.provisionsNeeded()),
                    Component.translatable("hall.colonie.camp.food.why"), false, List.of()));
        }
    }

    // ================================================================ ouvrir

    public static void open(ServerPlayer sp, ColonyData.Colony c) {
        send(sp, c, Component.empty());
    }

    private static void send(ServerPlayer sp, ColonyData.Colony c, Component notice) {
        ServerLevel level = sp.serverLevel();
        if (!(level.getBlockEntity(c.hall) instanceof TownHallBlockEntity be)) return;
        List<Action> footer = new ArrayList<>();
        footer.add(new Action("granary", "", Component.translatable("hall.colonie.granary"), Component.translatable("hall.colonie.granary.tip"), true));
        if (c.founded) {
            footer.add(new Action("plans", "", Component.translatable("hall.colonie.plans"), Component.translatable("hall.colonie.plans.tip"), true));
        } else {
            boolean ready = Founding.progress(level, c).ready();
            footer.add(new Action("found", "", Component.translatable("hall.colonie.found"),
                    Component.translatable(ready ? "hall.colonie.found.tip" : "hall.colonie.found.not_yet"), ready));
        }
        List<Row> rows = rows(sp, c);
        int open = 0;
        for (Row r : rows) if (!r.settled()) open++;
        ColonieNetwork.toPlayer(sp, new HallScreenPayload(c.hall, Component.translatable("hall.colonie.title", ColonyData.displayName(c)),
                Component.translatable("hall.colonie.status", be.statusMessage(level), c.treasury), notice,
                Component.translatable(c.founded ? "hall.colonie.list" : "hall.colonie.list.camp", open), rows, footer));
    }

    // ================================================================ les boutons

    public static void handle(ServerPlayer sp, HallActionPayload a) {
        if (a.op().startsWith("bank_")) { // le guichet de la banque se sert du même écran
            fr.colonie.social.Bank.handle(sp, a);
            return;
        }
        ServerLevel level = sp.serverLevel();
        // à portée de main, comme pour le coffre
        if (!sp.canInteractWithBlock(a.hall(), 4.0) || !level.isLoaded(a.hall())) return;
        ColonyData.Colony c = ColonyData.get(level).colony(a.hall());
        if (c == null || c.npcOwned || !(level.getBlockEntity(a.hall()) instanceof TownHallBlockEntity be)) return;
        Component notice = Component.empty();
        switch (a.op()) {
            case "granary" -> {
                sp.openMenu(be);
                return;
            }
            case "plans" -> {
                if (c.founded) Guild.open(sp, c, "plans");
                return;
            }
            case "found" -> {
                if (!c.founded) Founding.tryFound(level, c, sp);
            }
            case "give" -> notice = give(sp, c, be, a.arg());
            case "lend", "lend_no" -> notice = fr.colonie.social.Bank.answer(sp, c, a.arg(), a.op().equals("lend"));
            case "accept", "refuse" -> {
                if (!c.isLord(sp.getUUID())) return;
                int id;
                try {
                    id = Integer.parseInt(a.arg());
                } catch (NumberFormatException e) {
                    return;
                }
                if (a.op().equals("accept")) Guild.accept(sp, c, id);
                else Guild.refuse(sp, c, id);
            }
            default -> {
                return;
            }
        }
        send(sp, c, notice);
    }

    /** Range au grenier ce que le joueur porte et que la requête demande (pas plus), et dit ce qui a été rangé. */
    private static Component give(ServerPlayer sp, ColonyData.Colony c, TownHallBlockEntity granary, String key) {
        for (Supply s : supplies(sp.serverLevel(), c)) {
            if (!s.key.equals(key)) continue;
            int left = s.remaining();
            int moved = 0;
            Component name = s.item.getDescription();
            Inventory inv = sp.getInventory();
            for (int i = 0; i < inv.getContainerSize() && moved < left; i++) {
                ItemStack st = inv.getItem(i);
                if (!givable(inv, i, s.accepts)) continue;
                int n = Math.min(st.getCount(), left - moved);
                Component stack = st.getHoverName(); // un autre bois que celui demandé, peut-être
                int put = n - granary.insert(st.copyWithCount(n)).getCount();
                st.shrink(put);
                if (moved == 0) name = stack;
                moved += put;
                if (put < n) break; // grenier plein
            }
            if (moved == 0) return Component.translatable(carried(sp, s.accepts) > 0 ? "hall.colonie.granary_full" : "hall.colonie.give_none.tip");
            inv.setChanged();
            sp.inventoryMenu.broadcastChanges();
            sp.serverLevel().playSound(null, c.hall, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.7f, 1f);
            return Component.translatable("hall.colonie.given", moved, name);
        }
        return Component.translatable("hall.colonie.gone");
    }

    private static int carried(ServerPlayer sp, Predicate<ItemStack> ok) {
        Inventory inv = sp.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (givable(inv, i, ok)) n += inv.getItem(i).getCount();
        return n;
    }

    /** Ni ce que le joueur porte sur lui, ni un objet enchanté ou renommé : ceux-là, il les donne lui-même au grenier. */
    private static boolean givable(Inventory inv, int slot, Predicate<ItemStack> ok) {
        ItemStack st = inv.getItem(slot);
        if (st.isEmpty() || !ok.test(st) || st.isEnchanted() || st.has(DataComponents.CUSTOM_NAME)) return false;
        return slot < inv.items.size() || slot == Inventory.SLOT_OFFHAND;
    }

    // ================================================================ prévenir

    /**
     * Une nouvelle requête : un court rappel au-dessus de la barre d'objets du seigneur (jamais dans le chat), une
     * fois par minute au plus. Le détail est dans le menu.
     */
    public static void ping(ServerLevel level, ColonyData.Colony c) {
        UUID owner = c.owner;
        ServerPlayer lord = owner == null || c.npcOwned ? null : level.getServer().getPlayerList().getPlayer(owner);
        if (lord == null) return;
        long now = level.getGameTime();
        Long last = PINGED.get(c.hall);
        if (last != null && now >= last && now - last < PING_TICKS) return;
        PINGED.put(c.hall, now);
        lord.displayClientMessage(Component.translatable("hall.colonie.ping", ColonyData.displayName(c)).withStyle(ChatFormatting.GOLD), true);
    }
}
