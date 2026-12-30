package fr.colonie.npc;

import fr.colonie.core.ColonieConfig;
import fr.colonie.skills.Skill;
import fr.colonie.skills.SkillSet;
import fr.colonie.colony.JobType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tout ce qu'un PNJ « est », indépendamment de son entité : identité, âge, personnalité,
 * compétences, relations avec les joueurs, richesse. Stocké dans {@link NpcRegistry} pour exister
 * même quand le PNJ n'est pas chargé (simulation, cimetière, famille, quêtes).
 */
public class NpcRecord {
    public enum Status { VIVANT, PARTI, MORT }

    public enum LifeStage { ENFANT, ADULTE, ANCIEN }

    /** Âge « affiché » : 18 ans à l'âge adulte, 80 ans à la fin de l'espérance de vie. */
    private static final double ADULT_YEARS = 18;
    private static final double END_YEARS = 80;
    private static final double ELDER_YEARS = 60;

    private final UUID id;
    private String firstName = "";
    private String familyName = "";
    private boolean female;
    private long birthTick;
    private long lifespanTicks;
    private Status status = Status.VIVANT;
    private long deathTick = -1;
    private Personality personality = new Personality();
    private SkillSet skills = new SkillSet();
    private final Map<UUID, Relation> relations = new HashMap<>();
    private long coins;

    // ---- travail (phase 3) ----
    @Nullable
    private JobType job;
    /** Hôtel de ville de la colonie du colon, ou null. */
    @Nullable
    private BlockPos hall;
    /** Atelier occupé (bloc de hutte), ou null. */
    @Nullable
    private BlockPos hut;
    /** Lieu de travail : l'atelier, ou un coin choisi près de l'hôtel de ville. */
    @Nullable
    private BlockPos workplace;
    /** Coffre, établi et fourneau du colon (posés par lui) ; avec un atelier, coffre et établi sont sa table de métier. */
    @Nullable
    private BlockPos chest;
    @Nullable
    private BlockPos table;
    @Nullable
    private BlockPos furnace;
    /** Faim : 20 = rassasié, 0 = affamé. */
    private float food = 20;
    /** Production faite pendant que le colon n'était pas chargé, à ranger à son retour. */
    private final List<ItemStack> pending = new ArrayList<>();

    // ---- famille et vie (phase 4) ----
    @Nullable
    private UUID partner;
    /** Son rival de toujours (un concurrent, un voisin avec qui l'on est fâché) : ni amitié, ni affaires ensemble. */
    @Nullable
    private UUID rival;
    /** À qui il doit de l'argent (une ardoise, des outils pris à crédit), et combien. Voir {@code social.Debts}. */
    @Nullable
    private UUID creditor;
    private long debt;
    @Nullable
    private UUID mother;
    @Nullable
    private UUID father;
    /** Début de la grossesse (ticks du calendrier), -1 si pas enceinte. */
    private long pregnantSince = -1;
    @Nullable
    private UUID babyFather;
    /** Lit (logement) du colon, ou null : sans-abri. */
    @Nullable
    private BlockPos home;
    /** Foyer : le coffre (garde-manger) de la maison de sa famille ou du refuge, ou null (voir {@code Households}). */
    @Nullable
    private BlockPos house;
    /** Affinité avec les autres PNJ (0 à 100). */
    private final Map<UUID, Integer> affinity = new HashMap<>();
    /** Cause du décès (clé de traduction), s'il est mort. */
    private String causeOfDeath = "";
    private boolean buried;
    /** Rôle particulier (seigneur, maître de guilde…). */
    private NpcRole role = NpcRole.NONE;
    /** Apparence ({@link Appearance}), -1 tant qu'elle n'est pas tirée. */
    private int look = -1;
    /** Tenue imposée par le lieu ({@link Appearance#ATTIRE_MONK}…). */
    private int attire;
    /** Classe de combat d'un noble ou d'un religieux ({@code PlayerClass}), null pour le commun. */
    @javax.annotation.Nullable
    private fr.colonie.player.PlayerClass fightClass;
    /** Recrue de la garde : jours d'entraînement à la caserne qui restent (0 : garde formé, ou pas recrue). */
    private int training;
    /** Caravane de marchands dont il fait partie (0 : aucune). */
    private int caravan;
    /** Clan de bandits dont il fait partie (0 : aucun). */
    private int clan;
    /** Receleur : rachète en cachette les objets volés. Rien ne le distingue aux yeux des honnêtes gens. */
    private boolean fence;
    /** Chasseur de primes : le joueur hors-la-loi qu'il traque (null : aucun). */
    @javax.annotation.Nullable
    private UUID hunting;
    /** Compagnon d'aventure : le joueur qu'il suit (null : aucun). */
    @javax.annotation.Nullable
    private UUID companion;
    /** A reçu sa bourse de départ (selon son rang, voir startingPurse) dans une ville de PNJ. */
    private boolean purse;
    /** Marchand : son âne (ou sa mule) bâté, pour la tournée des postes de travail (null : il n'en a pas). */
    @javax.annotation.Nullable
    private UUID packAnimal;
    /** Où l'on a vu la bête pour la dernière fois (pour savoir si elle est perdue ou seulement hors de portée). */
    @javax.annotation.Nullable
    private BlockPos packSeen;
    /** Marchand : la spécialité de son échoppe (voir {@link fr.colonie.social.Trades.Line}), null : pas encore choisie. */
    @Nullable
    private fr.colonie.social.Trades.Line stallLine;
    private boolean shopOpen;
    /** Son rêve et son épargne (voir {@link Ambition}), ou null : il n'en a pas (ou pas encore). */
    @Nullable
    private Ambition ambition;

