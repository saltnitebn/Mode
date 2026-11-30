package fr.colonie;

import fr.colonie.entity.ColonistEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;

@Mod(ColonieMod.MODID)
public class ColonieMod {
    public static final String MODID = "colonie";

    public ColonieMod(IEventBus modBus) {
        Reg.BLOCKS.register(modBus);
        Reg.ITEMS.register(modBus);
        Reg.BLOCK_ENTITIES.register(modBus);
        Reg.ENTITIES.register(modBus);
        Reg.TABS.register(modBus);
        modBus.addListener(ColonieMod::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(Reg.COLONIST.get(), ColonistEntity.createAttributes().build());
    }
}
