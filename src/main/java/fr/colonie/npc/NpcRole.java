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
    ADVENTURER_MASTER("adventurer_master"),
    /** Le roi, dans la plus grande ville. */
    KING("king"),
    /** Le pape, dans la deuxième ville. */
    POPE("pope"),
    /** Prêtre d'une église. */
    PRIEST("priest"),
    /** Baron, vassal du seigneur d'un château. */
    BARON("baron"),
    /** Chevalier, au château ou à la garde du roi. */
    KNIGHT("knight"),
    /** Bandit d'un clan de la forêt. */
    BANDIT("bandit"),
    /** Chef d'un clan de bandits. */
    BANDIT_CHIEF("bandit_chief"),
    /** Marchand ambulant d'une caravane. */
    TRADER("trader"),
    /** Cocher : conduit le carrosse d'un joueur ou d'une compagnie de transport. */
    COACHMAN("coachman"),
    /** Aventurier : vit à la guilde des aventuriers, se loue comme compagnon ou mercenaire. */
    ADVENTURER("adventurer"),
    /** Banquier : tient le guichet de la banque de la ville. */
    BANKER("banker");

    public final String id;

    NpcRole(String id) {
        this.id = id;
    }

    public Component displayName() {
        return Component.translatable("role.colonie." + id);
    }

    /** Au féminin quand il existe (reine, baronne, chevalière). */
    public Component displayName(boolean female) {
        if (female && (this == KING || this == BARON || this == KNIGHT || this == LORD || this == ADVENTURER || this == BANKER)) {
            return Component.translatable("role.colonie." + id + ".female");
        }
        return displayName();
    }

    public static NpcRole byId(String id) {
        for (NpcRole r : values()) if (r.id.equals(id) || r.name().equals(id)) return r;
        return NONE;
    }
}
