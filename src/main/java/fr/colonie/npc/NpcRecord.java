package fr.colonie.npc;

import fr.colonie.core.ColonieConfig;
import fr.colonie.skills.Skill;
import fr.colonie.skills.SkillSet;
import net.minecraft.nbt.CompoundTag;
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

    public NpcRecord(UUID id) {
        this.id = id;
    }

    /** Un nouvel adulte, d'un âge tiré au hasard entre l'âge adulte et l'âge ancien. */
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
        return Math.max(0, (status == Status.MORT && deathTick >= 0 ? deathTick : now) - birthTick);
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
        return (int) (ADULT_YEARS + (END_YEARS - ADULT_YEARS) * (age - adult) / rest);
    }

    private long ticksForYears(double years) {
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

    public void addCoins(long amount) {
        coins = Math.max(0, coins + amount);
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

    // ---- sauvegarde ----

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("firstName", firstName);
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
        return tag;
    }

    public static NpcRecord load(CompoundTag tag) {
        NpcRecord r = new NpcRecord(tag.getUUID("id"));
        r.firstName = tag.getString("firstName");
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
        return r;
    }

    /** Raccourci : niveau d'une compétence. */
    public int level(Skill skill) {
        return skills.level(skill);
    }
}
