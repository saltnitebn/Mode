package fr.colonie.colony.block;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import fr.colonie.colony.JobType;
import fr.colonie.colony.ColonyData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;
import java.util.UUID;

/** Hutte d'un métier. Un colon sans emploi la rejoint et y travaille. */
public class HutBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<HutBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            propertiesCodec(),
            JobType.CODEC.fieldOf("job").forGetter(HutBlock::job)
    ).apply(i, HutBlock::new));

    private final JobType job;

    public HutBlock(Properties properties, JobType job) {
        super(properties);
        this.job = job;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public JobType job() {
        return job;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (level instanceof ServerLevel sl && !state.is(oldState.getBlock())) {
            ColonyData.get(sl).addHut(pos, job);
        }
        super.onPlace(state, level, pos, oldState, movedByPiston);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level instanceof ServerLevel sl && !state.is(newState.getBlock())) {
            ColonyData.get(sl).removeHut(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof Player player) {
            BlockPos hall = ColonyData.get(sl).nearestTownHall(pos, ColonyData.maxRadius());
            if (hall == null) {
                player.displayClientMessage(Component.translatable("msg.colonie.no_town_hall", ColonyData.radius()), true);
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl) {
            // la hutte du bâtisseur : la Table des plans de la Guilde des bâtisseurs
            if (job == JobType.BUILDER && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                BlockPos hall = ColonyData.get(sl).nearestTownHall(pos, ColonyData.maxRadius());
                ColonyData.Colony c = hall == null ? null : ColonyData.get(sl).colony(hall);
                if (c != null) {
                    fr.colonie.construction.Guild.open(sp, c, "plans");
                    return InteractionResult.SUCCESS;
                }
            }
            UUID workerId = ColonyData.get(sl).workerOf(pos);
            Entity worker = workerId == null ? null : sl.getEntity(workerId);
            Component who = worker != null && worker.isAlive()
                    ? worker.getDisplayName()
                    : Component.translatable("msg.colonie.no_worker");
            ColonyData.Hut h = ColonyData.get(sl).hut(pos);
            player.displayClientMessage(Component.translatable("msg.colonie.hut_info_level", job.displayName(), who, h == null ? 1 : h.level), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
