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
    /** Coffre, établi et fourneau du colon (posés par lui). */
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

    public void setHut(@Nullable BlockPos hut) {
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
        this.chest = chest;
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
        r.table = getPos(tag, "table");
        r.furnace = getPos(tag, "furnace");
        r.food = tag.contains("food") ? tag.getFloat("food") : 20;
        if (registries != null) {
            for (Tag raw : tag.getList("pending", Tag.TAG_COMPOUND)) {
                ItemStack.parse(registries, raw).ifPresent(r.pending::add);
            }
        }
        return r;
    }

    /** Raccourci : niveau d'une compétence. */
    public int level(Skill skill) {
        return skills.level(skill);
    }
}
