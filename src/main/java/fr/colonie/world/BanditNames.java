package fr.colonie.world;

import net.minecraft.util.RandomSource;

/** Noms de clans de bandits et surnoms de brigands. */
final class BanditNames {
    private BanditNames() {}

    private static final String[] BEASTS = {"Loups", "Corbeaux", "Sangliers", "Renards", "Vipères", "Freux", "Chacals", "Ours", "Busards", "Rats"};
    private static final String[] COLORS = {"Gris", "Noirs", "Rouges", "Blancs", "Fauves", "Sombres"};
    private static final String[] PLACES = {"de la Combe", "du Bois Noir", "de la Brume", "des Ronces", "du Gué Maudit",
            "de la Lande", "des Marais", "de la Ravine", "du Val Perdu", "des Fourrés"};
    private static final String[] GROUPS = {"les Écorcheurs", "les Coupe-Jarrets", "les Fils de la Brume", "les Sans-Nom",
            "les Égorgeurs", "les Chiens Errants", "la Compagnie Noire", "les Détrousseurs", "les Rôdeurs", "la Main Grise"};
    private static final String[] NICKNAMES = {"le Borgne", "le Balafré", "la Teigne", "le Rouge", "Sans-Pitié", "le Boiteux",
            "la Fouine", "le Muet", "Deux-Lames", "le Grêlé", "Tord-Cou", "le Noir", "la Belette", "Brise-Os", "le Manchot",
            "Gueule-Cassée", "le Chauve", "la Ronce", "Croc", "le Pendu"};

    static String clan(RandomSource r, String chief) {
        return switch (r.nextInt(4)) {
            case 0 -> "les " + BEASTS[r.nextInt(BEASTS.length)] + " " + COLORS[r.nextInt(COLORS.length)];
            case 1 -> "les " + BEASTS[r.nextInt(BEASTS.length)] + " " + PLACES[r.nextInt(PLACES.length)];
            case 2 -> GROUPS[r.nextInt(GROUPS.length)];
            default -> "la bande à " + chief;
        };
    }

    /** Les surnoms au féminin, pour les brigandes. */
    private static final java.util.Map<String, String> FEMININE = java.util.Map.of(
            "le Borgne", "la Borgne", "le Balafré", "la Balafrée", "le Rouge", "la Rouge", "le Boiteux", "la Boiteuse",
            "le Muet", "la Muette", "le Grêlé", "la Grêlée", "le Noir", "la Noire", "le Manchot", "la Manchote",
            "le Chauve", "la Chauve", "le Pendu", "la Pendue");

    static String nickname(RandomSource r, boolean female) {
        String n = NICKNAMES[r.nextInt(NICKNAMES.length)];
        return female ? FEMININE.getOrDefault(n, n) : n;
    }
}
