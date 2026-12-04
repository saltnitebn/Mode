package fr.colonie.transport;

import fr.colonie.core.Reg;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Une charrette ou un carrosse, posé au sol. On l'attelle à un cheval, un âne ou une mule (clic droit sur la
 * voiture en étant en selle) : il suit alors la bête, et c'est le cavalier qui conduit. La charrette a un coffre
 * (celui de sa recette) et on peut en poser un second (clic droit avec un coffre en main) ; le carrosse a des places
 * assises pour quatre voyageurs. Accroupi, un coup la démonte : la voiture, ses coffres et leur contenu tombent
 * par terre, rien ne se perd.
 */
public class CartEntity extends Entity {
    public static final int CART = 0, COACH = 1;
    /** Places d'un coffre posé sur la charrette. */
    public static final int CHEST_SLOTS = 27;
    public static final int MAX_CHESTS = 2;
    /** Longueur des brancards : distance entre la bête et la voiture. */
    private static final double SHAFTS = 2.8;

    private static final EntityDataAccessor<Integer> DATA_KIND = SynchedEntityData.defineId(CartEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_CHESTS = SynchedEntityData.defineId(CartEntity.class, EntityDataSerializers.INT);

    /** Les coffres posés dessus (27 places chacun). */
    public final SimpleContainer cargo = new SimpleContainer(CHEST_SLOTS * MAX_CHESTS);
    /** La bête attelée, ou null. */
    @Nullable
    private UUID puller;
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ;
    private float lerpYRot;

    public CartEntity(EntityType<? extends CartEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_KIND, CART);
        builder.define(DATA_CHESTS, 0);
    }

    public int kind() {
        return entityData.get(DATA_KIND);
    }

    public void setKind(int kind) {
        entityData.set(DATA_KIND, kind);
    }

    public boolean coach() {
        return kind() == COACH;
    }

    public int chests() {
        return entityData.get(DATA_CHESTS);
    }

    public void setChests(int n) {
        entityData.set(DATA_CHESTS, Math.max(0, Math.min(coach() ? 0 : MAX_CHESTS, n)));
    }

    @Nullable
    public UUID puller() {
        return puller;
    }

    public void hitch(@Nullable Entity animal) {
        puller = animal == null ? null : animal.getUUID();
    }

    @Nullable
    private Entity pullerEntity() {
        return puller != null && level() instanceof ServerLevel sl ? sl.getEntity(puller) : null;
    }

    /** L'objet qu'on récupère en la démontant. */
    public ItemStack asItem() {
        return new ItemStack(coach() ? Reg.COACH.get() : Reg.CART.get());
    }

