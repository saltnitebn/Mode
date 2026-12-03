package fr.colonie.client;

/**
 * Dessine la peau 64×64 d'un colon (format « joueur » : tête, corps, bras, jambes et leurs couches
 * extérieures). Tout est calculé à partir de son apparence (teint, cheveux, barbe, yeux, sexe, âge) et de
 * sa tenue : celle de son métier (bûcheron, mineur, fermier, forgeron, cuisinier, garde, bâtisseur, sans
 * emploi), de son rôle (seigneur ou dame, prévôt, abbé, maîtres de guilde) ou de son lieu (moine, noble).
 * <p>
 * Java pur, sans classe de Minecraft : on peut l'essayer hors du jeu (voir {@code tools/SkinPreview.java}).
 * Les couleurs sont au format ARGB ; 0 = transparent.
 */
public final class SkinPainter {
    // métiers et rôles (codes indépendants des énumérations du mod)
    public static final int JOB_NONE = -1, JOB_LUMBERJACK = 0, JOB_MINER = 1, JOB_FARMER = 2, JOB_SMITH = 3,
            JOB_COOK = 4, JOB_GUARD = 5, JOB_BUILDER = 6;
    public static final int ROLE_NONE = 0, ROLE_CHEF = 1, ROLE_LORD = 2, ROLE_ABBOT = 3, ROLE_MERCHANT = 4, ROLE_ADVENTURER = 5,
            ROLE_KING = 6, ROLE_POPE = 7, ROLE_PRIEST = 8, ROLE_BARON = 9, ROLE_KNIGHT = 10,
            ROLE_BANDIT = 11, ROLE_BANDIT_CHIEF = 12, ROLE_TRADER = 13;
    public static final int ATTIRE_MONK = 1, ATTIRE_NOBLE = 2;
    /** Tenues des classes de joueur (écran de choix de classe) : {@code CLASS_BASE + PlayerClass.ordinal()}. */
    public static final int CLASS_BASE = 100;

    private static final int TOP = 0, BOTTOM = 1, RIGHT = 2, FRONT = 3, LEFT = 4, BACK = 5;

    private static final int[] TONES = {0xFFF2D8C6, 0xFFE8C2A2, 0xFFD8AA84, 0xFFBF8A60, 0xFF9C6944, 0xFF74482D, 0xFF52321F};
    private static final int[] HAIRS = {0xFF1E1914, 0xFF3A2618, 0xFF5C3B22, 0xFF7C4E2C, 0xFF8E3A1C, 0xFFC49A56, 0xFFDCC68E};
    private static final int[] EYES = {0xFF2C1C10, 0xFF5A3A1E, 0xFF5E7438, 0xFF4F7EC4, 0xFF7D8A96};
    private static final int EYE_WHITE = 0xFFF2F0EA;
    private static final int GOLD = 0xFFD9AE3C;
    private static final int GOLD_DARK = 0xFF9E7826;
    private static final int LINEN = 0xFFEDE6D4;
    private static final int LEATHER = 0xFF6E4A2C;
    private static final int LEATHER_DARK = 0xFF3E2A1A;
    private static final int STEEL = 0xFF9AA0A8;

    private enum Kind { TUNIC, LUMBERJACK, MINER, FARMER, SMITH, COOK, GUARD, BUILDER, LORD, CHEF, ABBOT, MONK, MERCHANT, ADVENTURER, CHILD,
        MAGE, THIEF, BARD, KING, POPE, PRIEST, BARON, KNIGHT }

    private final int[] px = new int[64 * 64];
    private final int tone, style, beard, variant, colors;
    private final boolean female, slim, child, elder;
    private final int skin, hair, eye, beardColor;
    private final long seed;
    private final Kind kind;
    private final boolean skirt;
    /** Chef de clan de bandits : liseré rouge sang. */
    private final boolean chiefBandit;
    /** Classe de joueur « brigand » : cuir brun des bois plutôt que noir. */
    private final boolean brigand;

    // couleurs de la tenue
    private int shirt, pants, boots, belt = 0, trim = 0;
    private int sleeveRows = 10, bootTop = 9;
    private boolean neckline = true;

