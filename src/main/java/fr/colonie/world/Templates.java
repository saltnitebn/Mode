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
            // ville ronde fortifiée à quatre portes, donjon au centre
            new Piece("ring_city", "ring_city.schematic", 0, 0, 133, 133, 70, 300));

    /** Les trois maisons sombres du bourg de départ (une même schématique, découpée). */
    public static final List<Piece> START_HOUSES = List.of(
            new Piece("maison_sombre_1", "maisons_sombres.schem", 0, 0, 39, 50, 25, 0),
            new Piece("maison_sombre_2", "maisons_sombres.schem", 0, 50, 39, 99, 25, 0),
            new Piece("maison_sombre_3", "maisons_sombres.schem", 0, 99, 39, 150, 25, 0));

    @Nullable
    public static Piece city(@Nullable String id) {
        if (id == null) return null;
        for (Piece p : CITIES) if (p.id().equals(id)) return p;
        return null;
    }
}
