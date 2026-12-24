package fr.colonie.colony.block;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.ToolKind;
import fr.colonie.construction.Guild;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * L'écran d'une table de métier : son rangement (on y dépose des outils, on y prend la production), l'ouvrier et ce
 * qu'il lui manque, la consigne du bûcheron, les plans du bâtisseur. Les boutons passent par
 * {@link #clickMenuButton} : aucun message réseau à part.
 */
public class WorkTableMenu extends AbstractContainerMenu {
    public static final int REPLANT = 0, CLEAR = 1, PLANS = 2, SHEET = 3;
    /** Position des cases dans l'écran (à droite du panneau de l'ouvrier). */
    public static final int SLOTS_X = 128, TABLE_Y = 18, BAG_Y = 140, HOTBAR_Y = 198;

    /** Ce que l'écran affiche à côté des cases, relevé à l'ouverture. */
    public record Info(BlockPos pos, @Nullable JobType job, boolean worker, boolean lord, List<Component> lines) {
        static final Info EMPTY = new Info(BlockPos.ZERO, null, false, false, List.of());

        void write(FriendlyByteBuf buf) {
            buf.writeBlockPos(pos);
            buf.writeVarInt(job == null ? -1 : job.ordinal());
            buf.writeBoolean(worker);
            buf.writeBoolean(lord);
            buf.writeVarInt(lines.size());
            for (Component c : lines) ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.encode(buf, c);
        }

        static Info read(FriendlyByteBuf buf) {
            BlockPos pos = buf.readBlockPos();
            JobType job = JobType.byId(buf.readVarInt());
            boolean worker = buf.readBoolean(), lord = buf.readBoolean();
            List<Component> lines = new ArrayList<>();
            for (int n = buf.readVarInt(); n > 0; n--) lines.add(ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC.decode(buf));
            return new Info(pos, job, worker, lord, lines);
        }
    }

    private final Container table;
    private final ContainerData data;
    private final Info info;

    /** Côté client : les cases se remplissent par la synchronisation habituelle. */
    public WorkTableMenu(int id, Inventory inventory, FriendlyByteBuf buf) {
        this(id, inventory, new SimpleContainer(WorkTableBlockEntity.SIZE), new SimpleContainerData(1), Info.read(buf));
    }

    WorkTableMenu(int id, Inventory inventory, Container table, ContainerData data, Info info) {
        super(Reg.WORK_TABLE_MENU.get(), id);
        this.table = table;
        this.data = data;
        this.info = info;
        table.startOpen(inventory.player);
        for (int i = 0; i < WorkTableBlockEntity.SIZE; i++) {
            addSlot(new Slot(table, i, SLOTS_X + i % 9 * 18, TABLE_Y + i / 9 * 18));
        }
        for (int i = 0; i < 27; i++) addSlot(new Slot(inventory, 9 + i, SLOTS_X + i % 9 * 18, BAG_Y + i / 9 * 18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, SLOTS_X + i * 18, HOTBAR_Y));
        addDataSlots(data);
    }

    public Info info() {
        return info;
    }

    /** Bûcheron : la consigne en cours (vrai : raser). */
    public boolean clearLand() {
        return data.get(0) != 0;
    }

    // ---------- ouverture ----------

    /** Ouvre la table de métier posée ici. */
    public static void open(ServerPlayer p, WorkTableBlockEntity be, JobType job) {
        Info info = describe(p, be, job);
        p.openMenu(new SimpleMenuProvider((id, inv, who) -> new WorkTableMenu(id, inv, be, be.data(), info), be.getDisplayName()),
                info::write);
    }

    private static Info describe(ServerPlayer p, WorkTableBlockEntity be, JobType job) {
        ServerLevel level = p.serverLevel();
        BlockPos pos = be.getBlockPos();
        ColonyData.Colony c = colony(level, pos);
        UUID id = ColonyData.get(level).workerOf(pos);
        NpcRecord r = id == null ? null : NpcRegistry.get(level.getServer()).find(id);
        List<Component> lines = new ArrayList<>();
        if (r == null) {
            lines.add(Component.translatable("msg.colonie.no_worker").withStyle(ChatFormatting.RED));
            return new Info(pos, job, false, canOrder(p, c), lines);
        }
        lines.add(Component.literal(r.fullName()));
        ColonyData.Hut hut = ColonyData.get(level).hut(pos);
        lines.add(Component.translatable("screen.colonie.table.level", r.skills().level(job.skill()), hut == null ? 1 : hut.level)
                .withStyle(ChatFormatting.GRAY));
        if (level.getEntity(r.id()) instanceof ColonistEntity npc) {
            lines.add(npc.brain().describe().copy().withStyle(ChatFormatting.GRAY));
            if (job.tool() != ToolKind.NONE) {
                ItemStack tool = npc.bestToolStack(job.tool());
                lines.add(tool.isEmpty()
                        ? Component.translatable("screen.colonie.table.no_tool").withStyle(ChatFormatting.RED)
                        : Component.translatable("screen.colonie.table.tool", tool.getHoverName()).withStyle(ChatFormatting.GRAY));
            }
        }
        if (job == JobType.BUILDER && c != null && c.project != null) {
            lines.add(c.project.stuck(level.getGameTime())
                    ? Component.translatable("screen.colonie.table.missing", Math.max(1, c.project.missingCount),
                            c.project.missing.getDescription()).withStyle(ChatFormatting.RED)
                    : Component.translatable("screen.colonie.table.site", c.project.type.displayName(c.project.job)).withStyle(ChatFormatting.GRAY));
        }
        return new Info(pos, job, true, canOrder(p, c), lines);
    }

    @Nullable
    private static ColonyData.Colony colony(ServerLevel level, BlockPos pos) {
        ColonyData data = ColonyData.get(level);
        BlockPos hall = data.nearestTownHall(pos, ColonyData.maxRadius());
        return hall == null ? null : data.colony(hall);
    }

    /** Seul le seigneur de la colonie donne la consigne (ou tout le monde, si elle n'a pas de seigneur). */
    private static boolean canOrder(ServerPlayer p, @Nullable ColonyData.Colony c) {
        return c != null && !c.npcOwned && (c.owner == null || c.isLord(p.getUUID()));
    }

    // ---------- boutons ----------

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (!(player instanceof ServerPlayer p) || !(table instanceof WorkTableBlockEntity be) || info.job() == null) return false;
        ServerLevel level = p.serverLevel();
        ColonyData.Colony c = colony(level, be.getBlockPos());
        switch (button) {
            case REPLANT, CLEAR -> {
                if (info.job() != JobType.LUMBERJACK || !canOrder(p, c)) return false;
                be.setClearLand(button == CLEAR);
            }
            case PLANS -> {
                if (info.job() != JobType.BUILDER || c == null) return false;
                p.closeContainer();
                Guild.open(p, c, "plans");
            }
            case SHEET -> {
                p.closeContainer();
                UUID id = ColonyData.get(level).workerOf(be.getBlockPos());
                if (id != null && level.getEntity(id) instanceof ColonistEntity npc) npc.showSheet(p);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    // ---------- objets ----------

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        int size = WorkTableBlockEntity.SIZE;
        boolean moved = index < size ? moveItemStackTo(stack, size, slots.size(), true) : moveItemStackTo(stack, 0, size, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    @Override
    public boolean stillValid(Player player) {
        return table.stillValid(player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        table.stopOpen(player);
    }
}
