package fr.colonie.npc;

import net.minecraft.network.chat.Component;

/** Ce qui motive un PNJ. Chaque PNJ a un poids (0 à 1) pour chaque motivation. */
public enum Motivation {
    ARGENT("money"),
    SECURITE("safety"),
    HONNEUR("honor"),
    COMMUNAUTE("community"),
    SAVOIR("knowledge"),
    FOI("faith");

    private final String id;

    Motivation(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public Component displayName() {
        return Component.translatable("motivation.colonie." + id);
    }
}
