package fr.colonie.player;

import fr.colonie.skills.Skill;
import fr.colonie.skills.SkillSet;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;

/**
 * Données RPG d'un joueur : classe, compétences, mana, talents, temps de recharge.
 * Attachée au joueur (sauvegardée avec lui, conservée à la mort). Le client en reçoit une copie.
 */
public class PlayerProfile {
    /** Un point de talent tous les {@value} niveaux de compétence gagnés. */
    public static final int LEVELS_PER_POINT = 5;
    public static final int BASE_MANA = 20;

    @Nullable
    private PlayerClass playerClass;
    private SkillSet skills = new SkillSet();
    private float mana = BASE_MANA;
    private final int[] talents = new int[3];
    /** Niveaux de compétence gagnés depuis le choix de la classe (pour les points de talent). */
    private int earnedLevels;
    /** Temps de recharge restant, en ticks, par emplacement. */
    private final int[] cooldowns = new int[4];
    /** Journal de quêtes (serveur uniquement : pas envoyé dans la copie client). */
    private fr.colonie.quest.QuestLog quests = new fr.colonie.quest.QuestLog();
    /** Lieux découverts (identifiants du plan du monde). */
    private final java.util.Set<Integer> discovered = new java.util.LinkedHashSet<>();
    /** Points de guilde (marchande, aventuriers) et adhésions. */
    private final int[] guildPoints = new int[2];
    private final boolean[] guildMember = new boolean[2];
    /** Le « Guide du colon » a déjà été donné (une seule fois par monde). */
    private boolean guideGiven;
    /** Accueilli par le maire de la ville où il est arrivé. */
    private boolean welcomed;
    /** Étape du tutoriel « Premiers pas » ({@link Tutorial#DONE} quand il est fini). */
    private int tutorialStep;
    /** Réputation de brigand ({@link Outlaw}) : larcins, sang versé, dernier jour compté. */
    private int larceny, blood;
    private long outlawDay;

    public int larceny() {
        return larceny;
    }

    public void setLarceny(int v) {
        larceny = v;
        markDirty();
    }

    public int blood() {
        return blood;
    }

    public void setBlood(int v) {
        blood = v;
        markDirty();
    }

    public long outlawDay() {
        return outlawDay;
    }

    public void setOutlawDay(long v) {
        outlawDay = v;
    }

    /** Pèlerinage en cours (pour l'absolution du pape) : d'où l'on est parti, jusqu'à quel jour il compte. */
    private long pilgrimFrom, pilgrimUntil;
    /** Prison : jusqu'à quand (heure du jeu), où est la cellule, à quelle ville elle appartient, l'amende. */
    private long jailUntil, jailCell, jailHall;
    private int jailFine;
    /** Primes gagnées sur des hors-la-loi, à toucher à la guilde des aventuriers. */
    private int bountyClaim;

    public int bountyClaim() {
        return bountyClaim;
    }

    public void setBountyClaim(int v) {
        bountyClaim = v;
        markDirty();
    }

    public long pilgrimFrom() {
        return pilgrimFrom;
    }

    public long pilgrimUntil() {
        return pilgrimUntil;
    }

    public void setPilgrimage(long from, long until) {
        pilgrimFrom = from;
        pilgrimUntil = until;
        markDirty();
    }

    public boolean pilgrim() {
        return pilgrimUntil > 0;
    }

    public long jailUntil() {
        return jailUntil;
    }

    public long jailCell() {
        return jailCell;
    }

    public long jailHall() {
        return jailHall;
    }

    public int jailFine() {
        return jailFine;
    }

    public void setJail(long until, long cell, long hall, int fine) {
        jailUntil = until;
        jailCell = cell;
        jailHall = hall;
        jailFine = fine;
        markDirty();
    }

    public boolean jailed() {
        return jailUntil > 0;
    }

    // État temporaire (non sauvegardé)
    private long backstabUntil;
    private long eloquenceUntil;
    /** Fin du marchandage (compétence du marchand) : meilleurs prix aux échoppes. Non sauvegardé. */
    private long bargainUntil;
    private boolean dirty = true;

    public int tutorialStep() {
        return tutorialStep;
    }

    public void setTutorialStep(int v) {
        tutorialStep = v;
        markDirty();
    }

