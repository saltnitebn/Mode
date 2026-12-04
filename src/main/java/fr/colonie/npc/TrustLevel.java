package fr.colonie.npc;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Paliers de confiance (de -100 à 100). Recruter un PNJ demandera au moins {@link #AMI}. */
public enum TrustLevel {
    HOSTILE("hostile", Integer.MIN_VALUE, ChatFormatting.DARK_RED),
    MEFIANT("wary", -50, ChatFormatting.RED),
    NEUTRE("neutral", -10, ChatFormatting.GRAY),
    AMICAL("friendly", 10, ChatFormatting.YELLOW),
    CONFIANCE("trusting", 30, ChatFormatting.GREEN),
    AMI("friend", 60, ChatFormatting.AQUA),
    ALLIE("ally", 85, ChatFormatting.LIGHT_PURPLE);

    private final String id;
    private final int min;
    private final ChatFormatting color;

    TrustLevel(String id, int min, ChatFormatting color) {
        this.id = id;
        this.min = min;
        this.color = color;
    }

    public static TrustLevel of(int trust) {
        TrustLevel result = HOSTILE;
        for (TrustLevel l : values()) {
            if (trust >= l.min) result = l;
        }
        return result;
    }

    /** Confiance minimale pour ce niveau. */
    public int min() {
        return min;
    }

    public Component displayName() {
        return Component.translatable("trust.colonie." + id).withStyle(color);
    }
}
