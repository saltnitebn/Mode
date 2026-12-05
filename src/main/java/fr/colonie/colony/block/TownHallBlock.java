package fr.colonie.colony.block;

import com.mojang.serialization.MapCodec;
import fr.colonie.core.Reg;
import fr.colonie.colony.ColonyData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/** Le cœur de la colonie : stocke les ressources et fait apparaître les colons. */
public class TownHallBlock extends BaseEntityBlock {
    public static final MapCodec<TownHallBlock> CODEC = simpleCodec(TownHallBlock::new);
    public static final DirectionProperty FACING = net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING;

    public TownHallBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TownHallBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Reg.TOWN_HALL_BE.get(), TownHallBlockEntity::serverTick);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (level instanceof ServerLevel sl && !state.is(oldState.getBlock())) {
            ColonyData.get(sl).addTownHall(pos, null);
        }
        super.onPlace(state, level, pos, oldState, movedByPiston);
    }

    /** Celui qui pose l'hôtel de ville devient le seigneur de la colonie. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable net.minecraft.world.entity.LivingEntity placer,
                            net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof net.minecraft.world.entity.player.Player p) {
            ColonyData.get(sl).addTownHall(pos, p.getUUID());
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof ServerLevel sl) {
                ColonyData.get(sl).removeTownHall(pos);
            }
            if (level.getBlockEntity(pos) instanceof Container container) {
                Containers.dropContents(level, pos, container);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof TownHallBlockEntity be) {
            ServerLevel sl = (ServerLevel) level;
            ColonyData.Colony c = ColonyData.get(sl).colony(pos);
            if (c != null && c.npcOwned && !(player.isCreative() && player.hasPermissions(2))) {
                player.displayClientMessage(Component.translatable("msg.colonie.npc_hall", ColonyData.displayName(c),
                        c.reputationOf(player.getUUID())), true);
                return InteractionResult.SUCCESS;
            }
            // camp : accroupi + clic = fonder la colonie
            if (c != null && !c.founded && player.isShiftKeyDown() && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                fr.colonie.colony.Founding.tryFound(sl, c, sp);
                return InteractionResult.SUCCESS;
            }
            // Maj + clic : le tableau des requêtes des habitants (Guilde des bâtisseurs)
            if (c != null && c.founded && player.isShiftKeyDown() && c.isLord(player.getUUID())
                    && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                fr.colonie.construction.Guild.open(sp, c, "requests");
                return InteractionResult.SUCCESS;
            }
            player.openMenu(be);
            player.displayClientMessage(be.statusMessage(sl), true);
            if (c != null && !c.founded) {
                player.sendSystemMessage(Component.translatable("msg.colonie.camp_hint"));
                player.sendSystemMessage(fr.colonie.colony.Founding.progress(sl, c).describe());
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

}
