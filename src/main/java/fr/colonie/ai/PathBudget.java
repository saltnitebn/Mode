package fr.colonie.ai;

import net.minecraft.world.level.Level;

/**
 * Limite le nombre de calculs de chemin lancés par tick et par monde : avec beaucoup de colons,
 * les demandes en trop attendent le tick suivant au lieu de faire ramer le serveur.
 */
public final class PathBudget {
    private PathBudget() {}

    public static final int PER_TICK = 8;
    private static long tick = -1;
    private static Level level;
    private static int used;

    public static boolean take(Level lvl) {
        long now = lvl.getGameTime();
        if (now != tick || lvl != level) {
            tick = now;
            level = lvl;
            used = 0;
        }
        if (used >= PER_TICK) return false;
        used++;
        return true;
    }
}
