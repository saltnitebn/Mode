package fr.colonie.colony;

import java.util.Random;
import java.util.Set;

/**
 * Noms de lieux façon toponymie médiévale française : préfixe + suffixe (Valbrune, Rochefort),
 * « Saint- » + prénom (abbayes, bourgs), complément selon le lieu pour les grandes villes
 * (Rochefort-sur-Mer). Deux lieux n'ont jamais le même nom.
 */
public final class TownNames {
    private TownNames() {}

    /** Genre de lieu : change le style du nom. */
    public enum Kind { VILLAGE, VILLE, ABBAYE, CHATEAU }

    private static final String[] PREFIXES = {
            "Val", "Mont", "Beau", "Roche", "Bois", "Fon", "Clair", "Haut", "Gué", "Bel", "Champ", "Grand",
            "Pierre", "Ver", "Chantel", "Mor", "Lou", "Esp", "Mal", "Blanc", "Rouge", "Chêne", "Fresn", "Aube",
            "Ravel", "Brun", "Saul", "Mirabel", "Cour", "Ormes"
    };
    private static final String[] SUFFIXES = {
            "brune", "fort", "court", "ville", "bourg", "mont", "lieu", "val", "fontaine", "roche", "pré",
            "noue", "mesnil", "ferté", "rive", "garde", "combe", "selve", "marche", "lande", "vent", "bois"
    };
    private static final String[] SAINTS = {
            "Aubin", "Gilles", "Rémi", "Martin", "Denis", "Germain", "Hilaire", "Médard", "Anselme", "Brice",
            "Odile", "Geneviève", "Agathe", "Colombe", "Radegonde", "Clotilde", "Benoît", "Bertrand", "Loup", "Firmin"
    };
    private static final String[] COMPLEMENTS = {
            "-sur-Mer", "-les-Bois", "-le-Haut", "-le-Bas", "-sur-Rivière", "-en-Vallée", "-la-Forêt",
            "-des-Prés", "-aux-Rochers", "-la-Vieille", "-le-Grand", "-des-Monts"
    };

    public static String generate(Random random, Set<String> taken) {
        return generate(random, taken, Kind.VILLAGE);
    }

    public static String generate(Random random, Set<String> taken, Kind kind) {
        for (int attempt = 0; attempt < 200; attempt++) {
            String name = switch (kind) {
                case ABBAYE -> saint(random);
                case CHATEAU -> "Château " + de(base(random));
                case VILLE -> base(random) + (random.nextInt(3) == 0 ? "" : pick(random, COMPLEMENTS));
                case VILLAGE -> random.nextInt(8) == 0 ? saint(random) : base(random);
            };
            if (!taken.contains(name)) return name;
        }
        return base(random) + " " + (taken.size() + 1);
    }

    private static final java.util.Set<String> FEMALE_SAINTS = java.util.Set.of("Odile", "Geneviève", "Agathe", "Colombe", "Radegonde", "Clotilde");

    private static String saint(Random random) {
        String n = pick(random, SAINTS);
        return (FEMALE_SAINTS.contains(n) ? "Sainte-" : "Saint-") + n;
    }

    /** « de Valbrune », « d'Espbois » : élision devant une voyelle. */
    public static String de(String name) {
        char c = Character.toLowerCase(name.charAt(0));
        return "aeiouéèêâîôûh".indexOf(c) >= 0 ? "d'" + name : "de " + name;
    }

    /** « Château de Valbrune » → « Valbrune ». */
    public static String stripCastle(String name) {
        if (name.startsWith("Château de ")) return name.substring("Château de ".length());
        if (name.startsWith("Château d'")) return name.substring("Château d'".length());
        return name;
    }

    private static String base(Random random) {
        String p = pick(random, PREFIXES);
        String s = pick(random, SUFFIXES);
        // éviter « Valval », « Montmont » ; adoucir la jonction de deux voyelles
        if (p.equalsIgnoreCase(s)) s = "court";
        char last = Character.toLowerCase(p.charAt(p.length() - 1));
        if ("aeiouéè".indexOf(last) >= 0 && "aeiouéè".indexOf(s.charAt(0)) >= 0) s = s.substring(1);
        return p + s;
    }

    private static String pick(Random random, String[] values) {
        return values[random.nextInt(values.length)];
    }
}