    private SkinPainter(int look, int job) {
        int t = look & 7;
        this.tone = Math.min(t, TONES.length - 1);
        int hairIdx = Math.min(look >> 3 & 7, HAIRS.length - 1);
        this.style = look >> 6 & 3;
        this.beard = look >> 8 & 3;
        this.eye = EYES[Math.min(look >> 10 & 7, EYES.length - 1)];
        this.variant = look >> 13 & 3;
        this.female = (look & 1 << 15) != 0;
        int stage = look >> 16 & 3;
        this.child = stage == 0;
        this.elder = stage == 2;
        int role = (look >> 18 & 7) | (look >> 26 & 3) << 3;
        int attire = look >> 21 & 3;
        this.colors = look >> 24 & 3;
        this.slim = female;
        this.seed = look * 0x9E3779B97F4A7C15L + job * 31L;
        this.skin = TONES[tone];
        int h = HAIRS[hairIdx];
        if (elder) h = (variant % 2 == 0) ? 0xFF8F8C88 : 0xFFD2D0C8;
        this.hair = h;
        this.beardColor = mul(h, 0.92);

        Kind k;
        if (child) k = Kind.CHILD;
        else if (role == ROLE_KING) k = Kind.KING;
        else if (role == ROLE_POPE) k = Kind.POPE;
        else if (role == ROLE_PRIEST) k = Kind.PRIEST;
        else if (role == ROLE_BARON) k = Kind.BARON;
        else if (role == ROLE_KNIGHT) k = Kind.KNIGHT;
        else if (role == ROLE_LORD) k = Kind.LORD;
        else if (role == ROLE_ABBOT) k = Kind.ABBOT;
        else if (role == ROLE_CHEF) k = Kind.CHEF;
        else if (role == ROLE_MERCHANT || role == ROLE_TRADER) k = Kind.MERCHANT;
        else if (role == ROLE_BANDIT || role == ROLE_BANDIT_CHIEF) k = Kind.THIEF;
        else if (role == ROLE_ADVENTURER) k = Kind.ADVENTURER;
        else if (attire == ATTIRE_MONK && job != JOB_GUARD) k = Kind.MONK;
        else if (attire == ATTIRE_NOBLE) k = Kind.LORD;
        else k = switch (job) {
                case JOB_LUMBERJACK -> Kind.LUMBERJACK;
                case JOB_MINER -> Kind.MINER;
                case JOB_FARMER -> Kind.FARMER;
                case JOB_SMITH -> Kind.SMITH;
                case JOB_COOK -> Kind.COOK;
                case JOB_GUARD -> Kind.GUARD;
                case JOB_BUILDER -> Kind.BUILDER;
                // classes de joueur : épéiste, archer, mage, prêtre, voleur, marchand, forgeron, paysan, barde
                case CLASS_BASE -> Kind.GUARD;
                case CLASS_BASE + 1 -> Kind.ADVENTURER;
                case CLASS_BASE + 2 -> Kind.MAGE;
                case CLASS_BASE + 3 -> Kind.ABBOT;
                case CLASS_BASE + 4 -> Kind.THIEF;
                case CLASS_BASE + 5 -> Kind.MERCHANT;
                case CLASS_BASE + 6 -> Kind.SMITH;
                case CLASS_BASE + 7 -> Kind.FARMER;
                case CLASS_BASE + 8 -> Kind.BARD;
                case CLASS_BASE + 9 -> Kind.THIEF; // brigand : cuir brun et foulard rouge
                default -> Kind.TUNIC;
            };
        this.kind = k;
        this.chiefBandit = role == ROLE_BANDIT_CHIEF || job == CLASS_BASE + 9;
        this.brigand = job == CLASS_BASE + 9;
        this.skirt = (female && k != Kind.GUARD && k != Kind.ADVENTURER) || k == Kind.MONK || k == Kind.ABBOT || k == Kind.MAGE
                || k == Kind.KING || k == Kind.POPE || k == Kind.PRIEST;
        outfitColors();
    }

    /** La peau d'un colon ; {@code look} : valeur synchronisée ({@code Appearance.sync}), {@code job} : code métier. */
    public static int[] paint(int look, int job) {
        SkinPainter p = new SkinPainter(look, job);
        p.draw();
        return p.px;
    }

    // ================================================================ couleurs de chaque tenue

    private int pick(int... colors) {
        return colors[variant % colors.length];
    }

    private void outfitColors() {
        boots = 0xFF3A2A1C;
        switch (kind) {
            case TUNIC -> {
                shirt = female ? pick(0xFF8A6A4A, 0xFF5E6E46, 0xFF6E4A5E) : pick(0xFFB09A76, 0xFF7A5A3A, 0xFF5E6C78);
                pants = female ? pick(0xFF6A5040, 0xFF4E5A3C, 0xFF56404E) : pick(0xFF5A4A3A, 0xFF4A4A48, 0xFF6A5A42);
                belt = 0xFFB89A62;
                sleeveRows = 8;
            }
            case LUMBERJACK -> {
                shirt = pick(0xFFA8322A, 0xFF2E6A3A, 0xFF2E4A8A);
                pants = female ? 0xFF5A4636 : 0xFF6A5236;
                belt = LEATHER_DARK;
                bootTop = 8;
                boots = 0xFF5A3A22;
            }
            case MINER -> {
                shirt = 0xFF4E4C4C;
                pants = female ? 0xFF4A4038 : 0xFF46382A;
                belt = LEATHER_DARK;
                boots = 0xFF2A2420;
            }
            case FARMER -> {
                shirt = LINEN;
                pants = female ? pick(0xFF6A7A46, 0xFF5A6A8A, 0xFF8A6A46) : pick(0xFF5E6A3A, 0xFF4A5A78, 0xFF7A5A3A);
                sleeveRows = 6;
                bootTop = 10;
            }
            case SMITH -> {
                shirt = 0xFF3A3632;
                pants = female ? 0xFF4A3E36 : 0xFF3E3A38;
                sleeveRows = 3;
                boots = 0xFF221E1C;
            }
            case COOK -> {
                shirt = 0xFFEDEBE4;
                pants = female ? pick(0xFF8A7458, 0xFF6A7A8A, 0xFF8A6A6A) : 0xFFB09A78;
                sleeveRows = 6;
                bootTop = 10;
            }
            case GUARD -> {
                shirt = STEEL;
                pants = 0xFF6E7278;
                trim = new int[]{0xFF9A2A22, 0xFF2A4A8E, 0xFF2E6A3A, 0xFF5A2A6A}[colors];
                belt = LEATHER_DARK;
                neckline = false;
                boots = 0xFF2E2622;
            }
            case BUILDER -> {
                shirt = pick(0xFFB87A34, 0xFFA05A2A, 0xFFC09A5A);
                pants = female ? 0xFF6A5442 : 0xFF5A4634;
                belt = LEATHER;
                sleeveRows = 6;
            }
            case LORD -> {
                shirt = female ? pick(0xFF2A3A7A, 0xFF6E1E2E, 0xFF2A5A3A) : pick(0xFF7A1E2E, 0xFF2A3A8A, 0xFF2A5A3A);
                pants = female ? shirt : 0xFF2A1E22;
                trim = GOLD;
                neckline = female;
                boots = 0xFF1E1A18;
                bootTop = 8;
            }
            case CHEF -> {
                shirt = female ? 0xFF2A3A6A : 0xFF1E2A4A;
                pants = female ? shirt : 0xFF5A5A5E;
                trim = GOLD;
                belt = LEATHER_DARK;
                neckline = false;
                bootTop = 8;
                boots = 0xFF1E1A18;
            }
            case ABBOT -> {
                shirt = 0xFFE8E4DA;
                pants = shirt;
                trim = 0xFF5A2A6A;
                neckline = false;
            }
            case MONK -> {
                shirt = new int[]{0xFF5A4030, 0xFF2A2624, 0xFF6A6460, 0xFF4A3A30}[colors];
                pants = shirt;
                belt = 0xFFD8C8A0;
                neckline = false;
            }
            case MERCHANT -> {
                shirt = female ? 0xFF1E5A4A : 0xFF1E4E5A;
                pants = female ? shirt : 0xFF6A1E22;
                trim = GOLD;
                belt = 0xFF5A2A6A;
                neckline = female;
                bootTop = 8;
            }
            case ADVENTURER -> {
                shirt = 0xFF6A4A2A;
                pants = 0xFF3E4234;
                trim = 0xFF2E4A2A;
                belt = LEATHER_DARK;
                neckline = false;
                bootTop = 7;
                boots = 0xFF4A3220;
            }
            case MAGE -> {
                shirt = 0xFF4A2A72;
                pants = shirt;
                trim = GOLD;
                belt = GOLD_DARK;
                neckline = false;
            }
            case THIEF -> {
                shirt = brigand ? 0xFF5A3E26 : 0xFF2C2A2A;
                pants = brigand ? 0xFF3A3024 : 0xFF1E1D1E;
                trim = chiefBandit ? 0xFF8E1A22 : 0xFF161616;
                belt = LEATHER_DARK;
                neckline = false;
                bootTop = 8;
                boots = 0xFF2A1E16;
            }
            case BARD -> {
                shirt = 0xFFA02A2A;
                pants = 0xFF5A2A5A;
                trim = 0xFFD8A830;
                belt = LEATHER;
                bootTop = 9;
                boots = 0xFF4A3220;
            }
            case KING -> {
                shirt = 0xFF8E1A22; // pourpre
                pants = shirt;
                trim = GOLD;
                belt = GOLD_DARK;
                neckline = false;
            }
            case POPE -> {
                shirt = 0xFFF4F1E8;
                pants = shirt;
                trim = GOLD;
                belt = 0xFFE0C060;
                neckline = false;
            }
            case PRIEST -> {
                shirt = 0xFF1E1C20; // soutane noire
                pants = shirt;
                neckline = false;
            }
            case BARON -> {
                shirt = pick(0xFF1E4A3A, 0xFF3A2A5A, 0xFF5A3A1E);
                pants = 0xFF2A2420;
                trim = 0xFFC8CCD4; // argent
                belt = LEATHER_DARK;
                neckline = false;
                bootTop = 8;
                boots = 0xFF1E1A18;
            }
            case KNIGHT -> {
                shirt = STEEL;
                pants = 0xFF6E7278;
                trim = new int[]{0xFF9A2A22, 0xFF2A4A8E, 0xFF2E6A3A, 0xFF5A2A6A}[colors];
                belt = LEATHER_DARK;
                neckline = false;
                bootTop = 6;
                boots = mul(STEEL, 0.85);
            }
            case CHILD -> {
                shirt = pick(0xFFC8B48C, 0xFF8AA0B4, 0xFFB48A7A);
                pants = female ? pick(0xFF8A6A5A, 0xFF6A7A5A, 0xFF7A6A8A) : 0xFF6A5A46;
                belt = 0xFFB89A62;
                sleeveRows = 5;
                bootTop = 11;
                boots = 0xFF4A3A2A;
            }
        }
    }

