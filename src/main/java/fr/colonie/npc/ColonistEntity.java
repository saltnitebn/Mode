package fr.colonie.npc;

import fr.colonie.ai.BrainGoal;
import fr.colonie.ai.NpcBrain;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlock;
import fr.colonie.core.network.NpcInfoPayload;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.function.Predicate;

/**
 * Un colon. Son identité et son travail sont dans sa fiche ({@link NpcRecord}) ; son comportement
 * vient de son cerveau utilitaire ({@link NpcBrain}) : personne ne lui donne d'ordres
 * (sauf au bâtisseur).
 */
public class ColonistEntity extends PathfinderMob {
    private static final EntityDataAccessor<Integer> DATA_JOB = SynchedEntityData.defineId(ColonistEntity.class, EntityDataSerializers.INT);
    /** Apparence pour le rendu ({@link Appearance#sync}) : teint, cheveux, sexe, âge, rôle, tenue. */
    private static final EntityDataAccessor<Integer> DATA_LOOK = SynchedEntityData.defineId(ColonistEntity.class, EntityDataSerializers.INT);
    public static final int INVENTORY_SIZE = 18;
    /** Faim perdue par minute de jeu (20 → 0 en une journée de 20 minutes). */
    // un pain par personne et par jour (20 minutes) : ce que les champs d'une ville peuvent produire
    private static final float FOOD_PER_MINUTE = 0.25f;

    private final SimpleContainer inventory = new SimpleContainer(INVENTORY_SIZE);
    @Nullable
    private BlockPos townHall;
    private int mineStep;
    private boolean mineDone;
    private int maintainTimer;
    private long lastAggressionTick = -1000;
    /** Depuis combien de temps le garde poursuit sa cible (abandon au bout de 30 s). */
    private int chaseTicks;
    /** Ticks restants « à terre » avant de mourir (0 = debout). */
    private int downedTicks;
    /** Qui l'a mis à terre (un joueur), et s'il était innocent : s'il meurt, c'est un meurtre. */
    @javax.annotation.Nullable
    private java.util.UUID downedBy;
    private boolean downedInnocent;
    /** Cause de la mort à graver (clé de traduction). */
    private String deathCause = "death.colonie.accident";
    private final NpcBrain brain = new NpcBrain(this);
    private final Attention attention = new Attention(this);
    /** Sans hôtel de ville depuis tant de ticks (0 : il en a un, ou n'en a jamais eu). */
    private int hallLost;
    /** Le corps disparaît sans que la personne meure (retour « sur le papier »). */
    private boolean vanishing;

