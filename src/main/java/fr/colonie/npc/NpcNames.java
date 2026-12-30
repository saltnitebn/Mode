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

    /** Pays où l'on naît en ce moment (« La Terre »), ou null : noms français. Fil du serveur seulement. */
    @javax.annotation.Nullable
    private static fr.colonie.world.EarthMap.Country country;

    /** Les noms suivants seront ceux de ce pays (null : français). */
    public static void speak(@javax.annotation.Nullable String id) {
        fr.colonie.world.EarthMap.Country c = fr.colonie.world.EarthMap.byId(id);
        country = c == null || c.men().length == 0 ? null : c;
    }

    /** Le prénom d'un enfant : du pays d'où vient le nom de sa famille. */
    public static String childName(RandomSource random, boolean female, String family) {
        fr.colonie.world.EarthMap.Country before = country;
        country = null;
        if (!java.util.Arrays.asList(FAMILY).contains(family)) {
            for (fr.colonie.world.EarthMap.Country c : fr.colonie.world.EarthMap.countries()) {
                if (java.util.Arrays.asList(c.families()).contains(family)) country = c;
            }
        }
        try {
            return firstName(random, female);
        } finally {
            country = before;
        }
    }

    public static String firstName(RandomSource random, boolean female) {
        String[] list = country != null ? female ? country.women() : country.men() : female ? FEMALE : MALE;
        return list[random.nextInt(list.length)];
    }

    public static String familyName(RandomSource random) {
        String[] list = country != null ? country.families() : FAMILY;
        return list[random.nextInt(list.length)];
    }
}