    // ================================================================ dessin

    private void draw() {
        box(0, 0, 8, 8, 8, this::head);
        box(32, 0, 8, 8, 8, this::headOverlay);
        box(16, 16, 8, 12, 4, (f, x, y) -> torso(f, x, y));
        box(16, 32, 8, 12, 4, (f, x, y) -> torsoOverlay(f, x, y));
        int aw = slim ? 3 : 4;
        box(40, 16, aw, 12, 4, (f, x, y) -> arm(f, x, y, false));
        box(40, 32, aw, 12, 4, (f, x, y) -> arm(f, x, y, true));
        box(32, 48, aw, 12, 4, (f, x, y) -> arm(f, x, y, false));
        box(48, 48, aw, 12, 4, (f, x, y) -> arm(f, x, y, true));
        box(0, 16, 4, 12, 4, (f, x, y) -> leg(f, x, y, false));
        box(0, 32, 4, 12, 4, (f, x, y) -> leg(f, x, y, true));
        box(16, 48, 4, 12, 4, (f, x, y) -> leg(f, x, y, false));
        box(0, 48, 4, 12, 4, (f, x, y) -> leg(f, x, y, true));
    }

    @FunctionalInterface
    private interface Fn {
        int color(int face, int x, int y);
    }

    private int boxW, boxD;

    private void box(int u, int v, int w, int h, int d, Fn f) {
        boxW = w;
        boxD = d;
        face(u + d, v, w, d, TOP, f);
        face(u + d + w, v, w, d, BOTTOM, f);
        face(u, v + d, d, h, RIGHT, f);
        face(u + d, v + d, w, h, FRONT, f);
        face(u + d + w, v + d, d, h, LEFT, f);
        face(u + d + w + d, v + d, w, h, BACK, f);
    }

    private void face(int fx, int fy, int fw, int fh, int face, Fn f) {
        for (int y = 0; y < fh; y++) {
            for (int x = 0; x < fw; x++) {
                int c = f.color(face, x, y);
                if (c == 0) continue;
                double shade = switch (face) {
                    case TOP -> 1.03;
                    case BOTTOM -> 0.82;
                    case RIGHT, LEFT -> 0.95;
                    case BACK -> 0.97;
                    default -> 1.0;
                };
                double n = 1 + 0.035 * noise(fx + x, fy + y);
                int ax = fx + x, ay = fy + y;
                if (ax >= 0 && ax < 64 && ay >= 0 && ay < 64) px[ay * 64 + ax] = mul(c, shade * n);
            }
        }
    }

    /** Profondeur d'une colonne d'une face latérale, depuis l'avant (0 = contre la face avant). */
    private int depth(int face, int x) {
        if (face == RIGHT) return boxD - 1 - x;
        if (face == LEFT) return x;
        return face == BACK ? boxD : 0;
    }

