package fr.colonie.build;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Les matériaux d'un lieu, choisis selon le biome : bois des murs et du toit, pierre, chemins.
 */
public record Palette(String wood, String roofWood, Block wallLower, Block foundation, Block path, Block pathAlt,
                      Block stone, Block stoneStairsBlock, boolean snowy, boolean desert) {

    public static Palette forBiome(Holder<Biome> biome, boolean city) {
        String wood = "oak";
        String roof = "spruce";
        boolean snowy = biome.value().coldEnoughToSnow(net.minecraft.core.BlockPos.ZERO.atY(80));
        boolean desert = biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS);
        if (biome.is(BiomeTags.IS_TAIGA) || snowy) {
            wood = "spruce";
            roof = "dark_oak";
        } else if (biome.is(Biomes.BIRCH_FOREST) || biome.is(Biomes.OLD_GROWTH_BIRCH_FOREST)) {
            wood = "birch";
            roof = "spruce";
        } else if (biome.is(Biomes.DARK_FOREST)) {
            wood = "dark_oak";
            roof = "spruce";
        } else if (biome.is(BiomeTags.IS_SAVANNA)) {
            wood = "acacia";
            roof = "acacia";
        } else if (biome.is(BiomeTags.IS_JUNGLE)) {
            wood = "jungle";
            roof = "jungle";
        } else if (biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)) {
            wood = "mangrove";
            roof = "spruce";
        } else if (desert) {
            wood = "oak";
            roof = "spruce";
        }
        Block lower = desert ? Blocks.SMOOTH_SANDSTONE : city ? Blocks.STONE_BRICKS : Blocks.COBBLESTONE;
        Block foundation = desert ? Blocks.SANDSTONE : Blocks.COBBLESTONE;
        Block path = desert ? Blocks.SMOOTH_SANDSTONE : city ? Blocks.COBBLESTONE : Blocks.DIRT_PATH;
        Block pathAlt = desert ? Blocks.SANDSTONE : city ? Blocks.STONE_BRICKS : Blocks.GRAVEL;
        Block stone = desert ? Blocks.CUT_SANDSTONE : Blocks.STONE_BRICKS;
        Block stoneStairs = desert ? Blocks.SANDSTONE_STAIRS : Blocks.STONE_BRICK_STAIRS;
        return new Palette(wood, roof, lower, foundation, path, pathAlt, stone, stoneStairs, snowy, desert);
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(id));
    }

    public BlockState log() {
        return block(wood + (wood.equals("crimson") ? "_stem" : "_log")).defaultBlockState();
    }

    public BlockState planks() {
        return block(wood + "_planks").defaultBlockState();
    }

    public BlockState wall() {
        return desert ? Blocks.SANDSTONE.defaultBlockState() : planks();
    }

    public BlockState roofStairs() {
        return block(roofWood + "_stairs").defaultBlockState();
    }

    public BlockState roofSlab() {
        return block(roofWood + "_slab").defaultBlockState();
    }

    public BlockState roofPlanks() {
        return block(roofWood + "_planks").defaultBlockState();
    }

    public BlockState stairs() {
        return block(wood + "_stairs").defaultBlockState();
    }

    public BlockState slab() {
        return block(wood + "_slab").defaultBlockState();
    }

    public BlockState fence() {
        return block(wood + "_fence").defaultBlockState();
    }

    public BlockState fenceGate() {
        return block(wood + "_fence_gate").defaultBlockState();
    }

    public Block door() {
        return block(wood + "_door");
    }

    public BlockState trapdoor() {
        return block(wood + "_trapdoor").defaultBlockState();
    }

    public BlockState floor() {
        return planks();
    }
}
