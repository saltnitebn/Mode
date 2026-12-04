package fr.colonie.npc;

import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;

/**
 * Ce qui fait gagner ou perdre la confiance d'un PNJ. La valeur de base est modulée
 * par la motivation associée (voir {@link Personality#multiplier}).
 */
public enum TrustEvent {
    CADEAU_AIME("gift_liked", 10, null),
    CADEAU("gift", 4, null),
    CADEAU_DETESTE("gift_disliked", -6, null),
    ARGENT("money", 4, Motivation.ARGENT),
    DISCUSSION("chat", 5, Motivation.COMMUNAUTE),
    DEFENSE("defended", 12, Motivation.SECURITE),
    DEFENSE_TEMOIN("defense_witness", 3, Motivation.SECURITE),
    AIDE_VILLAGE("helped_village", 8, Motivation.COMMUNAUTE),
    QUETE("quest", 20, Motivation.HONNEUR),
    COMMERCE_HONNETE("fair_trade", 2, Motivation.ARGENT),
    SOIN("healed", 10, Motivation.FOI),
    LECON("taught", 6, Motivation.SAVOIR),
    AGRESSION("attacked", -25, Motivation.SECURITE),
    AGRESSION_TEMOIN("attack_witness", -8, Motivation.SECURITE),
    VOL("theft", -30, Motivation.HONNEUR),
    VOL_TEMOIN("theft_witness", -12, Motivation.HONNEUR),
    CHARME("charmed", 5, Motivation.COMMUNAUTE),
    MENSONGE("lie", -15, Motivation.HONNEUR),
    ABANDON("abandoned", -20, Motivation.COMMUNAUTE),
    /** Guilde des bâtisseurs : le seigneur a accepté (ou refusé) sa requête, ou la ville inaugure un bâtiment. */
    REQUETE_ACCEPTEE("request_accepted", 5, null),
    REQUETE_REFUSEE("request_refused", -3, null),
    INAUGURATION("inauguration", 5, null),
    /** A vu le joueur achever un habitant. */
    MEURTRE_TEMOIN("murder_witness", -40, Motivation.SECURITE),
    /** N'a rien vu, mais on lui a raconté une bonne action du joueur (voir social/Reputation). */
    OUI_DIRE_BIEN("hearsay_good", 4, Motivation.COMMUNAUTE),
    /** N'a rien vu, mais on lui a raconté un méfait du joueur. */
    OUI_DIRE_MAL("hearsay_bad", -6, Motivation.HONNEUR);

    private final String id;
    private final int base;
    @Nullable
    private final Motivation motivation;

    TrustEvent(String id, int base, @Nullable Motivation motivation) {
        this.id = id;
        this.base = base;
        this.motivation = motivation;
    }

    public String id() {
        return id;
    }

    public int base() {
        return base;
    }

    @Nullable
    public Motivation motivation() {
        return motivation;
    }

    /** Les cadeaux et dons répétés le même jour rapportent de moins en moins (la discussion est limitée à une par jour). */
    public boolean diminishing() {
        return this == CADEAU_AIME || this == CADEAU || this == ARGENT || this == CHARME;
    }

    public Component displayName() {
        return Component.translatable("trust_event.colonie." + id);
    }

    @Nullable
    public static TrustEvent byId(String id) {
        for (TrustEvent e : values()) {
            if (e.id.equals(id)) return e;
        }
        return null;
    }
}