    // ---------------------------------------------------------------- tête

    private int head(int f, int x, int y) {
        if (hairOn(f, x, y)) return mul(hair, 0.9 + 0.14 * Math.abs(noise(x * 3 + f, y * 7)));
        if (f == FRONT) return faceColor(x, y);
        if (f == BOTTOM) return mul(skin, 0.86);
        int dp = depth(f, x);
        if ((f == RIGHT || f == LEFT) && !female && !child && beard == 2 && y >= 4 && dp <= 2) return beardColor;
        if ((f == RIGHT || f == LEFT) && dp == 4 && y >= 3 && y <= 5) return mul(skin, 0.9); // oreille
        return skin;
    }

    private int faceColor(int x, int y) {
        boolean bearded = !female && !child;
        if (y == 3 && !child && (x == 1 || x == 2 || x == 5 || x == 6)) return mul(hair, elder ? 0.95 : 0.85);
        if (y == 4) {
            if (x == 1 || x == 6) return EYE_WHITE;
            if (x == 2 || x == 5) return eye;
        }
        int mouthRow = 6;
        if (bearded) {
            switch (beard) {
                case 1 -> {
                    if (y >= 6 || (y == 5 && (x == 0 || x == 7))) {
                        if (y == 6 && (x == 3 || x == 4)) break;
                        return ((x + y) % 2 == 0) ? mix(skin, beardColor, 0.5) : mix(skin, beardColor, 0.25);
                    }
                }
                case 2 -> {
                    if (y == 7 && x >= 1 && x <= 6) return beardColor;
                    if (y == 6 && (x <= 2 || x >= 5)) return beardColor;
                    if (y == 5 && (x == 0 || x == 7)) return beardColor;
                }
                case 3 -> {
                    if (y == 6 && x >= 2 && x <= 5) return beardColor;
                    mouthRow = 7;
                }
                default -> {
                }
            }
        }
        if (y == 5 && (x == 3 || x == 4)) return mul(skin, 0.88);
        if (y == mouthRow && (x == 3 || x == 4)) return female ? mix(skin, 0xFFB04444, 0.45) : mix(skin, 0xFF7A3A2E, 0.35);
        if (female && y == 5 && (x == 1 || x == 6)) return mix(skin, 0xFFE07A7A, 0.16);
        if (elder && y == 5 && (x == 1 || x == 6)) return mul(skin, 0.92);
        return skin;
    }

    /** Coupe de cheveux (sur la couche de base de la tête). */
    private boolean hairOn(int f, int x, int y) {
        if (f == BOTTOM) return false;
        int dp = depth(f, x);
        boolean side = f == RIGHT || f == LEFT;
        if ((kind == Kind.MONK || kind == Kind.ABBOT) && female) return false; // cheveux sous le voile
        if (kind == Kind.MONK) { // tonsure
            if (f == TOP) return !(x >= 2 && x <= 5 && y >= 1 && y <= 6);
            if (f == FRONT) return false;
            if (side) return y >= 1 && y <= 4 && dp >= 1;
            return y >= 1 && y <= 5;
        }
        int s = style;
        if (!female && elder && (s == 0 || s == 1) && variant != 1) s = 3;
        if (child) s = female ? (s % 2) : 1;
        if (f == TOP) return female || s != 3 || y <= 2 || x == 0 || x == 7;
        if (female) {
            return switch (s) {
                case 0 -> f == FRONT ? (y <= 1 || ((x == 0 || x == 7) && y <= 6)) : true;
                case 1 -> f == FRONT ? y <= 1 : side ? (y <= 4 || dp >= 5) : true;
                case 2 -> f == FRONT ? y <= 1 : side ? (y <= 3 || (dp >= 4 && y <= 5)) : y <= 6;
                default -> f == FRONT ? (y <= 1 || ((x == 0 || x == 7) && y <= 4)) : y <= 5;
            };
        }
        return switch (s) {
            case 0 -> f == FRONT ? (y <= 1 || (y == 2 && (x == 0 || x == 7))) : side ? (y <= 2 || (dp >= 4 && y <= 4)) : y <= 4;
            case 1 -> f == FRONT ? y == 0 : side ? (y <= 1 || (dp >= 5 && y <= 2)) : y <= 3;
            case 2 -> f == FRONT ? (y <= 1 || ((x == 0 || x == 7) && y <= 5)) : side ? y <= 6 : y <= 7;
            default -> f == FRONT ? false : side ? (y >= 2 && y <= 4 && dp >= 2) : (y >= 1 && y <= 5);
        };
    }

    private int headOverlay(int f, int x, int y) {
        int hw = headwear(f, x, y);
        if (hw != 0) return hw;
        if (female && !child && kind != Kind.MONK && kind != Kind.ABBOT) {
            boolean side = f == RIGHT || f == LEFT;
            if (style == 0 && (f == BACK || (side && y >= 2 && depth(f, x) >= 1))) return mul(hair, 0.95);
            if (style == 2 && f == BACK && x >= 3 && x <= 4 && y >= 1 && y <= 3) return mul(hair, 0.85);
        }
        return 0;
    }

