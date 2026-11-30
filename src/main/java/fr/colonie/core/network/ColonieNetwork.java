package fr.colonie.core.network;

import fr.colonie.client.ClientHooks;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Déclaration des messages réseau du mod. */
public final class ColonieNetwork {
    private ColonieNetwork() {}

    public static final String VERSION = "1";

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
        // Le corps du lambda (classe client) n'est exécuté que sur le client.
        registrar.playToClient(NpcInfoPayload.TYPE, NpcInfoPayload.STREAM_CODEC,
                (payload, ctx) -> ClientHooks.openNpcInfo(payload.lines()));
    }
}