    /**
     * Sa vie passée, telle qu'on la raconte (voir {@code population.Chronicle}) : « clé|argument|argument… », un
     * argument qui commence par {@code #} est lui-même une clé de traduction.
     */
    private final List<String> past = new ArrayList<>();
    /** Les familles avec lesquelles la sienne est brouillée (nom de famille → clé de la raison). */
    private final Map<String, String> feuds = new HashMap<>();

    /** La maladie qu'il couve (id de {@link fr.colonie.health.Disease}), "" : en bonne santé. */
    private String illness = "";
    /** Le jour où il est tombé malade. */
    private long sickSince = -1;
    /** Soigné par un guérisseur (le remède est pris) : il guérit plus vite et risque moins. */
    private boolean treated;
    /** Guéri récemment : il ne peut pas rattraper cette maladie avant ce jour. */
    private long immuneUntil = -1;
    /** La maladie dont il est immunisé jusqu'à {@link #immuneUntil}. */
    private String immuneTo = "";
    /** Son maître d'apprentissage (voir {@link fr.colonie.population.Apprenticeship}), ou null. */
    @Nullable
    private UUID master;
    /** Vieil artisan qui a transmis son atelier : il ne reprend plus de métier. */
    private boolean retired;

    public NpcRecord(UUID id) {
        this.id = id;
    }

    /** Un nouvel adulte, d'un âge tiré au hasard entre l'âge adulte et l'âge ancien. */
    public NpcRole role() {
        return role;
    }

    public int look() {
        return look;
    }

    public void setLook(int look) {
        this.look = look;
    }

    public int attire() {
        return attire;
    }

    public void setAttire(int attire) {
        this.attire = attire;
    }

    @javax.annotation.Nullable
    public fr.colonie.player.PlayerClass fightClass() {
        return fightClass;
    }

    public void setFightClass(@javax.annotation.Nullable fr.colonie.player.PlayerClass c) {
        this.fightClass = c;
    }

    public int caravan() {
        return caravan;
    }

    public void setCaravan(int id) {
        this.caravan = id;
    }

    public int clan() {
        return clan;
    }

    public void setClan(int id) {
        this.clan = id;
    }

    public boolean fence() {
        return fence;
    }

    public void setFence(boolean v) {
        this.fence = v;
    }

    @javax.annotation.Nullable
    public UUID hunting() {
        return hunting;
    }

    public void setHunting(@javax.annotation.Nullable UUID player) {
        this.hunting = player;
    }

    @javax.annotation.Nullable
    public UUID companion() {
        return companion;
    }

    @javax.annotation.Nullable
    public UUID packAnimal() {
        return packAnimal;
    }

    public void setPackAnimal(@javax.annotation.Nullable UUID id) {
        this.packAnimal = id;
    }

    @Nullable
    public fr.colonie.social.Trades.Line stallLine() {
        return stallLine;
    }

    public void setStallLine(@Nullable fr.colonie.social.Trades.Line line) {
        this.stallLine = line;
    }

    @javax.annotation.Nullable
    public BlockPos packSeen() {
        return packSeen;
    }

    public void setPackSeen(@javax.annotation.Nullable BlockPos pos) {
        this.packSeen = pos;
    }

