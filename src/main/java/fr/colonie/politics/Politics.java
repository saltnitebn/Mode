package fr.colonie.politics;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Recruitment;
import fr.colonie.core.ColonieConfig;
import fr.colonie.core.network.QuestOffer;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRole;
import fr.colonie.player.Party;
import fr.colonie.social.Commerce;
import fr.colonie.social.NpcActions;
import fr.colonie.world.Site;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * La politique entre les villes, vue par le joueur et par le reste du mod.
 * <p>
 * Le joueur s'en mêle chez les seigneurs, le roi et les bourgmestres : il apprend les affaires du royaume, offre
 * son épée à un camp (il est payé après chaque bataille où il est présent), et, s'il tient une colonie libre, il
 * fait sa propre diplomatie : présents, pacte de commerce, alliance, paix, déclaration de guerre. En guerre, il
 * engage des mercenaires à la guilde des aventuriers. Voir {@link Wars} pour ce qui se passe chaque jour.
 */
public final class Politics {
    private Politics() {
    }

    public static final long GIFT = 20, PEACE_BASE = 60;
    public static final int GIFT_MOOD = 5, TRADE_ASK = 20, ALLIANCE_ASK = 50;

    /** Une fois par minute de jeu (le travail se fait une fois par jour). */
    public static void tick(MinecraftServer server) {
        if (!ColonieConfig.WARS.get()) return;
        ServerLevel level = server.overworld();
        if (!WorldPlan.get(level).planned()) return;
        Diplomacy d = Diplomacy.get(level);
        long day = Wars.today(level);
        if (d.lastDay == day) return;
        d.lastDay = day;
        Wars.daily(level, d, day);
    }

    // ================================================================ pour le reste du mod

    /** Cette ville est-elle assiégée ? (plus de caravanes ni de livraisons des fermes) */
    public static boolean besieged(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return false;
        for (Diplomacy.War w : Diplomacy.get(level).wars()) if (w.siege && hall.equals(w.siegeOf)) return true;
        return false;
    }

    /** Pas de caravane entre deux villes en guerre, ni vers ou depuis une ville assiégée. */
    public static boolean blocksTrade(ServerLevel level, @Nullable BlockPos a, @Nullable BlockPos b) {
        if (a == null || b == null) return false;
        if (besieged(level, a) || besieged(level, b)) return true;
        BlockPos pa = Realms.sovereign(level, a), pb = Realms.sovereign(level, b);
        return pa != null && pb != null && !pa.equals(pb) && Diplomacy.get(level).between(pa, pb) != null;
    }

    // ================================================================ actions dans la fiche d'un PNJ

    private static QuestOffer action(String id, Component title, Component tip) {
        return new QuestOffer(NpcActions.PREFIX + id, title, tip, QuestOffer.ACTION);
    }

    /** La colonie du joueur, si c'est une puissance (fondée et libre de tout serment). */
    @Nullable
    private static ColonyData.Colony myPower(ServerPlayer p) {
        ColonyData.Colony c = Recruitment.colonyOf(p.serverLevel(), p);
        return Realms.isPower(p.serverLevel(), c) ? c : null;
    }