    public boolean guideGiven() {
        return guideGiven;
    }

    public void setGuideGiven(boolean v) {
        guideGiven = v;
    }

    public boolean welcomed() {
        return welcomed;
    }

    public void setWelcomed(boolean v) {
        welcomed = v;
    }

    @Nullable
    public PlayerClass playerClass() {
        return playerClass;
    }

    public void setPlayerClass(@Nullable PlayerClass c) {
        this.playerClass = c;
        markDirty();
    }

    public SkillSet skills() {
        return skills;
    }

    public int level(Skill s) {
        return skills.level(s);
    }

    // ---- mana ----

    public float mana() {
        return mana;
    }

    public float maxMana() {
        int bonus = playerClass == null ? 0 : playerClass.manaBonus();
        return (float) (BASE_MANA + bonus + 2 * (level(Skill.MAGIE) - 1) + talentValue(TalentEffect.MANA));
    }

    /** Mana regagné par seconde. */
    public float manaRegen() {
        return (float) (0.5 + 0.03 * (level(Skill.MAGIE) - 1) + talentValue(TalentEffect.MANA_REGEN));
    }

    public void setMana(float mana) {
        float clamped = Math.max(0, Math.min(maxMana(), mana));
        if (Math.abs(clamped - this.mana) > 0.001f) {
            this.mana = clamped;
            markDirty();
        }
    }

    // ---- talents ----

    public int talentRank(int branch) {
        return branch >= 0 && branch < 3 ? talents[branch] : 0;
    }

    /** Valeur cumulée d'un effet de talent (rangs × valeur par rang), toutes branches confondues. */
    public double talentValue(TalentEffect effect) {
        if (playerClass == null) return 0;
        double total = 0;
        for (int i = 0; i < 3; i++) {
            if (playerClass.branches().get(i) == effect) total += talents[i] * effect.perRank();
        }
        return total;
    }

    public int earnedLevels() {
        return earnedLevels;
    }

    public int talentPoints() {
        int spent = talents[0] + talents[1] + talents[2];
        return Math.max(0, earnedLevels / LEVELS_PER_POINT - spent);
    }

    public boolean spendTalent(int branch) {
        if (playerClass == null || branch < 0 || branch >= 3) return false;
        if (talentPoints() <= 0 || talents[branch] >= TalentEffect.MAX_RANK) return false;
        talents[branch]++;
        markDirty();
        return true;
    }

    /** Ajoute de l'XP ; retourne le nouveau niveau s'il a augmenté, sinon 0. */
    public int addXp(Skill skill, long xp) {
        int before = skills.level(skill);
        int up = skills.addXp(skill, xp);
        if (up > 0) {
            if (playerClass != null) earnedLevels += up - before;
            markDirty();
        }
        return up;
    }

    // ---- recharge ----

    public int cooldown(int slot) {
        return slot >= 0 && slot < 4 ? cooldowns[slot] : 0;
    }

    public void setCooldown(int slot, int ticks) {
        cooldowns[slot] = ticks;
        markDirty();
    }

    /** Fait avancer les temps de recharge d'un tick. */
    public void tickCooldowns() {
        for (int i = 0; i < 4; i++) {
            if (cooldowns[i] > 0) {
                cooldowns[i]--;
                if (cooldowns[i] == 0 || cooldowns[i] % 20 == 0) markDirty();
            }
        }
    }

    public long backstabUntil() {
        return backstabUntil;
    }

    public void setBackstabUntil(long tick) {
        this.backstabUntil = tick;
    }

    public long eloquenceUntil() {
        return eloquenceUntil;
    }

    public void setEloquenceUntil(long tick) {
        this.eloquenceUntil = tick;
    }

    public long bargainUntil() {
        return bargainUntil;
    }

    public void setBargainUntil(long tick) {
        this.bargainUntil = tick;
    }

    public fr.colonie.quest.QuestLog quests() {
        return quests;
    }

    public java.util.Set<Integer> discovered() {
        return discovered;
    }

    public boolean guildMember(int guild) {
        return guildMember[guild];
    }

    public void setGuildMember(int guild, boolean member) {
        guildMember[guild] = member;
    }

    public int guildPoints(int guild) {
        return guildPoints[guild];
    }

