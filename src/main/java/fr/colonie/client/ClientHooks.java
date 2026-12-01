package fr.colonie.client;

import fr.colonie.core.network.NpcInfoPayload;
import fr.colonie.player.PlayerProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;


/** Points d'entrée côté client appelés par les messages réseau. Ne jamais appeler côté serveur. */
public final class ClientHooks {
    private ClientHooks() {}

    /** Copie locale du profil RPG du joueur, tenue à jour par le serveur. */
    private static PlayerProfile profile = new PlayerProfile();

    public static PlayerProfile profile() {
        return profile;
    }

    public static void openNpcInfo(NpcInfoPayload payload) {
        Minecraft.getInstance().setScreen(new NpcInfoScreen(payload));
    }

    public static void syncProfile(CompoundTag tag) {
        profile = PlayerProfile.load(tag);
        if (Minecraft.getInstance().screen instanceof CharacterScreen cs) cs.refresh();
    }

    public static void openBuildOrders(fr.colonie.core.network.BuildOrdersPayload payload) {
        Minecraft.getInstance().setScreen(new BuildOrdersScreen(payload));
    }

    public static void openJournal(fr.colonie.core.network.JournalPayload payload) {
        openJournal(payload.lines());
    }

    public static void openJournal(java.util.List<net.minecraft.network.chat.Component> lines) {
        Minecraft.getInstance().setScreen(new JournalScreen(lines));
    }

    public static void openClassChoice() {
        Minecraft.getInstance().setScreen(new ClassChoiceScreen());
    }

    /** Touche « fiche de personnage » : choix de classe si le joueur n'en a pas encore. */
    public static void openCharacter() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(profile.playerClass() == null ? new ClassChoiceScreen() : new CharacterScreen());
    }
}