    public void setCompanion(@javax.annotation.Nullable UUID player) {
        this.companion = player;
    }

    public int training() {
        return training;
    }

    public void setTraining(int days) {
        this.training = Math.max(0, days);
    }

    public void setRole(NpcRole role) {
        this.role = role == null ? NpcRole.NONE : role;
    }

    /** Force le sexe (et un prénom assorti) : utilisé pour peupler les lieux générés. */
    public void setFemale(boolean female, RandomSource random) {
        if (this.female != female) {
            this.female = female;
            this.firstName = NpcNames.firstName(random, female);
            if (female && look >= 0) look &= ~(3 << 8); // pas de barbe
        }
    }

    public void setFamilyName(String name) {
        this.familyName = name;
    }

    public static NpcRecord randomAdult(UUID id, RandomSource random, long now) {
        NpcRecord r = new NpcRecord(id);
        r.female = random.nextBoolean();
        r.firstName = NpcNames.firstName(random, r.female);
        r.familyName = NpcNames.familyName(random);
        r.lifespanTicks = randomLifespan(random);
        long adult = adulthoodTicks();
        long elder = r.ticksForYears(ELDER_YEARS);
        long age = adult + (long) (random.nextDouble() * Math.max(1, elder - adult) * 0.7);
        r.birthTick = now - age;
        r.personality = Personality.random(random);
        r.skills = SkillSet.randomAdult(random);
        r.coins = 5 + random.nextInt(40);
        return r;
    }

    /** Un nouveau-né : nom de famille du père, personnalité mêlée de celles des parents, compétences de départ modestes. */
    public static NpcRecord child(UUID id, RandomSource random, long now, NpcRecord mother, @Nullable NpcRecord father) {
        NpcRecord r = new NpcRecord(id);
        r.female = random.nextBoolean();
        r.familyName = father != null ? father.familyName : mother.familyName;
        r.firstName = NpcNames.childName(random, r.female, r.familyName);
        r.lifespanTicks = randomLifespan(random);
        r.birthTick = now;
        r.personality = Personality.inherit(random, mother.personality, father != null ? father.personality : mother.personality);
        r.skills = SkillSet.inherit(random, mother.skills, father != null ? father.skills : mother.skills);
        r.mother = mother.id;
        r.father = father != null ? father.id : null;
        r.look = Appearance.inherit(random, mother.look, father != null ? father.look : -1, r.female);
        r.coins = 0;
        r.hall = mother.hall;
        return r;
    }

    /**
     * Un mort d'avant l'arrivée du joueur (grand-parent, conjoint défunt, enfant perdu) : il n'a jamais eu de corps
     * dans le monde, seulement une fiche, une tombe et une place dans l'arbre de famille. Sa bourse a déjà été
     * partagée : elle est vide.
     */
    public static NpcRecord ancestor(UUID id, RandomSource random, boolean female, String familyName) {
        NpcRecord r = new NpcRecord(id);
        r.female = female;
        r.firstName = NpcNames.childName(random, female, familyName);
        r.familyName = familyName;
        r.lifespanTicks = randomLifespan(random);
        r.personality = Personality.random(random);
        r.skills = SkillSet.randomAdult(random);
        r.coins = 0;
        r.purse = true;
        return r;
    }

    /** Date de naissance (ticks du calendrier, négative avant le jour 1). */
    public void setBirthTick(long tick) {
        this.birthTick = tick;
    }

    public void setLifespanTicks(long ticks) {
        this.lifespanTicks = Math.max(1, ticks);
    }

    /** Mort à une date donnée (passée), sans rien régler d'autre : pour les morts d'avant le jour 1. */
    public void setDied(long tick, String causeKey, boolean buried) {
        this.status = Status.MORT;
        this.deathTick = tick;
        this.causeOfDeath = causeKey;
        this.buried = buried;
    }

    public void setParents(@Nullable UUID mother, @Nullable UUID father) {
        this.mother = mother;
        this.father = father;
    }

    /** Durée de vie moyenne (config), en ticks. */
    public static long averageLifespanTicks() {
        return ColonieConfig.minutesToTicks((ColonieConfig.LIFESPAN_MIN_MINUTES.get() + ColonieConfig.LIFESPAN_MAX_MINUTES.get()) / 2);
    }

