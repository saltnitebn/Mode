package fr.colonie.player;

import fr.colonie.ColonieMod;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Profil RPG de chaque joueur. Côté serveur, il est gardé en mémoire (par joueur) et recopié dans les données
 * persistantes du joueur (sauvegardées avec lui) à chaque changement, à la déconnexion et à l'arrêt.
 * Côté client, chaque joueur a une copie locale (celle du joueur lui-même est tenue à jour par le serveur).
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class PlayerData {
    private PlayerData() {}

    private static final String KEY = "colonie_profile";
    private static final Map<UUID, PlayerProfile> SERVER = new HashMap<>();
    private static final Map<UUID, PlayerProfile> CLIENT = new HashMap<>();

    /** Ce joueur a-t-il une réputation de brigand (petit ou grand) ? Les clans de bandits le laissent en paix. */
    public static boolean isBrigand(net.minecraft.world.entity.LivingEntity e) {
        return e instanceof Player pl && Outlaw.status(get(pl)) != Outlaw.HONEST;
    }

    /** Un hors-la-loi (meurtrier) : les gardes des villes l'attaquent à vue. */
    public static boolean isOutlaw(net.minecraft.world.entity.LivingEntity e) {
        if (!(e instanceof Player pl)) return false;
        PlayerProfile p = get(pl);
        return Outlaw.status(p) == Outlaw.BRIGAND && !p.pilgrim() && !p.jailed(); // les pèlerins vont en paix
    }

    public static PlayerProfile get(Player player) {
        if (player.level().isClientSide) return CLIENT.computeIfAbsent(player.getUUID(), u -> new PlayerProfile());
        return SERVER.computeIfAbsent(player.getUUID(), u -> PlayerProfile.load(player.getPersistentData().getCompound(KEY)));
    }

    /** Recopie le profil dans les données sauvegardées du joueur. */
    public static void store(Player player) {
        if (player.level().isClientSide) return;
        PlayerProfile p = SERVER.get(player.getUUID());
        if (p != null) player.getPersistentData().put(KEY, p.save());
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        // même joueur (même UUID) : le profil en mémoire suit ; on le recopie dans la nouvelle entité
        store(event.getEntity());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        store(event.getEntity());
        SERVER.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        for (var p : event.getServer().getPlayerList().getPlayers()) store(p);
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        SERVER.clear();
    }
}
