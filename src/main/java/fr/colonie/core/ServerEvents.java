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
        if (t % 1200 == 600) Perf.time("ColonySimulation", () -> ColonySimulation.run(server));
        if (t % 1200 == 900) Perf.time("TownLife", () -> fr.colonie.colony.TownLife.run(server));
        if (t % 1200 == 1000) Perf.time("Seasons", () -> fr.colonie.colony.Seasons.tick(server));
        if (t % 1200 == 1150) Perf.time("Epidemics", () -> fr.colonie.health.Epidemics.tick(server)); // symptômes chaque minute, contagion chaque jour
        if (t % 1200 == 1100) Perf.time("Politics", () -> fr.colonie.politics.Politics.tick(server)); // relations, traités et guerres entre villes
        if (t % 100 == 55) Perf.time("TownEvents", () -> fr.colonie.world.TownEvents.tick(server));
        if (t % 1200 == 0) Perf.time("PopulationService", () -> fr.colonie.population.PopulationService.tick(server));
        if (t % 100 == 50) Perf.time("GarrisonService", () -> fr.colonie.world.GarrisonService.tick(server.overworld()));
        if (t % 1200 == 300) Perf.time("Justice", () -> fr.colonie.player.Justice.tickFences(server.overworld()));
        if (t % 600 == 450) Perf.time("Breeders", () -> fr.colonie.social.Breeders.tick(server.overworld())); // écuries des éleveurs disparus
        if (t % 20 == 7) {
            Perf.time("Caravans", () -> fr.colonie.world.Caravans.tick(server.overworld()));
            Perf.time("Coaches", () -> fr.colonie.transport.Coaches.tick(server.overworld()));
            Perf.time("Bandits", () -> fr.colonie.world.Bandits.tick(server.overworld()));
            Perf.time("Bounties", () -> fr.colonie.player.Bounties.tick(server.overworld()));
            Perf.time("Contracts", () -> fr.colonie.social.Contracts.tick(server.overworld())); // contrats de la guilde des aventuriers
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        ColonieCommands.register(event.getDispatcher());
    }
}
