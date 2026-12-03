package fr.colonie.client;

/**
 * Charte graphique des interfaces : toutes les couleurs viennent d'ici.
 * <p>
 * Les huit couleurs de base (bloc « PALETTE ») sont aussi lues par {@code tools/gen_gui.py}, qui en tire
 * les textures (cadres, boutons, onglets…) : après une modification, relancer {@code python3 tools/gen_gui.py}.
 * Les autres couleurs en sont dérivées. Format ARGB.
 * <p>
 * Règles : parchemin pour les informations, bois sombre et or pour les cadres, or ancien pour les titres et
 * les sélections ; le vert est réservé à la confiance, le bleu à l'XP et à la magie, le rouge au danger.
 */
public final class ColonieTheme {
    private ColonieTheme() {}

    // PALETTE (lue par tools/gen_gui.py : garder le format « NOM = 0xFFRRGGBB; »)
    public static final int PARCHMENT = 0xFFD8C39A;
    public static final int DARK_WOOD = 0xFF302019;
    public static final int OLD_GOLD = 0xFFC49A45;
    public static final int TRUST = 0xFF65A66B;
    public static final int XP = 0xFF548BCC;
    public static final int DANGER = 0xFFB94C43;
    public static final int LEATHER = 0xFF765039;
    public static final int DEEP = 0xFF171512;
    // FIN PALETTE

    // ---------------------------------------------------------------- textes

    /** Encre principale sur le parchemin. */
    public static final int INK = DARK_WOOD;
    /** Descriptions, détails. */
    public static final int INK_SOFT = mix(DARK_WOOD, PARCHMENT, 0.34);
    /** Aides, mentions secondaires. */
    public static final int INK_FAINT = mix(DARK_WOOD, PARCHMENT, 0.52);
    /** Titres sur le parchemin : or ancien assombri (lisible sur fond clair). */
    public static final int INK_TITLE = shade(OLD_GOLD, 0.42);
    /** Valeurs mises en avant (niveaux, coûts) sur le parchemin. */
    public static final int INK_GOLD = shade(OLD_GOLD, 0.5);
    public static final int INK_TRUST = shade(TRUST, 0.58);
    public static final int INK_XP = shade(XP, 0.62);
    public static final int INK_DANGER = shade(DANGER, 0.78);

    /** Titres sur fond sombre (bannières, ruban). */
    public static final int TITLE_ON_DARK = mix(OLD_GOLD, 0xFFFFFFFF, 0.25);
    /** Texte des boutons de bois. */
    public static final int ON_WOOD = mix(PARCHMENT, 0xFFFFFFFF, 0.35);
    public static final int ON_WOOD_DISABLED = mix(PARCHMENT, DEEP, 0.45);
    /** Texte du bouton survolé. */
    public static final int ON_WOOD_HOVER = mix(OLD_GOLD, 0xFFFFFFFF, 0.45);

    // ---------------------------------------------------------------- fonds et effets

    /** Fond des écrans (remplace le flou vanilla) : haut et bas du dégradé. */
    public static final int BACKDROP_TOP = alpha(DEEP, 0xC8);
    public static final int BACKDROP_BOTTOM = alpha(DEEP, 0xEC);
    /** Lignes alternées et zones légèrement marquées sur le parchemin. */
    public static final int ROW_SHADE = alpha(DARK_WOOD, 0x14);
    public static final int SCROLL_TRACK = alpha(DARK_WOOD, 0x30);
    public static final int SCROLL_THUMB = LEATHER;
    /** Lueur dorée des boutons survolés (l'alpha est animé). */
    public static final int HOVER_GLOW = OLD_GOLD;

    // ---------------------------------------------------------------- jauges (haut, bas du dégradé)

    public static final int XP_TOP = mix(XP, 0xFFFFFFFF, 0.25), XP_BOTTOM = shade(XP, 0.7);
    public static final int TRUST_TOP = mix(TRUST, 0xFFFFFFFF, 0.2), TRUST_BOTTOM = shade(TRUST, 0.7);
    public static final int DANGER_TOP = mix(DANGER, 0xFFFFFFFF, 0.2), DANGER_BOTTOM = shade(DANGER, 0.68);
    /** Faim : cuir doré (devient « danger » quand elle est basse). */
    public static final int FOOD_TOP = mix(OLD_GOLD, 0xFFFFFFFF, 0.15), FOOD_BOTTOM = LEATHER;

    // ---------------------------------------------------------------- classes

    /**
     * Couleur d'identité de chaque classe (ruban et bouton de sa carte), dans l'ordre de {@code PlayerClass} :
     * épéiste, archer, mage, prêtre, voleur, marchand, forgeron, paysan, barde.
     */
    public static final int[] CLASS_COLORS = {
            0xFFA8312A, 0xFF3E7A36, 0xFF6A3E9E, 0xFFE8DCC0, 0xFF3A3A36, OLD_GOLD, 0xFF6E6E70, 0xFF4E8A3A, XP, 0xFF7A4A26,
    };

    /** Texte lisible sur une couleur de classe (sombre sur les couleurs claires). */
    public static int textOn(int color) {
        int r = color >> 16 & 0xFF, g = color >> 8 & 0xFF, b = color & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) > 165 ? DARK_WOOD : 0xFFFFF6E4;
    }

    // ---------------------------------------------------------------- HUD

    public static final int HUD_KEY_BACK = alpha(DARK_WOOD, 0xE0);
    public static final int HUD_KEY_TEXT = TITLE_ON_DARK;
    public static final int HUD_MANA_TEXT = mix(XP, 0xFFFFFFFF, 0.45);
    public static final int HUD_NO_MANA = alpha(DANGER, 0x70);
    public static final int HUD_COOLDOWN = alpha(DEEP, 0xA8);

    // ---------------------------------------------------------------- outils

    /** Assombrit (f < 1) ou éclaircit (f > 1) une couleur, alpha conservé. */
    public static int shade(int c, double f) {
        int a = c >>> 24;
        return a << 24 | clamp((c >> 16 & 0xFF) * f) << 16 | clamp((c >> 8 & 0xFF) * f) << 8 | clamp((c & 0xFF) * f);
    }

    /** Mélange de deux couleurs (t = 0 : la première, t = 1 : la seconde). */
    public static int mix(int a, int b, double t) {
        int al = clamp((a >>> 24) * (1 - t) + (b >>> 24) * t);
        int r = clamp((a >> 16 & 0xFF) * (1 - t) + (b >> 16 & 0xFF) * t);
        int g = clamp((a >> 8 & 0xFF) * (1 - t) + (b >> 8 & 0xFF) * t);
        int bl = clamp((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return al << 24 | r << 16 | g << 8 | bl;
    }

    /** La couleur avec une autre opacité (0 à 255). */
    public static int alpha(int c, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (c & 0xFFFFFF);
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