    public static List<QuestOffer> actions(ServerPlayer p, ColonistEntity npc) {
        List<QuestOffer> out = new ArrayList<>();
        if (!ColonieConfig.WARS.get()) return out;
        ServerLevel level = p.serverLevel();
        NpcRole role = npc.record().role();
        Diplomacy d = Diplomacy.get(level);
        if (role == NpcRole.ADVENTURER_MASTER) {
            ColonyData.Colony mine = myPower(p);
            if (mine != null) {
                for (Diplomacy.War w : d.warsOf(mine.hall)) {
                    if (!w.attacker.equals(mine.hall) && !w.defender.equals(mine.hall)) continue;
                    out.add(action("pol_merc:" + w.id, Component.translatable("action.colonie.pol_merc"),
                            Component.translatable("action.colonie.pol_merc.tip", Wars.MERC_PAY)));
                }
            }
            return out;
        }
        if (role != NpcRole.LORD && role != NpcRole.KING && role != NpcRole.CHEF) return out;
        BlockPos power = Realms.sovereign(level, npc.getTownHall());
        if (power == null) return out;
        String name = Realms.name(level, power);
        out.add(action("pol_info", Component.translatable("action.colonie.pol_info"), Component.translatable("action.colonie.pol_info.tip", name)));
        for (Diplomacy.War w : d.warsOf(power)) {
            Boolean side = w.sideOf(power);
            if (side == null) continue;
            BlockPos foe = side ? w.defender : w.attacker;
            if (w.volunteers.containsKey(p.getUUID())) {
                if (side.equals(w.volunteers.get(p.getUUID()))) {
                    out.add(action("pol_leave:" + w.id, Component.translatable("action.colonie.pol_leave", Realms.name(level, foe)),
                            Component.translatable("action.colonie.pol_leave.tip")));
                }
                continue;
            }
            ColonyData.Colony mine = Recruitment.colonyOf(level, p);
            BlockPos mySov = mine == null ? null : Realms.sovereign(level, mine.hall);
            if (mySov != null && Boolean.valueOf(!side).equals(w.sideOf(mySov))) continue; // on ne sert pas l'ennemi de sa colonie
            out.add(action("pol_enlist:" + w.id, Component.translatable("action.colonie.pol_enlist", Realms.name(level, foe)),
                    Component.translatable("action.colonie.pol_enlist.tip", name, Realms.name(level, foe))));
        }
        // la diplomatie du joueur : seulement avec le chef en personne, et pour une colonie libre
        ColonyData.Colony mine = myPower(p);
        if (mine == null || !power.equals(npc.getTownHall()) || power.equals(mine.hall)) return out;
        int mood = d.score(mine.hall, power);
        Diplomacy.Treaty t = d.treaty(mine.hall, power);
        Diplomacy.War war = d.between(mine.hall, power);
        Component moodLine = Component.translatable("action.colonie.pol_mood", mood(mood), mood, Component.translatable(t.key()));
        out.add(action("pol_gift", Component.translatable("action.colonie.pol_gift", GIFT), moodLine));
        if (war != null) {
            out.add(action("pol_peace", Component.translatable("action.colonie.pol_peace", peaceCost(war, power)),
                    Component.translatable("action.colonie.pol_peace.tip")));
            return out;
        }
        if (t == Diplomacy.Treaty.NONE && mood >= TRADE_ASK) {
            out.add(action("pol_trade", Component.translatable("action.colonie.pol_trade"), Component.translatable("action.colonie.pol_trade.tip", TRADE_ASK)));
        }
        if (t != Diplomacy.Treaty.ALLIANCE && t != Diplomacy.Treaty.TREVE && mood >= ALLIANCE_ASK) {
            out.add(action("pol_alliance", Component.translatable("action.colonie.pol_alliance"), Component.translatable("action.colonie.pol_alliance.tip", ALLIANCE_ASK)));
        }
        if (t == Diplomacy.Treaty.COMMERCE || t == Diplomacy.Treaty.ALLIANCE) {
            out.add(action("pol_break", Component.translatable("action.colonie.pol_break"), Component.translatable("action.colonie.pol_break.tip")));
        }
        if (t != Diplomacy.Treaty.TREVE && d.warsOf(mine.hall).isEmpty()) {
            out.add(action("pol_war", Component.translatable("action.colonie.pol_war"), Component.translatable("action.colonie.pol_war.tip", Wars.WAR_CHEST / 3)));
        }
        return out;
    }

    /** Ce qu'il en coûte pour acheter la paix : plus l'ennemi a l'avantage, plus c'est cher. */
    private static long peaceCost(Diplomacy.War w, BlockPos them) {
        int theirAdvantage = w.side(them, true) ? w.score : -w.score;
        return PEACE_BASE + 2L * Math.max(0, theirAdvantage);
    }