    /** Chapeaux, casques, coiffes (couche extérieure de la tête). */
    private int headwear(int f, int x, int y) {
        if (f == BOTTOM) return 0;
        boolean side = f == RIGHT || f == LEFT;
        int dp = depth(f, x);
        switch (kind) {
            case FARMER -> {
                if (variant == 2 && female) break;
                int straw = (x + y) % 2 == 0 ? 0xFFD8B860 : 0xFFC2A04C;
                if (f == TOP) return straw;
                if (y == 0) return straw;
                if (y == 1) return 0xFF6A4A2A;
            }
            case MINER -> {
                int cap = 0xFF4A3A2A;
                if (f == TOP) return cap;
                if (f == FRONT && y == 0) return (x == 3 || x == 4) ? 0xFFFFD860 : cap;
                if (side && (y <= 1 || (dp >= 4 && y <= 2))) return cap;
                if (f == BACK && y <= 2) return cap;
            }
            case GUARD -> {
                int steel = (y == 1 && x % 2 == 0) ? mul(STEEL, 0.78) : STEEL;
                if (f == TOP) return mul(STEEL, 1.1);
                if (f == FRONT && (y <= 1 || ((x == 3 || x == 4) && y <= 4))) return steel;
                if (side && y <= 3) return steel;
                if (f == BACK && y <= 4) return steel;
            }
            case COOK -> {
                int cap = 0xFFF2F0EA;
                if (f == TOP) return cap;
                if (y == 0 || (f != FRONT && y <= 1)) return cap;
            }
            case BUILDER -> {
                int cap = pick(0xFF9A6A2A, 0xFF7A4A22, 0xFFA88A52);
                if (f == TOP) return cap;
                if (f == FRONT && y == 0) return cap;
                if (f == FRONT && y == 1 && x >= 1 && x <= 6) return mul(cap, 0.7);
                if (f != FRONT && y <= 1) return cap;
            }
            case LUMBERJACK -> {
                if (variant != 0) break;
                int wool = y == 1 ? 0xFF7A2420 : 0xFFA02E26;
                if (f == TOP) return 0xFFA02E26;
                if (y <= 1) return wool;
            }
            case SMITH -> {
                if (variant != 1) break;
                if (f == TOP) return 0xFF6A2A24;
                if (y == 0 || (f != FRONT && y <= 1)) return 0xFF6A2A24;
            }
            case LORD -> {
                if (female && (variant != 2)) {
                    int veil = 0xFFF4F0E8;
                    if (f == TOP && y <= 3) return veil;
                    if (f == BACK && y >= 1) return veil;
                    if (side && y >= 2 && dp >= 3) return veil;
                }
                int row = female ? 2 : 1;
                if (f != TOP && y == row) return (f == FRONT && (x == 3 || x == 4)) ? 0xFFC0242A : GOLD;
            }
            case KING -> {
                // couronne d'or à fleurons, pierres rouge et bleue sur le devant
                if (f == TOP) return (x == 0 || x == 7 || y == 0 || y == 7) ? GOLD : 0;
                if (y == 1) return f == FRONT && x == 3 ? 0xFFC0242A : f == FRONT && x == 4 ? 0xFF2A4AC0 : GOLD;
                if (y == 0 && x % 2 == 0) return mul(GOLD, 1.1);
            }
            case POPE -> {
                // mitre blanche à bandes d'or
                int mitre = 0xFFF6F4EE;
                if (f == TOP) return (x == 3 || x == 4) ? GOLD : mitre;
                if (y <= 2) return (f == FRONT || f == BACK) && (x == 3 || x == 4) ? GOLD : y == 2 ? mul(GOLD, 0.9) : mitre;
            }
            case BARON -> {
                int fur = (x + y) % 3 == 0 ? 0xFF3A2E22 : 0xFF54412E; // toque de fourrure
                if (f == TOP) return fur;
                if (y <= 1) return fur;
            }
            case KNIGHT -> {
                // heaume fermé, fente des yeux
                int steel = (x + y) % 3 == 0 ? mul(STEEL, 0.85) : STEEL;
                if (f == TOP) return mul(STEEL, 1.1);
                if (f == FRONT && y == 4 && x >= 1 && x <= 6) return 0xFF161616;
                if (f == FRONT && y == 6 && (x == 2 || x == 5)) return 0xFF2A2A2A; // trous d'aération
                return steel;
            }
            case CHEF -> {
                int felt = female ? 0xFF2A2A44 : 0xFF2A2420;
                if (f == TOP) return felt;
                if (y == 0 || (f != FRONT && y <= 1)) return felt;
                if (f != FRONT && y == 2 && !female) return 0xFF7A1E22;
            }
            case ABBOT, MONK -> {
                if (kind == Kind.ABBOT && !female) {
                    if (f == TOP && x >= 2 && x <= 5 && y >= 2 && y <= 5) return 0xFF5A2A6A;
                    break;
                }
                if (!female) break;
                // religieuse : guimpe blanche et voile sombre
                int veil = 0xFF222020;
                if (f == TOP) return veil;
                if (f == FRONT) return y == 0 ? LINEN : (x == 0 || x == 7) ? LINEN : 0;
                if (side) return dp == 0 && y >= 1 ? LINEN : veil;
                return veil;
            }
            case MERCHANT -> {
                int hat = female ? 0xFF1E5A4A : 0xFF8E2424;
                if (f == TOP) return hat;
                if (y == 0 || (f != FRONT && y <= 1) || (f == BACK && y <= 3)) return hat;
                if (!female && side && y == 0 && dp == 6) return 0xFFF0F0F0; // plume
            }
            case MAGE, THIEF -> {
                int hood = kind == Kind.MAGE ? 0xFF3E2262 : 0xFF181818;
                if (kind == Kind.THIEF && f == FRONT && y >= 5 && y <= 7) return 0xFF242222; // masque
                if (f == TOP) return hood;
                if (f == FRONT && (y == 0 || x == 0 || x == 7)) return kind == Kind.MAGE && y == 0 ? GOLD : mul(hood, 0.82);
                if (side || f == BACK) return hood;
            }
            case BARD -> {
                int hat = 0xFF8E2424;
                if (f == TOP) return hat;
                if (y == 0 || (f != FRONT && y <= 1)) return hat;
                if (side && y <= 1 && dp >= 5) return 0xFFF4F0E8; // plume
            }
            case ADVENTURER -> {
                int hood = 0xFF2E4A2A;
                if (f == TOP) return hood;
                if (f == FRONT && (y == 0 || x == 0 || x == 7)) return mul(hood, y == 0 ? 1.0 : 0.82);
                if (side || f == BACK) return hood;
            }
            default -> {
            }
        }
        // coiffe de lin pour une partie des femmes du peuple
        if (female && !child && variant == 0 && (kind == Kind.TUNIC || kind == Kind.COOK || kind == Kind.FARMER || kind == Kind.BUILDER)) {
            if (f == TOP) return LINEN;
            if (f == FRONT && y == 0) return LINEN;
            if (side && (y <= 3 || (dp >= 3 && y <= 5))) return LINEN;
            if (f == BACK && y <= 5) return LINEN;
        }
        return 0;
    }

