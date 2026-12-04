package fr.colonie.ai;

import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.world.level.Level;

/**
 * L'horaire des habitants, d'après l'horloge du jour (0 = 6 h, 6000 = midi, 12000 = 18 h) :
 * le travail de 7 h à 18 h, la soirée chez soi, la nuit au lit de 19 h à 5 h.
 * C'est l'heure qui compte, pas la lumière : un orage en plein jour n'envoie personne se coucher.
 */
public final class WorkDay {
    private WorkDay() {}

    public static final int WORK_START = 1000, WORK_END = 12000;
    public static final int NIGHT_START = 13000, NIGHT_END = 23000;

    private static long time(Level level) {
        return Math.floorMod(level.getDayTime(), 24000L);
    }

    /** Les heures de travail (7 h – 18 h). */
    public static boolean workTime(Level level) {
        long t = time(level);
        return t >= WORK_START && t < WORK_END;
    }

    /** La nuit (19 h – 5 h) : on dort. */
    public static boolean night(Level level) {
        long t = time(level);
        return t >= NIGHT_START && t < NIGHT_END;
    }

    /**
     * Doit-il être au travail en ce moment ? Tout habitant adulte qui a un toit, pendant les heures de travail.
     * Les sans-abri, les enfants, les gens de passage (caravanes, bandits, chasseurs de primes) et les compagnons
     * du joueur ne sont pas tenus d'y être.
     */
    public static boolean onDuty(ColonistEntity npc) {
        if (!workTime(npc.level()) || npc.isChild() || npc.isDowned() || npc.getTownHall() == null) return false;
        NpcRecord r = npc.record();
        return r.home() != null && r.caravan() == 0 && r.clan() == 0 && r.hunting() == null && r.companion() == null;
    }
}