    /** Une « année » d'adulte moyenne, en ticks : l'unité des souvenirs (« il y a 12 ans »). */
    public static long adultYearTicks() {
        return Math.max(1, (averageLifespanTicks() - adulthoodTicks()) / (long) (END_YEARS - ADULT_YEARS));
    }

    public static long adulthoodTicks() {
        return ColonieConfig.minutesToTicks(ColonieConfig.ADULTHOOD_MINUTES.get());
    }

    private static long randomLifespan(RandomSource random) {
        int min = ColonieConfig.LIFESPAN_MIN_MINUTES.get();
        int max = Math.max(min, ColonieConfig.LIFESPAN_MAX_MINUTES.get());
        return ColonieConfig.minutesToTicks(min + random.nextInt(max - min + 1));
    }

    // ---- identité ----

    public UUID id() {
        return id;
    }

    public String firstName() {
        return firstName;
    }

    public String familyName() {
        return familyName;
    }

    public String fullName() {
        return firstName + " " + familyName;
    }

    public boolean female() {
        return female;
    }

    public Status status() {
        return status;
    }

    public void setStatus(Status status, long now) {
        this.status = status;
        if (status == Status.MORT) deathTick = now;
    }

    public long deathTick() {
        return deathTick;
    }

    // ---- âge ----

    public long ageTicks(long now) {
        // un mort d'avant le jour 1 a une date de décès négative : seul -1 veut dire « pas de date »
        return Math.max(0, (status == Status.MORT && deathTick != -1 ? deathTick : now) - birthTick);
    }

    public long lifespanTicks() {
        return lifespanTicks;
    }

    public long birthTick() {
        return birthTick;
    }

    /** Âge en « années » affichées (voir {@link #ADULT_YEARS}). */
    public int years(long now) {
        long age = ageTicks(now);
        long adult = adulthoodTicks();
        if (age < adult) return (int) (ADULT_YEARS * age / adult);
        long rest = Math.max(1, lifespanTicks - adult);
        return (int) Math.min(99, ADULT_YEARS + (END_YEARS - ADULT_YEARS) * (age - adult) / rest);
    }

    /** Ticks de vie qu'il faut à ce PNJ pour avoir {@code years} ans (son échelle d'âge à lui). */
    public long ticksForYears(double years) {
        long adult = adulthoodTicks();
        if (years <= ADULT_YEARS) return (long) (adult * years / ADULT_YEARS);
        return adult + (long) ((lifespanTicks - adult) * (years - ADULT_YEARS) / (END_YEARS - ADULT_YEARS));
    }

    public LifeStage stage(long now) {
        long age = ageTicks(now);
        if (age < adulthoodTicks()) return LifeStage.ENFANT;
        return years(now) >= ELDER_YEARS ? LifeStage.ANCIEN : LifeStage.ADULTE;
    }

    // ---- personnalité, compétences ----

    public Personality personality() {
        return personality;
    }

    public SkillSet skills() {
        return skills;
    }

    public long coins() {
        return coins;
    }

    /**
     * Bourse de départ (une seule fois), selon le rang : 64 pièces pour le commun, davantage pour les marchands et
     * les notables, bien plus pour la noblesse et le haut clergé, un peu moins pour les gens de peu (enfants, sans
     * métier). C'est le seul argent qui naît de rien : la mise de départ du monde.
     */
    public boolean givePurse() {
        if (purse) return false;
        purse = true;
        long floor = startingPurse();
        if (coins < floor) coins = floor;
        return true;
    }

    /** Pas de bourse à lui : un enfant vit de celle de ses parents. */
    public void waivePurse() {
        purse = true;
    }

    /** Montant de la bourse de départ selon le statut social. */
    public long startingPurse() {
        return switch (role) {
            case KING, POPE -> 1000;
            case LORD, BARON, ABBOT -> 400;
            case KNIGHT, CHEF, MERCHANT_MASTER, ADVENTURER_MASTER -> 200;
            case PRIEST, TRADER, ADVENTURER -> 120;
            case COACHMAN -> 80;
            case BANDIT, BANDIT_CHIEF -> 20;
            default -> job == null ? 32 : switch (job) {
                case MERCHANT -> 128;
                case SMITH, ARTISAN -> 96;
                default -> 64;
            };
        };
    }

    public void addCoins(long amount) {
        coins = Math.max(0, coins + amount);
    }

    // ---- rêve et épargne ----

    @Nullable
    public Ambition ambition() {
        return ambition;
    }

    public void setAmbition(@Nullable Ambition a) {
        this.ambition = a;
    }

