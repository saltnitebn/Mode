package fr.colonie.world;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Les biomes de « La Terre » : ceux du jeu selon la latitude, sauf dans les pays bâtis, qui ont chacun leur climat
 * (pays.json). Mers, rivières et grottes restent celles du jeu.
 */
public final class EarthBiomes extends BiomeSource {
    public static final MapCodec<EarthBiomes> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("base").forGetter(b -> b.base),
            RegistryOps.retrieveGetter(Registries.BIOME)).apply(i, EarthBiomes::new));

    private record Palette(List<Holder<Biome>> land, Holder<Biome> mountain, Holder<Biome> coast) {}

    private final BiomeSource base;
    private final Map<String, Palette> palettes = new HashMap<>();

    private EarthBiomes(BiomeSource base, HolderGetter<Biome> biomes) {
        this.base = base;
        for (EarthMap.Country c : EarthMap.get().countries) {
            List<Holder<Biome>> land = c.biomes().stream().map(b -> biome(biomes, b)).toList();
            palettes.put(c.id(), new Palette(land, c.mountain() == null ? null : biome(biomes, c.mountain()), c.coast() == null ? null : biome(biomes, c.coast())));
        }
    }

    private static Holder<Biome> biome(HolderGetter<Biome> biomes, String id) {
        return biomes.getOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(id)));
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(base.possibleBiomes().stream(), palettes.values().stream().flatMap(p ->
                Stream.concat(p.land.stream(), Stream.of(p.mountain, p.coast).filter(java.util.Objects::nonNull)))).distinct();
    }

    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
        Holder<Biome> b = base.getNoiseBiome(x, y, z, sampler);
        if (b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_RIVER) || b.is(Biomes.LUSH_CAVES) || b.is(Biomes.DRIPSTONE_CAVES) || b.is(Biomes.DEEP_DARK)) return b;
        EarthMap.Country c = EarthMap.get().at(QuartPos.toBlock(x), QuartPos.toBlock(z));
        if (c == null) return b;
        Palette p = palettes.get(c.id());
        if (b.is(BiomeTags.IS_BEACH) || b.is(Biomes.STONY_SHORE)) return p.coast != null ? p.coast : b;
        if (p.mountain != null && (b.is(BiomeTags.IS_MOUNTAIN) || b.is(Biomes.MEADOW) || b.is(Biomes.GROVE) || b.is(Biomes.SNOWY_SLOPES))) return p.mountain;
        // les biomes du pays, du plus sec au plus humide
        double v = Climate.unquantizeCoord(sampler.sample(x, y, z).humidity()) - EarthMap.get().humidity(QuartPos.toBlock(z));
        int n = p.land.size();
        return p.land.get(Mth.clamp((int) Math.floor((v / 0.5 + 0.5) * n), 0, n - 1));
    }
}
