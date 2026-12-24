package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Recruitment;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.npc.TrustEvent;
import fr.colonie.npc.TrustLevel;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Le commerce du joueur avec les échoppes (marchands, forgeron, cuisinier, artisan : chacun sa spécialité, voir
 * {@link Trades}), et ce qui fait la force de la classe Marchand :
 * de meilleurs prix (classe, rang dans la guilde, marchandage, amitié du marchand), des amis qu'on s'achète
 * (dons, embauche à prix d'or) et un cercle de relations.
 * <p>L'argent du joueur, ce sont ses pépites d'or (1 pièce), lingots d'or (9) et émeraudes (10) ; celui des
 * habitants, leur bourse. Rien ne se crée : le marchand paie ce qu'il achète avec sa bourse, et ce que le joueur
 * lui achète sort de son échoppe.
 */
public final class Commerce {
    private Commerce() {}

    /** Au plus autant d'objets différents proposés dans la fiche du marchand. */
    private static final int MAX_OFFERS = 8;

    // ================================================================ l'argent du joueur

    /** L'argent que le joueur porte sur lui, en pièces. */
    public static long wallet(ServerPlayer p) {
        long n = 0;
        for (ItemStack s : p.getInventory().items) n += (long) NpcInteractions.moneyValue(s) * s.getCount();
        return n;
    }

    /** Le joueur paie : on prend ses pièces (petites d'abord) et on lui rend la monnaie en pépites. Rien en créatif. */
    public static boolean pay(ServerPlayer p, long coins) {
        if (coins <= 0 || p.isCreative()) return true;
        if (wallet(p) < coins) return false;
        long paid = 0;
        for (Item kind : new Item[]{Items.GOLD_NUGGET, Items.GOLD_INGOT, Items.EMERALD, Items.GOLD_BLOCK}) {
            for (ItemStack s : p.getInventory().items) {
                if (paid >= coins) break;
                if (!s.is(kind)) continue;
                int each = NpcInteractions.moneyValue(s);
                int n = (int) Math.min(s.getCount(), (coins - paid + each - 1) / each);
                s.shrink(n);
                paid += (long) n * each;
            }
        }
        give(p, paid - coins);
        return true;
    }

    /** Donne des pièces au joueur : des émeraudes par dizaines, le reste en pépites. */
    public static void give(ServerPlayer p, long coins) {
        if (coins <= 0) return;
        long emeralds = coins / 10, nuggets = coins % 10;
        while (emeralds > 0) {
            int n = (int) Math.min(64, emeralds);
            add(p, new ItemStack(Items.EMERALD, n));
            emeralds -= n;
        }
        if (nuggets > 0) add(p, new ItemStack(Items.GOLD_NUGGET, (int) nuggets));
    }

    private static void add(ServerPlayer p, ItemStack s) {
        if (!p.getInventory().add(s)) p.drop(s, false);
    }

    // ================================================================ les prix

    public static boolean isMerchant(ServerPlayer p) {
        return PlayerData.get(p).playerClass() == PlayerClass.MERCHANT;
    }

    /**
     * Remise du joueur à l'achat, en fraction (0.25 = 25 % moins cher) : la classe Marchand, son rang dans la
     * guilde des marchands, le marchandage en cours, l'amitié du vendeur.
     */
    public static double discount(ServerPlayer p, NpcRecord seller) {
        PlayerProfile prof = PlayerData.get(p);
        double d = 0;
        if (prof.playerClass() == PlayerClass.MERCHANT) d += 0.10;
        if (prof.guildMember(Guilds.MERCHANT)) d += 0.05 * (1 + Guilds.rank(prof, Guilds.MERCHANT));
        if (p.level().getGameTime() < prof.bargainUntil()) d += 0.15;
        int trust = seller.trust(p.getUUID());
        if (trust >= TrustLevel.AMI.min()) d += 0.10;
        else if (trust >= TrustLevel.CONFIANCE.min()) d += 0.05;
        d += 0.002 * (prof.level(Skill.COMMERCE) - 1);
        if (prof.hasTitle(fr.colonie.player.Title.MERCHANT_FRIEND)) d += 0.03;
        d += Reputation.priceShift(p, seller); // ce que la ville sait de vous : renommée ou mauvaise réputation
        return Math.max(-0.4, Math.min(0.4, d));
    }

    /**
     * Ce que le joueur paie pour un objet à cette échoppe : le prix du marchand (un quart de plus que le cours de
     * la ville), moins la remise, mais jamais sous le cours lui-même : le marchand ne vend pas à perte. Le bénéfice
     * du joueur marchand se fait en revendant ailleurs, là où le cours est plus haut.
     */
    public static int buyPrice(ServerPlayer p, ColonistEntity merchant, ItemStack sample) {
        return buyPrice(p, merchant.record(), merchant.getTownHall(), sample);
    }

    /** Le même prix, sans avoir le marchand sous la main (il peut être loin de son échoppe). */
    public static int buyPrice(ServerPlayer p, NpcRecord merchant, @Nullable net.minecraft.core.BlockPos hall, ItemStack sample) {
        double base = Economy.price(sample) * fr.colonie.world.Caravans.priceFactor(p.serverLevel(), hall)
                * fr.colonie.colony.Seasons.factor(p.serverLevel(), hall, sample);
        double price = Math.max(base, base * 1.25 * (1 - discount(p, merchant)));
        return Math.max(1, (int) Math.ceil(price - 1e-9));
    }

    /**
     * Ce que le marchand paie au joueur pour un objet, en pièces (peut être une fraction : les petites choses se
     * vendent par lots). Il garde de quoi gagner sa vie en le revendant.
     */
    public static double sellPrice(ServerPlayer p, ColonistEntity merchant, ItemStack sample) {
        double base = Economy.price(sample) * fr.colonie.world.Caravans.priceFactor(p.serverLevel(), merchant.getTownHall())
                * fr.colonie.colony.Seasons.factor(p.serverLevel(), merchant.getTownHall(), sample);
        // au plus 90 % du cours : il ne rachète jamais plus cher qu'il ne revend
        double rate = 0.55 + discount(p, merchant.record());
        return Math.max(0, base * Math.min(0.9, rate));
    }

    /** Combien d'objets du lot le marchand peut payer, et pour combien. */
    private static long[] sellDeal(ServerPlayer p, ColonistEntity merchant, ItemStack held) {
        double unit = sellPrice(p, merchant, held);
        if (unit <= 0) return new long[]{0, 0};
        long n = Math.min(held.getCount(), (long) Math.floor(merchant.record().coins() / unit));
        return new long[]{n, (long) Math.floor(unit * n)};
    }

    // ================================================================ la fiche du marchand

    /** L'échoppe d'un marchand ou d'un artisan (son coffre), ou null. */
    @Nullable
    private static Container stall(ColonistEntity npc) {
        NpcRecord r = npc.record();
        if (!Trades.shopkeeper(r)) return null;
        return WorkSite.container(npc.level(), r.chest());
    }

    private static QuestOffer action(String id, Component title, Component tooltip) {
        return new QuestOffer(NpcActions.PREFIX + id, title, tooltip, QuestOffer.ACTION);
    }

    /** Ce que propose la fiche d'un habitant : acheter et vendre à son échoppe, l'engager à prix d'or. */
    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        if (Reputation.refuses(p, npc.record())) return out; // il ne veut pas faire affaire avec vous
        Container stall = stall(npc);
        if (stall != null) {
            int pct = (int) Math.round(discount(p, npc.record()) * 100);
            Component why = Component.translatable("action.colonie.stall.discount", pct)
                    .append("\n").append(fr.colonie.world.Caravans.marketLine(p.serverLevel(), npc.getTownHall()))
                    .append("\n").append(fr.colonie.colony.Seasons.stockLine(p.serverLevel(), npc.getTownHall()));
            // ce que le joueur tient : le vendre, si c'est de son commerce (sinon, à qui s'adresser)
            ItemStack held = p.getMainHandItem();
            if (!held.isEmpty() && NpcInteractions.moneyValue(held) == 0 && !Trades.deals(p.serverLevel(), npc.record(), held)) {
                NpcRecord other = Trades.dealer(p.serverLevel(), npc.getTownHall(), held);
                if (other != null) out.add(action("none", Component.translatable("action.colonie.stall.other", held.getHoverName(),
                        Trades.title(other)), Component.translatable("action.colonie.stall.other.tip", Trades.title(npc.record()),
                        other.fullName(), Trades.title(other), other.chest().getX(), other.chest().getZ())));
            } else if (!held.isEmpty() && NpcInteractions.moneyValue(held) == 0 && !fr.colonie.player.Justice.isStolen(held)) {
                double unit = sellPrice(p, npc, held);
                long whole = (long) Math.floor(unit * held.getCount());
                if (whole > 0) {
                    long can = sellDeal(p, npc, held)[0];
                    out.add(action("stall_sell", Component.translatable("action.colonie.stall.sell", held.getCount(),
                            held.getHoverName(), whole),
                            Component.translatable("action.colonie.stall.sell.tip", String.format(java.util.Locale.FRANCE, "%.1f", unit),
                                    npc.record().coins(), can).append("\n").append(why)));
                }
            }
            // ce qu'il y a dans l'échoppe
            List<Trades.Ware> stock = Trades.wares(p.serverLevel(), npc.record(), stall);
            for (Trades.Ware w : stock.subList(0, Math.min(MAX_OFFERS, stock.size()))) {
                ItemStack sample = w.sample();
                int n = lot(sample, w.count());
                int unit = buyPrice(p, npc, sample);
                out.add(action("stall_buy:" + BuiltInRegistries.ITEM.getKey(sample.getItem()),
                        Component.translatable("action.colonie.stall.buy", n, sample.getHoverName(), (long) unit * n),
                        Component.translatable("action.colonie.stall.buy.tip", unit, w.count(), wallet(p)).append("\n").append(why)));
            }
            if (stock.isEmpty() && out.isEmpty()) {
                out.add(action("none", Component.translatable("action.colonie.stall.empty"), why));
            }
        }
        // le marchand s'achète des amis : il engage un habitant d'une autre ville en payant sa prime
        if (isMerchant(p) && Recruitment.canTryRecruit(p, npc)) {
            int cost = hireCost(p, npc.record());
            out.add(action("buy_hire", Component.translatable("action.colonie.buy_hire", cost),
                    Component.translatable("action.colonie.buy_hire.tip", TrustLevel.NEUTRE.displayName())));
        }
        return out;
    }

    /** Combien on en achète d'un coup : un outil ou une arme à l'unité, le reste par huit. */
    private static int lot(ItemStack sample, int stock) {
        return sample.getMaxStackSize() == 1 ? 1 : Math.min(stock, 8);
    }

    /** Une action de commerce ; false si ce n'en est pas une. */
    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        if ((a.equals("stall_sell") || a.startsWith("stall_buy:") || a.equals("buy_hire")) && Reputation.refuses(p, npc.record())) {
            p.sendSystemMessage(Reputation.refusal(npc.record()));
            return true;
        }
        if (a.equals("stall_sell")) {
            sell(p, npc);
            return true;
        }
        if (a.startsWith("stall_buy:")) {
            ResourceLocation id = ResourceLocation.tryParse(a.substring("stall_buy:".length()));
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) buy(p, npc, BuiltInRegistries.ITEM.get(id));
            return true;
        }
        if (a.equals("buy_hire")) {
            hire(p, npc);
            return true;
        }
        return false;
    }

    private static void buy(ServerPlayer p, ColonistEntity npc, Item item) {
        Container stall = stall(npc);
        if (stall == null) return;
        ItemStack sample = ItemStack.EMPTY;
        int stock = 0;
        for (Trades.Ware w : Trades.wares(p.serverLevel(), npc.record(), stall)) {
            if (!w.sample().is(item)) continue;
            sample = w.sample();
            stock = w.count();
        }
        if (sample.isEmpty()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.sold_out").withStyle(ChatFormatting.RED));
            return;
        }
        int n = lot(sample, stock);
        int unit = buyPrice(p, npc, sample);
        long cost = (long) unit * n;
        if (!pay(p, cost)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.no_money", cost, wallet(p)).withStyle(ChatFormatting.RED));
            return;
        }
        ItemStack got = Economy.take(stall, s -> s.is(item) && !fr.colonie.player.Justice.isStolen(s), n);
        Trades.cash(p.serverLevel(), npc.record(), cost);
        ItemStack shown = got.copy();
        add(p, got);
        p.sendSystemMessage(Component.translatable("msg.colonie.stall.bought", shown.getCount(), shown.getHoverName(), cost,
                npc.record().firstName()).withStyle(ChatFormatting.GREEN));
        traded(p, npc, cost);
    }

    private static void sell(ServerPlayer p, ColonistEntity npc) {
        Container stall = stall(npc);
        ItemStack held = p.getMainHandItem();
        if (stall == null || held.isEmpty() || NpcInteractions.moneyValue(held) > 0) return;
        if (fr.colonie.player.Justice.isStolen(held)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.stolen").withStyle(ChatFormatting.RED));
            return;
        }
        if (!Trades.deals(p.serverLevel(), npc.record(), held)) return; // la fiche dit à qui s'adresser
        double unit = sellPrice(p, npc, held);
        if (unit <= 0) return;
        int n = (int) sellDeal(p, npc, held)[0];
        if (n <= 0) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.merchant_broke", npc.record().firstName()).withStyle(ChatFormatting.RED));
            return;
        }
        ItemStack rest = Economy.insert(stall, held.copyWithCount(n));
        n -= rest.getCount();
        if (n <= 0) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.full").withStyle(ChatFormatting.RED));
            return;
        }
        ItemStack shown = held.copyWithCount(n);
        held.shrink(n);
        long earned = (long) Math.floor(unit * n);
        if (earned <= 0) {
            held.grow(n);
            Economy.take(stall, st -> ItemStack.isSameItemSameComponents(st, shown), n);
            return;
        }
        npc.record().addCoins(-earned);
        give(p, earned);
        p.sendSystemMessage(Component.translatable("msg.colonie.stall.sold", n, shown.getHoverName(), earned,
                npc.record().firstName()).withStyle(ChatFormatting.GREEN));
        traded(p, npc, earned);
    }

    /** Après un marché conclu : un peu de confiance, de l'expérience en commerce, et des points de guilde. */
    private static void traded(ServerPlayer p, ColonistEntity npc, long volume) {
        p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_TRADE, SoundSource.NEUTRAL, 1f, 1f);
        NpcInteractions.witness(p, npc, npc.record(), TrustEvent.COMMERCE_HONNETE);
        fr.colonie.player.ProfileService.grantXp(p, Skill.COMMERCE, Math.max(1, volume));
        PlayerProfile prof = PlayerData.get(p);
        prof.addTrade();
        fr.colonie.player.Status.checkTitles(p);
        if (prof.guildMember(Guilds.MERCHANT)) {
            // un point de guilde pour 40 pièces de marchandises échangées
            double pts = volume / 40.0;
            int whole = (int) pts + (p.getRandom().nextDouble() < pts - (int) pts ? 1 : 0);
            Guilds.addPoints(p, Guilds.MERCHANT, whole);
        }
        npc.showSheet(p); // la fiche se met à jour (stock, prix, bourse)
    }

    // ================================================================ s'acheter des amis

    /** La prime pour engager un habitant : son savoir-faire se paie, son amitié fait baisser le prix. */
    public static int hireCost(ServerPlayer p, NpcRecord r) {
        int best = 1;
        for (Skill s : Skill.values()) best = Math.max(best, r.skills().level(s));
        double cost = 30 + 4.0 * best;
        cost *= 1 - Math.max(0, r.trust(p.getUUID())) / 200.0;
        cost *= 1 - discount(p, r) / 2;
        return Math.max(10, (int) Math.round(cost));
    }

    private static void hire(ServerPlayer p, ColonistEntity npc) {
        NpcRecord r = npc.record();
        if (!isMerchant(p) || !Recruitment.canTryRecruit(p, npc)) return;
        TrustLevel trust = TrustLevel.of(r.trust(p.getUUID()));
        if (trust.ordinal() < TrustLevel.NEUTRE.ordinal()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.buy_hire.refused", r.firstName(), trust.displayName())
                    .withStyle(ChatFormatting.RED));
            return;
        }
        int cost = hireCost(p, r);
        if (!pay(p, cost)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.no_money", cost, wallet(p)).withStyle(ChatFormatting.RED));
            return;
        }
        r.addCoins(cost); // la prime est pour lui
        if (!Recruitment.join(p, npc)) {
            r.addCoins(-cost);
            give(p, cost);
            return;
        }
        NpcInteractions.witness(p, npc, r, TrustEvent.ARGENT);
        p.serverLevel().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1f, 1f);
    }

    // ================================================================ le cercle

    /** Les habitants qui apprécient le joueur (au moins « amical »), les plus proches de lui d'abord. */
    public static List<NpcRecord> circle(ServerLevel level, ServerPlayer p) {
        List<NpcRecord> out = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() != NpcRecord.Status.VIVANT || r.trust(p.getUUID()) < TrustLevel.AMICAL.min()) continue;
            out.add(r);
        }
        out.sort(Comparator.comparingInt((NpcRecord r) -> -r.trust(p.getUUID())));
        return out;
    }

    /** Affiche le cercle du joueur dans le tchat. */
    public static void showCircle(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        List<NpcRecord> friends = circle(level, p);
        int allies = 0, close = 0;
        for (NpcRecord r : friends) {
            int t = r.trust(p.getUUID());
            if (t >= TrustLevel.ALLIE.min()) allies++;
            else if (t >= TrustLevel.AMI.min()) close++;
        }
        p.sendSystemMessage(Component.translatable("msg.colonie.circle.head", friends.size(), close, allies).withStyle(ChatFormatting.GOLD));
        if (friends.isEmpty()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.circle.empty").withStyle(ChatFormatting.GRAY));
            return;
        }
        ColonyData data = ColonyData.get(level);
        for (NpcRecord r : friends.subList(0, Math.min(12, friends.size()))) {
            ColonyData.Colony c = r.hall() == null ? null : data.colony(r.hall());
            Component what = r.role() != NpcRole.NONE ? r.role().displayName(r.female())
                    : r.job() != null ? r.job().displayName() : Component.translatable("msg.colonie.circle.jobless");
            p.sendSystemMessage(Component.translatable("msg.colonie.circle.line", r.fullName(), what,
                    c == null ? Component.literal("—") : ColonyData.displayName(c),
                    TrustLevel.of(r.trust(p.getUUID())).displayName()));
        }
        if (friends.size() > 12) p.sendSystemMessage(Component.translatable("msg.colonie.circle.more", friends.size() - 12).withStyle(ChatFormatting.GRAY));
    }
}