    /** Ce qu'il possède en tout : sa bourse et son épargne. */
    public long wealth() {
        return coins + (ambition == null ? 0 : ambition.saved());
    }

    /**
     * Renonce à son rêve : l'épargne retourne dans sa bourse, les objets réunis vont avec ses affaires
     * (à ranger à son retour, ou à ses héritiers). Rien ne se perd.
     */
    public void dropAmbition() {
        if (ambition == null) return;
        coins += ambition.empty();
        for (ItemStack s : ambition.kit()) if (!s.isEmpty()) pending.add(s);
        ambition.kit().clear();
        ambition = null;
    }

    // ---- travail ----

    @Nullable
    public JobType job() {
        return job;
    }

    public void setJob(@Nullable JobType job) {
        this.job = job;
    }

    @Nullable
    public BlockPos hall() {
        return hall;
    }

    public void setHall(@Nullable BlockPos hall) {
        this.hall = hall;
    }

    @Nullable
    public BlockPos hut() {
        return hut;
    }

    /** Change d'atelier. La table de métier qu'il quitte reste à l'atelier, avec son contenu : elle n'est plus son rangement. */
    public void setHut(@Nullable BlockPos hut) {
        if (this.hut != null && !this.hut.equals(hut)) {
            if (this.hut.equals(chest)) chest = null;
            if (this.hut.equals(table)) table = null;
        }
        this.hut = hut;
    }

    @Nullable
    public BlockPos workplace() {
        return workplace;
    }

    public void setWorkplace(@Nullable BlockPos workplace) {
        this.workplace = workplace;
    }

    @Nullable
    public BlockPos chest() {
        return chest;
    }

    public void setChest(@Nullable BlockPos chest) {
        if (!java.util.Objects.equals(chest, this.chest)) shopOpen = false; // un autre coffre : une vraie échoppe, ou non ?
        this.chest = chest;
    }

    /** Son coffre est au comptoir d'une vraie échoppe (voir {@link fr.colonie.social.Shops#check}) : il peut vendre. */
    public boolean shopOpen() {
        return shopOpen;
    }

    public void setShopOpen(boolean open) {
        shopOpen = open;
    }

    @Nullable
    public BlockPos table() {
        return table;
    }

    public void setTable(@Nullable BlockPos table) {
        this.table = table;
    }

    @Nullable
    public BlockPos furnace() {
        return furnace;
    }

    public void setFurnace(@Nullable BlockPos furnace) {
        this.furnace = furnace;
    }

    public float food() {
        return food;
    }

    public void setFood(float food) {
        this.food = Math.max(0, Math.min(20, food));
    }

    public List<ItemStack> pending() {
        return pending;
    }

    // ---- famille ----

    @Nullable
    public UUID partner() {
        return partner;
    }

    public void setPartner(@Nullable UUID partner) {
        this.partner = partner;
    }

    @Nullable
    public UUID rival() {
        return rival;
    }

    public void setRival(@Nullable UUID rival) {
        this.rival = rival;
    }

    public boolean isRivalOf(NpcRecord other) {
        return other.id().equals(rival) || id.equals(other.rival);
    }

    @Nullable
    public UUID creditor() {
        return creditor;
    }

    public long debt() {
        return debt;
    }

    /** Fixe la dette (0 ou pas de créancier : plus de dette). Une dette n'est pas de l'argent : seulement une promesse. */
    public void setDebt(@Nullable UUID creditor, long amount) {
        if (creditor == null || amount <= 0) {
            this.creditor = null;
            this.debt = 0;
        } else {
            this.creditor = creditor;
            this.debt = amount;
        }
    }

    @Nullable
    public UUID mother() {
        return mother;
    }

    @Nullable
    public UUID father() {
        return father;
    }

    public boolean pregnant() {
        return pregnantSince >= 0;
    }

    public long pregnantSince() {
        return pregnantSince;
    }

    @Nullable
    public UUID babyFather() {
        return babyFather;
    }

    public void setPregnant(long since, @Nullable UUID father) {
        this.pregnantSince = since;
        this.babyFather = father;
    }

    public void clearPregnancy() {
        this.pregnantSince = -1;
        this.babyFather = null;
    }

    @Nullable
    public BlockPos home() {
        return home;
    }

    public void setHome(@Nullable BlockPos home) {
        this.home = home;
    }

    /** Coffre de la maison du foyer (on y mange), ou null. */
    @Nullable
    public BlockPos house() {
        return house;
    }

