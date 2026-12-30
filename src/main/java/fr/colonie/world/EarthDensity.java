package fr.colonie.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/** « colonie:terre » : ce que la carte du monde donne au générateur de terrain du jeu (continents, relief, climats). */
public record EarthDensity(String channel) implements DensityFunction.SimpleFunction {
    public static final MapCodec<EarthDensity> MAP_CODEC = Codec.STRING.fieldOf("canal").xmap(EarthDensity::new, EarthDensity::channel);
    private static final KeyDispatchDataCodec<EarthDensity> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    @Override
    public double compute(FunctionContext at) {
        EarthMap map = EarthMap.get();
        return switch (channel) {
            case "continents" -> map.continents(at.blockX(), at.blockZ());
            case "erosion" -> map.erosion(at.blockX(), at.blockZ());
            case "temperature" -> map.temperature(at.blockZ());
            case "vegetation" -> map.humidity(at.blockZ());
            default -> throw new IllegalStateException("canal inconnu : " + channel);
        };
    }

    @Override
    public double minValue() {
        return -1;
    }

    @Override
    public double maxValue() {
        return 1;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
