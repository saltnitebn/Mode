package fr.colonie.time;

import fr.colonie.core.ColonieConfig;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Horloge du mod : un compteur de ticks qui ne recule jamais (contrairement à l'heure du jour,
 * modifiable par /time). Il avance d'un tick par tick serveur, et du saut d'heure quand on dort.
 * Toutes les durées de vie (âges, grossesses…) se mesurent sur ce compteur.
 */
public class ColonieCalendar extends SavedData {
    public static final long TICKS_PER_DAY = 24_000L;
    private static final String NAME = "colonie_calendar";
    /** Au-delà, un saut d'heure est considéré comme un /time set et ignoré. */
    private static final long MAX_SKIP = TICKS_PER_DAY;

    private long totalTicks;
    private long lastDayTime = -1;

    public static ColonieCalendar get(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        return overworld.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ColonieCalendar::new, ColonieCalendar::load, null), NAME);
    }

    /** Appelé à chaque tick serveur. */
    public void tick(ServerLevel overworld) {
        long dayTime = overworld.getDayTime();
        long delta = lastDayTime < 0 ? 1 : dayTime - lastDayTime;
        totalTicks += (delta > 1 && delta <= MAX_SKIP) ? delta : 1;
        lastDayTime = dayTime;
        setDirty();
    }

    /** Avance le temps (commandes de test) : le compteur et l'heure du monde. */
    public void advance(ServerLevel overworld, long ticks) {
        totalTicks += ticks;
        overworld.setDayTime(overworld.getDayTime() + ticks);
        lastDayTime = overworld.getDayTime();
        setDirty();
    }

    public long totalTicks() {
        return totalTicks;
    }

    public Date date() {
        return Date.of(totalTicks);
    }

    /** Une date du calendrier. {@code month} commence à 0, {@code day} et {@code year} à 1. */
    public record Date(long year, int month, int day, long totalDays, int hour, int minute) {
        public static Date of(long ticks) {
            int daysPerMonth = ColonieConfig.DAYS_PER_MONTH.get();
            int monthsPerYear = ColonieConfig.MONTHS_PER_YEAR.get();
            long days = ticks / TICKS_PER_DAY;
            // le monde commence au printemps (1er avril pour une année de 12 mois) : de quoi semer avant l'hiver
            long months = days / daysPerMonth + Season.startMonth(monthsPerYear);
            // heure : le tick 0 d'un jour Minecraft correspond à 6 h du matin
            long inDay = ticks % TICKS_PER_DAY;
            int minutesOfDay = (int) ((inDay * 1440 / TICKS_PER_DAY + 360) % 1440);
            return new Date(months / monthsPerYear + 1, (int) (months % monthsPerYear), (int) (days % daysPerMonth) + 1,
                    days, minutesOfDay / 60, minutesOfDay % 60);
        }

        public Component monthName() {
            return month < 12
                    ? Component.translatable("calendar.colonie.month." + month)
                    : Component.translatable("calendar.colonie.month.generic", month + 1);
        }

        public Season season() {
            return Season.of(month, ColonieConfig.MONTHS_PER_YEAR.get());
        }

        public Component describe() {
            Component date = Component.translatable("calendar.colonie.date", day, monthName(), year,
                    String.format("%02d:%02d", hour, minute));
            return Component.translatable("calendar.colonie.date_season", date, season().displayName());
        }
    }

    // ---- sauvegarde ----

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("totalTicks", totalTicks);
        tag.putLong("lastDayTime", lastDayTime);
        return tag;
    }

    public static ColonieCalendar load(CompoundTag tag, HolderLookup.Provider registries) {
        ColonieCalendar c = new ColonieCalendar();
        c.totalTicks = tag.getLong("totalTicks");
        c.lastDayTime = tag.contains("lastDayTime") ? tag.getLong("lastDayTime") : -1;
        return c;
    }
}
