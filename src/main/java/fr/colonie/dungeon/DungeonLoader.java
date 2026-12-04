package fr.colonie.dungeon;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import fr.colonie.ColonieMod;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Charge les modèles de donjons depuis {@code data/<espace>/colonie_dungeons/}. */
public final class DungeonLoader extends SimpleJsonResourceReloadListener {
    private static Map<ResourceLocation, DungeonDef> dungeons = Collections.emptyMap();

    public DungeonLoader() {
        super(new Gson(), "colonie_dungeons");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, DungeonDef> out = new LinkedHashMap<>();
        files.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            try {
                out.put(e.getKey(), DungeonDef.parse(e.getKey(), e.getValue().getAsJsonObject()));
            } catch (Exception ex) {
                ColonieMod.LOGGER.error("Donjon {} ignoré : {}", e.getKey(), ex.getMessage());
            }
        });
        dungeons = out;
        ColonieMod.LOGGER.info("{} donjons chargés", out.size());
    }

    public static Collection<DungeonDef> all() {
        return dungeons.values();
    }

    @Nullable
    public static DungeonDef get(@Nullable ResourceLocation id) {
        return id == null ? null : dungeons.get(id);
    }

    public static Component name(@Nullable ResourceLocation id) {
        DungeonDef d = get(id);
        return Component.literal(d != null ? d.name() : String.valueOf(id));
    }
}