    // ---------------------------------------------------------------- corps

    private int torso(int f, int x, int y) {
        if (f == TOP) return shoulder();
        if (f == BOTTOM) return skirt ? mul(pants, 0.8) : mul(pants, 0.8);
        boolean front = f == FRONT, back = f == BACK;
        int dp = depth(f, x);

        // décolleté / encolure
        if (front && neckline && kind != Kind.LORD && kind != Kind.MERCHANT) {
            if (female && !child && y == 0 && x >= 2 && x <= 5) return skin;
            if (y == 0 && (x == 3 || x == 4)) return skin;
            if (!female && y == 1 && (x == 3 || x == 4) && kind != Kind.SMITH) return skin;
        }
        int c = shirtAt(f, x, y);

        // ceinture
        int beltRow = female && skirt ? 7 : 8;
        if (belt != 0 && y == beltRow && kind != Kind.SMITH) {
            if (front && kind == Kind.BUILDER && (x == 1 || x == 6)) return mul(LEATHER, 0.8);
            return belt;
        }
        // jupe ou robe sous la taille
        if (skirt && y > beltRow) return mul(pants, (x + y) % 3 == 0 ? 0.9 : 1.0);
        // chemise rentrée dans le pantalon
        if (!skirt && y >= 10 && kind != Kind.LORD && kind != Kind.CHEF && kind != Kind.MERCHANT && kind != Kind.ADVENTURER
                && kind != Kind.TUNIC && kind != Kind.CHILD && kind != Kind.BARON && kind != Kind.KNIGHT) return pants;
        if (dp < 0) return c;
        return c;
    }

    private int shoulder() {
        if (kind == Kind.LORD && !female) return ermine(0, 0);
        return shirtAt(FRONT, 3, 0);
    }

    private int ermine(int x, int y) {
        return ((x * 5 + y * 3 + (int) (seed & 7)) % 7 == 0) ? 0xFF1A1A1A : 0xFFF4F2EE;
    }

    /** Couleur du vêtement du haut à cet endroit (motifs, broderies, laçage…). */
    private int shirtAt(int f, int x, int y) {
        boolean front = f == FRONT;
        switch (kind) {
            case LUMBERJACK -> {
                boolean a = (x / 2 + y / 2) % 2 == 0;
                int c = a ? shirt : mul(shirt, 0.45);
                if (x % 4 == 0 || y % 4 == 0) c = mix(c, 0xFF101010, 0.25);
                return c;
            }
            case MINER -> {
                // gilet de cuir ouvert sur une chemise grise, quelques traces de suie
                if (front && (x <= 1 || x >= 6) || f != FRONT) {
                    int vest = LEATHER;
                    return noise(x * 11, y * 5 + f) > 0.75 ? mul(vest, 0.7) : vest;
                }
                return noise(x * 7, y * 13) > 0.7 ? mul(shirt, 0.7) : shirt;
            }
            case FARMER -> {
                // salopette : bretelles et bavette
                if (!female && front && (x == 1 || x == 6) && y <= 6) return pants;
                if (!female && front && y >= 6 && x >= 1 && x <= 6) return pants;
                if (!female && f == BACK && (x == 2 || x == 5) && y <= 7) return pants;
                if (female) return y >= 1 && y <= 6 && front && (x == 3 || x == 4) ? mul(0xFF6A4A3A, 1.0) : 0xFFE6DCC0;
                return shirt;
            }
            case GUARD, KNIGHT -> {
                int mail = ((x + y) % 2 == 0) ? STEEL : mul(STEEL, 0.78);
                return mail;
            }
            case KING -> {
                if (y <= 1) return ermine(x + f * 8, y); // col d'hermine
                if (front && (x == 3 || x == 4)) return y % 2 == 0 ? GOLD : mul(shirt, 0.8);
                return shirt;
            }
            case POPE -> {
                // pallium : bande dorée en Y sur la robe blanche
                if (front && y == 1 && x >= 1 && x <= 6) return GOLD;
                if (front && (x == 3 || x == 4) && y >= 1) return (y == 5 && x == 3) || (y == 4 || y == 6) && x == 4 ? 0xFFC0242A : GOLD;
                if (f == BACK && (x == 3 || x == 4)) return GOLD;
                return shirt;
            }
            case PRIEST -> {
                if (front && y == 0 && x >= 2 && x <= 5) return 0xFFF4F4F0; // col romain
                if (front && (x == 3 || x == 4) && y >= 2 && y % 2 == 0) return 0xFF3A3640; // boutons
                return shirt;
            }
            case BARON -> {
                if (y == 0) return mul(trim, 0.9);
                if (front && (x == 3 || x == 4) && y % 3 == 1) return trim;
                return shirt;
            }
            case LORD -> {
                if (!female && y <= 1) return ermine(x + f * 8, y);
                if (front && !female && (x == 3 || x == 4)) return (y % 2 == 0 && y > 1) ? GOLD : mul(shirt, 0.85);
                if (front && female && y == 0 && x >= 2 && x <= 5) return skin;
                if (front && female && y == 1 && x >= 1 && x <= 6) return GOLD;
                if (front && female && y == 0 && (x <= 1 || x >= 6)) return GOLD;
                if (female && y == 6) return GOLD;
                return shirt;
            }
            case CHEF -> {
                // chaîne de prévôt en V et médaille
                if (front) {
                    if ((y == 0 && (x == 0 || x == 7)) || (y == 1 && (x == 1 || x == 6)) || (y == 2 && (x == 2 || x == 5))
                            || (y == 3 && (x == 3 || x == 4))) return GOLD;
                    if (y == 4 && (x == 3 || x == 4)) return 0xFFF0D060;
                    if ((x == 3 || x == 4) && y >= 5 && y % 2 == 1) return mul(GOLD, 0.8);
                }
                return shirt;
            }
            case ABBOT -> {
                // étole violette bordée d'or, croix dorée
                if (front && (x == 1 || x == 6)) return trim;
                if (front && (x == 0 || x == 7) && y <= 1) return trim;
                if (front && x >= 3 && x <= 4 && y >= 2 && y <= 5) return GOLD;
                if (front && (x == 2 || x == 5) && y == 3) return GOLD;
                if (f == BACK && (x == 1 || x == 6)) return trim;
                return shirt;
            }
            case MONK -> {
                if (f == BACK && y <= 3) return mul(shirt, 0.8); // capuche rabattue
                if (front && y == 0 && x >= 2 && x <= 5) return mul(shirt, 0.75);
                return shirt;
            }
            case MERCHANT -> {
                if (front && (x == 3 || x == 4) && y < 7) return y % 2 == 0 ? GOLD : mul(shirt, 0.85);
                if (front && y >= 1 && y <= 6 && x == 6 - (y - 1)) return belt; // écharpe
                if (front && female && y == 0 && x >= 2 && x <= 5) return skin;
                if (front && female && y == 1 && x >= 1 && x <= 6) return GOLD;
                return shirt;
            }
            case MAGE -> {
                if (front && (x == 3 || x == 4)) return trim; // galon doré
                if (front && y == 0) return mul(shirt, 0.8);
                if ((x * 7 + y * 5) % 23 == 0) return 0xFFC8B8F0; // étoiles brodées
                return shirt;
            }
            case THIEF -> {
                if (front && x == 6 - y / 2 && y < 12) return LEATHER_DARK; // baudrier
                return shirt;
            }
            case BARD -> {
                int c = (x < 4) == (f != BACK) ? shirt : trim; // mi-parti rouge et jaune
                if (y == 1 && front) return 0xFFF0E8D8;
                return c;
            }
            case ADVENTURER -> {
                int c = shirt;
                if ((x + y * 3) % 5 == 0) c = 0xFFB0A080; // rivets
                if (front && (x == 0 || x == 7)) return mul(trim, 0.9); // bords de la cape
                return c;
            }
            case SMITH, COOK, BUILDER, TUNIC, CHILD -> {
                if (female && !child && front && y >= 1 && y <= 6 && (x == 3 || x == 4)) {
                    return (y % 2 == (x == 3 ? 0 : 1)) ? 0xFF3A2A1C : mul(shirt, 0.85); // laçage du corsage
                }
                if (kind == Kind.COOK && variant == 1 && noise(x * 5, y * 9 + f) > 0.6) return 0xFFFFFFFF; // farine
                return shirt;
            }
            default -> {
                return shirt;
            }
        }
    }

