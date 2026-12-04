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
    /** Les voitures, de la plus petite à la plus grande (le numéro est sauvegardé : ne pas réordonner). */
    public static final int CART = 0, COACH = 1, WAGON = 2, CHARIOT = 3, FOURGON = 4;
    /** Places d'un coffre posé sur la charrette. */
    public static final int CHEST_SLOTS = 27;
    /** Le plus de coffres que porte la plus grande voiture (le fourgon : huit coffres doubles). */
    public static final int MAX_CHESTS = 16;
    /** Longueur des brancards : distance entre la bête et la voiture. */
    private static final double SHAFTS = 2.8;

    private static final EntityDataAccessor<Integer> DATA_KIND = SynchedEntityData.defineId(CartEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_CHESTS = SynchedEntityData.defineId(CartEntity.class, EntityDataSerializers.INT);

    /** Les coffres posés dessus (27 places chacun). */
    public final SimpleContainer cargo = new SimpleContainer(CHEST_SLOTS * MAX_CHESTS);
    /** La bête attelée, ou null. */
    @Nullable
    private UUID puller;
    /** Le joueur à qui elle appartient (celui qui l'a posée), ou null. */
    @Nullable
    private UUID owner;
    /** Le cocher (un habitant engagé), assis sur le siège avant, ou null. */
    @Nullable
    private UUID coachman;
    /** La compagnie de transport à qui elle appartient (0 : aucune). */
    private int company;
    private int lerpSteps;
    private double lerpX, lerpY, lerpZ;
    private float lerpYRot;

    /** Page (coffre double) que chaque joueur regarde. */
    private final java.util.Map<UUID, Integer> pages = new java.util.HashMap<>();

    public CartEntity(EntityType<? extends CartEntity> type, Level level) {
        super(type, level);
    }

    /**
     * Combien de coffres porte chaque voiture : la charrette 2 (un coffre double), la grande charrette 4 (deux
     * doubles), le chariot 8 (quatre doubles), le fourgon 16 (huit doubles). Le carrosse n'en porte pas.
     */
    public static int maxChests(int kind) {
        return switch (kind) {
            case WAGON -> 4;
            case CHARIOT -> 8;
            case FOURGON -> 16;
            case COACH -> 0;
            default -> 2;
        };
    }

    /** La taille de la voiture (1 : la charrette). */
    public static float scale(int kind) {
        return switch (kind) {
            case WAGON -> 1.15f;
            case CHARIOT -> 1.3f;
            case FOURGON -> 1.5f;
            default -> 1f;
        };
    }

    @Override
    public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return super.getDimensions(pose).scale(scale(kind()));
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_KIND.equals(key)) refreshDimensions();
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
        entityData.set(DATA_CHESTS, Math.max(0, Math.min(maxChests(kind()), n)));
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

    @Nullable
    public UUID owner() {
        return owner;
    }

    public void setOwner(@Nullable UUID id) {
        owner = id;
    }

    @Nullable
    public UUID coachman() {
        return coachman;
    }

    public void setCoachman(@Nullable UUID id) {
        coachman = id;
    }

    public int company() {
        return company;
    }

    public void setCompany(int id) {
        company = id;
    }

    /** L'objet qu'on récupère en la démontant. */
    public ItemStack asItem() {
        return new ItemStack(switch (kind()) {
            case COACH -> Reg.COACH.get();
            case WAGON -> Reg.WAGON.get();
            case CHARIOT -> Reg.CHARIOT.get();
            case FOURGON -> Reg.FOURGON.get();
            default -> Reg.CART.get();
        });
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
        if (tickCount % 20 == 0) seatCoachman();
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

    /** Le cocher est assis sur son siège (son corps revient s'il a disparu) ; s'il est mort ou congédié, le siège se vide. */
    private void seatCoachman() {
        if (coachman == null || !(level() instanceof ServerLevel sl)) return;
        fr.colonie.npc.NpcRecord r = fr.colonie.npc.NpcRegistry.get(sl.getServer()).find(coachman);
        if (r == null || r.status() != fr.colonie.npc.NpcRecord.Status.VIVANT || r.role() != fr.colonie.npc.NpcRole.COACHMAN
                || r.caravan() != Coaches.ON_DUTY) {
            coachman = null;
            return;
        }
        fr.colonie.npc.ColonistEntity body = fr.colonie.world.Wanderers.body(sl, coachman);
        if (body == null) body = fr.colonie.world.Wanderers.spawn(sl, r, blockPosition());
        if (body != null && body.getVehicle() != this) {
            body.stopRiding();
            body.startRiding(this, true);
        }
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
        return coach() && getPassengers().size() < (coachman != null ? 5 : 4); // quatre voyageurs, et le cocher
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
        if (!coach() && held.is(Items.CHEST) && chests() < maxChests(kind()) && !getTags().contains("colonie.caravan")) {
            setChests(chests() + 1);
            if (!player.getAbilities().instabuild) held.shrink(1);
            level().playSound(null, blockPosition(), SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 1f);
            player.displayClientMessage(Component.translatable("msg.colonie.cart_chests", chests(), maxChests(kind())), true);
            return InteractionResult.CONSUME;
        }
        // monter dans le carrosse
        if (coach() && !player.isSecondaryUseActive()) {
            return player.startRiding(this) ? InteractionResult.CONSUME : InteractionResult.PASS;
        }
        // ouvrir les coffres : un coffre double à la fois ; accroupi, on passe au suivant
        if (chests() > 0) {
            int count = (chests() + 1) / 2;
            int page = Math.min(pages.getOrDefault(player.getUUID(), 0), count - 1);
            if (player.isSecondaryUseActive() && count > 1) {
                page = (page + 1) % count;
                pages.put(player.getUUID(), page);
                player.displayClientMessage(Component.translatable("msg.colonie.cart_page", page + 1, count), true);
                return InteractionResult.CONSUME;
            }
            int from = page * 2 * CHEST_SLOTS;
            int size = Math.min(2, chests() - page * 2) * CHEST_SLOTS;
            Page view = new Page(from, size);
            Component title = count > 1 ? Component.translatable("container.colonie.cart_page", getDisplayName(), page + 1, count) : getDisplayName();
            player.openMenu(new SimpleMenuProvider((id, inv, pl) -> size > CHEST_SLOTS ? ChestMenu.sixRows(id, inv, view)
                    : ChestMenu.threeRows(id, inv, view), title));
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    /** Une partie des coffres de la voiture (un coffre double), vue comme un coffre ordinaire. */
    private final class Page implements net.minecraft.world.Container {
        private final int from, size;

        Page(int from, int size) {
            this.from = from;
            this.size = size;
        }

        @Override
        public int getContainerSize() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < size; i++) if (!cargo.getItem(from + i).isEmpty()) return false;
            return true;
        }

        @Override
        public ItemStack getItem(int i) {
            return cargo.getItem(from + i);
        }

        @Override
        public ItemStack removeItem(int i, int n) {
            return cargo.removeItem(from + i, n);
        }

        @Override
        public ItemStack removeItemNoUpdate(int i) {
            return cargo.removeItemNoUpdate(from + i);
        }

        @Override
        public void setItem(int i, ItemStack s) {
            cargo.setItem(from + i, s);
        }

        @Override
        public void setChanged() {
            cargo.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return !isRemoved() && player.distanceToSqr(CartEntity.this) < 8 * 8;
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < size; i++) cargo.setItem(from + i, ItemStack.EMPTY);
        }
    }

    // ---------------------------------------------------------------- démontage

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved() || isInvulnerableTo(source)) return false;
        if (!(source.getEntity() instanceof Player player) || !player.isShiftKeyDown()) return false;
        if (level() instanceof ServerLevel sl) Coaches.cartBroken(sl, this);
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
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.hasUUID("coachman")) coachman = tag.getUUID("coachman");
        company = tag.getInt("company");
        NonNullList<ItemStack> items = NonNullList.withSize(cargo.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registryAccess());
        for (int i = 0; i < items.size(); i++) cargo.setItem(i, items.get(i));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("kind", kind());
        tag.putInt("chests", chests());
        if (puller != null) tag.putUUID("puller", puller);
        if (owner != null) tag.putUUID("owner", owner);
        if (coachman != null) tag.putUUID("coachman", coachman);
        tag.putInt("company", company);
        NonNullList<ItemStack> items = NonNullList.withSize(cargo.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) items.set(i, cargo.getItem(i));
        ContainerHelper.saveAllItems(tag, items, registryAccess());
    }
}
