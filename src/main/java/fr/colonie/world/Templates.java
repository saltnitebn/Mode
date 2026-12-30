package fr.colonie.world;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Les constructions faites à la main, importées de schématiques ({@code data/colonie/schematics/}).
 * Pour ajouter une ville : déposer le fichier, puis une ligne dans {@link #CITIES}.
 */
public final class Templates {
    private Templates() {}

    /**
     * Une construction : fichier, zone utilisée (x0..x1 × z0..z1), rayon occupé sur la carte et distance minimale
     * au point de départ (pour ne pas tout montrer d'un coup).
     */
    public record Piece(String id, String file, int x0, int z0, int x1, int z1, int radius, int minSpawnDistance) {
        public int width() {
            return x1 - x0;
        }

        public int length() {
            return z1 - z0;
        }
    }

    /** Les villes du monde, une fois chacune. */
    public static final List<Piece> CITIES = List.of(
            // quartier alsacien à colombages, avec son couvent et son cloître : la grande ville, loin du départ
            new Piece("unterlinden", "unterlinden.schem", 0, 0, 236, 154, 120, 650),
            // ville ronde fortifiée à quatre portes, agrandie autour de sa cathédrale (tools/expand_ring_city.py) :
            // la ville du pape, avec sa place du marché devant la façade de la cathédrale
            new Piece("ring_city", "ring_city_grande.schematic+cathedrale.schem@0,25", 0, 0, 249, 249, 128, 300));

    /** La ville du pape, et le coin de sa caserne dans la schématique (réservé par tools/expand_ring_city.py). */
    public static final String RING_CITY = "ring_city";
    public static final int[] RING_CITY_BARRACKS = {208, 129};
    /** Le milieu de la place du marché (la fontaine), devant la façade de la cathédrale, dans la même schématique. */
    public static final int[] RING_CITY_MARKET = {124, 65};
    /** Sa demi-largeur (x) et sa demi-longueur (z). */
    public static final int[] RING_CITY_MARKET_HALF = {26, 23};

    /** Le terrain d'une guilde ({@code GuildHalls}) dans une ville : son coin (le plus petit x et z), et où regarde sa façade. */
    public record Plot(int x, int z, net.minecraft.core.Direction front, boolean merchants) {}

    /** Les deux guildes de chaque ville, face à face. Ceux de la ville ronde sont réservés par tools/expand_ring_city.py. */
    public static List<Plot> guildPlots(String id) {
        return switch (id) {
            case RING_CITY -> List.of(new Plot(17, 99, net.minecraft.core.Direction.SOUTH, false),
                    new Plot(17, 128, net.minecraft.core.Direction.NORTH, true));
            // la grande esplanade du nord
            case "unterlinden" -> List.of(new Plot(70, 12, net.minecraft.core.Direction.EAST, false),
                    new Plot(102, 12, net.minecraft.core.Direction.WEST, true));
            default -> List.of();
        };
    }

    /** Le terrain de la banque ({@code BankHall}) : à la ville ronde, réservé par tools/expand_ring_city.py. */
    @Nullable
    public static Plot bankPlot(String id) {
        return switch (id) {
            case RING_CITY -> new Plot(107, 28, net.minecraft.core.Direction.EAST, false); // sur l'avenue du nord, devant le marché
            case "unterlinden" -> new Plot(90, 34, net.minecraft.core.Direction.NORTH, false); // au fond de l'esplanade, entre les guildes
            default -> null;
        };
    }

    /** Les églises, à la place des abbayes : des prêtres y vivent. */
    public static final List<Piece> CHURCHES = List.of(
            // petite église blanche à clocher pointu
            new Piece("eglise_blanche", "eglise_blanche.schem", 0, 0, 29, 38, 24, 250),
            // grande église de pierre (« church », par dieuxconcombre)
            new Piece("eglise", "eglise.schem", 0, 0, 62, 90, 52, 350));

    /** Villages faits à la main (un seul village de chaque ; les autres sont construits par le mod). */
    public static final List<Piece> VILLAGES = List.of(
            // Dolinni : village rond derrière une palissade, rues pavées, échoppes et champs
            new Piece("dolinni", "dolinni.schem", 0, 0, 189, 180, 96, 400));

    /** Une construction, quelle que soit sa liste. */
    @Nullable
    public static Piece piece(@Nullable String id) {
        if (id == null) return null;
        for (List<Piece> l : List.of(CITIES, CHURCHES, VILLAGES)) for (Piece p : l) if (p.id().equals(id)) return p;
        return null;
    }

    /** Toutes les constructions placées sur la carte (pour les lire d'avance). */
    public static List<Piece> all() {
        List<Piece> out = new java.util.ArrayList<>(CITIES);
        out.addAll(CHURCHES);
        out.addAll(VILLAGES);
        return out;
    }

    /**
     * La construction du {@code n}-ième lieu de ce genre, ou null s'il est construit par le mod : chaque ville,
     * les premières abbayes (des églises), le deuxième village (le premier, près du départ, reste modeste).
     */
    @Nullable
    public static Piece forKind(SiteKind kind, int n) {
        return switch (kind) {
            case VILLE -> n < CITIES.size() ? CITIES.get(n) : null;
            case ABBAYE -> n < CHURCHES.size() ? CHURCHES.get(n) : null;
            case VILLAGE -> n >= 1 && n - 1 < VILLAGES.size() ? VILLAGES.get(n - 1) : null;
            default -> null;
        };
    }

    /** Rang d'une ville dans {@link #CITIES} (0 = la grande ville du roi ; 1 = la ville du pape). */
    public static int cityRank(String id) {
        for (int i = 0; i < CITIES.size(); i++) if (CITIES.get(i).id().equals(id)) return i;
        return -1;
    }
}