    // ---------------------------------------------------------------- mouvement

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (lerpSteps > 0) {
                double f = 1.0 / lerpSteps;
                setPos(getX() + (lerpX - getX()) * f, getY() + (lerpY - getY()) * f, getZ() + (lerpZ - getZ()) * f);
                setYRot(getYRot() + Mth.wrapDegrees(lerpYRot - getYRot()) * (float) f);
                lerpSteps--;
            }
            return;
        }
        Vec3 motion = getDeltaMovement();
        double dx = 0, dz = 0;
        Entity p = pullerEntity();
        if (puller != null && (p == null || !p.isAlive())) {
            if (p != null || !getTags().contains("colonie.caravan")) puller = null; // la bête est morte, ou partie
        } else if (p != null) {
            Vec3 to = p.position().subtract(position());
            double dist = Math.sqrt(to.x * to.x + to.z * to.z);
            if (dist > 12) {
                if (getTags().contains("colonie.caravan")) {
                    // la charrette d'une caravane ne se perd pas : elle rejoint l'âne (personne ne regarde)
                    Vec3 back = Vec3.directionFromRotation(0, p.getYRot()).scale(-SHAFTS);
                    setPos(p.getX() + back.x, p.getY(), p.getZ() + back.z);
                } else {
                    puller = null; // les traits ont lâché
                }
            } else if (dist > 0.01) {
                // la voiture regarde la bête et la suit au bout des brancards
                setYRot((float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f);
                if (dist > SHAFTS) {
                    dx = to.x / dist * (dist - SHAFTS);
                    dz = to.z / dist * (dist - SHAFTS);
                }
            }
        }
        double dy = onGround() ? 0 : motion.y - 0.08;
        if (dx == 0 && dz == 0) {
            dx = motion.x * 0.5;
            dz = motion.z * 0.5;
        }
        move(MoverType.SELF, new Vec3(dx, dy, dz));
        setDeltaMovement(new Vec3(dx * 0.5, onGround() ? 0 : dy, dz * 0.5));
    }

    @Override
    public float maxUpStep() {
        return 1.0f;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpYRot = yRot;
        lerpSteps = steps + 2;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    // ---------------------------------------------------------------- voyageurs

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return coach() && getPassengers().size() < 4;
    }

    // ---------------------------------------------------------------- clic droit

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        ItemStack held = player.getItemInHand(hand);
        // en selle : on attelle (ou on dételle) sa monture
        if (player.getVehicle() instanceof AbstractHorse mount) {
            if (mount.getUUID().equals(puller)) {
                puller = null;
                player.displayClientMessage(Component.translatable("msg.colonie.cart_unhitched"), true);
            } else if (mount.distanceToSqr(this) < 6 * 6) {
                puller = mount.getUUID();
                player.displayClientMessage(Component.translatable("msg.colonie.cart_hitched"), true);
                level().playSound(null, blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.NEUTRAL, 1f, 0.8f);
            }
            return InteractionResult.CONSUME;
        }
        // poser un coffre sur la charrette
        if (!coach() && held.is(Items.CHEST) && chests() < MAX_CHESTS && !getTags().contains("colonie.caravan")) {
            setChests(chests() + 1);
            if (!player.getAbilities().instabuild) held.shrink(1);
            level().playSound(null, blockPosition(), SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 1f);
            return InteractionResult.CONSUME;
        }
        // monter dans le carrosse
        if (coach() && !player.isSecondaryUseActive()) {
            return player.startRiding(this) ? InteractionResult.CONSUME : InteractionResult.PASS;
        }
        // ouvrir les coffres
        if (chests() > 0) {
            int n = chests();
            player.openMenu(new SimpleMenuProvider((id, inv, pl) -> n >= 2 ? ChestMenu.sixRows(id, inv, cargo)
                    : ChestMenu.threeRows(id, inv, cargo), getDisplayName()));
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    // ---------------------------------------------------------------- démontage

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved() || isInvulnerableTo(source)) return false;
        if (!(source.getEntity() instanceof Player player) || !player.isShiftKeyDown()) return false;
        if (getTags().contains("colonie.caravan") && level() instanceof ServerLevel sl) {
            // la charrette d'une caravane : c'est un vol (sa cargaison tombe, la caravane la perd)
            fr.colonie.world.Caravans.donkeyDied(sl, getUUID());
        }
        Containers.dropContents(level(), this, cargo);
        if (!player.getAbilities().instabuild || getTags().contains("colonie.caravan")) {
            spawnAtLocation(asItem());
            // le premier coffre fait partie de la charrette (il est dans sa recette) ; les autres ont été posés en plus
            if (chests() > 1) spawnAtLocation(new ItemStack(Items.CHEST, chests() - 1));
        }
        ejectPassengers();
        discard();
        return true;
    }

    @Override
    public ItemStack getPickResult() {
        return asItem();
    }

    // ---------------------------------------------------------------- sauvegarde

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setKind(tag.getInt("kind"));
        setChests(tag.getInt("chests"));
        if (tag.hasUUID("puller")) puller = tag.getUUID("puller");
        NonNullList<ItemStack> items = NonNullList.withSize(cargo.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registryAccess());
        for (int i = 0; i < items.size(); i++) cargo.setItem(i, items.get(i));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("kind", kind());
        tag.putInt("chests", chests());
        if (puller != null) tag.putUUID("puller", puller);
        NonNullList<ItemStack> items = NonNullList.withSize(cargo.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) items.set(i, cargo.getItem(i));
        ContainerHelper.saveAllItems(tag, items, registryAccess());
    }
}
