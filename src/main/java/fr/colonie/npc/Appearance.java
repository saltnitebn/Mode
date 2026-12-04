package fr.colonie.npc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;

/**
 * Apparence d'un PNJ : teint, couleur et coupe de cheveux, barbe, yeux, variante de tenue. Tirée selon le
 * climat du lieu de naissance (teint plus mat dans les pays chauds, plus pâle dans le nord ; cheveux et
 * yeux plus clairs au nord), héritée des parents pour les enfants. Tient dans un entier.
 * <p>
 * Pour le client, {@link #sync} y ajoute le sexe, l'âge, le rôle et la tenue imposée (moine, noble).
 */
public final class Appearance {
    private Appearance() {}

    public static final int TONES = 7;
    public static final int HAIR_COLORS = 7;

    /** Tenue imposée par le lieu, en plus du métier et du rôle. */
    public static final int ATTIRE_NONE = 0;
    public static final int ATTIRE_MONK = 1;
    public static final int ATTIRE_NOBLE = 2;

    public static final int STAGE_CHILD = 0;
    public static final int STAGE_ADULT = 1;
    public static final int STAGE_ELDER = 2;

    /** Le bit qui marque une valeur synchronisée valide. */
    public static final int VALID = 1 << 23;

    public enum Climate { COLD, COOL, TEMPERATE, WARM, HOT }

    // ---------------------------------------------------------------- champs d'une apparence

    public static int tone(int look) {
        return look & 7;
    }

    public static int hair(int look) {
        return look >> 3 & 7;
    }

    public static int style(int look) {
        return look >> 6 & 3;
    }

    public static int beard(int look) {
        return look >> 8 & 3;
    }

    public static int eyes(int look) {
        return look >> 10 & 7;
    }

    public static int variant(int look) {
        return look >> 13 & 3;
    }

    public static int pack(int tone, int hair, int style, int beard, int eyes, int variant) {
        return (tone & 7) | (hair & 7) << 3 | (style & 3) << 6 | (beard & 3) << 8 | (eyes & 7) << 10 | (variant & 3) << 13;
    }

    // ---------------------------------------------------------------- valeur envoyée au client

    /** {@code colors} : couleurs de la colonie (tabards des gardes), 0 à 3. */
    public static int sync(int look, boolean female, int stage, int role, int attire, int colors) {
        // rôle sur 5 bits : 3 bits bas en 18, 2 bits hauts en 26
        return (look & 0x7FFF) | (female ? 1 << 15 : 0) | (stage & 3) << 16 | (role & 7) << 18 | (attire & 3) << 21 | VALID
                | (colors & 3) << 24 | (role >> 3 & 3) << 26;
    }

    /** Couleurs d'une colonie, tirées de la position de son hôtel de ville. */
    public static int colonyColors(@javax.annotation.Nullable BlockPos hall) {
        if (hall == null) return 0;
        return Math.floorMod(hall.getX() * 31 + hall.getZ() * 17 + (hall.getX() >> 4) * 7, 4);
    }

    public static boolean female(int synced) {
        return (synced & 1 << 15) != 0;
    }

    public static int stage(int synced) {
        return synced >> 16 & 3;
    }

    public static int role(int synced) {
        return (synced >> 18 & 7) | (synced >> 26 & 3) << 3;
    }

    public static int attire(int synced) {
        return synced >> 21 & 3;
    }

    // ---------------------------------------------------------------- tirage

    /** Climat d'un lieu, d'après la température du biome (et la jungle, la savane, les badlands). */
    public static Climate climateAt(ServerLevel level, BlockPos pos) {
        Holder<Biome> b = level.getBiome(pos);
        float t = b.value().getBaseTemperature();
        if (b.is(BiomeTags.IS_JUNGLE) || b.is(BiomeTags.IS_SAVANNA) || b.is(BiomeTags.IS_BADLANDS) || t >= 1.5f) return Climate.HOT;
        if (t >= 0.9f) return Climate.WARM;
        if (t >= 0.5f) return Climate.TEMPERATE;
        if (t >= 0.2f) return Climate.COOL;
        return Climate.COLD;
    }

    private static final int[][] TONE_WEIGHTS = {
            {60, 35, 5, 0, 0, 0, 0},    // froid
            {30, 45, 25, 0, 0, 0, 0},   // frais
            {0, 35, 40, 20, 5, 0, 0},   // tempéré
            {0, 0, 20, 45, 30, 5, 0},   // chaud
            {0, 0, 0, 20, 35, 30, 15},  // très chaud
    };
    /** Noir, brun foncé, brun, châtain, roux, blond, blond clair. */
    private static final int[][] HAIR_WEIGHTS = {
            {0, 10, 15, 10, 15, 30, 20},
            {0, 15, 20, 15, 15, 25, 10},
            {15, 30, 25, 15, 5, 10, 0},
            {45, 35, 15, 5, 0, 0, 0},
            {75, 25, 0, 0, 0, 0, 0},
    };
    /** Marron foncé, marron, noisette, bleu, gris. */
    private static final int[][] EYE_WEIGHTS = {
            {0, 10, 15, 50, 25},
            {0, 25, 20, 40, 15},
            {15, 45, 20, 15, 5},
            {40, 45, 10, 5, 0},
            {70, 30, 0, 0, 0},
    };

    public static int random(RandomSource r, Climate climate, boolean female) {
        int c = climate.ordinal();
        int tone = pick(r, TONE_WEIGHTS[c]);
        int hair = pick(r, HAIR_WEIGHTS[c]);
        int eyes = pick(r, EYE_WEIGHTS[c]);
        int style = r.nextInt(4);
        int beard = female ? 0 : pick(r, new int[]{35, 20, 30, 15});
        return pack(tone, hair, style, beard, eyes, r.nextInt(3));
    }

    /** Un enfant : teint entre ceux des parents, cheveux et yeux de l'un ou de l'autre. */
    public static int inherit(RandomSource r, int mother, int father, boolean female) {
        if (mother < 0 && father < 0) return random(r, Climate.TEMPERATE, female);
        if (mother < 0) mother = father;
        if (father < 0) father = mother;
        double t = (tone(mother) + tone(father)) / 2.0 + (r.nextDouble() - 0.5);
        int tone = Math.max(0, Math.min(TONES - 1, (int) Math.round(t)));
        int hair = r.nextInt(5) < 3 ? Math.min(hair(mother), hair(father)) : (r.nextBoolean() ? hair(mother) : hair(father));
        int eyes = r.nextBoolean() ? eyes(mother) : eyes(father);
        int beard = female ? 0 : pick(r, new int[]{35, 20, 30, 15});
        return pack(tone, hair, r.nextInt(4), beard, eyes, r.nextInt(3));
    }

    private static int pick(RandomSource r, int[] weights) {
        int total = 0;
        for (int w : weights) total += w;
        int x = r.nextInt(Math.max(1, total));
        for (int i = 0; i < weights.length; i++) {
            x -= weights[i];
            if (x < 0) return i;
        }
        return weights.length - 1;
    }
}
