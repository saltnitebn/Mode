package fr.colonie.colony.block;

import com.mojang.serialization.MapCodec;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRole;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.Comparator;

/**
 * Un meuble des guildes en 3D (modèles : tools/gen_block_models.py), tourné vers {@code FACING}. Deux d'entre eux
 * servent : le tableau des contrats et la sonnette de l'accueil appellent le maître de la guilde, dont la fiche
 * (contrats, primes, examen de rang, échanges) s'ouvre sans avoir à lui courir après.
 */
public class GuildDecorBlock extends HorizontalDirectionalBlock {
    /** Ce que fait un clic. */
    public enum Use { NONE, CONTRACTS, BELL }

    /** Portée de l'appel : la grande salle. Les actions de la fiche d'un maître marchent à cette distance. */
    public static final double CALL_RANGE = 26;

    private final Use use;
    private final VoxelShape[] shapes = new VoxelShape[4];

    /** {@code box} : l'encombrement (x0, y0, z0, x1, y1, z1, en seizièmes) quand le meuble regarde le nord. */
    public GuildDecorBlock(Properties properties, Use use, double... box) {
        super(properties);
        this.use = use;
        double a = box[0], b = box[2], c = box[3], d = box[5];
        for (Direction f : Direction.Plane.HORIZONTAL) {
            shapes[f.get2DDataValue()] = switch (f) {
                case EAST -> Block.box(16 - d, box[1], a, 16 - b, box[4], c);
                case SOUTH -> Block.box(16 - c, box[1], 16 - d, 16 - a, box[4], 16 - b);
                case WEST -> Block.box(b, box[1], 16 - c, d, box[4], 16 - a);
                default -> Block.box(a, box[1], b, c, box[4], d);
            };
        }
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(p -> new GuildDecorBlock(p, use, 0, 0, 0, 16, 16, 16));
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
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return shapes[state.getValue(FACING).get2DDataValue()];
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (use == Use.NONE) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp) call(sp, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private void call(ServerPlayer p, BlockPos pos) {
        p.serverLevel().playSound(null, pos, use == Use.BELL ? SoundEvents.NOTE_BLOCK_BELL.value() : SoundEvents.BOOK_PAGE_TURN,
                SoundSource.BLOCKS, 1f, use == Use.BELL ? 1.6f : 1f);
        if (use == Use.BELL && fr.colonie.social.Bank.ring(p, pos)) return;
        ColonistEntity master = p.serverLevel().getEntitiesOfClass(ColonistEntity.class, new AABB(pos).inflate(CALL_RANGE - 6, 12, CALL_RANGE - 6),
                        e -> e.isAlive() && (e.record().role() == NpcRole.ADVENTURER_MASTER
                                || use == Use.BELL && e.record().role() == NpcRole.MERCHANT_MASTER))
                .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5))).orElse(null);
        if (master == null) {
            p.displayClientMessage(Component.translatable("msg.colonie.guild_nobody").withStyle(ChatFormatting.YELLOW), true);
        } else if (fr.colonie.social.Reputation.greet(p, master.record())) {
            master.showSheet(p);
        }
    }

    /** Un maître de guilde s'entend de toute sa salle ; les autres, à dix blocs. */
    public static double talkRange(ColonistEntity npc) {
        NpcRole r = npc.record().role();
        return r == NpcRole.ADVENTURER_MASTER || r == NpcRole.MERCHANT_MASTER ? CALL_RANGE : 10;
    }
}