    /** Couche extérieure du torse : tabliers, tabard, cape, cheveux longs dans le dos, col d'hermine. */
    private int torsoOverlay(int f, int x, int y) {
        boolean front = f == FRONT, back = f == BACK;
        switch (kind) {
            case SMITH -> {
                int apron = 0xFF7A5230;
                if (front && y >= 1 && x >= 1 && x <= 6) return (y == 1 && (x == 1 || x == 6)) ? 0 : apron;
                if (front && y == 0 && (x == 2 || x == 5)) return mul(apron, 0.8);
                if ((f == RIGHT || f == LEFT) && y == 6) return mul(apron, 0.8);
            }
            case COOK -> {
                int apron = 0xFFF8F6F0;
                if (front && y >= (female ? 2 : 4) && x >= 1 && x <= 6) return apron;
                if (front && y == (female ? 1 : 3) && (x == 2 || x == 5)) return apron;
            }
            case FARMER, TUNIC -> {
                if (female && !child && front && y >= 6 && x >= 1 && x <= 6 && variant != 2) return 0xFFE8E0CC; // tablier
            }
            case KING, BARON -> {
                if (back) return mul(shirt, kind == Kind.KING ? 0.7 : 0.6); // cape
                if ((f == RIGHT || f == LEFT) && depth(f, x) >= 2) return mul(shirt, 0.65);
                if (kind == Kind.KING && y == 0) return ermine(x + f * 4, 0);
            }
            case GUARD, KNIGHT -> {
                // tabard aux couleurs du lieu, croix claire
                if ((front || back) && x >= 1 && x <= 6 && y >= 1 && y <= 11) {
                    boolean cross = (x == 3 || x == 4) && y >= 3 && y <= 8 || y == 5 && x >= 2 && x <= 5;
                    if (y == 8 && !cross) return 0;
                    return cross ? (trim == 0xFF2A4A8E ? 0xFFEDEDED : 0xFFE8C24A) : trim;
                }
            }
            case LORD, MERCHANT -> {
                if (!female && back) return mul(shirt, 0.6); // cape
                if (!female && (f == RIGHT || f == LEFT) && depth(f, x) >= 2) return mul(shirt, 0.6);
                if (!female && y == 0 && kind == Kind.LORD) return ermine(x + f * 4, 0);
            }
            case ADVENTURER -> {
                if (back) return mul(trim, (x + y) % 4 == 0 ? 0.85 : 1.0);
                if ((f == RIGHT || f == LEFT) && depth(f, x) >= 1) return trim;
                if (y == 0 && (front || f == TOP)) return trim;
            }
            case CHEF -> {
                if (back && female) return 0;
            }
            default -> {
            }
        }
        // cheveux longs dans le dos
        if (female && !child && back && kind != Kind.MONK && kind != Kind.ABBOT && kind != Kind.ADVENTURER) {
            if (style == 0 && y <= 4 && x >= 1 && x <= 6) return mul(hair, 0.95);
            if (style == 1 && (x == 3 || x == 4) && y <= 7) return mul(hair, (y % 2 == 0) ? 1.0 : 0.82); // tresse
        }
        return 0;
    }

    // ---------------------------------------------------------------- bras

