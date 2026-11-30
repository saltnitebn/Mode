package fr.colonie.population;

import fr.colonie.colony.ColonyData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/** Croix du cimetière : les colons morts sont enterrés en rangées autour (une colonie sans cimetière est mal vue). */
public class CemeteryBlock extends HorizontalDirectionalBlock {
    public static final com.mojang.serialization.MapCodec<CemeteryBlock> CODEC = simpleCodec(CemeteryBlock::new);

    public CemeteryBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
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
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        if (level instanceof ServerLevel sl && !state.is(oldState.getBlock())) {
            ColonyData data = ColonyData.get(sl);
            ColonyData.Colony c = data.colony(data.nearestTownHall(pos, ColonyData.maxRadius()));
            if (c != null) {
                c.cemetery = pos.immutable();
                data.markDirty();
            }
        }
        super.onPlace(state, level, pos, oldState, moved);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (level instanceof ServerLevel sl && !state.is(newState.getBlock())) {
            ColonyData data = ColonyData.get(sl);
            for (BlockPos hall : data.townHalls()) {
                ColonyData.Colony c = data.colony(hall);
                if (c != null && pos.equals(c.cemetery)) {
                    c.cemetery = null;
                    data.markDirty();
                }
            }
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl) {
            ColonyData data = ColonyData.get(sl);
            ColonyData.Colony c = data.colony(data.nearestTownHall(pos, ColonyData.maxRadius()));
            player.displayClientMessage(c == null
                    ? Component.translatable("msg.colonie.no_colony")
                    : Component.translatable("msg.colonie.cemetery_info"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
