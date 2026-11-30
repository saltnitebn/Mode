package fr.colonie.skills;

import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;

/** Compétences communes au joueur et aux PNJ. Elles montent à l'usage. */
public enum Skill {
    COMBAT("combat"),
    TIR("archery"),
    MAGIE("magic"),
    SOIN("healing"),
    FURTIVITE("stealth"),
    COMMERCE("trade"),
    PERSUASION("persuasion"),
    FORGE("smithing"),
    CUISINE("cooking"),
    AGRICULTURE("farming"),
    BUCHERONNAGE("woodcutting"),
    MINAGE("mining"),
    CONSTRUCTION("building");

    public static final int MAX_LEVEL = 100;

    private final String id;

    Skill(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public Component displayName() {
        return Component.translatable("skill.colonie." + id);
    }

    @Nullable
    public static Skill byId(String id) {
        for (Skill s : values()) {
            if (s.id.equals(id)) return s;
        }
        return null;
    }

    /** XP cumulée nécessaire pour atteindre un niveau (niveau 1 = 0 XP, niveau 10 = 2 025 XP). */
    public static long xpForLevel(int level) {
        long l = Math.max(0, Math.min(MAX_LEVEL, level) - 1);
        return 25 * l * l;
    }

    public static int levelForXp(long xp) {
        int level = (int) Math.floor(Math.sqrt(Math.max(0, xp) / 25.0)) + 1;
        return Math.min(MAX_LEVEL, level);
    }

    /**
     * Multiplicateur de vitesse/rendement d'un travail selon le niveau :
     * 1,0 au niveau 1, ≈ 2,0 au niveau 50, 3,0 au niveau 100.
     */
    public static double efficiency(int level) {
        return 1.0 + (Math.max(1, level) - 1) * (2.0 / (MAX_LEVEL - 1));
    }
}