    public void setHouse(@Nullable BlockPos house) {
        this.house = house;
    }

    public int affinity(UUID other) {
        return affinity.getOrDefault(other, 0);
    }

    public void addAffinity(UUID other, int delta) {
        affinity.put(other, Math.max(0, Math.min(100, affinity(other) + delta)));
    }

    /** Parents et enfants ne forment pas de couple. */
    public boolean isFamilyOf(NpcRecord o) {
        return id.equals(o.mother) || id.equals(o.father) || o.id.equals(mother) || o.id.equals(father)
                || (mother != null && mother.equals(o.mother)) || (father != null && father.equals(o.father));
    }

    /** Sa vie passée (lignes « clé|arg|arg »), voir {@link #addPast}. */
    public List<String> past() {
        return past;
    }

    /** Ajoute un souvenir : une clé de traduction et ses arguments ({@code #clé} pour un argument à traduire). */
    public void addPast(String key, Object... args) {
        StringBuilder sb = new StringBuilder(key);
        for (Object a : args) sb.append('|').append(String.valueOf(a).replace('|', '/'));
        past.add(sb.toString());
    }

    /** Raison de la brouille entre sa famille et celle de {@code o}, ou null s'il n'y en a pas. */
    @Nullable
    public String feudWith(NpcRecord o) {
        String why = feuds.get(o.familyName);
        return why != null ? why : o.feuds.get(familyName);
    }

    public void addFeud(String family, String reasonKey) {
        if (!family.equals(familyName)) feuds.put(family, reasonKey);
    }

    public String causeOfDeath() {
        return causeOfDeath;
    }

    public void setCauseOfDeath(String key) {
        this.causeOfDeath = key;
    }

    public boolean buried() {
        return buried;
    }

    public void setBuried(boolean buried) {
        this.buried = buried;
    }

    /** Vieillit artificiellement (tests). */
    public void ageBy(long ticks) {
        birthTick -= ticks;
        if (pregnant()) pregnantSince -= ticks;
    }

    /** Classe sociale selon la bourse. */
    public String wealthClass() {
        long coins = wealth();
        if (coins < 20) return "poor";
        if (coins < 100) return "modest";
        if (coins < 300) return "comfortable";
        return "rich";
    }

    // ---- relations ----

    public Relation relation(UUID player) {
        return relations.computeIfAbsent(player, p -> new Relation());
    }

    public int trust(UUID player) {
        Relation r = relations.get(player);
        return r == null ? 0 : r.trust();
    }

    /**
     * Applique un événement de confiance, modulé par la personnalité.
     * {@code magnitude} multiplie la valeur de base (ex. la valeur d'un don d'argent). Retourne la variation réelle.
     */
    public int applyTrust(UUID player, TrustEvent event, double magnitude, long day) {
        double delta = event.base() * magnitude;
        if (event.motivation() != null) delta *= personality.multiplier(event.motivation());
        int rounded = (int) Math.round(delta);
        if (rounded == 0 && delta != 0) rounded = delta > 0 ? 1 : -1;
        return relation(player).apply(event, rounded, day);
    }

    // ---- apprentissage ----

    @Nullable
    public UUID master() {
        return master;
    }

    public void setMaster(@Nullable UUID master) {
        this.master = master;
    }

    public boolean retired() {
        return retired;
    }

    public void setRetired(boolean retired) {
        this.retired = retired;
    }

    // ---- sauvegarde ----

    private static void putPos(CompoundTag tag, String key, @Nullable BlockPos pos) {
        if (pos != null) tag.putLong(key, pos.asLong());
    }

    @Nullable
    private static BlockPos getPos(CompoundTag tag, String key) {
        return tag.contains(key) ? BlockPos.of(tag.getLong(key)) : null;
    }

