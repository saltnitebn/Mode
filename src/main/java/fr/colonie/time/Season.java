package fr.colonie.time;

import fr.colonie.core.ColonieConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * Les quatre saisons, tirées du calendrier du mod (une saison = un quart de l'année : 3 mois de 5 jours par défaut).
 * <p>
 * Elles ne créent rien : elles changent seulement le rythme de la nature (la pousse des cultures à ciel ouvert)
 * et donc l'abondance. Les prix, eux, suivent les stocks réels (voir {@link fr.colonie.colony.Seasons}).
 */
public enum Season {
    HIVER(0.0, 1.25, 10),
    PRINTEMPS(1.0, 1.0, 6),
    ETE(1.0, 1.0, 6),
    AUTOMNE(0.6, 1.0, 12);

    /** Chance qu'une culture à ciel ouvert pousse quand le jeu le lui propose (1 : comme d'habitude). */
    public final double growth;
    /** Les colons ont plus faim quand il fait froid. */
    public final double hunger;
    /** Rations par habitant qu'une ville veut avoir en réserve à cette saison (l'automne : on fait les stocks). */
    public final int rationsPerHead;

    Season(double growth, double hunger, int rationsPerHead) {
        this.growth = growth;
        this.hunger = hunger;
        this.rationsPerHead = rationsPerHead;
    }

    /** Premier mois du calendrier : le début du printemps (avril pour 12 mois). */
    public static int startMonth(int monthsPerYear) {
        return monthsPerYear >= 4 ? monthsPerYear / 4 : 0;
    }

    /** La saison d'un mois (0 = janvier) : décembre-février l'hiver, mars-mai le printemps, etc. */
    public static Season of(int month, int monthsPerYear) {
        if (monthsPerYear < 4) return PRINTEMPS;
        int shifted = (month + 1) % monthsPerYear;
        return values()[Math.min(3, shifted * 4 / monthsPerYear)];
    }

    /** La saison qu'il fait (toujours le printemps si les saisons sont désactivées). */
    public static Season current(MinecraftServer server) {
        // demandé très souvent (chaque pousse de culture) : recalculé au plus une fois par seconde
        int tick = server.getTickCount();
        if (cached == null || tick < cachedAt || tick - cachedAt >= 20) {
            cached = ColonieConfig.SEASONS.get() ? ColonieCalendar.get(server).date().season() : PRINTEMPS;
            cachedAt = tick;
        }
        return cached;
    }

    private static Season cached;
    private static int cachedAt;

    /** Celle qui vient après. */
    public Season next() {
        return values()[(ordinal() + 1) % 4];
    }

    /** Les semaines qui précèdent l'hiver (l'automne) et l'hiver lui-même : on fait et on garde des réserves. */
    public boolean lean() {
        return this == AUTOMNE || this == HIVER;
    }

    public Component displayName() {
        return Component.translatable("season.colonie." + name().toLowerCase(java.util.Locale.ROOT));
    }
}