    private int arm(int f, int x, int y, boolean overlay) {
        if (overlay) {
            if (kind == Kind.LORD && !female && y == 9 && f != TOP && f != BOTTOM) return GOLD;
            if (kind == Kind.KING && y == 9 && f != TOP && f != BOTTOM) return ermine(x + f * 3, y);
            if ((kind == Kind.LORD && female || kind == Kind.ABBOT || kind == Kind.MONK || kind == Kind.MAGE || kind == Kind.POPE || kind == Kind.PRIEST)
                    && y >= 7 && y <= 10 && f != TOP && f != BOTTOM)
                return mul(kind == Kind.ABBOT ? shirt : kind == Kind.MONK ? shirt : shirt, 0.92); // manches larges
            if (kind == Kind.ADVENTURER && y <= 2 && f != BOTTOM) return trim;
            return 0;
        }
        if (f == BOTTOM) return glove(y) != 0 ? glove(y) : skin;
        int g = glove(y);
        if (g != 0) return g;
        int rows = sleeveRows;
        if (kind == Kind.LORD || kind == Kind.ABBOT || kind == Kind.MONK || kind == Kind.CHEF || kind == Kind.MERCHANT
                || kind == Kind.MAGE || kind == Kind.THIEF || kind == Kind.BARD || kind == Kind.KING || kind == Kind.POPE
                || kind == Kind.PRIEST || kind == Kind.BARON || kind == Kind.KNIGHT) rows = 10;
        if (female && (kind == Kind.TUNIC || kind == Kind.COOK) && variant == 1) rows = 10;
        if (y < rows || f == TOP) {
            int c = f == TOP ? shoulder() : armCloth(f, x, y);
            if (y == rows - 1 && rows < 10 && kind != Kind.GUARD) c = mul(c, 0.85); // manche retroussée
            return c;
        }
        return skin;
    }

    private int armCloth(int f, int x, int y) {
        return switch (kind) {
            case LUMBERJACK -> shirtAt(FRONT, x + (f == FRONT ? 0 : 2), y);
            case GUARD, KNIGHT -> ((x + y) % 2 == 0) ? STEEL : mul(STEEL, 0.78);
            case MINER -> noise(x * 13, y * 7 + f) > 0.7 ? mul(shirt, 0.7) : shirt;
            case LORD -> female ? shirt : (y <= 1 ? ermine(x + f * 3, y) : shirt);
            case ADVENTURER -> mul(0xFF8A6A44, 1.0);
            case BARD -> (x + y) % 4 < 2 ? shirt : trim;
            case FARMER -> female ? 0xFFE6DCC0 : shirt;
            default -> shirt;
        };
    }

    private int glove(int y) {
        if (kind == Kind.SMITH && y >= 8) return LEATHER_DARK;
        if (kind == Kind.GUARD && y >= 9) return LEATHER;
        if (kind == Kind.KNIGHT && y >= 9) return mul(STEEL, 0.7); // gantelets
        if ((kind == Kind.ADVENTURER || kind == Kind.THIEF) && y >= 9) return LEATHER_DARK;
        return 0;
    }

    // ---------------------------------------------------------------- jambes

    private int leg(int f, int x, int y, boolean overlay) {
        if (overlay) {
            if (skirt) {
                // jupe évasée : plis
                if (f == TOP || f == BOTTOM) return 0;
                if (y < 3) return 0;
                int c = mul(pants, x % 2 == 0 ? 0.88 : 1.0);
                if (y == 11) c = trim != 0 && kind != Kind.MONK ? trim : mul(pants, 0.75);
                if (f == FRONT && apronOnSkirt() && y <= 9) return 0xFFE8E0CC;
                return c;
            }
            if (f == FRONT && kind == Kind.SMITH && y <= 7) return 0xFF7A5230;
            if (f == FRONT && kind == Kind.COOK && y <= 8) return 0xFFF8F6F0;
            return 0;
        }
        if (f == TOP) return skirt ? pants : pants;
        if (skirt) {
            if (f == BOTTOM) return kind == Kind.MONK ? skin : 0xFF2A201A;
            if (kind == Kind.MONK && y == 11) return (x % 2 == 0) ? LEATHER : skin; // sandales
            return mul(pants, y == 11 ? 0.8 : 1.0);
        }
        if (f == BOTTOM) return mul(boots, 0.7);
        if (y >= bootTop) {
            if (kind == Kind.LORD && y == bootTop && f == FRONT) return GOLD;
            return boots;
        }
        if (kind == Kind.GUARD || kind == Kind.KNIGHT) return ((x + y) % 2 == 0) ? pants : mul(pants, 0.85);
        if (kind == Kind.LORD && !female && (x + y) % 6 == 0) return mul(pants, 1.3);
        return pants;
    }

    private boolean apronOnSkirt() {
        return female && !child && variant != 2 && (kind == Kind.TUNIC || kind == Kind.FARMER || kind == Kind.COOK);
    }

    // ================================================================ couleurs

    private double noise(int x, int y) {
        long h = seed ^ (x * 0x9E3779B1L) ^ (y * 0x85EBCA77L);
        h ^= h >>> 31;
        h *= 0x7FB5D329728EA185L;
        h ^= h >>> 27;
        return ((h >>> 11) & 0xFFFF) / 32767.5 - 1.0;
    }

    static int mul(int c, double f) {
        int a = c >>> 24;
        int r = clamp((c >> 16 & 0xFF) * f), g = clamp((c >> 8 & 0xFF) * f), b = clamp((c & 0xFF) * f);
        return a << 24 | r << 16 | g << 8 | b;
    }

    static int mix(int c1, int c2, double t) {
        int r = clamp((c1 >> 16 & 0xFF) * (1 - t) + (c2 >> 16 & 0xFF) * t);
        int g = clamp((c1 >> 8 & 0xFF) * (1 - t) + (c2 >> 8 & 0xFF) * t);
        int b = clamp((c1 & 0xFF) * (1 - t) + (c2 & 0xFF) * t);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