    public ColonistEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(true);
    }

    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new fr.colonie.ai.ColonistNavigation(this, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 2.0)
                .add(Attributes.FOLLOW_RANGE, 64.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Monster.class, 10.0f, 1.0, 1.25) {
            @Override
            public boolean canUse() {
                return (!isGuard() || wounded()) && !isBandit() && !isHunter() && !isCompanion() && super.canUse();
            }
        });
        // les gens qui ne se battent pas fuient les bandits
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, ColonistEntity.class, 12.0f, 1.0, 1.3,
                e -> e instanceof ColonistEntity c && c.isBandit()) {
            @Override
            public boolean canUse() {
                return !isGuard() && !isBandit() && !isCompanion() && super.canUse();
            }
        });
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.15, true) {
            @Override
            public boolean canUse() {
                return (isGuard() || isBandit() || isHunter() || isCompanion()) && super.canUse();
            }
        });
        // compagnon d'aventure : sur les talons du joueur qu'il suit
        goalSelector.addGoal(2, new fr.colonie.player.Party.FollowGoal(this));
        goalSelector.addGoal(2, new OpenDoorGoal(this, true));
        goalSelector.addGoal(3, new BrainGoal(this));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this) {
            @Override
            public boolean canUse() {
                return (isGuard() || isBandit() || isHunter() || isCompanion()) && super.canUse();
            }
        });
        targetSelector.addGoal(1, new fr.colonie.player.Party.TargetGoal(this));
        // un garde défend la ville : il ne court pas la campagne après chaque monstre de la nuit, et laisse le creeper
        // tranquille (il n'en veut qu'aux joueurs, tant qu'on ne le frappe pas)
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Monster.class, 10, true, false, this::threatens) {
            @Override
            public boolean canUse() {
                return isGuard() && !wounded() && super.canUse();
            }
        });
        // … et les hors-la-loi (meurtriers) qui s'approchent, dans les villes des PNJ
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                e -> e.distanceToSqr(this) < 16 * 16 && fr.colonie.player.PlayerData.isOutlaw(e)) {
            @Override
            public boolean canUse() {
                ColonyData.Colony c = isGuard() ? colony() : null;
                return c != null && c.npcOwned && super.canUse();
            }
        });
        // les gardes chassent les bandits
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, ColonistEntity.class, 10, true, false,
                e -> e instanceof ColonistEntity c && c.isBandit() && !c.isDowned() && c.distanceToSqr(this) < 32 * 32) {
            @Override
            public boolean canUse() {
                return isGuard() && super.canUse();
            }
        });
        // les bandits s'en prennent aux voyageurs qui passent trop près de leur camp (pas à un brigand : il est des leurs)
        targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                e -> e.distanceToSqr(this) < 12 * 12 && !fr.colonie.player.PlayerData.isBrigand(e)) {
            @Override
            public boolean canUse() {
                return isBandit() && super.canUse();
            }
        });
        // … aux gardes et aux caravanes, et à tout le monde quand ils attaquent une ville
        targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, ColonistEntity.class, 10, true, false,
                e -> e instanceof ColonistEntity c && !c.isBandit() && !c.isDowned() && !c.isChild() && c.distanceToSqr(this) < 20 * 20
                        && (c.isGuard() || c.isTraveller() || raiding())) {
            @Override
            public boolean canUse() {
                return isBandit() && super.canUse();
            }
        });
    }

    /** Ce monstre est-il l'affaire d'un garde ? Tout près de lui, ou en ville ; jamais un creeper. */
    private boolean threatens(net.minecraft.world.entity.LivingEntity e) {
        if (e instanceof net.minecraft.world.entity.monster.Creeper) return false;
        double d = e.distanceToSqr(this);
        if (d < 8 * 8) return true;
        double r = townHall == null ? 0 : ColonyData.radius(townHall);
        return d < 24 * 24 && townHall != null && e.blockPosition().distSqr(townHall.atY(e.getBlockY())) < r * r;
    }

    /** Trop blessé pour se battre : moins d'un tiers de ses forces. Il se replie et se remet avant d'y retourner. */
    private boolean wounded() {
        return getHealth() < getMaxHealth() / 3;
    }

    /** Ce bandit attaque-t-il une ville en ce moment ? */
    private boolean raiding() {
        return level() instanceof ServerLevel sl && fr.colonie.world.Bandits.raiding(sl, record());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_JOB, -1);
        builder.define(DATA_LOOK, 0);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // ---------- état ----------

    /** Métier (synchronisé avec le client pour l'apparence). */
    @Nullable
    public JobType getJob() {
        return JobType.byId(entityData.get(DATA_JOB));
    }

    /**
     * Aperçu côté client (écran de choix de classe) : tenue d'une classe de joueur ({@code PlayerClass.ordinal()}),
     * -1 pour un vrai colon. Jamais utilisé côté serveur.
     */
    public int previewClass = -1;

    /** Aperçu côté client : apparence fixée à la main (pas de synchronisation). */
    public void setPreviewLook(int look) {
        entityData.set(DATA_LOOK, look);
    }

    /** Apparence synchronisée (0 tant que le serveur ne l'a pas envoyée). */
    public int getLook() {
        return entityData.get(DATA_LOOK);
    }

    public boolean isGuard() {
        return getJob() == JobType.GUARD;
    }

    @Nullable
    public BlockPos getTownHall() {
        return townHall;
    }

    public void setTownHall(@Nullable BlockPos pos) {
        this.townHall = pos;
        if (pos != null) restrictTo(pos, ColonyData.radius(pos));
    }

    /** La colonie du colon, ou null. Serveur uniquement. */
    @Nullable
    public ColonyData.Colony colony() {
        if (!(level() instanceof ServerLevel sl) || townHall == null) return null;
        return ColonyData.get(sl).colony(townHall);
    }

    public SimpleContainer getInventory() {
        return inventory;
    }

    public NpcBrain brain() {
        return brain;
    }

    /** Ce qui l'arrête quand un joueur l'aborde. */
    public Attention attention() {
        return attention;
    }

    public int getMineStep() {
        return mineStep;
    }

    public void setMineStep(int step) {
        this.mineStep = step;
    }

    public boolean isMineDone() {
        return mineDone;
    }

    public void setMineDone(boolean done) {
        this.mineDone = done;
    }

    /** Fiche du PNJ (créée au premier appel). Serveur uniquement. */
    public NpcRecord record() {
        MinecraftServer server = ((ServerLevel) level()).getServer();
        return NpcRegistry.get(server).getOrCreate(server, getUUID(), random);
    }

    /** Crée la fiche si besoin et met à jour le nom affiché. */
    public void initName() {
        if (level() instanceof ServerLevel) refreshName();
    }

    public void refreshName() {
        if (!(level() instanceof ServerLevel)) return;
        setCustomName(expectedName());
        setCustomNameVisible(record().companion() != null); // on reconnaît les siens de loin
    }

    /** Le nom affiché : « Prénom Nom – métier », ou le grade et le niveau d'un combattant. */
    private Component expectedName() {
        NpcRecord r = record();
        JobType job = r.job();
        Component name = Component.literal(r.fullName());
        Component title = fr.colonie.colony.Ranks.title(r);
        if (title != null) name = name.copy().append(Component.literal(" – ")).append(title);
        else if (r.role() != NpcRole.NONE) name = name.copy().append(Component.literal(" – ")).append(r.role().displayName(r.female()));
        else if (job != null) name = name.copy().append(Component.literal(" – ")).append(fr.colonie.social.Trades.title(r));
        return name;
    }

    /** Bandit (serveur uniquement). */
    public boolean isBandit() {
        if (!(level() instanceof ServerLevel)) return false;
        NpcRole role = record().role();
        return role == NpcRole.BANDIT || role == NpcRole.BANDIT_CHIEF;
    }

    /** Membre d'une caravane en voyage (serveur uniquement). */
    public boolean isTraveller() {
        return level() instanceof ServerLevel && record().caravan() != 0;
    }

    /** XP de combat pour un garde ou un bandit qui abat un ennemi. */
    @Override
    public boolean killedEntity(ServerLevel level, net.minecraft.world.entity.LivingEntity victim) {
        NpcRecord r = record();
        if (fr.colonie.colony.Ranks.fighter(r)) {
            long xp = victim instanceof Player ? 150 : victim instanceof ColonistEntity ? 90 : 40;
            int up = fr.colonie.colony.Ranks.fight(r, xp);
            if (up > 0) {
                fr.colonie.colony.Ranks.applyStats(this, up);
                fr.colonie.player.Party.levelUp(level, this, up);
            }
        }
        return super.killedEntity(level, victim);
    }

    public Component jobName() {
        JobType job = level() instanceof ServerLevel ? record().job() : getJob();
        return job != null ? job.displayName() : Component.translatable("job.colonie.none");
    }

    /** Fait progresser la compétence du métier actuel. */
    public void practice(long xp) {
        JobType job = getJob();
        if (job != null && level() instanceof ServerLevel) record().skills().addXp(job.skill(), xp);
    }

    /**
     * Multiplicateur de vitesse de travail : compétence du métier (1 à 3), ×0,5 sans atelier,
     * ×0,5 s'il meurt de faim.
     */
    public double workEfficiency() {
        if (!(level() instanceof ServerLevel)) return 1.0;
        NpcRecord r = record();
        JobType job = r.job();
        double e = job == null ? 1.0 : r.skills().efficiency(job.skill());
        if (r.hut() == null) e *= 0.5;
        else {
            ColonyData.Hut h = ColonyData.get((ServerLevel) level()).hut(r.hut());
            if (h != null) e *= 1.0 + 0.25 * (h.level - 1); // atelier amélioré
        }
        if (r.food() <= 0) e *= 0.5;
        if (r.stage(ColonieCalendar.get(((ServerLevel) level()).getServer()).totalTicks()) == NpcRecord.LifeStage.ANCIEN) e *= 0.75;
        return e;
    }

    public long lastAggressionTick() {
        return lastAggressionTick;
    }

    public void setLastAggressionTick(long tick) {
        this.lastAggressionTick = tick;
    }

    // ---------- métier ----------

    /** Donne (ou retire) un métier ; l'atelier et le lieu de travail sont recalculés. */
    public void assignJob(@Nullable JobType job) {
        if (!(level() instanceof ServerLevel sl)) return;
        fr.colonie.colony.TownLife.forget(getUUID());
        NpcRecord r = record();
        if (r.hut() != null) ColonyData.get(sl).release(r.hut(), getUUID());
        r.setHut(null);
        if (r.job() != job) ColonyData.get(sl).clearRequests(r.hall(), getUUID());
        r.setJob(job);
        r.setWorkplace(null);
        mineStep = 0;
        mineDone = false;
        entityData.set(DATA_JOB, job == null ? -1 : job.ordinal());
        brain.reset();
        refreshName();
    }

    private void releaseHut() {
        if (level() instanceof ServerLevel sl && level() != null) {
            NpcRecord r = NpcRegistry.get(sl.getServer()).find(getUUID());
            if (r != null && r.hut() != null) ColonyData.get(sl).release(r.hut(), getUUID());
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (level() instanceof ServerLevel sl && reason.shouldDestroy() && !vanishing) {
            releaseHut();
            NpcRecord r = NpcRegistry.get(sl.getServer()).find(getUUID());
            if (r != null && r.status() == NpcRecord.Status.VIVANT) {
                if (reason == RemovalReason.KILLED) {
                    fr.colonie.population.PopulationService.onDeath(sl, r, deathCause);
                } else {
                    // retiré autrement (colonie dissoute…) : il quitte la région
                    r.setStatus(NpcRecord.Status.PARTI, ColonieCalendar.get(sl.getServer()).totalTicks());
                    fr.colonie.population.PopulationService.releaseHome(sl, r);
                }
            }
        }
        super.remove(reason);
    }

    /** Gens de passage (caravanes, bandits) : leur corps n'existe que près des joueurs. */
    public boolean ephemeral() {
        if (!(level() instanceof ServerLevel)) return false;
        NpcRecord r = record();
        return r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.companion() != null;
    }

    /** Compagnon d'aventure d'un joueur (serveur uniquement). */
    public boolean isCompanion() {
        return level() instanceof ServerLevel && record().companion() != null;
    }

    /** Chasseur de primes en chasse. */
    public boolean isHunter() {
        return level() instanceof ServerLevel && record().hunting() != null;
    }

    /** Fait disparaître le corps sans tuer la personne (elle continue de vivre sur le papier). */
    public void vanish() {
        vanishing = true;
        discard();
    }

    /** Le corps des gens de passage n'est pas sauvegardé avec le monde. */
    @Override
    public boolean shouldBeSaved() {
        return super.shouldBeSaved() && !ephemeral();
    }

    // ---------- blessure, mort ----------

    public boolean isDowned() {
        return downedTicks > 0;
    }

    /**
     * Un coup mortel ne tue pas tout de suite : le colon tombe à terre. Un soin (prêtre) ou une pomme
     * dorée le relève ; sinon il meurt de ses blessures au bout du délai (config).
     */
    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (level().isClientSide || source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurt(source, amount);
        }
        if (source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) && stepOut()) return false;
        if (isDowned()) return false;
        if (fr.colonie.player.Party.friendlyFire(this, source)) return false; // on ne blesse pas les siens
        if (amount >= getHealth() && !isBandit()) { // un brigand, lui, tombe pour de bon
            if (isInvulnerableTo(source)) return false;
            downedTicks = fr.colonie.core.ColonieConfig.DOWNED_SECONDS.get() * 20;
            // innocent : il ne s'en prenait pas à son agresseur (un garde qui poursuit un hors-la-loi ne l'est pas)
            if (source.getEntity() instanceof ServerPlayer killer) {
                downedBy = killer.getUUID();
                downedInnocent = getTarget() != killer;
            } else {
                downedBy = null;
            }
            deathCause = source.getEntity() != null ? "death.colonie.killed" : "death.colonie.accident";
            fr.colonie.ColonieMod.LOGGER.info("{} à terre ({}, par {}) en {}", record().fullName(), source.getMsgId(),
                    source.getEntity() == null ? "-" : source.getEntity().getName().getString(), blockPosition().toShortString());
            setHealth(1.0f);
            setTarget(null);
            brain.interrupt();
            getNavigation().stop();
            setPose(net.minecraft.world.entity.Pose.SLEEPING);
            refreshDimensions();
            playSound(net.minecraft.sounds.SoundEvents.PLAYER_HURT, 1f, 0.8f);
            if (level() instanceof ServerLevel sl) {
                ColonyData.Colony c = colony();
                if (c != null) fr.colonie.population.PopulationService.tellLord(sl.getServer(), c,
                        Component.translatable("msg.colonie.downed", record().fullName()).withStyle(net.minecraft.ChatFormatting.RED));
                fr.colonie.player.Party.downed(sl, this);
            }
            return true;
        }
        return super.hurt(source, amount);
    }

    /** Pris dans un mur (le bâtisseur pose des blocs là où il se tient) : il se dégage au lieu d'étouffer. */
    private boolean stepOut() {
        BlockPos at = blockPosition();
        for (BlockPos p : BlockPos.withinManhattan(at, 4, 3, 4)) {
            if (!fr.colonie.ai.WorkSite.standable(level(), p)) continue;
            getNavigation().stop();
            teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            return true;
        }
        return false;
    }

    /** À terre, le colon reste facile à viser (la pose couchée vanilla fait 0,2 bloc). */
    @Override
    protected net.minecraft.world.entity.EntityDimensions getDefaultDimensions(net.minecraft.world.entity.Pose pose) {
        if (pose == net.minecraft.world.entity.Pose.SLEEPING && downedTicks > 0) {
            return net.minecraft.world.entity.EntityDimensions.scalable(1.0f, 0.6f);
        }
        return super.getDefaultDimensions(pose);
    }

    /** Relevé par un soin. */
    public void revive() {
        if (!isDowned()) return;
        downedTicks = 0;
        downedBy = null;
        setPose(net.minecraft.world.entity.Pose.STANDING);
        refreshDimensions();
        setHealth(Math.max(getHealth(), 6.0f));
        playSound(net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, 0.6f, 1.2f);
    }

    /** Mort naturelle ou des suites de ses blessures. */
    public void dieOf(String causeKey) {
        deathCause = causeKey;
        downedTicks = 0;
        kill();
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.removeItemNoUpdate(i);
            if (!s.isEmpty()) spawnAtLocation(s);
        }
    }

    /** Enfant (pas encore adulte) ? Serveur uniquement. */
    public boolean isChild() {
        return level() instanceof ServerLevel sl
                && record().stage(ColonieCalendar.get(sl.getServer()).totalTicks()) == NpcRecord.LifeStage.ENFANT;
    }

    // ---------- inventaire ----------

    /** Range un objet dans le sac ; ce qui ne rentre pas tombe par terre. */
    public void storeItem(ItemStack stack) {
        ItemStack rest = inventory.addItem(stack);
        if (!rest.isEmpty()) spawnAtLocation(rest);
    }

    public int count(Predicate<ItemStack> filter) {
        int n = filter.test(getMainHandItem()) ? getMainHandItem().getCount() : 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (filter.test(s)) n += s.getCount();
        }
        return n;
    }

    /** Retire {@code n} objets du sac (pas de la main). Retourne le nombre réellement retiré. */
    public int remove(Predicate<ItemStack> filter, int n) {
        int removed = 0;
        for (int i = 0; i < inventory.getContainerSize() && removed < n; i++) {
            ItemStack s = inventory.getItem(i);
            if (s.isEmpty() || !filter.test(s)) continue;
            int k = Math.min(n - removed, s.getCount());
            s.shrink(k);
            removed += k;
        }
        if (removed > 0) inventory.setChanged();
        return removed;
    }

    public int emptySlots() {
        int n = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).isEmpty()) n++;
        }
        return n;
    }

    /** Met en main le meilleur objet correspondant (rangé depuis le sac). Retourne true si la main en tient un. */
    public boolean equip(Predicate<ItemStack> filter) {
        if (filter.test(getMainHandItem())) return true;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (filter.test(s)) {
                ItemStack old = getMainHandItem();
                setItemSlot(EquipmentSlot.MAINHAND, s.copy());
                inventory.setItem(i, old.isEmpty() ? ItemStack.EMPTY : old);
                setDropChance(EquipmentSlot.MAINHAND, 1.0f);
                return true;
            }
        }
        return false;
    }

    /** Prend en main son meilleur outil de cette famille (celui qu'on lui a donné plutôt que sa vieille pioche en bois). */
    public boolean equipBest(fr.colonie.colony.ToolKind kind) {
        int best = bestTool(kind);
        return best >= 0 && equip(s -> kind.matches(s) && fr.colonie.colony.ToolKind.quality(s) >= best);
    }

    /** La qualité du meilleur outil de cette famille qu'il porte (-1 : il n'en a pas). */
    public int bestTool(fr.colonie.colony.ToolKind kind) {
        int best = kind.matches(getMainHandItem()) ? fr.colonie.colony.ToolKind.quality(getMainHandItem()) : -1;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (kind.matches(s)) best = Math.max(best, fr.colonie.colony.ToolKind.quality(s));
        }
        return best;
    }

    /** Son meilleur outil de cette famille (vide : il n'en a pas). */
    public ItemStack bestToolStack(fr.colonie.colony.ToolKind kind) {
        int best = bestTool(kind);
        if (best < 0) return ItemStack.EMPTY;
        if (kind.matches(getMainHandItem()) && fr.colonie.colony.ToolKind.quality(getMainHandItem()) == best) return getMainHandItem();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (kind.matches(s) && fr.colonie.colony.ToolKind.quality(s) == best) return s;
        }
        return ItemStack.EMPTY;
    }

    /** Ramasse ce qui traîne par terre (pommes, pousses, butin…) s'il a de la place dans son sac. */
    @Override
    public boolean wantsToPickUp(ItemStack stack) {
        return inventory.canAddItem(stack);
    }

    @Override
    protected void pickUpItem(net.minecraft.world.entity.item.ItemEntity item) {
        ItemStack stack = item.getItem();
        ItemStack rest = inventory.addItem(stack.copy());
        int taken = stack.getCount() - rest.getCount();
        if (taken <= 0) return;
        onItemPickup(item);
        take(item, taken);
        if (rest.isEmpty()) item.discard();
        else item.setItem(rest);
    }

    // ---------- logique serveur ----------

    /** Envoie l'apparence au client (tirée au premier passage, selon le climat du lieu). */
    private void syncLook(ServerLevel sl, NpcRecord r, NpcRecord.LifeStage lifeStage) {
        if (r.look() < 0) r.setLook(Appearance.random(random, Appearance.climateAt(sl, blockPosition()), r.female()));
        int stageCode = lifeStage == NpcRecord.LifeStage.ENFANT ? Appearance.STAGE_CHILD
                : lifeStage == NpcRecord.LifeStage.ANCIEN ? Appearance.STAGE_ELDER : Appearance.STAGE_ADULT;
        // l'équipe de la guilde porte la tenue de sa classe : épéiste, archer, mage ou prêtre
        int attire = r.role() == NpcRole.ADVENTURER && r.fightClass() != null ? Math.min(r.fightClass().ordinal(), 3) : r.attire();
        int look = Appearance.sync(r.look(), r.female(), stageCode, r.role().ordinal(), attire, Appearance.colonyColors(townHall));
        if (entityData.get(DATA_LOOK) != look) entityData.set(DATA_LOOK, look);
    }

    @Override
    public void tick() {
        super.tick();
        // dès le chargement, même sans IA (endormi, figé…) : le client doit connaître l'apparence
        if (level() instanceof ServerLevel sl && ((entityData.get(DATA_LOOK) & Appearance.VALID) == 0 || tickCount % 40 == 0)) {
            NpcRecord r = record();
            syncLook(sl, r, r.stage(ColonieCalendar.get(sl.getServer()).totalTicks()));
            int jobOrdinal = r.job() == null ? -1 : r.job().ordinal();
            if (entityData.get(DATA_JOB) != jobOrdinal) entityData.set(DATA_JOB, jobOrdinal);
        }
    }

    @Override
    protected void customServerAiStep() {
        if (isDowned()) {
            getNavigation().stop();
            if (getPose() != net.minecraft.world.entity.Pose.SLEEPING) setPose(net.minecraft.world.entity.Pose.SLEEPING);
            if (--downedTicks <= 0) {
                if (downedBy != null && downedInnocent && level() instanceof ServerLevel sl
                        && sl.getServer().getPlayerList().getPlayer(downedBy) instanceof ServerPlayer killer) {
                    fr.colonie.player.Outlaw.murder(killer);
                    // ceux qui l'ont vu achever ne l'oublieront pas, et toute la ville en parlera
                    java.util.List<ColonistEntity> saw = fr.colonie.social.Reputation.witnesses(sl, this, 16);
                    for (ColonistEntity w : saw) NpcInteractions.witness(killer, w, w.record(), TrustEvent.MEURTRE_TEMOIN);
                    fr.colonie.social.Reputation.deed(killer, blockPosition(), townHall, fr.colonie.social.Reputation.Deed.MEURTRE,
                            Component.literal(record().fullName()), fr.colonie.social.Reputation.ids(saw));
                    // la nouvelle se répand dans sa ville
                    fr.colonie.world.Wanderers.tellNear(sl, blockPosition(), 128,
                            Component.translatable("outlaw.colonie.murder_news", record().fullName(), killer.getDisplayName())
                                    .withStyle(net.minecraft.ChatFormatting.DARK_RED));
                }
                dieOf("death.colonie.wounds");
            }
            return; // à terre : plus d'IA
        }
        if (level() instanceof ServerLevel sl) attention.tick(sl);
        super.customServerAiStep();
        if (++maintainTimer % 20 == 0) maintain();
    }

    private void maintain() {
        if (!(level() instanceof ServerLevel sl)) return;
        if (getTarget() != null) {
            chaseTicks += 20;
            boolean retreat = isGuard() && wounded() && !isCompanion() && getTarget() instanceof Monster;
            if (chaseTicks > 600 || !getTarget().isAlive() || retreat) {
                setTarget(null);
                chaseTicks = 0;
            }
        } else {
            chaseTicks = 0;
        }
        ColonyData data = ColonyData.get(sl);
        NpcRecord r = record();

        Component shown = getCustomName();
        if (shown == null || !shown.getString().startsWith(r.fullName())) refreshName();
        if (maintainTimer % 100 == 0 && fr.colonie.colony.Ranks.fighter(r)) {
            fr.colonie.colony.Ranks.applyStats(this, fr.colonie.colony.Ranks.level(r));
            if (!expectedName().getString().equals(shown == null ? "" : shown.getString())) refreshName();
        }
        int jobOrdinal = r.job() == null ? -1 : r.job().ordinal();
        if (entityData.get(DATA_JOB) != jobOrdinal) {
            entityData.set(DATA_JOB, jobOrdinal);
            refreshName();
        }

        // faim
        if (maintainTimer % 1200 == 0) {
            // l'hiver, le froid creuse : un quart de faim en plus
            r.setFood(r.food() - (float) (FOOD_PER_MINUTE * fr.colonie.time.Season.current(sl.getServer()).hunger));
        }

        // les petites blessures guérissent : un point de vie par minute, s'il mange à sa faim et n'est pas malade
        if (maintainTimer % 1200 == 0 && getHealth() < getMaxHealth() && r.food() >= 6 && !r.sick()) heal(1f);

        // âge : taille des enfants, mort de vieillesse
        long now = ColonieCalendar.get(sl.getServer()).totalTicks();
        if (maintainTimer % 100 == 0) {
            long age = r.ageTicks(now);
            long adult = NpcRecord.adulthoodTicks();
            double scale = age >= adult ? 1.0 : 0.45 + 0.55 * age / (double) adult;
            var attr = getAttribute(Attributes.SCALE);
            if (attr != null && Math.abs(attr.getBaseValue() - scale) > 0.01) attr.setBaseValue(scale);
            if (age >= r.lifespanTicks()) {
                dieOf("death.colonie.old_age");
                return;
            }
        }
        NpcRecord.LifeStage lifeStage = r.stage(now);
        syncLook(sl, r, lifeStage);
        if (r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.companion() != null) {
            // gens de passage : ni ville, ni maison, ni métier à chercher
            if (r.status() != NpcRecord.Status.VIVANT) vanish();
            else if (r.food() < 8) r.setFood(20);
            return;
        }
        boolean child = lifeStage == NpcRecord.LifeStage.ENFANT;
        if (child && r.job() != null) assignJob(null);

        if (townHall == null) {
            setTownHall(data.nearestTownHall(blockPosition(), 64));
            if (townHall == null) {
                // sa colonie n'existe plus : il attend cinq minutes qu'on repose un hôtel de ville, puis s'en va hors de vue
                if (hallLost > 0 && (hallLost += 20) > HALL_LOST_PATIENCE && fr.colonie.world.Wanderers.unseen(sl, this)) discard();
                return;
            }
            hallLost = 0;
        }
        BlockPos moved = data.forward(townHall); // l'hôtel de ville a déménagé dans un plus grand bâtiment
        if (!moved.equals(townHall)) setTownHall(moved);
        if (!townHall.equals(r.hall())) r.setHall(townHall);
        if (sl.isLoaded(townHall) && !(sl.getBlockState(townHall).getBlock() instanceof TownHallBlock)) {
            loseHall(sl);
            return;
        }

        // atelier toujours valide ?
        if (r.hut() != null && sl.isLoaded(r.hut())) {
            boolean ok = sl.getBlockState(r.hut()).getBlock() instanceof HutBlock hb && hb.job() == r.job()
                    && getUUID().equals(data.workerOf(r.hut()));
            if (!ok) {
                fr.colonie.ai.WorkTable.lost(this);
                r.setHut(null);
                r.setWorkplace(null);
            }
        }
        // logement
        if (maintainTimer % 200 == 0) fr.colonie.population.PopulationService.ensureHome(this);
        // l'ancien métier d'ingénieur n'existe plus : il en reprend un autre
        if (r.job() == JobType.ENGINEER && maintainTimer % 100 == 0) assignJob(null);
        // sans métier : un atelier libre, sinon le métier qui correspond le mieux à ses compétences
        if (r.job() == null && !child && !r.retired() && r.role() == NpcRole.NONE && maintainTimer % 100 == 0) {
            JobType chosen = WorkSite.chooseJob(this, sl, data);
            if (chosen != null) assignJob(chosen);
        }
        // avec métier : prendre un atelier libre de ce métier s'il y en a un
        if (r.job() != null && r.hut() == null && maintainTimer % 100 == 0) {
            BlockPos free = data.findFreeHut(sl, townHall, blockPosition(), r.job());
            if (free != null && data.claim(free, getUUID())) {
                r.setHut(free);
                r.setWorkplace(free);
            }
        }
        if (r.job() != null && r.workplace() == null) r.setWorkplace(WorkSite.pickWorkplace(this, sl));
        // à son atelier, tout se fait depuis la table de métier : l'ancien coffre y est vidé
        if (r.hut() != null && maintainTimer % 100 == 0) fr.colonie.ai.WorkTable.settle(this);
        // le marchand et son âne : la bête reste près de l'échoppe entre deux tournées
        if (r.packAnimal() != null && maintainTimer % 100 == 60) fr.colonie.social.Peddlers.tend(this, sl);
        // l'éleveur et son enclos : les petits adoptés, les bêtes ramenées, les bêtes à vendre en trop à l'écurie
        if (r.job() == fr.colonie.colony.JobType.BREEDER && maintainTimer % 100 == 80) fr.colonie.social.Breeders.tend(this, sl);
        // son rêve : s'il connaît le joueur tout proche, il lui en parle (et lui demande un coup de main)
        if (r.ambition() != null && maintainTimer % 100 == 20) fr.colonie.social.Ambitions.tend(this, sl);
        // dans une ville de PNJ : le bûcheron en forêt, le fermier aux champs, le mineur hors des rues
        ColonyData.Colony home = data.colony(townHall);
        if (home != null && r.job() != null && maintainTimer % 100 == 40) {
            if (home.npcOwned) fr.colonie.colony.TownLife.place(this, sl, home);
            // l'échoppe du marchand (comptoir, panneau, étalage), en ville de PNJ comme dans la colonie d'un joueur
            fr.colonie.social.Shops.tend(this, sl, home.npcOwned);
            fr.colonie.colony.TownLife.stallSign(this, sl);
            if (r.job() == JobType.MERCHANT) refreshName(); // sa spécialité a pu changer
            fr.colonie.social.StallDisplay.refresh(this, sl);
        }
    }

    /** Cinq minutes. */
    private static final int HALL_LOST_PATIENCE = 6000;

    /**
     * L'hôtel de ville a disparu : il ne s'évapore pas avec lui. Il garde ses affaires et reste sur place ; un hôtel de
     * ville reposé tout près le reprend, sinon il finit par quitter la région.
     */
    private void loseHall(ServerLevel sl) {
        BlockPos old = townHall;
        assignJob(null);
        record().setHall(null);
        townHall = null;
        clearRestriction();
        hallLost = 20;
        if (level().getGameTime() - lastHallNews > 200) { // une annonce pour toute la colonie, pas une par habitant
            lastHallNews = level().getGameTime();
            fr.colonie.world.Wanderers.tellNear(sl, old, 96,
                    Component.translatable("msg.colonie.hall_lost", HALL_LOST_PATIENCE / 1200).withStyle(net.minecraft.ChatFormatting.YELLOW));
        }
    }

    private static long lastHallNews = -1000;

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) {
            ItemStack held = player.getItemInHand(hand);
            NpcRecord r = record();
            attention.talk(sp);
            if (isDowned()) {
                if (held.is(net.minecraft.world.item.Items.GOLDEN_APPLE) || held.is(net.minecraft.world.item.Items.ENCHANTED_GOLDEN_APPLE)) {
                    if (!player.getAbilities().instabuild) held.shrink(1);
                    revive();
                    NpcInteractions.witness(sp, this, r, TrustEvent.SOIN);
                    java.util.Set<java.util.UUID> seen = fr.colonie.social.Reputation.ids(
                            fr.colonie.social.Reputation.witnesses((ServerLevel) level(), this, 16));
                    seen.add(getUUID());
                    fr.colonie.social.Reputation.deed(sp, blockPosition(), townHall, fr.colonie.social.Reputation.Deed.SOIN,
                            Component.literal(r.fullName()), seen);
                } else {
                    player.displayClientMessage(Component.translatable("msg.colonie.downed_hint", r.firstName(), downedTicks / 20), true);
                }
                return InteractionResult.sidedSuccess(level().isClientSide);
            }
            // un malade, et une herbe de son remède en main : le joueur le soigne avec ce qu'il a dans son sac
            fr.colonie.health.Disease illness = fr.colonie.health.Epidemics.illness(r);
            if (illness != null && !r.treated() && illness.herb(held)) {
                if (fr.colonie.health.Epidemics.useRemedy(illness, sp.getInventory())) {
                    fr.colonie.health.Epidemics.treat(r, null);
                    NpcInteractions.witness(sp, this, r, TrustEvent.SOIN);
                    fr.colonie.player.ProfileService.grantXp(sp, fr.colonie.skills.Skill.SOIN, 15);
                    playSound(net.minecraft.sounds.SoundEvents.BREWING_STAND_BREW, 0.6f, 1.2f);
                    player.displayClientMessage(Component.translatable("epidemic.colonie.player_treated", r.firstName(),
                            illness.displayName()).withStyle(net.minecraft.ChatFormatting.GREEN), false);
                } else {
                    player.displayClientMessage(Component.translatable("epidemic.colonie.remedy_hint", illness.displayName(),
                            remedyText(illness)), true);
                }
                return InteractionResult.sidedSuccess(level().isClientSide);
            }
            if (player.isShiftKeyDown() && r.role() == NpcRole.TRADER && r.caravan() != 0
                    && (held.is(net.minecraft.tags.ItemTags.SWORDS) || held.is(net.minecraft.tags.ItemTags.AXES))) {
                // « Halte-là ! » : on arrête la caravane, l'arme à la main
                double strength = fr.colonie.player.PlayerData.get(sp).level(fr.colonie.skills.Skill.COMBAT);
                if (!sp.getCooldowns().isOnCooldown(held.getItem()) && fr.colonie.world.Caravans.holdUp(sp, this, strength)) {
                    sp.getCooldowns().addCooldown(held.getItem(), 100);
                }
            } else if (player.isShiftKeyDown() && !held.isEmpty()) {
                NpcInteractions.giveGift(sp, this, r, held);
            } else if (player.isShiftKeyDown() && fr.colonie.colony.Recruitment.canTryRecruit(sp, this)) {
                fr.colonie.colony.Recruitment.recruitColonist(sp, this);
            } else {
                // l'accueil dépend de ce qu'il sait de vous ; s'il vous hait, il ne vous parle pas
                if (fr.colonie.social.Reputation.greet(sp, r)) NpcInteractions.chat(sp, r);
                showSheet(sp);
            }
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    /** Le remède d'une maladie, en clair : « 2 Marguerite ou Pissenlit, 1 … ». */
    private static Component remedyText(fr.colonie.health.Disease d) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        boolean first = true;
        for (fr.colonie.health.Disease.Need n : d.remedy) {
            if (!first) out.append(", ");
            first = false;
            out.append(n.count() + " ");
            for (int i = 0; i < n.items().size(); i++) {
                if (i > 0) out.append(Component.translatable("epidemic.colonie.or"));
                out.append(n.items().get(i).getDescription());
            }
        }
        return out;
    }

    /** Envoie (ou renvoie, après un achat) la fiche de ce PNJ au joueur : qui il est, sa confiance, ses quêtes et actions. */
    public void showSheet(ServerPlayer sp) {
        fr.colonie.player.Tutorial.sheetOpened(sp, this);
        NpcRecord r = record();
        ColonyData.Colony c = colony();
        boolean lord = c != null && c.isLord(sp.getUUID());
        NpcDescriber.Sheet sheet = NpcDescriber.sheet(r, ColonieCalendar.get(sp.server).totalTicks(), jobName(), sp.getUUID(), this);
        java.util.List<Component> about = new java.util.ArrayList<>(fr.colonie.social.NpcActions.infoLines(sp, this));
        Component where = WorkerSheet.whereabouts(sp, this);
        if (where != null) about.addFirst(where.copy().withStyle(net.minecraft.ChatFormatting.GOLD));
        if (c != null) {
            about.add(Component.translatable("npc.colonie.colony_line", ColonyData.displayName(c))
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
            if (!sp.getUUID().equals(c.owner)) {
                about.add(Component.translatable("npc.colonie.reputation_line", c.reputationOf(sp.getUUID()))
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        }
        fr.colonie.health.Disease sickness = fr.colonie.health.Epidemics.illness(r);
        if (sickness != null) {
            about.add(Component.translatable(r.treated() ? "npc.colonie.sick_treated_line" : "npc.colonie.sick_line",
                    sickness.displayName()).withStyle(net.minecraft.ChatFormatting.DARK_GREEN));
        }
        about.addAll(sheet.about());
        Relation rel = r.relation(sp.getUUID());
        Component what = r.role() != NpcRole.NONE ? r.role().displayName() : jobName();
        net.minecraft.network.chat.MutableComponent subtitle = Component.empty().append(what).append(" · ")
                .append(Component.translatable("npc.colonie.years", r.years(ColonieCalendar.get(sp.server).totalTicks())));
        if (c != null) subtitle.append(" · ").append(ColonyData.displayName(c));
        // de loin (fiche ouverte depuis l'atelier), on lit sa fiche ; pour ses quêtes et ses affaires, il faut aller le voir
        java.util.List<fr.colonie.core.network.QuestOffer> offers = where != null ? java.util.List.of()
                : fr.colonie.quest.QuestService.offers(sp, this);
        if (offers.size() > NpcInfoPayload.MAX_OFFERS) offers = offers.subList(0, NpcInfoPayload.MAX_OFFERS);
        fr.colonie.core.network.ColonieNetwork.toPlayer(sp, new NpcInfoPayload(getId(), lord, Component.literal(r.fullName()),
                subtitle, Math.round(r.food()), rel.trust(), rel.level().displayName(), about, sheet.skillXp(),
                sheet.memories(), offers));
    }

    // ---------- sauvegarde ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (townHall != null) tag.putLong("TownHall", townHall.asLong());
        tag.putInt("MineStep", mineStep);
        tag.putInt("Downed", downedTicks);
        tag.putString("DeathCause", deathCause);
        tag.putBoolean("MineDone", mineDone);
        tag.put("Inventory", inventory.createTag(registryAccess()));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("TownHall")) setTownHall(BlockPos.of(tag.getLong("TownHall")));
        mineStep = tag.getInt("MineStep");
        downedTicks = tag.getInt("Downed");
        if (tag.contains("DeathCause")) deathCause = tag.getString("DeathCause");
        mineDone = tag.getBoolean("MineDone");
        if (tag.contains("Inventory", Tag.TAG_LIST)) {
            inventory.fromTag(tag.getList("Inventory", Tag.TAG_COMPOUND), registryAccess());
        }
    }
}
