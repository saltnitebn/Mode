package fr.colonie;

import fr.colonie.core.ColonieConfig;
import fr.colonie.core.Reg;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.player.PlayerData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;

/**
 * Point d'entrée du mod. Organisation par modules : voir {@code docs/CONCEPTION.md}.
 */
@Mod(ColonieMod.MODID)
public class ColonieMod {
    public static final String MODID = "colonie";
    public static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    public ColonieMod(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, ColonieConfig.SPEC);
        Reg.BLOCKS.register(modBus);
        Reg.ITEMS.register(modBus);
        Reg.BLOCK_ENTITIES.register(modBus);
        Reg.ENTITIES.register(modBus);
        Reg.TABS.register(modBus);
        PlayerData.ATTACHMENTS.register(modBus);
        modBus.addListener(ColonieMod::onAttributes);
        modBus.addListener(ColonieNetwork::register);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(Reg.COLONIST.get(), ColonistEntity.createAttributes().build());
    }
}
