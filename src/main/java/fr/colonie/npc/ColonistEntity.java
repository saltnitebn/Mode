package fr.colonie.npc;

import fr.colonie.ai.WorkGoal;
import fr.colonie.colony.JobType;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlock;
import fr.colonie.colony.ColonyData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CropBlock;

import javax.annotation.Nullable;

/** Un colon : sans emploi il flâne près de l'hôtel de ville, sinon il rejoint une hutte libre et travaille. */
public class ColonistEntity extends PathfinderMob {
    private static final EntityDataAccessor<Integer> DATA_JOB = SynchedEntityData.defineId(ColonistEntity.class, EntityDataSerializers.INT);

    private static final String[] NAMES = {
            "Anselme", "Berthe", "Colette", "Désiré", "Éloïse", "Firmin", "Gaspard", "Héloïse",
            "Isidore", "Jeanne", "Léandre", "Margaux", "Norbert", "Odile", "Prosper", "Rose",
            "Siméon", "Thérèse", "Urbain", "Valentine", "Xavier", "Yvonne", "Zacharie", "Albane"
    };

    private final SimpleContainer inventory = new SimpleContainer(9);
    private String colonistName = "";
    @Nullable
    private BlockPos townHall;
    @Nullable
    private BlockPos hut;
    private int mineStep;
    private boolean mineDone;
    private int maintainTimer;

    public ColonistEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            nav.setCanFloat(true);
        }
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FOLLOW_RANGE, 128.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new OpenDoorGoal(this, true));
        goalSelector.addGoal(2, new WorkGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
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

    @Nullable
    public JobType getJob() {
        return JobType.byId(entityData.get(DATA_JOB));
    }

    public boolean hasJob() {
        return getJob() != null && hut != null;
    }

    @Nullable
    public BlockPos getTownHall() {
        return townHall;
    }

    public void setTownHall(@Nullable BlockPos pos) {
        this.townHall = pos;
        if (pos != null) restrictTo(pos, 32);
    }

    @Nullable
    public BlockPos getHut() {
        return hut;
    }

    public SimpleContainer getInventory() {
        return inventory;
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

    public void initName() {
        if (colonistName.isEmpty()) {
            colonistName = NAMES[random.nextInt(NAMES.length)];
        }
        refreshName();
    }

    private void refreshName() {
        JobType job = getJob();
        Component name = Component.literal(colonistName);
        if (job != null) name = name.copy().append(Component.literal(" – ")).append(job.displayName());
        setCustomName(name);
        setCustomNameVisible(false);
    }

    private void assignJob(JobType job, BlockPos hutPos) {
        this.hut = hutPos;
        this.mineStep = 0;
        this.mineDone = false;
        entityData.set(DATA_JOB, job.ordinal());
        setItemSlot(EquipmentSlot.MAINHAND, job.toolStack());
        setDropChance(EquipmentSlot.MAINHAND, 0.0f);
        if (job == JobType.FARMER && !hasSeeds()) {
            inventory.addItem(new ItemStack(Items.WHEAT_SEEDS, 8));
        }
        refreshName();
    }

    private void clearJob() {
        releaseHut();
        this.hut = null;
        entityData.set(DATA_JOB, -1);
        setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        refreshName();
    }

    private void releaseHut() {
        if (hut != null && level() instanceof ServerLevel sl) {
            ColonyData.get(sl).release(hut, getUUID());
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && reason.shouldDestroy()) {
            releaseHut();
        }
        super.remove(reason);
    }

    // ---------- inventaire ----------

    public void storeItem(ItemStack stack) {
        ItemStack rest = inventory.addItem(stack);
        if (!rest.isEmpty()) spawnAtLocation(rest);
    }

    public int emptySlots() {
        int n = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).isEmpty()) n++;
        }
        return n;
    }

    public boolean inventoryIsEmpty() {
        return inventory.isEmpty();
    }

    public static boolean isSeed(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof CropBlock;
    }

    public int findSeedSlot() {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (isSeed(inventory.getItem(i))) return i;
        }
        return -1;
    }

    public boolean hasSeeds() {
        return findSeedSlot() >= 0;
    }

    // ---------- logique serveur ----------

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (++maintainTimer >= 20) {
            maintainTimer = 0;
            maintain();
        }
    }

    private void maintain() {
        if (!(level() instanceof ServerLevel sl)) return;
        ColonyData data = ColonyData.get(sl);

        if (colonistName.isEmpty()) initName();

        if (townHall == null) {
            setTownHall(data.nearestTownHall(blockPosition(), 64));
            if (townHall == null) return;
        }
        if (sl.isLoaded(townHall) && !(sl.getBlockState(townHall).getBlock() instanceof TownHallBlock)) {
            // l'hôtel de ville a disparu : la colonie se dissout
            discard();
            return;
        }
        if (hut != null && sl.isLoaded(hut)) {
            boolean ok = sl.getBlockState(hut).getBlock() instanceof HutBlock hb
                    && hb.job() == getJob()
                    && getUUID().equals(data.workerOf(hut));
            if (!ok) {
                clearJob();
            }
        }
        if (hut == null) {
            BlockPos free = data.findFreeHut(sl, townHall, blockPosition());
            if (free != null && sl.isLoaded(free) && sl.getBlockState(free).getBlock() instanceof HutBlock hb) {
                data.claim(free, getUUID());
                assignJob(hb.job(), free);
            }
        } else if (getMainHandItem().isEmpty() && getJob() != null) {
            setItemSlot(EquipmentSlot.MAINHAND, getJob().toolStack());
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!level().isClientSide) {
            int used = inventory.getContainerSize() - emptySlots();
            JobType job = getJob();
            Component jobName = job != null ? job.displayName() : Component.translatable("job.colonie.none");
            player.displayClientMessage(Component.translatable("msg.colonie.colonist_info", colonistName, jobName, used, inventory.getContainerSize()), true);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    // ---------- sauvegarde ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("ColonistName", colonistName);
        if (townHall != null) tag.putLong("TownHall", townHall.asLong());
        if (hut != null) tag.putLong("Hut", hut.asLong());
        tag.putInt("MineStep", mineStep);
        tag.putBoolean("MineDone", mineDone);
        JobType job = getJob();
        if (job != null) tag.putString("Job", job.getSerializedName());
        tag.put("Inventory", inventory.createTag(registryAccess()));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        colonistName = tag.getString("ColonistName");
        if (tag.contains("TownHall")) setTownHall(BlockPos.of(tag.getLong("TownHall")));
        mineStep = tag.getInt("MineStep");
        mineDone = tag.getBoolean("MineDone");
        JobType job = JobType.byName(tag.getString("Job"));
        if (job != null && tag.contains("Hut")) {
            hut = BlockPos.of(tag.getLong("Hut"));
            entityData.set(DATA_JOB, job.ordinal());
        }
        if (tag.contains("Inventory", Tag.TAG_LIST)) {
            inventory.fromTag(tag.getList("Inventory", Tag.TAG_COMPOUND), registryAccess());
        }
    }
}