    public void addGuildPoints(int guild, int points) {
        guildPoints[guild] = Math.max(0, guildPoints[guild] + points);
    }

    // ---- synchronisation ----

    public void markDirty() {
        dirty = true;
    }

    public boolean consumeDirty() {
        boolean d = dirty;
        dirty = false;
        return d;
    }

    /** Changement de classe exceptionnel : talents et recharges repartent de zéro (les compétences restent). */
    public void resetClassState() {
        java.util.Arrays.fill(talents, 0);
        java.util.Arrays.fill(cooldowns, 0);
        markDirty();
    }

    /** Remise à zéro complète (événement exceptionnel ou test). */
    public void reset() {
        playerClass = null;
        skills = new SkillSet();
        mana = BASE_MANA;
        java.util.Arrays.fill(talents, 0);
        java.util.Arrays.fill(cooldowns, 0);
        earnedLevels = 0;
        markDirty();
    }

    // ---- sauvegarde (aussi utilisée pour la copie envoyée au client) ----

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (playerClass != null) tag.putString("class", playerClass.id());
        tag.put("skills", skills.save());
        tag.putFloat("mana", mana);
        tag.putIntArray("talents", talents.clone());
        tag.putInt("earned", earnedLevels);
        tag.putIntArray("cooldowns", cooldowns.clone());
        tag.put("quests", quests.save());
        tag.putIntArray("discovered", discovered.stream().mapToInt(Integer::intValue).toArray());
        tag.putIntArray("guildPoints", guildPoints.clone());
        tag.putBoolean("guildM0", guildMember[0]);
        tag.putBoolean("guildM1", guildMember[1]);
        tag.putBoolean("guide", guideGiven);
        tag.putBoolean("welcomed", welcomed);
        tag.putInt("tuto", tutorialStep);
        tag.putInt("larceny", larceny);
        tag.putInt("blood", blood);
        tag.putLong("outlawDay", outlawDay);
        tag.putLong("pilgrimFrom", pilgrimFrom);
        tag.putLong("pilgrimUntil", pilgrimUntil);
        tag.putLong("jailUntil", jailUntil);
        tag.putLong("jailCell", jailCell);
        tag.putLong("jailHall", jailHall);
        tag.putInt("jailFine", jailFine);
        tag.putInt("bountyClaim", bountyClaim);
        return tag;
    }

    public static PlayerProfile load(CompoundTag tag) {
        PlayerProfile p = new PlayerProfile();
        p.playerClass = PlayerClass.byId(tag.getString("class"));
        p.skills = SkillSet.load(tag.getCompound("skills"));
        p.mana = tag.contains("mana") ? tag.getFloat("mana") : BASE_MANA;
        int[] t = tag.getIntArray("talents");
        System.arraycopy(t, 0, p.talents, 0, Math.min(3, t.length));
        p.earnedLevels = tag.getInt("earned");
        int[] cd = tag.getIntArray("cooldowns");
        System.arraycopy(cd, 0, p.cooldowns, 0, Math.min(4, cd.length));
        p.quests = fr.colonie.quest.QuestLog.load(tag.getCompound("quests"));
        for (int id : tag.getIntArray("discovered")) p.discovered.add(id);
        int[] gp = tag.getIntArray("guildPoints");
        System.arraycopy(gp, 0, p.guildPoints, 0, Math.min(2, gp.length));
        p.guildMember[0] = tag.getBoolean("guildM0");
        p.guildMember[1] = tag.getBoolean("guildM1");
        p.guideGiven = tag.getBoolean("guide");
        p.welcomed = tag.getBoolean("welcomed");
        p.tutorialStep = tag.getInt("tuto");
        p.larceny = tag.getInt("larceny");
        p.blood = tag.getInt("blood");
        p.outlawDay = tag.getLong("outlawDay");
        p.pilgrimFrom = tag.getLong("pilgrimFrom");
        p.pilgrimUntil = tag.getLong("pilgrimUntil");
        p.jailUntil = tag.getLong("jailUntil");
        p.jailCell = tag.getLong("jailCell");
        p.jailHall = tag.getLong("jailHall");
        p.jailFine = tag.getInt("jailFine");
        p.bountyClaim = tag.getInt("bountyClaim");
        return p;
    }
}
