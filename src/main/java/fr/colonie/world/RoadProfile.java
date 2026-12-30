package fr.colonie.world;

/**
 * Le profil en long d'une route ou d'une rue : des hauteurs du terrain, une par bloc, on tire une chaussée sans
 * marche brutale. Un ravin étroit est enjambé, une bosse étroite entaillée, une falaise franchie moitié en
 * déblai, moitié en remblai ; la chaussée ne passe jamais sous l'eau.
 */
final class RoadProfile {
    private RoadProfile() {}

    /** Montée au plus : deux blocs tous les cinq pas. */
    static final double SLOPE = 0.4;
    /** Pas de contrainte de hauteur à cet endroit. */
    static final int NONE = Integer.MIN_VALUE;

    /** {@code floor} : hauteur minimale par point (tablier au-dessus de l'eau), ou {@link #NONE}. */
    static int[] smooth(int[] ground, int[] floor) {
        int n = ground.length;
        if (n == 0) return new int[0];
        // trop court pour la différence de hauteur (village perché) : une pente plus raide, au pire un escalier
        double slope = Math.max(SLOPE, Math.min(1, 1.1 * Math.abs(ground[0] - ground[n - 1]) / Math.max(1, n - 1)));
        double[] raw = new double[n];
        for (int s = 0; s < n; s++) raw[s] = median(ground, s);
        raw[0] = ground[0];
        raw[n - 1] = ground[n - 1];
        bridge(raw, upper(raw, slope), 40, slope);
        bridge(raw, lower(raw, slope), 24, slope);
        double[] up = upper(raw, slope), low = lower(raw, slope);
        double[] min = new double[n];
        for (int s = 0; s < n; s++) min[s] = floor[s] == NONE ? -1e6 : floor[s];
        min = upper(min, slope);
        int[] out = new int[n];
        for (int s = 0; s < n; s++) {
            double p = (up[s] + low[s]) / 2;
            // les deux bouts gardent la hauteur du sol : la route touche la rue ou la porte de plain-pied
            p = Math.max(ground[0] - slope * s, Math.min(ground[0] + slope * s, p));
            int e = n - 1 - s;
            p = Math.max(ground[n - 1] - slope * e, Math.min(ground[n - 1] + slope * e, p));
            out[s] = (int) Math.round(Math.max(p, min[s]));
        }
        return out;
    }

    /** Pareil, mais les points {@code fixed} (une autre route, déjà posée) gardent leur hauteur : on s'y raccorde. */
    static int[] smooth(int[] ground, int[] floor, boolean[] fixed) {
        int n = ground.length;
        int[] out = ground.clone();
        for (int s = 0; s < n; s++) {
            if (fixed[s]) continue;
            int e = s;
            while (e < n && !fixed[e]) e++;
            // du dernier point fixe au suivant, bouts compris
            int a = Math.max(0, s - 1), b = Math.min(n, e + 1);
            int[] part = smooth(java.util.Arrays.copyOfRange(ground, a, b), java.util.Arrays.copyOfRange(floor, a, b));
            System.arraycopy(part, s - a, out, s, e - s);
            s = e;
        }
        return out;
    }

    private static double median(int[] g, int s) {
        int a = Math.max(0, s - 2), b = Math.min(g.length, s + 3);
        int[] w = java.util.Arrays.copyOfRange(g, a, b);
        java.util.Arrays.sort(w);
        return w[w.length / 2];
    }

    /** La plus basse courbe en pente douce qui passe au-dessus de {@code v}. */
    private static double[] upper(double[] v, double slope) {
        double[] u = v.clone();
        for (int s = 1; s < u.length; s++) u[s] = Math.max(u[s], u[s - 1] - slope);
        for (int s = u.length - 2; s >= 0; s--) u[s] = Math.max(u[s], u[s + 1] - slope);
        return u;
    }

    /** La plus haute courbe en pente douce qui passe en dessous de {@code v}. */
    private static double[] lower(double[] v, double slope) {
        double[] u = v.clone();
        for (int s = 1; s < u.length; s++) u[s] = Math.min(u[s], u[s - 1] + slope);
        for (int s = u.length - 2; s >= 0; s--) u[s] = Math.min(u[s], u[s + 1] + slope);
        return u;
    }

    /** Creux (ou bosses) étroits dont les deux bords sont à peu près à la même hauteur : on suit l'enveloppe. */
    private static void bridge(double[] raw, double[] envelope, int maxLength, double slope) {
        int n = raw.length;
        for (int s = 0; s < n; s++) {
            if (Math.abs(envelope[s] - raw[s]) < 1e-6) continue;
            int e = s;
            while (e < n && Math.abs(envelope[e] - raw[e]) >= 1e-6) e++;
            int len = e - s;
            if (s > 0 && e < n && len <= maxLength && Math.abs(raw[s - 1] - raw[e]) <= slope * 0.6 * len) {
                for (int k = s; k < e; k++) raw[k] = envelope[k];
            }
            s = e;
        }
    }
}
