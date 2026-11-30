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
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.function.Predicate;

/**
 * Un colon. Son identité et son travail sont dans sa fiche ({@link NpcRecord}) ; son comportement
 * vient de son cerveau utilitaire ({@link NpcBrain}) : personne ne lui donne d'ordres
 * (sauf au bâtisseur).
 */
public class ColonistEntity extends PathfinderMob {
    private static final EntityDataAccessor<Integer> DATA_JOB = SynchedEntityData.defineId(ColonistEntity.class, EntityDataSerializers.INT);
    public static final int INVENTORY_SIZE = 18;
    /** Faim perdue par minute de jeu (20 → 0 en une journée de 20 minutes). */
    private static final float FOOD_PER_MINUTE = 1.0f;

    private final SimpleContainer inventory = new SimpleContainer(INVENTORY_SIZE);
    @Nullable
    private BlockPos townHall;
    private int mineStep;
    private boolean mineDone;
    private int maintainTimer;
    private long lastAggressionTick = -1000;
    /** Depuis combien de temps le garde poursuit sa cible (abandon au bout de 30 s). */
    private int chaseTicks;
    private final NpcBrain brain = new NpcBrain(this);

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
                return !isGuard() && super.canUse();
            }
        });
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.15, true) {
            @Override
            public boolean canUse() {
                return isGuard() && super.canUse();
            }
        });
        goalSelector.addGoal(2, new OpenDoorGoal(this, true));
        goalSelector.addGoal(3, new BrainGoal(this));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this) {
            @Override
            public boolean canUse() {
                return isGuard() && super.canUse();
            }
        });
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Monster.class, true) {
            @Override
            public boolean canUse() {
                return isGuard() && super.canUse();
            }
        });
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_JOB, -1);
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

    public boolean isGuard() {
        return getJob() == JobType.GUARD;
    }

    @Nullable
    public BlockPos getTownHall() {
        return townHall;
    }

    public void setTownHall(@Nullable BlockPos pos) {
        this.townHall = pos;
        if (pos != null) restrictTo(pos, ColonyData.radius());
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

    private void refreshName() {
        if (!(level() instanceof ServerLevel)) return;
        JobType job = record().job();
        Component name = Component.literal(record().fullName());
        if (job != null) name = name.copy().append(Component.literal(" – ")).append(job.displayName());
        setCustomName(name);
        setCustomNameVisible(false);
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
        if (r.food() <= 0) e *= 0.5;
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
        NpcRecord r = record();
        if (r.hut() != null) ColonyData.get(sl).release(r.hut(), getUUID());
        r.setHut(null);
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
        if (level() instanceof ServerLevel sl && reason.shouldDestroy()) {
            releaseHut();
            NpcRecord r = NpcRegistry.get(sl.getServer()).find(getUUID());
            if (r != null && r.status() == NpcRecord.Status.VIVANT) {
                // tué → mort ; retiré autrement (colonie dissoute…) → parti
                r.setStatus(reason == RemovalReason.KILLED ? NpcRecord.Status.MORT : NpcRecord.Status.PARTI,
                        ColonieCalendar.get(sl.getServer()).totalTicks());
            }
        }
        super.remove(reason);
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

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (++maintainTimer % 20 == 0) maintain();
    }

    private void maintain() {
        if (!(level() instanceof ServerLevel sl)) return;
        if (getTarget() != null) {
            chaseTicks += 20;
            if (chaseTicks > 600 || !getTarget().isAlive()) {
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
        int jobOrdinal = r.job() == null ? -1 : r.job().ordinal();
        if (entityData.get(DATA_JOB) != jobOrdinal) {
            entityData.set(DATA_JOB, jobOrdinal);
            refreshName();
        }

        // faim
        if (maintainTimer % 1200 == 0) r.setFood(r.food() - FOOD_PER_MINUTE);

        if (townHall == null) {
            setTownHall(data.nearestTownHall(blockPosition(), 64));
            if (townHall == null) return;
        }
        if (!townHall.equals(r.hall())) r.setHall(townHall);
        if (sl.isLoaded(townHall) && !(sl.getBlockState(townHall).getBlock() instanceof TownHallBlock)) {
            discard(); // l'hôtel de ville a disparu : la colonie se dissout
            return;
        }

        // atelier toujours valide ?
        if (r.hut() != null && sl.isLoaded(r.hut())) {
            boolean ok = sl.getBlockState(r.hut()).getBlock() instanceof HutBlock hb && hb.job() == r.job()
                    && getUUID().equals(data.workerOf(r.hut()));
            if (!ok) {
                r.setHut(null);
                r.setWorkplace(null);
            }
        }
        // sans métier : un atelier libre, sinon le métier qui correspond le mieux à ses compétences
        if (r.job() == null && maintainTimer % 100 == 0) {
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
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) {
            ItemStack held = player.getItemInHand(hand);
            NpcRecord r = record();
            if (player.isShiftKeyDown() && !held.isEmpty()) {
                NpcInteractions.giveGift(sp, this, r, held);
            } else {
                NpcInteractions.chat(sp, r);
                ColonyData.Colony c = colony();
                boolean lord = c != null && (c.owner == null || c.owner.equals(sp.getUUID()));
                PacketDistributor.sendToPlayer(sp, new NpcInfoPayload(getId(), lord,
                        NpcDescriber.describe(r, ColonieCalendar.get(sp.server).totalTicks(), jobName(), sp.getUUID(), this)));
            }
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    // ---------- sauvegarde ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (townHall != null) tag.putLong("TownHall", townHall.asLong());
        tag.putInt("MineStep", mineStep);
        tag.putBoolean("MineDone", mineDone);
        tag.put("Inventory", inventory.createTag(registryAccess()));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("TownHall")) setTownHall(BlockPos.of(tag.getLong("TownHall")));
        mineStep = tag.getInt("MineStep");
        mineDone = tag.getBoolean("MineDone");
        if (tag.contains("Inventory", Tag.TAG_LIST)) {
            inventory.fromTag(tag.getList("Inventory", Tag.TAG_COMPOUND), registryAccess());
        }
    }
}
