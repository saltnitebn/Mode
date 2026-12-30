package fr.colonie.player;

import fr.colonie.skills.Skill;
import fr.colonie.skills.SkillSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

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
    private net.minecraft.nbt.CompoundTag tutorialHint = new net.minecraft.nbt.CompoundTag();
    /** Réputation de brigand ({@link Outlaw}) : larcins, sang versé, dernier jour compté. */
    private int larceny, blood;
    private long outlawDay;
    /** Le don unique reçu à l'arrivée (null : pas encore choisi). */
    @Nullable
    private Gift gift;
    /** Titres obtenus, et celui qu'on affiche. */
    private final java.util.Set<Title> titles = java.util.EnumSet.noneOf(Title.class);
    @Nullable
    private Title shownTitle;
    /** Compteurs des exploits (pour les titres). */
    private int kills, bossKills, dungeons, questsDone, trades;
    /** Rang dans la guilde des aventuriers (0 = F … 6 = S) ; -1 : ancien profil, recalculé depuis les points. */
    private int advRank = -1;

    public int advRank() {
        if (advRank < 0) {
            // anciens rangs (Bronze, Argent, Or, Platine) → F, E, D, C
            int pts = guildPoints[1], r = 0;
            int[] old = {0, 10, 30, 60};
            for (int i = 0; i < old.length; i++) if (pts >= old[i]) r = i;
            advRank = r;
        }
        return advRank;
    }

    public void setAdvRank(int r) {
        advRank = r;
        markDirty();
    }

    /** Dernier jour (du jeu) où la « seconde vie » a servi. */
    private long secondLifeDay = -1;
    /** Les compagnons d'aventure (au plus 3 PNJ). */
    private final java.util.List<java.util.UUID> party = new java.util.ArrayList<>();
    /** Titre de noblesse accordé en personne par un seigneur (rang de Nobility.Title, 0 : aucun). */
    private int noble;

    public java.util.List<java.util.UUID> party() {
        return party;
    }

    public int noble() {
        return noble;
    }

    public void setNoble(int t) {
        noble = t;
        markDirty();
    }

    /** Niveau du personnage (fenêtre de statut) : 1 au départ, +1 tous les 3 niveaux de compétence gagnés. */
    public static final int LEVELS_PER_HERO_LEVEL = 3;

    public int heroLevel() {
        return 1 + earnedLevels / LEVELS_PER_HERO_LEVEL;
    }

    @Nullable
    public Gift gift() {
        return gift;
    }

    public void setGift(@Nullable Gift g) {
        gift = g;
        markDirty();
    }

    public boolean hasGift(Gift g) {
        return gift == g;
    }

    public java.util.Set<Title> titles() {
        return titles;
    }

    public boolean hasTitle(Title t) {
        return titles.contains(t);
    }

    /** Ajoute un titre ; vrai s'il est nouveau. Le premier obtenu devient celui qu'on affiche. */
    public boolean addTitle(Title t) {
        if (!titles.add(t)) return false;
        if (shownTitle == null) shownTitle = t;
        markDirty();
        return true;
    }

    @Nullable
    public Title shownTitle() {
        return shownTitle;
    }

    public void setShownTitle(@Nullable Title t) {
        shownTitle = t;
        markDirty();
    }

    public int kills() {
        return kills;
    }

    public int bossKills() {
        return bossKills;
    }

    public int dungeons() {
        return dungeons;
    }

    public int questsDone() {
        return questsDone;
    }

    public int trades() {
        return trades;
    }

    public void addKill() {
        kills++;
    }

    public void addBossKill() {
        bossKills++;
        markDirty();
    }

    public void addDungeon() {
        dungeons++;
        markDirty();
    }

    public void addQuestDone() {
        questsDone++;
        markDirty();
    }

    public void addTrade() {
        trades++;
    }

    public long secondLifeDay() {
        return secondLifeDay;
    }

    public void setSecondLifeDay(long d) {
        secondLifeDay = d;
        markDirty();
    }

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

    /** Ce que montre l'étape en cours (cible de la flèche, quête, avancement) : recalculé chaque seconde par le serveur. */
    public net.minecraft.nbt.CompoundTag tutorialHint() {
        return tutorialHint;
    }

    /** N'est renvoyé au client que si quelque chose a changé (une cible qui a bougé de moins de 3 blocs ne compte pas). */
    void setTutorialHint(net.minecraft.nbt.CompoundTag hint) {
        net.minecraft.nbt.CompoundTag old = tutorialHint;
        if (hint.contains("pos") && old.contains("pos") && net.minecraft.core.BlockPos.of(hint.getLong("pos"))
                .distSqr(net.minecraft.core.BlockPos.of(old.getLong("pos"))) < 9) {
            hint.putLong("pos", old.getLong("pos"));
        }
        if (hint.equals(old)) return;
        tutorialHint = hint;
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
        if (gift == Gift.FAST_GROWTH) xp *= 2;
        if (titles.contains(Title.EXPERT)) xp = Math.round(xp * 1.05);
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
        gift = null;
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
        tag.putInt("tuto2", tutorialStep);
        tag.put("tutoHint", tutorialHint);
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
        if (gift != null) tag.putString("gift", gift.id());
        ListTag tl = new ListTag();
        for (Title t : titles) tl.add(net.minecraft.nbt.StringTag.valueOf(t.id()));
        tag.put("titles", tl);
        if (shownTitle != null) tag.putString("shownTitle", shownTitle.id());
        tag.putInt("kills", kills);
        tag.putInt("bossKills", bossKills);
        tag.putInt("dungeons", dungeons);
        tag.putInt("questsDone", questsDone);
        tag.putInt("trades", trades);
        tag.putLong("secondLife", secondLifeDay);
        tag.putInt("advRank", advRank());
        ListTag pt = new ListTag();
        for (java.util.UUID u : party) pt.add(net.minecraft.nbt.NbtUtils.createUUID(u));
        tag.put("party", pt);
        tag.putInt("noble", noble);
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
        // avant la visite de la ville (« tuto »), le tutoriel commençait à l'hôtel de ville
        p.tutorialStep = tag.contains("tuto2") ? tag.getInt("tuto2") : tag.getInt("tuto") > 0 ? tag.getInt("tuto") + Tutorial.CRAFT_HALL : 0;
        p.tutorialHint = tag.getCompound("tutoHint");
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
        p.gift = Gift.byId(tag.getString("gift"));
        for (net.minecraft.nbt.Tag tt : tag.getList("titles", net.minecraft.nbt.Tag.TAG_STRING)) {
            Title title = Title.byId(tt.getAsString());
            if (title != null) p.titles.add(title);
        }
        p.shownTitle = Title.byId(tag.getString("shownTitle"));
        p.kills = tag.getInt("kills");
        p.bossKills = tag.getInt("bossKills");
        p.dungeons = tag.getInt("dungeons");
        p.questsDone = tag.getInt("questsDone");
        p.trades = tag.getInt("trades");
        p.secondLifeDay = tag.contains("secondLife") ? tag.getLong("secondLife") : -1;
        p.advRank = tag.contains("advRank") ? tag.getInt("advRank") : -1;
        for (net.minecraft.nbt.Tag u : tag.getList("party", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) p.party.add(net.minecraft.nbt.NbtUtils.loadUUID(u));
        p.noble = tag.getInt("noble");
        return p;
    }
}
