package fr.colonie.player;

import fr.colonie.time.ColonieCalendar;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Brigand, on le devient par ses actes, quelle que soit sa classe :
 * <ul>
 *   <li>un vol (vol à la tire, caravane détroussée…) fait de vous un <b>petit brigand</b> ; cela s'efface avec le
 *   temps (quelques jours) ou les bonnes actions ;</li>
 *   <li>le meurtre d'un innocent fait de vous un <b>brigand</b>, un hors-la-loi : les gardes des villes vous
 *   attaquent à vue. Il faut un mois, ou beaucoup de bonnes actions, pour qu'on l'oublie.</li>
 * </ul>
 * Dans les deux cas, les clans de bandits vous tiennent pour l'un des leurs et vous laissent passer.
 */
public final class Outlaw {
    private Outlaw() {}

    public static final int HONEST = 0, PETTY = 1, BRIGAND = 2;

    /** Points de larcin : un vol, une caravane arrêtée. */
    public static final int THEFT = 25, HOLDUP = 40;
    /** Points de sang : un meurtre. */
    public static final int MURDER = 30;
    /** Ce qui s'efface chaque jour. */
    private static final int PETTY_DECAY = 5, BLOOD_DECAY = 1;

    public static int status(PlayerProfile p) {
        if (p.blood() > 0) return BRIGAND;
        return p.larceny() > 0 ? PETTY : HONEST;
    }

    public static Component title(int status) {
        return Component.translatable("outlaw.colonie.status" + status);
    }

    /** Un vol. */
    public static void theft(ServerPlayer player, int points) {
        PlayerProfile p = PlayerData.get(player);
        Justice.breakPilgrimage(player, "msg.colonie.pilgrim_broken");
        int before = status(p);
        p.setLarceny(Math.min(200, p.larceny() + points));
        announce(player, before, status(p));
    }

    /** Le meurtre d'un innocent. */
    public static void murder(ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        Justice.breakPilgrimage(player, "msg.colonie.pilgrim_broken");
        int before = status(p);
        p.setBlood(Math.min(120, p.blood() + MURDER));
        p.setLarceny(Math.max(p.larceny(), THEFT));
        announce(player, before, status(p));
    }

    /** Une bonne action (un bandit tué, une caravane escortée, une quête rendue) : on oublie un peu. */
    public static void goodDeed(ServerPlayer player, int points) {
        PlayerProfile p = PlayerData.get(player);
        int before = status(p);
        if (before == HONEST) return;
        p.setLarceny(Math.max(0, p.larceny() - points));
        p.setBlood(Math.max(0, p.blood() - points / 3));
        if (p.blood() == 0 && before == BRIGAND) p.setLarceny(Math.max(p.larceny(), 1)); // encore un peu de méfiance
        announce(player, before, status(p));
    }

    /** Amende payée, absolution, peine purgée : la justice est passée, on repart à zéro. */
    public static void pardon(ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        int before = status(p);
        p.setLarceny(0);
        p.setBlood(0);
        announce(player, before, HONEST);
        fr.colonie.world.Bandits.leave(player.serverLevel(), player); // un honnête homme n'a plus sa place au camp
    }

    /** Chaque jour qui passe sans histoire, la réputation s'efface un peu. */
    public static void tick(ServerPlayer player, PlayerProfile p) {
        long day = ColonieCalendar.get(player.server).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
        if (p.outlawDay() == 0 || day < p.outlawDay()) {
            p.setOutlawDay(day);
            return;
        }
        if (p.pilgrim() && day > p.pilgrimUntil()) Justice.breakPilgrimage(player, "msg.colonie.pilgrim_expired");
        if (day == p.outlawDay()) return;
        long days = day - p.outlawDay();
        p.setOutlawDay(day);
        int before = status(p);
        if (before == HONEST) return;
        p.setLarceny((int) Math.max(0, p.larceny() - PETTY_DECAY * days));
        // qui vit avec un clan reste un brigand aux yeux de tous
        if (fr.colonie.world.Bandits.clanOf(player.serverLevel(), player.getUUID()) != null) p.setLarceny(Math.max(p.larceny(), THEFT));
        p.setBlood((int) Math.max(0, p.blood() - BLOOD_DECAY * days));
        if (p.blood() == 0 && before == BRIGAND) p.setLarceny(Math.max(p.larceny(), 1));
        announce(player, before, status(p));
    }

    private static void announce(ServerPlayer player, int before, int after) {
        if (before == after) return;
        ChatFormatting color = after == BRIGAND ? ChatFormatting.DARK_RED : after == PETTY ? ChatFormatting.GOLD : ChatFormatting.GREEN;
        player.sendSystemMessage(Component.translatable("outlaw.colonie.became" + after).withStyle(color));
        if (before == HONEST) Justice.rumor(player);
    }
}
