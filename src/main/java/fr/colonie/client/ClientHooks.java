package fr.colonie.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Points d'entrée côté client appelés par les messages réseau. Ne jamais appeler côté serveur. */
public final class ClientHooks {
    private ClientHooks() {}

    public static void openNpcInfo(List<Component> lines) {
        Minecraft.getInstance().setScreen(new NpcInfoScreen(lines));
    }
}
