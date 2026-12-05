package fr.colonie.core;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonySimulation;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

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
        if (t % 1200 == 900) fr.colonie.colony.TownLife.run(server);
        if (t % 1200 == 1000) fr.colonie.colony.Seasons.tick(server);
        if (t % 1200 == 1150) fr.colonie.health.Epidemics.tick(server); // symptômes chaque minute, contagion chaque jour
        if (t % 1200 == 1100) fr.colonie.politics.Politics.tick(server); // relations, traités et guerres entre villes
        if (t % 100 == 55) fr.colonie.world.TownEvents.tick(server);
        if (t % 1200 == 0) fr.colonie.population.PopulationService.tick(server);
        if (t % 100 == 50) fr.colonie.world.GarrisonService.tick(server.overworld());
        if (t % 1200 == 300) fr.colonie.player.Justice.tickFences(server.overworld());
        if (t % 600 == 450) fr.colonie.social.Breeders.tick(server.overworld()); // écuries des éleveurs disparus
        if (t % 20 == 7) {
            fr.colonie.world.Caravans.tick(server.overworld());
            fr.colonie.transport.Coaches.tick(server.overworld());
            fr.colonie.world.Bandits.tick(server.overworld());
            fr.colonie.player.Bounties.tick(server.overworld());
            fr.colonie.social.Contracts.tick(server.overworld()); // contrats de la guilde des aventuriers
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        ColonieCommands.register(event.getDispatcher());
    }
}
