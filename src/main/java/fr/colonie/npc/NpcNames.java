package fr.colonie.npc;

import net.minecraft.util.RandomSource;

/** Noms médiévaux. */
public final class NpcNames {
    private NpcNames() {}

    private static final String[] MALE = {
            "Anselme", "Aubin", "Baudouin", "Bertrand", "Clovis", "Désiré", "Enguerrand", "Firmin", "Gaspard",
            "Gauvain", "Guillaume", "Hugues", "Isidore", "Jacquemin", "Léandre", "Lothaire", "Martin", "Norbert",
            "Odon", "Perceval", "Prosper", "Raoul", "Siméon", "Thibaut", "Urbain", "Yvain", "Zacharie"
    };
    private static final String[] FEMALE = {
            "Adélaïde", "Albane", "Aude", "Berthe", "Blanche", "Colette", "Douce", "Éloïse", "Ermengarde",
            "Gisèle", "Héloïse", "Iseult", "Jeanne", "Mahaut", "Margaux", "Mathilde", "Odile", "Pernelle",
            "Rose", "Sibylle", "Thérèse", "Ursule", "Valentine", "Yolande"
    };
    private static final String[] FAMILY = {
            "Aubert", "Barbier", "Bonnefoy", "Boulanger", "Carpentier", "Charron", "Chevalier", "Delorme",
            "Dumoulin", "Fabre", "Faucheux", "Forestier", "Fournier", "Gaillard", "Lefèvre", "Lemercier",
            "Marchand", "Meunier", "Pelletier", "Rivière", "Roussel", "Tisserand", "Vasseur", "Vigneron"
    };

    public static String firstName(RandomSource random, boolean female) {
        String[] list = female ? FEMALE : MALE;
        return list[random.nextInt(list.length)];
    }

    public static String familyName(RandomSource random) {
        return FAMILY[random.nextInt(FAMILY.length)];
    }
}
