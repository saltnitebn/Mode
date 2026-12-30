package fr.colonie;

import fr.colonie.core.ColonieConfig;
import fr.colonie.core.Reg;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.npc.ColonistEntity;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Point d'entrée du mod (Forge). Organisation par modules : voir {@code docs/CONCEPTION.md}.
 */
@Mod(ColonieMod.MODID)
public class ColonieMod {
    public static final String MODID = "colonie";
    public static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    public ColonieMod(FMLJavaModLoadingContext context) {
        IEventBus modBus = context.getModEventBus();
        context.registerConfig(ModConfig.Type.SERVER, ColonieConfig.SPEC);
        Reg.BLOCKS.register(modBus);
        Reg.ITEMS.register(modBus);
        Reg.BLOCK_ENTITIES.register(modBus);
        Reg.MENUS.register(modBus);
        Reg.ENTITIES.register(modBus);
        Reg.TABS.register(modBus);
        Reg.DENSITY.register(modBus);
        Reg.BIOME_SOURCES.register(modBus);
        modBus.addListener(ColonieMod::onAttributes);
        modBus.addListener(ColonieMod::onCommonSetup);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(Reg.COLONIST.get(), ColonistEntity.createAttributes().build());
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(ColonieNetwork::register);
    }
}
