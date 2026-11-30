package fr.colonie.npc;

import net.minecraft.network.chat.Component;

/** Rôle particulier d'un PNJ dans son lieu (en plus, ou à la place, d'un métier). */
public enum NpcRole {
    NONE("none"),
    /** Prévôt d'un village, bourgmestre d'une ville. */
    CHEF("chef"),
    /** Seigneur d'un château. */
    LORD("lord"),
    ABBOT("abbot"),
    MERCHANT_MASTER("merchant_master"),
    ADVENTURER_MASTER("adventurer_master");

    public final String id;

    NpcRole(String id) {
        this.id = id;
    }

    public Component displayName() {
        return Component.translatable("role.colonie." + id);
    }

    public static NpcRole byId(String id) {
        for (NpcRole r : values()) if (r.id.equals(id) || r.name().equals(id)) return r;
        return NONE;
    }
}