    public CompoundTag save(@Nullable HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("firstName", firstName);
        tag.putString("role", role.id);
        tag.putInt("look", look);
        tag.putInt("attire", attire);
        if (fightClass != null) tag.putString("class", fightClass.name());
        if (training > 0) tag.putInt("training", training);
        if (caravan != 0) tag.putInt("caravan", caravan);
        if (clan != 0) tag.putInt("clan", clan);
        if (fence) tag.putBoolean("fence", true);
        if (hunting != null) tag.putUUID("hunting", hunting);
        if (companion != null) tag.putUUID("companion", companion);
        if (purse) tag.putBoolean("purse", true);
        if (packAnimal != null) tag.putUUID("pack", packAnimal);
        putPos(tag, "packSeen", packSeen);
        if (stallLine != null) tag.putString("stallLine", stallLine.id);
        if (shopOpen) tag.putBoolean("shopOpen", true);
        if (ambition != null) tag.put("ambition", ambition.save(registries));
        if (master != null) tag.putUUID("master", master);
        if (retired) tag.putBoolean("retired", true);
        tag.putString("familyName", familyName);
        tag.putBoolean("female", female);
        tag.putLong("birth", birthTick);
        tag.putLong("lifespan", lifespanTicks);
        tag.putString("status", status.name());
        tag.putLong("death", deathTick);
        tag.put("personality", personality.save());
        tag.put("skills", skills.save());
        tag.putLong("coins", coins);
        CompoundTag rel = new CompoundTag();
        relations.forEach((uuid, r) -> rel.put(uuid.toString(), r.save()));
        tag.put("relations", rel);
        if (job != null) tag.putString("job", job.id());
        putPos(tag, "hall", hall);
        putPos(tag, "hut", hut);
        putPos(tag, "workplace", workplace);
        putPos(tag, "chest", chest);
        putPos(tag, "table", table);
        putPos(tag, "furnace", furnace);
        tag.putFloat("food", food);
        if (partner != null) tag.putUUID("partner", partner);
        if (rival != null) tag.putUUID("rival", rival);
        if (creditor != null && debt > 0) {
            tag.putUUID("creditor", creditor);
            tag.putLong("debt", debt);
        }
        if (mother != null) tag.putUUID("mother", mother);
        if (father != null) tag.putUUID("father", father);
        tag.putLong("pregnantSince", pregnantSince);
        if (babyFather != null) tag.putUUID("babyFather", babyFather);
        putPos(tag, "home", home);
        putPos(tag, "house", house);
        CompoundTag aff = new CompoundTag();
        affinity.forEach((k, v) -> aff.putInt(k.toString(), v));
        tag.put("affinity", aff);
        if (!illness.isEmpty()) {
            tag.putString("illness", illness);
            tag.putLong("sickSince", sickSince);
            if (treated) tag.putBoolean("treated", true);
        }
        if (!immuneTo.isEmpty()) {
            tag.putString("immuneTo", immuneTo);
            tag.putLong("immuneUntil", immuneUntil);
        }
        tag.putString("cause", causeOfDeath);
        tag.putBoolean("buried", buried);
        if (!past.isEmpty()) {
            ListTag list = new ListTag();
            for (String l : past) list.add(net.minecraft.nbt.StringTag.valueOf(l));
            tag.put("past", list);
        }
        if (!feuds.isEmpty()) {
            CompoundTag f = new CompoundTag();
            feuds.forEach(f::putString);
            tag.put("feuds", f);
        }
        if (!pending.isEmpty() && registries != null) {
            ListTag list = new ListTag();
            for (ItemStack st : pending) if (!st.isEmpty()) list.add(st.save(registries));
            tag.put("pending", list);
        }
        return tag;
    }

