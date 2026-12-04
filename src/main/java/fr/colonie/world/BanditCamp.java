package fr.colonie.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Le camp d'un clan de bandits, dans la forêt : une palissade de pieux, des tentes, un feu de camp au milieu,
 * le coffre du butin, une bannière noire et un crâne sur un pieu à l'entrée.
 */
final class BanditCamp {
    private BanditCamp() {}

    static final int RADIUS = 11;

    /** Construit le camp ; retourne la position du coffre du butin. */
    static BlockPos build(ServerLevel level, BlockPos center, RandomSource r) {
        int R = RADIUS + 2;
        // la hauteur du camp : la médiane du sol sous lui (pas celle du centre, qui peut être une bosse)
        java.util.List<Integer> hs = new java.util.ArrayList<>();
        for (int dx = -R; dx <= R; dx += 2) {
            for (int dz = -R; dz <= R; dz += 2) {
                if (dx * dx + dz * dz <= R * R) hs.add(ground(level, center.getX() + dx, center.getZ() + dz));
            }
        }
        java.util.Collections.sort(hs);
        int g = hs.get(hs.size() / 2);
        BlockPos c = new BlockPos(center.getX(), g, center.getZ());
        int B = R + 7; // bord en pente douce
        for (int dx = -B; dx <= B; dx++) {
            for (int dz = -B; dz <= B; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > B + 0.5) continue;
                int x = c.getX() + dx, z = c.getZ() + dz;
                if (d <= R + 0.5) {
                    // terrain du camp : dégagé et aplani
                    for (int y = g; y <= g + 24; y++) set(level, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
                    for (int y = g - 6; y < g - 1; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (level.getBlockState(p).canBeReplaced()) set(level, p, Blocks.DIRT.defaultBlockState());
                    }
                    int k = r.nextInt(10);
                    Block top = k < 4 ? Blocks.COARSE_DIRT : k < 6 ? Blocks.PODZOL : k < 7 ? Blocks.GRAVEL : Blocks.GRASS_BLOCK;
                    set(level, new BlockPos(x, g - 1, z), top.defaultBlockState());
                    continue;
                }
                // tout autour : un talus, une marche par bloc d'éloignement
                int k = (int) Math.ceil(d - R);
                int h = ground(level, x, z); // premier bloc libre au-dessus du sol
                if (h > g + k) {
                    for (int y = g + k; y <= h + 8; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (!level.getBlockState(p).isAir() && !level.getBlockState(p).is(net.minecraft.tags.BlockTags.LEAVES)) set(level, p, Blocks.AIR.defaultBlockState());
                    }
                    set(level, new BlockPos(x, g + k - 1, z), Blocks.GRASS_BLOCK.defaultBlockState());
                } else if (h < g - k) {
                    for (int y = h; y < g - k - 1; y++) set(level, new BlockPos(x, y, z), Blocks.DIRT.defaultBlockState());
                    set(level, new BlockPos(x, g - k - 1, z), Blocks.GRASS_BLOCK.defaultBlockState());
                }
            }
        }
        // palissade de pieux, deux entrées (est et ouest)
        for (int a = 0; a < 360; a += 3) {
            double rad = Math.toRadians(a);
            int x = (int) Math.round(Math.cos(rad) * RADIUS), z = (int) Math.round(Math.sin(rad) * RADIUS);
            if (Math.abs(z) <= 1) continue; // les entrées
            BlockPos base = c.offset(x, 0, z);
            if (!level.getBlockState(base).isAir()) continue;
            int h = 3 + (Math.floorMod(x * 7 + z * 13, 3) == 0 ? 1 : 0);
            for (int y = 0; y < h; y++) set(level, base.above(y), Blocks.SPRUCE_LOG.defaultBlockState());
            set(level, base.above(h), Blocks.SPRUCE_FENCE.defaultBlockState());
        }
        // lanternes et crâne aux entrées
        for (int side : new int[]{-1, 1}) {
            for (int zz : new int[]{-2, 2}) {
                BlockPos post = c.offset(side * RADIUS, 0, zz);
                set(level, post, Blocks.SPRUCE_LOG.defaultBlockState());
                set(level, post.above(), Blocks.SPRUCE_LOG.defaultBlockState());
                set(level, post.above(2), Blocks.SPRUCE_FENCE.defaultBlockState());
                set(level, post.above(3), zz < 0 ? Blocks.LANTERN.defaultBlockState()
                        : Blocks.SKELETON_SKULL.defaultBlockState().setValue(SkullBlock.ROTATION, side > 0 ? 4 : 12));
            }
        }
        // feu de camp et bancs de rondins
        set(level, c, Blocks.CAMPFIRE.defaultBlockState());
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos b = c.relative(d, 3);
            Direction.Axis axis = d.getClockWise().getAxis();
            set(level, b, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis));
        }
        // tentes : deux au nord, deux au sud, ouvertes vers le feu
        Block[] wools = {Blocks.BROWN_WOOL, Blocks.GRAY_WOOL, Blocks.BLACK_WOOL, Blocks.GREEN_WOOL, Blocks.LIGHT_GRAY_WOOL};
        for (int tx : new int[]{-5, 5}) {
            for (int dir : new int[]{-1, 1}) {
                BlockState w = wools[r.nextInt(wools.length)].defaultBlockState();
                for (int k = 0; k < 4; k++) {
                    int z = dir * (5 + k);
                    for (int y = 0; y <= 1; y++) {
                        set(level, c.offset(tx - 1, y, z), w);
                        set(level, c.offset(tx + 1, y, z), w);
                    }
                    set(level, c.offset(tx, 2, z), w);
                    if (k == 3) {
                        set(level, c.offset(tx, 0, z), w);
                        set(level, c.offset(tx, 1, z), w);
                    }
                }
                set(level, c.offset(tx, 0, dir * 7), Blocks.HAY_BLOCK.defaultBlockState());
            }
        }
        // bannière noire du clan
        BlockPos pole = c.offset(-2, 0, -2);
        set(level, pole, Blocks.SPRUCE_FENCE.defaultBlockState());
        set(level, pole.above(), Blocks.SPRUCE_FENCE.defaultBlockState());
        set(level, pole.above(2), Blocks.BLACK_BANNER.defaultBlockState());
        // réserves
        set(level, c.offset(-3, 0, 1), Blocks.BARREL.defaultBlockState());
        set(level, c.offset(-3, 0, 2), Blocks.BARREL.defaultBlockState());
        set(level, c.offset(3, 0, -2), Blocks.HAY_BLOCK.defaultBlockState());
        set(level, c.offset(-1, 0, 4), Blocks.GRINDSTONE.defaultBlockState()
                .setValue(BlockStateProperties.ATTACH_FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
        // le coffre du butin
        BlockPos chest = c.offset(2, 0, 2);
        set(level, chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
        if (level.getBlockEntity(chest) instanceof Container box) {
            box.setItem(0, new ItemStack(Items.BREAD, 3 + r.nextInt(6)));
            box.setItem(1, new ItemStack(Items.ARROW, 4 + r.nextInt(12)));
            box.setItem(2, new ItemStack(Items.LEATHER, 2 + r.nextInt(5)));
            if (r.nextBoolean()) box.setItem(3, new ItemStack(Items.IRON_INGOT, 1 + r.nextInt(4)));
        }
        // un panneau planté de travers : avertissement
        BlockPos sign = c.offset(RADIUS + 3, 0, 3);
        int sg = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sign.getX(), sign.getZ());
        BlockPos sp = new BlockPos(sign.getX(), sg, sign.getZ());
        if (level.getBlockState(sp).isAir()) {
            set(level, sp, Blocks.SPRUCE_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 4));
            if (level.getBlockEntity(sp) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sb) {
                var text = sb.getFrontText()
                        .setMessage(0, net.minecraft.network.chat.Component.literal("Passe ton"))
                        .setMessage(1, net.minecraft.network.chat.Component.literal("chemin,"))
                        .setMessage(2, net.minecraft.network.chat.Component.literal("voyageur."));
                sb.setText(text, true);
            }
        }
        return chest;
    }

    /** Ajoute des émeraudes au coffre du butin (s'il est là). */
    static void stash(ServerLevel level, BlockPos chest, int emeralds) {
        if (emeralds <= 0 || !level.isLoaded(chest) || !(level.getBlockEntity(chest) instanceof Container box)) return;
        ItemStack add = new ItemStack(Items.EMERALD, Math.min(64, emeralds));
        for (int i = 0; i < box.getContainerSize() && !add.isEmpty(); i++) {
            ItemStack s = box.getItem(i);
            if (s.isEmpty()) {
                box.setItem(i, add);
                return;
            }
            if (s.is(Items.EMERALD) && s.getCount() < 64) {
                int k = Math.min(64 - s.getCount(), add.getCount());
                s.grow(k);
                add.shrink(k);
            }
        }
        box.setChanged();
    }

    private static int ground(ServerLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    private static void set(ServerLevel level, BlockPos p, BlockState s) {
        level.setBlock(p, s, Block.UPDATE_CLIENTS);
    }
}
