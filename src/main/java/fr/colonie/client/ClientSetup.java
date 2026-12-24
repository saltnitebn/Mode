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
        public static void onSetup(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(Reg.WORK_TABLE_MENU.get(), WorkTableScreen::new));
        }

        @SubscribeEvent
        public static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Reg.COLONIST.get(), ColonistRenderer::new);
            event.registerEntityRenderer(Reg.CART_ENTITY.get(), CartRenderer::new);
        }

        @SubscribeEvent
        public static void onLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(CartRenderer.LAYER, CartRenderer::createLayer);
        }

        @SubscribeEvent
        public static void onHudLayers(AddGuiOverlayLayersEvent event) {
            event.getLayeredDraw().add(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "abilities"),
                    (g, delta) -> {
                        Minecraft mc = Minecraft.getInstance();
                        if (mc.options.hideGui || mc.player == null) return;
                        AbilityHud.render(g, delta.getGameTimeDeltaPartialTick(false));
                    });
            event.getLayeredDraw().add(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "tutorial"),
                    (g, delta) -> TutorialHud.render(g));
            event.getLayeredDraw().add(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "status"),
                    (g, delta) -> StatusHud.render(g));
        }

        @SubscribeEvent
        public static void onKeys(RegisterKeyMappingsEvent event) {
            for (KeyMapping k : ColonieKeys.ABILITIES) event.register(k);
            event.register(ColonieKeys.CHARACTER);
            event.register(ColonieKeys.JOURNAL);
            event.register(ColonieKeys.TUTORIAL);
            event.register(ColonieKeys.BAG);
        }
    }

    /** Bus du jeu : interface en jeu, touches à chaque tick. */
    @EventBusSubscriber(modid = ColonieMod.MODID, value = Dist.CLIENT)
    public static final class GameEvents {
        private GameEvents() {}

        /** Infobulles aux couleurs du thème (fond sombre, liseré doré) dans les écrans du mod. */
        @SubscribeEvent
        public static void onTooltipColor(net.minecraftforge.client.event.RenderTooltipEvent.Color event) {
            var screen = net.minecraft.client.Minecraft.getInstance().screen;
            if (!(screen instanceof ColonieScreen) && !(screen instanceof WorkTableScreen)) return;
            event.setBackground(ColonieTheme.alpha(ColonieTheme.DEEP, 0xF0));
            event.setBorderStart(ColonieTheme.OLD_GOLD);
            event.setBorderEnd(ColonieTheme.shade(ColonieTheme.OLD_GOLD, 0.55));
        }

        /** Œil du Sage : la valeur des objets dans leur infobulle. */
        @SubscribeEvent
        public static void onTooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent event) {
            if (event.getEntity() == null || !ClientHooks.profile().hasGift(fr.colonie.player.Gift.SAGE_EYE)) return;
            var stack = event.getItemStack();
            if (stack.isEmpty()) return;
            int unit = fr.colonie.colony.Economy.price(stack);
            event.getToolTip().add(stack.getCount() > 1
                    ? net.minecraft.network.chat.Component.translatable("status.colonie.eye.value_stack", unit, unit * stack.getCount())
                            .withStyle(net.minecraft.ChatFormatting.AQUA)
                    : net.minecraft.network.chat.Component.translatable("status.colonie.eye.value", unit).withStyle(net.minecraft.ChatFormatting.AQUA));
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            ColonieKeys.tick();
        }
    }
}
