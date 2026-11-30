package fr.colonie.core;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonySimulation;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Événements côté serveur (bus du jeu). */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class ServerEvents {
    private ServerEvents() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ColonieCalendar.get(server).tick(server.overworld());
        long t = server.overworld().getGameTime();
        if (t % 1200 == 600) ColonySimulation.run(server);
        if (t % 1200 == 0) fr.colonie.population.PopulationService.tick(server);
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        ColonieCommands.register(event.getDispatcher());
    }
}
