package fr.colonie.colony.block;

import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * La table de métier : le bloc de l'atelier est à la fois l'établi de l'ouvrier et son rangement (outils, matières,
 * production). Il n'a plus besoin de coffre à côté. Celle du bûcheron retient aussi la consigne : raser ou replanter.
 */
public class WorkTableBlockEntity extends BaseContainerBlockEntity {
    /** Six rangées : de quoi reprendre tout l'ancien coffre de l'ouvrier et sa production. */
    public static final int SIZE = 54;

    private NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
    private boolean clearLand;

    /** La consigne du bûcheron, tenue à jour dans l'écran ouvert. */
    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return clearLand ? 1 : 0;
        }

        @Override
        public void set(int index, int value) {
            setClearLand(value != 0);
        }

        @Override
        public int getCount() {
            return 1;
        }
    };

    public WorkTableBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.WORK_TABLE_BE.get(), pos, state);
    }

    /** Bûcheron : vrai s'il doit raser le terrain sans rien replanter. */
    public boolean clearLand() {
        return clearLand;
    }

    public void setClearLand(boolean clear) {
        if (clearLand == clear) return;
        clearLand = clear;
        setChanged();
    }

    ContainerData data() {
        return data;
    }

    // ---------- conteneur ----------

    @Override
    protected Component getDefaultName() {
        return getBlockState().getBlock().getName();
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
        return new WorkTableMenu(id, inventory, this, data, WorkTableMenu.Info.EMPTY);
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        tag.putBoolean("ClearLand", clearLand);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
        clearLand = tag.getBoolean("ClearLand");
    }
}
