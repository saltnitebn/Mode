package fr.colonie.client;

import fr.colonie.ColonieMod;
import fr.colonie.core.Reg;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.AddGuiOverlayLayersEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** Enregistrements et événements côté client. */
public final class ClientSetup {
    private ClientSetup() {}

    /** Bus du mod : rendus, touches. */
    @EventBusSubscriber(modid = ColonieMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent
        public static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Reg.COLONIST.get(), ColonistRenderer::new);
        }

        @SubscribeEvent
        public static void onHudLayers(AddGuiOverlayLayersEvent event) {
            event.getLayeredDraw().add(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "abilities"),
                    (g, delta) -> {
                        Minecraft mc = Minecraft.getInstance();
                        if (mc.options.hideGui || mc.player == null) return;
                        AbilityHud.render(g, delta.getGameTimeDeltaPartialTick(false));
                    });
        }

        @SubscribeEvent
        public static void onKeys(RegisterKeyMappingsEvent event) {
            for (KeyMapping k : ColonieKeys.ABILITIES) event.register(k);
            event.register(ColonieKeys.CHARACTER);
            event.register(ColonieKeys.JOURNAL);
        }
    }

    /** Bus du jeu : interface en jeu, touches à chaque tick. */
    @EventBusSubscriber(modid = ColonieMod.MODID, value = Dist.CLIENT)
    public static final class GameEvents {
        private GameEvents() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            ColonieKeys.tick();
        }
    }
}
