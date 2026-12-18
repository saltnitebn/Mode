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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Une charrette ou un carrosse, posé au sol. On l'attelle à un cheval, un âne, une mule ou un chameau de trois
 * façons : clic droit sur la voiture en étant en selle, clic droit sur la voiture en tenant la bête en laisse, ou clic
 * droit sur la bête avec la charrette en main (elle se pose derrière elle, déjà attelée). Ensuite on conduit soit en
 * selle (la voiture suit la bête), soit assis sur le siège du cocher (clic droit sur la voiture attelée) : on avance
 * avec Z/S et on tourne avec Q/D, et la bête marche devant au bout des brancards. Accroupi, clic droit ouvre les coffres. La charrette a un coffre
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
    /** Le numéro (id d'entité) de la bête attelée, pour le client : -1 si aucune. */
    private static final EntityDataAccessor<Integer> DATA_PULLER = SynchedEntityData.defineId(CartEntity.class, EntityDataSerializers.INT);
    /** Un cocher habitant tient les rênes : le joueur assis ne conduit pas. */
    private static final EntityDataAccessor<Boolean> DATA_COACHMAN = SynchedEntityData.defineId(CartEntity.class, EntityDataSerializers.BOOLEAN);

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
        builder.define(DATA_PULLER, -1);
        builder.define(DATA_COACHMAN, false);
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
        entityData.set(DATA_PULLER, animal == null ? -1 : animal.getId());
    }

    /** La bête attelée telle que le client (ou le serveur) la voit, ou null. */
    @Nullable
    private Entity pullerSeen() {
        int id = entityData.get(DATA_PULLER);
        return id < 0 ? null : level().getEntity(id);
    }

    /** Une voiture attelée n'est pas un mur : la bête (et le cavalier) peuvent reculer contre elle sans se bloquer. */
    public boolean hitched() {
        return entityData.get(DATA_PULLER) >= 0;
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
            if (isControlledByLocalInstance()) {
                // le joueur assis sur le siège conduit lui-même : la voiture bouge chez lui, le serveur suit
                lerpSteps = 0;
                drive();
                return;
            }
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
        }
        int seen = puller != null && p != null && p.isAlive() ? p.getId() : -1;
        if (entityData.get(DATA_PULLER) != seen) entityData.set(DATA_PULLER, seen);
        if (entityData.get(DATA_COACHMAN) != (coachman != null)) entityData.set(DATA_COACHMAN, coachman != null);
        if (seen >= 0 && getControllingPassenger() instanceof Player) {
            // un joueur tient les rênes depuis le siège : sa voiture bouge chez lui ; ici, la bête marche devant
            leadAnimal(p);
            return;
        }
        if (seen >= 0 && p instanceof Mob m && !p.isVehicle() && company == 0 && coachman == null
                && !getTags().contains("colonie.caravan") && !p.getTags().contains("colonie.company")) {
            m.getNavigation().stop(); // attelée et sans cavalier, la bête attend sagement au lieu de traîner la voiture partout
        }
        if (p != null && puller != null) {
            Vec3 to = p.position().subtract(position());
            double dist = Math.sqrt(to.x * to.x + to.z * to.z);
            if (dist > SHAFTS + 4) {
                // la voiture est restée accrochée (arbre, marche trop haute) : elle rejoint la bête si la place est libre
                Vec3 back = Vec3.directionFromRotation(0, p.getYRot()).scale(-SHAFTS);
                Vec3 old = position();
                setPos(p.getX() + back.x, p.getY(), p.getZ() + back.z);
                if (!getTags().contains("colonie.caravan") && !level().noCollision(this, getBoundingBox())) {
                    setPos(old.x, old.y, old.z);
                    if (dist > 16) puller = null; // vraiment coincée : les traits ont lâché
                } else {
                    setYRot(p.getYRot());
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

    /**
     * Côté client, le joueur assis sur le siège conduit : avancer (Z) ou reculer (S) au pas de la bête, tourner avec
     * Q et D. Plus la voiture est grande, plus elle est lente ; sans bête attelée, elle ne bouge pas.
     */
    private void drive() {
        LivingEntity driver = getControllingPassenger();
        Entity animal = pullerSeen();
        Vec3 motion = getDeltaMovement();
        double fwd = 0, turn = 0, speed = 0;
        if (driver != null && animal != null) {
            fwd = driver.zza;
            turn = driver.xxa;
            double base = animal instanceof LivingEntity l ? l.getAttributeValue(Attributes.MOVEMENT_SPEED) : 0.2;
            speed = Math.max(0.15, base) * 1.6 / scale(kind());
            if (fwd < 0) speed *= 0.35; // on recule doucement
        }
        float delta = (float) (-turn * (fwd < 0 ? -3.0 : 3.5));
        if (Math.abs(motion.x) + Math.abs(motion.z) < 0.01 && fwd == 0) delta *= 0.5f; // à l'arrêt, on braque moins vite
        setYRot(getYRot() + delta);
        if (driver != null) {
            driver.setYRot(driver.getYRot() + delta);
            driver.setYHeadRot(driver.getYHeadRot() + delta);
        }
        Vec3 dir = Vec3.directionFromRotation(0, getYRot());
        double vx = motion.x * 0.75 + dir.x * speed * fwd * 0.25;
        double vz = motion.z * 0.75 + dir.z * speed * fwd * 0.25;
        double dy = onGround() ? -0.04 : motion.y - 0.08;
        move(MoverType.SELF, new Vec3(vx, dy, vz));
        setDeltaMovement(new Vec3(vx, onGround() ? 0 : dy, vz));
    }

    /** Côté serveur, quand un joueur conduit depuis le siège : la bête marche devant la voiture, au bout des brancards. */
    private void leadAnimal(Entity animal) {
        if (animal instanceof Mob m) m.getNavigation().stop();
        Vec3 front = position().add(Vec3.directionFromRotation(0, getYRot()).scale(SHAFTS * scale(kind())));
        Vec3 step = front.subtract(animal.position());
        animal.move(MoverType.SELF, new Vec3(step.x, 0, step.z));
        if (animal.position().subtract(front).horizontalDistanceSqr() > 2.5 * 2.5) {
            animal.teleportTo(front.x, getY(), front.z); // la bête était coincée : elle reprend sa place
        }
        animal.setYRot(getYRot());
        if (animal instanceof LivingEntity l) {
            l.setYBodyRot(getYRot());
            l.setYHeadRot(getYRot());
        }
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
        return !hitched();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    // ---------------------------------------------------------------- voyageurs

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        if (!coach()) return getPassengers().size() < 2; // la charrette : le siège du cocher et une place à côté
        return getPassengers().size() < (coachman != null ? 5 : 4); // quatre voyageurs, et le cocher
    }

    /**
     * Le joueur assis le premier tient les rênes, si une bête est attelée, que personne n'est en selle dessus et qu'aucun
     * cocher habitant ne conduit.
     */
    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        if (entityData.get(DATA_COACHMAN)) return null;
        Entity animal = pullerSeen();
        if (animal == null || animal.isVehicle()) return null;
        return getFirstPassenger() instanceof Player pl ? pl : null;
    }

    /** Sur la charrette : le cocher devant, sur le banc, et le passager derrière lui. */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dims, float scale) {
        if (coach()) return super.getPassengerAttachmentPoint(passenger, dims, scale);
        int i = getPassengers().indexOf(passenger);
        double z = (i <= 0 ? 0.55 : -0.35) * scale(kind());
        return new Vec3(0, dims.height() * 0.6, z).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    // ---------------------------------------------------------------- clic droit

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        ItemStack held = player.getItemInHand(hand);
        boolean caravan = getTags().contains("colonie.caravan") || getTags().contains("colonie.company");
        // en selle : on attelle (ou on dételle) sa monture
        if (player.getVehicle() instanceof AbstractHorse mount) {
            if (mount.getUUID().equals(puller)) {
                hitch(null);
                player.displayClientMessage(Component.translatable("msg.colonie.cart_unhitched"), true);
            } else if (caravan) {
                player.displayClientMessage(Component.translatable("msg.colonie.cart_not_yours"), true);
            } else if (mount.distanceToSqr(this) < 8 * 8) {
                hitchTo(mount, player);
            } else {
                player.displayClientMessage(Component.translatable("msg.colonie.cart_too_far"), true);
            }
            return InteractionResult.CONSUME;
        }
        // à pied, la bête en laisse : on l'attelle (la longe revient dans la main)
        if (!caravan && player.getVehicle() == null) {
            for (AbstractHorse h : level().getEntitiesOfClass(AbstractHorse.class, getBoundingBox().inflate(12))) {
                if (h.getLeashHolder() != player) continue;
                h.dropLeash(true, false);
                if (!player.getAbilities().instabuild && !player.getInventory().add(new ItemStack(Items.LEAD))) {
                    player.drop(new ItemStack(Items.LEAD), false);
                }
                hitchTo(h, player);
                return InteractionResult.CONSUME;
            }
        }
        // sur une voiture attelée (à soi), clic droit : on prend le siège du cocher ; accroupi, on ouvre les coffres
        if (!caravan && !coach() && hitched() && !player.isSecondaryUseActive() && held.isEmpty()) {
            if (player.startRiding(this)) {
                if (getFirstPassenger() == player) {
                    player.displayClientMessage(Component.translatable("msg.colonie.cart_drive"), true);
                }
                return InteractionResult.CONSUME;
            }
            return InteractionResult.PASS;
        }
        if (!caravan && !coach() && hitched() && player.isSecondaryUseActive() && chests() > 0) {
            return openChests(player, true);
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
        if (chests() > 0) return openChests(player, false);
        if (!caravan && !hitched()) player.displayClientMessage(Component.translatable("msg.colonie.cart_how"), true);
        return InteractionResult.PASS;
    }

    /** Attelle la bête : elle se place devant la voiture, au bout des brancards. */
    public void hitchTo(AbstractHorse animal, @Nullable Player player) {
        hitch(animal);
        Vec3 to = animal.position().subtract(position());
        if (to.horizontalDistanceSqr() > 0.01) setYRot((float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f);
        Vec3 front = position().add(Vec3.directionFromRotation(0, getYRot()).scale(SHAFTS * scale(kind())));
        if (!animal.isVehicle()) {
            animal.getNavigation().stop();
            animal.teleportTo(front.x, getY(), front.z);
            animal.setYRot(getYRot());
            animal.setYBodyRot(getYRot());
        }
        if (player != null) player.displayClientMessage(Component.translatable(animal.isVehicle() ? "msg.colonie.cart_hitched"
                : "msg.colonie.cart_hitched_seat"), true);
        level().playSound(null, blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.NEUTRAL, 1f, 0.8f);
    }

    /**
     * Ouvre un coffre double de la voiture. Avec {@code cycle}, chaque ouverture passe au coffre double suivant (sur une
     * voiture attelée, le clic droit simple sert à s'asseoir) ; sinon, accroupi, on change de coffre sans l'ouvrir.
     */
    private InteractionResult openChests(Player player, boolean cycle) {
        {
            int count = (chests() + 1) / 2;
            int page = Math.min(pages.getOrDefault(player.getUUID(), 0), count - 1);
            if (cycle && count > 1) pages.put(player.getUUID(), (page + 1) % count);
            if (!cycle && player.isSecondaryUseActive() && count > 1) {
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
        if (tag.hasUUID("puller")) puller = tag.getUUID("puller"); // l'id pour le client sera retrouvé au premier tick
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
