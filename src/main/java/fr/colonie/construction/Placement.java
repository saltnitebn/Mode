package fr.colonie.construction;

import net.minecraft.network.chat.Component;

/** Où le bâtisseur place ses constructions. */
public enum Placement {
    GRID("grid"),
    ROAD("road"),
    RANDOM("random");

    public final String id;

    Placement(String id) {
        this.id = id;
    }

    public Component displayName() {
        return Component.translatable("placement.colonie." + id);
    }

    public static Placement byId(String id) {
        for (Placement p : values()) if (p.id.equals(id)) return p;
        return GRID;
    }
}
