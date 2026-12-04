package fr.colonie.world;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/** Sonde le relief prévu par le générateur, sans générer les chunks (pour planifier les lieux). */
public final class Terrain {
    private final ServerLevel level;
    private final ChunkGenerator gen;
    private final RandomState rs;

    public Terrain(ServerLevel level) {
        this.level = level;
        this.gen = level.getChunkSource().getGenerator();
        this.rs = level.getChunkSource().randomState();
    }

    /** Hauteur du premier bloc libre au-dessus du sol (ou de l'eau). */
    public int surface(int x, int z) {
        return gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, rs);
    }

    public int seaLevel() {
        return gen.getSeaLevel();
    }

    /** Vrai s'il y a de l'eau en surface. */
    public boolean water(int x, int z) {
        return water(x, z, surface(x, z));
    }

    /** Pareil, quand la hauteur de surface est déjà connue. */
    public boolean water(int x, int z, int s) {
        int floor = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, rs);
        return s > floor || isWetBiome(biome(x, s, z));
    }

    public Holder<Biome> biome(int x, int y, int z) {
        return level.getUncachedNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
    }

    public static boolean isWetBiome(Holder<Biome> b) {
        return b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_DEEP_OCEAN) || b.is(BiomeTags.IS_RIVER);
    }
}
