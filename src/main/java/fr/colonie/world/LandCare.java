package fr.colonie.world;

import fr.colonie.ColonieMod;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Le ménage des chantiers du monde (lieux et routes) : pas d'objets semés par terre, pas d'eau qui s'échappe d'un
 * bassin entaillé, pas de feuillages ni de troncs suspendus après le terrassement.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
final class LandCare {
    private LandCare() {}

    /** Vrai pendant qu'un chantier du monde pose des blocs (fil du serveur seulement). */
    private static boolean working;

    /** Exécute une étape de chantier ; les plantes et torches qu'elle arrache ne laissent rien par terre. */
    static boolean quietly(java.util.function.BooleanSupplier step) {
        boolean before = working;
        working = true;
        try {
            return step.getAsBoolean();
        } finally {
            working = before;
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (working && !event.getLevel().isClientSide() && !event.loadedFromDisk() && event.getEntity() instanceof ItemEntity) event.setCanceled(true);
    }

    interface Column {
        boolean test(int x, int z);
    }

    // ---------------------------------------------------------------- eau

    /**
     * Referme les bassins entaillés : une source (eau ou lave) au contact du vide devient un talus, l'eau qui avait
     * déjà coulé disparaît. {@code skip} : colonnes bâties (puits, fontaines, champs irrigués), laissées telles quelles.
     */
    static void dry(ServerLevel level, int x0, int z0, int x1, int z1, Column skip) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), q = new BlockPos.MutableBlockPos();
        java.util.Set<BlockPos> banks = new java.util.LinkedHashSet<>(), flows = new java.util.LinkedHashSet<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!level.hasChunk(x >> 4, z >> 4) || skip.test(x, z)) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                for (int y = top; y > top - 12; y--) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (!(s.getBlock() instanceof LiquidBlock)) continue;
                    if (!s.getFluidState().isSource()) {
                        flows.add(p.immutable());
                        continue;
                    }
                    for (Direction d : Direction.values()) {
                        if (d == Direction.UP) continue;
                        q.setWithOffset(p, d);
                        if (!level.hasChunk(q.getX() >> 4, q.getZ() >> 4)) continue;
                        BlockState n = level.getBlockState(q);
                        boolean open = n.getFluidState().isEmpty() ? n.isAir() || n.canBeReplaced() : !n.getFluidState().isSource();
                        if (open) {
                            banks.add(p.immutable());
                            break;
                        }
                    }
                }
            }
        }
        for (BlockPos f : flows) level.setBlock(f, Blocks.AIR.defaultBlockState(), 2);
        for (BlockPos b : banks) {
            boolean lava = level.getFluidState(b).is(FluidTags.LAVA);
            boolean covered = level.getBlockState(b.above()).isSolid() || banks.contains(b.above());
            level.setBlock(b, (lava ? Blocks.STONE : covered ? Blocks.DIRT : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
        }
    }

    // ---------------------------------------------------------------- arbres coupés

    /** Enlève les morceaux d'arbres qui ne tiennent plus à rien (troncs suspendus, feuilles loin de tout tronc). */
    static void clearFloating(ServerLevel level, int x0, int z0, int x1, int z1) {
        int m = 7; // une feuille vit à six blocs d'un tronc au plus
        LongOpenHashSet logs = new LongOpenHashSet(), leaves = new LongOpenHashSet();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = x0 - m; x <= x1 + m; x++) {
            for (int z = z0 - m; z <= z1 + m; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                for (int y = top; y > top - 48; y--) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (s.isAir()) continue;
                    if (s.is(BlockTags.LOGS)) logs.add(p.asLong());
                    else if (s.is(BlockTags.LEAVES)) {
                        if (!s.hasProperty(LeavesBlock.PERSISTENT) || !s.getValue(LeavesBlock.PERSISTENT)) leaves.add(p.asLong());
                    } else if (s.isSolid()) break;
                }
            }
        }
        if (logs.isEmpty() && leaves.isEmpty()) return;
        // un groupe de troncs qui ne touche aucun autre bloc solide flotte
        LongOpenHashSet seen = new LongOpenHashSet(), dead = new LongOpenHashSet();
        for (long start : logs) {
            if (!seen.add(start)) continue;
            LongArrayList group = new LongArrayList();
            group.add(start);
            boolean held = false;
            for (int i = 0; i < group.size(); i++) {
                long c = group.getLong(i);
                int cx = BlockPos.getX(c), cy = BlockPos.getY(c), cz = BlockPos.getZ(c);
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    long k = BlockPos.asLong(cx + dx, cy + dy, cz + dz);
                    if (logs.contains(k)) {
                        if (seen.add(k)) group.add(k);
                    } else if (!held && Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1) {
                        int nx = cx + dx, nz = cz + dz;
                        if (nx < x0 - m || nx > x1 + m || nz < z0 - m || nz > z1 + m || !level.hasChunk(nx >> 4, nz >> 4)) held = true;
                        else {
                            BlockState n = level.getBlockState(p.set(nx, cy + dy, nz));
                            held = !n.is(BlockTags.LEAVES) && !n.canBeReplaced() && !n.isAir() && n.isSolid();
                        }
                    }
                }
            }
            if (!held) dead.addAll(group);
        }
        // les feuilles tenues par un tronc debout, de proche en proche
        LongOpenHashSet alive = new LongOpenHashSet();
        LongArrayList front = new LongArrayList();
        for (long l : logs) if (!dead.contains(l)) front.add(l);
        for (int step = 0; step < 6; step++) {
            LongArrayList next = new LongArrayList();
            for (int i = 0; i < front.size(); i++) {
                for (Direction d : Direction.values()) {
                    long k = BlockPos.offset(front.getLong(i), d);
                    if (leaves.contains(k) && alive.add(k)) next.add(k);
                }
            }
            front = next;
        }
        for (long l : dead) remove(level, l, x0, z0, x1, z1);
        for (long l : leaves) if (!alive.contains(l)) remove(level, l, x0, z0, x1, z1);
    }

    private static void remove(ServerLevel level, long at, int x0, int z0, int x1, int z1) {
        BlockPos p = BlockPos.of(at);
        if (p.getX() < x0 || p.getX() > x1 || p.getZ() < z0 || p.getZ() > z1) return;
        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
    }
}
