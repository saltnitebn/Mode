package fr.colonie.skills;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;

import java.util.EnumMap;
import java.util.Map;

/** Les compétences d'un personnage (XP par compétence). */
public class SkillSet {
    private final EnumMap<Skill, Long> xp = new EnumMap<>(Skill.class);

    public long xp(Skill skill) {
        return xp.getOrDefault(skill, 0L);
    }

    public int level(Skill skill) {
        return Skill.levelForXp(xp(skill));
    }

    /** Ajoute de l'XP ; retourne le nouveau niveau s'il a augmenté, sinon 0. */
    public int addXp(Skill skill, long amount) {
        if (amount <= 0) return 0;
        int before = level(skill);
        xp.put(skill, xp(skill) + amount);
        int after = level(skill);
        return after > before ? after : 0;
    }

    public void setLevel(Skill skill, int level) {
        xp.put(skill, Skill.xpForLevel(level));
    }

    public double efficiency(Skill skill) {
        return Skill.efficiency(level(skill));
    }

    /** La compétence la plus haute (en cas d'égalité, la première de l'énumération). */
    public Skill best() {
        Skill best = Skill.COMBAT;
        for (Skill s : Skill.values()) {
            if (xp(s) > xp(best)) best = s;
        }
        return best;
    }

    /**
     * Compétences de départ d'un adulte : 2 ou 3 points forts (niveau 8 à 25),
     * le reste entre 1 et 5.
     */
    public static SkillSet randomAdult(RandomSource random) {
        SkillSet set = new SkillSet();
        for (Skill s : Skill.values()) set.setLevel(s, 1 + random.nextInt(5));
        int strong = 2 + random.nextInt(2);
        Skill[] all = Skill.values();
        for (int i = 0; i < strong; i++) {
            set.setLevel(all[random.nextInt(all.length)], 8 + random.nextInt(18));
        }
        return set;
    }

    /** Compétences d'un enfant devenu grand : un tiers de la moyenne des parents, plus un don au hasard. */
    public static SkillSet inherit(RandomSource random, SkillSet a, SkillSet b) {
        SkillSet set = new SkillSet();
        for (Skill s : Skill.values()) {
            int avg = (a.level(s) + b.level(s)) / 2;
            set.setLevel(s, Math.max(1, avg / 3 + random.nextInt(3)));
        }
        Skill[] all = Skill.values();
        set.setLevel(all[random.nextInt(all.length)], 6 + random.nextInt(8));
        return set;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<Skill, Long> e : xp.entrySet()) {
            if (e.getValue() > 0) tag.putLong(e.getKey().id(), e.getValue());
        }
        return tag;
    }

    public static SkillSet load(CompoundTag tag) {
        SkillSet set = new SkillSet();
        for (String key : tag.getAllKeys()) {
            Skill s = Skill.byId(key);
            if (s != null) set.xp.put(s, tag.getLong(key));
        }
        return set;
    }
}
