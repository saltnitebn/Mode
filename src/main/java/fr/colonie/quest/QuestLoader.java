package fr.colonie.quest;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import fr.colonie.ColonieMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.AddReloadListenerEvent;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Charge les quêtes depuis {@code data/<espace>/colonie_quests/} (rechargeables avec /reload). */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class QuestLoader extends SimpleJsonResourceReloadListener {
    private static Map<ResourceLocation, QuestDef> quests = Collections.emptyMap();

    private QuestLoader() {
        super(new Gson(), "colonie_quests");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, QuestDef> out = new LinkedHashMap<>();
        files.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            try {
                out.put(e.getKey(), QuestDef.parse(e.getKey(), e.getValue().getAsJsonObject()));
            } catch (Exception ex) {
                ColonieMod.LOGGER.error("Quête {} ignorée : {}", e.getKey(), ex.getMessage());
            }
        });
        quests = out;
        ColonieMod.LOGGER.info("{} quêtes chargées", out.size());
    }

    public static Collection<QuestDef> all() {
        return quests.values();
    }

    @Nullable
    public static QuestDef get(ResourceLocation id) {
        return quests.get(id);
    }

    @SubscribeEvent
    public static void onReload(AddReloadListenerEvent event) {
        event.addListener(new QuestLoader());
        event.addListener(new fr.colonie.dungeon.DungeonLoader());
    }
}
