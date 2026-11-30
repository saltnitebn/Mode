package fr.colonie.block;

import fr.colonie.Reg;
import fr.colonie.colony.ColonyData;
import fr.colonie.entity.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;

public class TownHallBlockEntity extends BaseContainerBlockEntity {
    public static final int MAX_COLONISTS = 20;
    private static final int CHECK_INTERVAL = 100;

    private NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
    private int checkTimer = 0;
    private int spawnTimer = 200;

    public TownHallBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.TOWN_HALL_BE.get(), pos, state);
    }

    // ---------- conteneur ----------

    @Override
    protected Component getDefaultName() {
        return Component.translatable("container.colonie.town_hall");
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return ChestMenu.threeRows(id, inventory, this);
    }

    @Override
    public int getContainerSize() {
        return items.size();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
    }

    // ---------- API pour les colons ----------

    /** Range une pile dans le coffre. Retourne ce qui n'a pas pu être rangé. */
    public ItemStack insert(ItemStack stack) {
        ItemStack rest = stack.copy();
        for (int i = 0; i < items.size() && !rest.isEmpty(); i++) {
            ItemStack slot = items.get(i);
            if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, rest)) {
                int room = slot.getMaxStackSize() - slot.getCount();
                int moved = Math.min(room, rest.getCount());
                if (moved > 0) {
                    slot.grow(moved);
                    rest.shrink(moved);
                }
            }
        }
        for (int i = 0; i < items.size() && !rest.isEmpty(); i++) {
            if (items.get(i).isEmpty()) {
                int moved = Math.min(rest.getMaxStackSize(), rest.getCount());
                items.set(i, rest.copyWithCount(moved));
                rest.shrink(moved);
            }
        }
        setChanged();
        return rest;
    }

    /** Retire jusqu'à {@code max} graines/plants du coffre pour le fermier. */
    public ItemStack takeSeeds(int max) {
        for (int i = 0; i < items.size(); i++) {
            ItemStack slot = items.get(i);
            if (ColonistEntity.isSeed(slot)) {
                ItemStack out = slot.split(Math.min(max, slot.getCount()));
                setChanged();
                return out;
            }
        }
        return ItemStack.EMPTY;
    }

    // ---------- logique de la colonie ----------

    public Component statusMessage(ServerLevel level) {
        int huts = ColonyData.get(level).hutsOf(worldPosition).size();
        return Component.translatable("msg.colonie.town_hall_status", countColonists(level), maxColonists(huts), huts);
    }

    private int countColonists(Level level) {
        return findColonists(level).size();
    }

    private List<ColonistEntity> findColonists(Level level) {
        AABB box = new AABB(worldPosition).inflate(ColonyData.COLONY_RADIUS + 16, 128, ColonyData.COLONY_RADIUS + 16);
        return level.getEntitiesOfClass(ColonistEntity.class, box, c -> worldPosition.equals(c.getTownHall()) && c.isAlive());
    }

    private static int maxColonists(int huts) {
        return Math.min(MAX_COLONISTS, 2 + huts);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, TownHallBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;
        if (++be.checkTimer < CHECK_INTERVAL) return;
        be.checkTimer = 0;
        be.spawnTimer -= CHECK_INTERVAL;
        if (be.spawnTimer > 0) return;

        int huts = ColonyData.get(sl).hutsOf(pos).size();
        if (be.countColonists(sl) >= maxColonists(huts)) return;

        be.spawnTimer = 400;
        ColonistEntity colonist = Reg.COLONIST.get().create(sl);
        if (colonist == null) return;
        BlockPos spawn = be.findSpawnPos(sl);
        colonist.moveTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, sl.random.nextFloat() * 360f, 0f);
        colonist.setTownHall(pos);
        colonist.initName();
        sl.addFreshEntity(colonist);
    }

    private BlockPos findSpawnPos(ServerLevel level) {
        for (int i = 0; i < 16; i++) {
            int dx = level.random.nextInt(7) - 3;
            int dz = level.random.nextInt(7) - 3;
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos p = worldPosition.offset(dx, dy, dz);
                if (level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                        && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                        && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) {
                    return p;
                }
            }
        }
        return worldPosition.above();
    }
}
