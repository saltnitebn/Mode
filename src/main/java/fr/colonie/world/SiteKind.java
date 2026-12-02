package fr.colonie.world;

import fr.colonie.colony.TownNames;
import net.minecraft.network.chat.Component;

/** Les genres de lieux générés dans un monde Colonie. */
public enum SiteKind {
    /** Le bourg de départ : petite ville pauvre et fortifiée où l'on arrive (un seul, placé à part). */
    BOURG("start_town", 44, 0, true, TownNames.Kind.VILLE),
    VILLE("city", 76, 2, true, TownNames.Kind.VILLE),
    CHATEAU("castle", 34, 3, true, TownNames.Kind.CHATEAU),
    VILLAGE("village", 44, 8, true, TownNames.Kind.VILLAGE),
    ABBAYE("abbey", 34, 2, true, TownNames.Kind.ABBAYE),
    PORT("port", 42, 2, true, TownNames.Kind.VILLAGE),
    MINE("mine", 30, 2, true, TownNames.Kind.VILLAGE),
    RUINE("ruin", 18, 7, false, TownNames.Kind.VILLAGE),
    DONJON("dungeon", 14, 4, false, TownNames.Kind.VILLAGE);

    public final String id;
    /** Rayon occupé par le lieu (et rayon de sa colonie). */
    public final int radius;
    /** Nombre de lieux pour une carte de 2 048 blocs (proportionnel à la surface). */
    public final int countFor2048;
    /** Lieu habité (une colonie de PNJ). */
    public final boolean populated;
    public final TownNames.Kind naming;

    SiteKind(String id, int radius, int countFor2048, boolean populated, TownNames.Kind naming) {
        this.id = id;
        this.radius = radius;
        this.countFor2048 = countFor2048;
        this.populated = populated;
        this.naming = naming;
    }

    public Component displayName() {
        return Component.translatable("site.colonie." + id);
    }

    public static SiteKind byId(String id) {
        for (SiteKind k : values()) if (k.id.equals(id) || k.name().equalsIgnoreCase(id)) return k;
        return null;
    }
}