    public static NpcRecord load(CompoundTag tag, @Nullable HolderLookup.Provider registries) {
        NpcRecord r = new NpcRecord(tag.getUUID("id"));
        r.firstName = tag.getString("firstName");
        r.role = NpcRole.byId(tag.getString("role"));
        r.look = tag.contains("look") ? tag.getInt("look") : -1;
        r.attire = tag.getInt("attire");
        r.training = tag.getInt("training");
        r.caravan = tag.getInt("caravan");
        r.clan = tag.getInt("clan");
        r.fence = tag.getBoolean("fence");
        if (tag.hasUUID("hunting")) r.hunting = tag.getUUID("hunting");
        if (tag.hasUUID("companion")) r.companion = tag.getUUID("companion");
        r.purse = tag.getBoolean("purse");
        if (tag.hasUUID("pack")) r.packAnimal = tag.getUUID("pack");
        r.packSeen = getPos(tag, "packSeen");
        r.stallLine = fr.colonie.social.Trades.Line.byId(tag.getString("stallLine"));
        if (tag.contains("ambition", Tag.TAG_COMPOUND)) r.ambition = Ambition.load(tag.getCompound("ambition"), registries);
        if (tag.hasUUID("master")) r.master = tag.getUUID("master");
        r.retired = tag.getBoolean("retired");
        if (tag.contains("class")) try {
            r.fightClass = fr.colonie.player.PlayerClass.valueOf(tag.getString("class"));
        } catch (IllegalArgumentException e) {
            r.fightClass = null;
        }
        r.familyName = tag.getString("familyName");
        r.female = tag.getBoolean("female");
        r.birthTick = tag.getLong("birth");
        r.lifespanTicks = tag.getLong("lifespan");
        try {
            r.status = Status.valueOf(tag.getString("status"));
        } catch (IllegalArgumentException e) {
            r.status = Status.VIVANT;
        }
        r.deathTick = tag.getLong("death");
        r.personality = Personality.load(tag.getCompound("personality"));
        r.skills = SkillSet.load(tag.getCompound("skills"));
        r.coins = tag.getLong("coins");
        CompoundTag rel = tag.getCompound("relations");
        for (String key : rel.getAllKeys()) {
            try {
                r.relations.put(UUID.fromString(key), Relation.load(rel.getCompound(key)));
            } catch (IllegalArgumentException ignored) {
                // clé invalide : relation ignorée
            }
        }
        r.job = JobType.byName(tag.getString("job"));
        r.hall = getPos(tag, "hall");
        r.hut = getPos(tag, "hut");
        r.workplace = getPos(tag, "workplace");
        r.chest = getPos(tag, "chest");
        r.shopOpen = tag.getBoolean("shopOpen");
        r.table = getPos(tag, "table");
        r.furnace = getPos(tag, "furnace");
        r.food = tag.contains("food") ? tag.getFloat("food") : 20;
        if (tag.hasUUID("partner")) r.partner = tag.getUUID("partner");
        if (tag.hasUUID("rival")) r.rival = tag.getUUID("rival");
        if (tag.hasUUID("creditor")) r.setDebt(tag.getUUID("creditor"), tag.getLong("debt"));
        if (tag.hasUUID("mother")) r.mother = tag.getUUID("mother");
        if (tag.hasUUID("father")) r.father = tag.getUUID("father");
        r.pregnantSince = tag.contains("pregnantSince") ? tag.getLong("pregnantSince") : -1;
        if (tag.hasUUID("babyFather")) r.babyFather = tag.getUUID("babyFather");
        r.home = getPos(tag, "home");
        r.house = getPos(tag, "house");
        CompoundTag aff = tag.getCompound("affinity");
        for (String k : aff.getAllKeys()) {
            try {
                r.affinity.put(UUID.fromString(k), aff.getInt(k));
            } catch (IllegalArgumentException ignored) {
                // clé invalide
            }
        }
        r.illness = tag.getString("illness");
        r.sickSince = tag.contains("sickSince") ? tag.getLong("sickSince") : -1;
        r.treated = tag.getBoolean("treated");
        r.immuneTo = tag.getString("immuneTo");
        r.immuneUntil = tag.contains("immuneUntil") ? tag.getLong("immuneUntil") : -1;
        r.causeOfDeath = tag.getString("cause");
        r.buried = tag.getBoolean("buried");
        for (Tag raw : tag.getList("past", Tag.TAG_STRING)) r.past.add(raw.getAsString());
        CompoundTag f = tag.getCompound("feuds");
        for (String k : f.getAllKeys()) r.feuds.put(k, f.getString(k));
        if (registries != null) {
            for (Tag raw : tag.getList("pending", Tag.TAG_COMPOUND)) {
                ItemStack.parse(registries, raw).ifPresent(r.pending::add);
            }
        }
        return r;
    }

    // ---------- santé ----------

    public String illness() {
        return illness;
    }

    public boolean sick() {
        return !illness.isEmpty();
    }

    public long sickSince() {
        return sickSince;
    }

    public boolean treated() {
        return treated;
    }

    public void setTreated(boolean treated) {
        this.treated = treated;
    }

    /** Tombe malade ce jour-là. */
    public void fallSick(String disease, long day) {
        illness = disease;
        sickSince = day;
        treated = false;
    }

    /** Guéri : immunisé contre cette maladie jusqu'au jour {@code until}. */
    public void recover(long until) {
        immuneTo = illness;
        immuneUntil = until;
        illness = "";
        sickSince = -1;
        treated = false;
    }

    public boolean immune(String disease, long day) {
        return disease.equals(immuneTo) && day < immuneUntil;
    }

    /** Raccourci : niveau d'une compétence. */
    public int level(Skill skill) {
        return skills.level(skill);
    }
}