    public static boolean handle(ServerPlayer p, ColonistEntity npc, String a) {
        if (!a.startsWith("pol_") || !ColonieConfig.WARS.get()) return false;
        ServerLevel level = p.serverLevel();
        Diplomacy d = Diplomacy.get(level);
        long day = Wars.today(level);
        if (a.startsWith("pol_merc:")) {
            hireMerc(p, d, parse(a));
            return true;
        }
        BlockPos power = Realms.sovereign(level, npc.getTownHall());
        if (power == null) return true;
        if (a.equals("pol_info")) {
            for (Component line : report(level, power)) p.sendSystemMessage(line);
            return true;
        }
        if (a.startsWith("pol_enlist:")) {
            Diplomacy.War w = d.war(parse(a));
            Boolean side = w == null ? null : w.sideOf(power);
            if (side == null) return true;
            w.volunteers.put(p.getUUID(), side);
            d.setDirty();
            p.sendSystemMessage(Component.translatable("politics.colonie.enlisted", Realms.name(level, power),
                    Realms.name(level, side ? w.defender : w.attacker)).withStyle(ChatFormatting.GOLD));
            p.sendSystemMessage(nextBattle(level, w, day));
            level.playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1f, 1f);
            return true;
        }
        if (a.startsWith("pol_leave:")) {
            Diplomacy.War w = d.war(parse(a));
            if (w != null && w.volunteers.remove(p.getUUID()) != null) {
                ColonyData.Colony c = ColonyData.get(level).colony(power);
                if (c != null) c.addReputation(p.getUUID(), -5);
                ColonyData.get(level).markDirty();
                d.setDirty();
                p.sendSystemMessage(Component.translatable("politics.colonie.left_war").withStyle(ChatFormatting.YELLOW));
            }
            return true;
        }
        ColonyData.Colony mine = myPower(p);
        if (mine == null || !power.equals(npc.getTownHall()) || power.equals(mine.hall)) return true;
        ColonyData.Colony them = ColonyData.get(level).colony(power);
        if (them == null) return true;
        String theirName = Realms.name(level, power);
        switch (a) {
            case "pol_gift" -> {
                if (!payTo(p, them, GIFT)) return true;
                d.add(mine.hall, power, GIFT_MOOD);
                p.sendSystemMessage(Component.translatable("politics.colonie.gift_ok", npc.record().fullName(), GIFT, mood(d.score(mine.hall, power)))
                        .withStyle(ChatFormatting.GREEN));
            }
            case "pol_trade" -> {
                if (d.score(mine.hall, power) < TRADE_ASK || d.treaty(mine.hall, power) != Diplomacy.Treaty.NONE) return refuse(p, npc);
                d.sign(mine.hall, power, Diplomacy.Treaty.COMMERCE, day + Wars.TREATY_DAYS);
                Wars.announce(level, mine.hall, power, Component.translatable("politics.colonie.trade_pact",
                        Realms.name(level, mine.hall), theirName).withStyle(ChatFormatting.GREEN));
            }
            case "pol_alliance" -> {
                if (d.score(mine.hall, power) < ALLIANCE_ASK) return refuse(p, npc);
                d.sign(mine.hall, power, Diplomacy.Treaty.ALLIANCE, day + Wars.TREATY_DAYS);
                Wars.announce(level, mine.hall, power, Component.translatable("politics.colonie.alliance",
                        Realms.name(level, mine.hall), theirName).withStyle(ChatFormatting.AQUA));
            }
            case "pol_break" -> {
                d.sign(mine.hall, power, Diplomacy.Treaty.NONE, 0);
                d.add(mine.hall, power, -15);
                p.sendSystemMessage(Component.translatable("politics.colonie.treaty_broken", theirName).withStyle(ChatFormatting.RED));
            }
            case "pol_peace" -> {
                Diplomacy.War w = d.between(mine.hall, power);
                if (w == null) return true;
                long cost = peaceCost(w, power);
                if (!payTo(p, them, cost)) return true;
                Component msg = Component.translatable("politics.colonie.peace_bought", Realms.name(level, mine.hall), theirName, cost)
                        .withStyle(ChatFormatting.YELLOW);
                Wars.announce(level, mine.hall, power, msg);
                Wars.end(level, d, w, day, msg);
            }
            case "pol_war" -> declareWar(p, d, mine, power, day);
            default -> {
            }
        }
        return true;
    }

    private static int parse(String a) {
        try {
            return Integer.parseInt(a.substring(a.indexOf(':') + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean refuse(ServerPlayer p, ColonistEntity npc) {
        p.sendSystemMessage(Component.translatable("politics.colonie.refused", npc.record().fullName()).withStyle(ChatFormatting.YELLOW));
        return true;
    }

    /** Le joueur paie de sa bourse, et l'argent va au trésor de l'autre (rien ne disparaît, rien en créatif). */
    private static boolean payTo(ServerPlayer p, ColonyData.Colony to, long coins) {
        if (!Commerce.pay(p, coins)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.no_money", coins, Commerce.wallet(p)).withStyle(ChatFormatting.RED));
            return false;
        }
        if (!p.isCreative()) {
            to.treasury += coins;
            ColonyData.get(p.serverLevel()).markDirty();
        }
        return true;
    }

    /** Le joueur déclare la guerre : il vise la mine ou le port de l'autre le plus proche de chez lui, sinon sa capitale. */
    private static void declareWar(ServerPlayer p, Diplomacy d, ColonyData.Colony mine, BlockPos power, long day) {
        ServerLevel level = p.serverLevel();
        if (d.treaty(mine.hall, power) == Diplomacy.Treaty.TREVE || !d.warsOf(mine.hall).isEmpty()) return;
        int soldiers = Realms.army(level, mine.hall).size();
        if (soldiers < 3 || mine.treasury < Wars.WAR_CHEST / 3) {
            p.sendSystemMessage(Component.translatable("politics.colonie.war_unready", soldiers, mine.treasury, Wars.WAR_CHEST / 3)
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }
        Site goal = null;
        double best = Double.MAX_VALUE;
        for (Site s : WorldPlan.get(level).sites()) {
            if (!Realms.prize(s) || !power.equals(Realms.sovereign(level, s.hall))) continue;
            double dd = s.center.distSqr(mine.hall);
            if (dd < best) {
                best = dd;
                goal = s;
            }
        }
        d.sign(mine.hall, power, Diplomacy.Treaty.NONE, 0);
        d.add(mine.hall, power, -40);
        Diplomacy.War w = Wars.declare(level, d, mine.hall, power, goal == null ? -1 : goal.id, day);
        p.sendSystemMessage(nextBattle(level, w, day));
    }

    /** À la guilde : un mercenaire de plus pour la guerre de sa colonie, payé d'avance de sa poche. */
    private static void hireMerc(ServerPlayer p, Diplomacy d, int warId) {
        ServerLevel level = p.serverLevel();
        ColonyData.Colony mine = myPower(p);
        Diplomacy.War w = d.war(warId);
        if (mine == null || w == null || (!w.attacker.equals(mine.hall) && !w.defender.equals(mine.hall))) return;
        boolean side = w.attacker.equals(mine.hall);
        long count = w.mercs.values().stream().filter(s -> s == side).count();
        if (count >= Wars.MAX_MERCS) {
            p.sendSystemMessage(Component.translatable("politics.colonie.merc_full", Wars.MAX_MERCS).withStyle(ChatFormatting.YELLOW));
            return;
        }
        NpcRecord r = Wars.recruit(level, d, w, side ? w.defender : w.attacker);
        if (r == null) {
            p.sendSystemMessage(Component.translatable("msg.colonie.party_nobody").withStyle(ChatFormatting.YELLOW));
            return;
        }
        int fee = Party.mercCost(r);
        if (!Commerce.pay(p, fee)) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall.no_money", fee, Commerce.wallet(p)).withStyle(ChatFormatting.RED));
            return;
        }
        if (!p.isCreative()) r.addCoins(fee); // la prime est pour lui
        w.mercs.put(r.id(), side);
        d.setDirty();
        p.sendSystemMessage(Component.translatable("politics.colonie.merc_joined", r.fullName(), fee, Wars.MERC_PAY).withStyle(ChatFormatting.GREEN));
    }

    // ================================================================ ce qu'on en sait

    static Component mood(int score) {
        String k = score >= 60 ? "excellent" : score >= 20 ? "good" : score > -20 ? "neutral" : score > -60 ? "bad" : "hatred";
        ChatFormatting f = score >= 20 ? ChatFormatting.GREEN : score > -20 ? ChatFormatting.GRAY : ChatFormatting.RED;
        return Component.translatable("politics.colonie.mood." + k).withStyle(f);
    }

    static Component nextBattle(ServerLevel level, Diplomacy.War w, long day) {
        BlockPos where = w.siege && w.siegeOf != null ? w.siegeOf : w.battlefield;
        return Component.translatable("politics.colonie.next_battle", Math.max(0, w.nextBattleDay - day), Wars.place(level, where),
                where.getX(), where.getZ()).withStyle(ChatFormatting.YELLOW);
    }

    /** Les affaires d'une puissance : ses relations, ses traités, ses guerres. */
    public static List<Component> report(ServerLevel level, BlockPos power) {
        Diplomacy d = Diplomacy.get(level);
        long day = Wars.today(level);
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("politics.colonie.report", Realms.name(level, power)).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        for (ColonyData.Colony o : Realms.powers(level)) {
            if (o.hall.equals(power)) continue;
            int sc = d.score(power, o.hall);
            Diplomacy.Treaty t = d.treaty(power, o.hall);
            MutableComponent line = Component.translatable("politics.colonie.report_line", Realms.name(level, o.hall), mood(sc));
            if (t != Diplomacy.Treaty.NONE) line.append(" – ").append(Component.translatable(t.key()));
            out.add(line);
        }
        for (Diplomacy.War w : d.warsOf(power)) {
            out.add(Component.translatable("politics.colonie.report_war", Realms.name(level, w.attacker), Realms.name(level, w.defender),
                    w.battles, w.deadA, w.deadD, w.score).withStyle(ChatFormatting.RED));
            if (w.siege) out.add(Component.translatable("politics.colonie.report_siege", Wars.place(level, w.siegeOf), w.siegeDays)
                    .withStyle(ChatFormatting.RED));
            out.add(nextBattle(level, w, day));
        }
        return out;
    }

    /** {@code /colonie politique} : un joueur voit les affaires de sa colonie libre ; un opérateur voit tout. */
    public static int command(CommandSourceStack src) {
        ServerLevel level = src.getServer().overworld();
        ServerPlayer p = src.getPlayer();
        List<BlockPos> shown = new ArrayList<>();
        if (src.hasPermission(2)) {
            for (ColonyData.Colony c : Realms.powers(level)) shown.add(c.hall);
        } else if (p != null) {
            ColonyData.Colony mine = myPower(p);
            if (mine != null) shown.add(mine.hall);
        }
        if (shown.isEmpty()) {
            src.sendFailure(Component.translatable("politics.colonie.no_power"));
            return 0;
        }
        for (BlockPos h : shown) for (Component line : report(level, h)) src.sendSuccess(() -> line, false);
        return shown.size();
    }
}
