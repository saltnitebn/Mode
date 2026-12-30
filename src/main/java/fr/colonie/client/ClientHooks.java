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

    /** Guilde des bâtisseurs : la Table des plans (ou le tableau des requêtes), mise à jour si elle est déjà ouverte. */
    public static void openGuild(CompoundTag tag) {
        Minecraft.getInstance().setScreen(new GuildPlansScreen(tag));
    }

    /** Le menu de l'hôtel de ville, mis à jour sur place s'il est déjà ouvert. */
    public static void openHall(fr.colonie.core.network.HallScreenPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof HallScreen hs && hs.hall().equals(payload.hall())) hs.update(payload);
        else mc.setScreen(new HallScreen(payload));
    }

    public static void openTrade(fr.colonie.core.network.TradeScreenPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TradeScreen ts && ts.stall().equals(payload.stall())) ts.update(payload);
        else mc.setScreen(new TradeScreen(payload));
    }

    /** Guilde des bâtisseurs : le plan reçu pour l'hologramme du parchemin. */
    public static void hologram(CompoundTag tag) {
        Hologram.receive(tag);
    }

    public static void openJournal(fr.colonie.core.network.JournalPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof JournalScreen js) js.update(payload);
        else mc.setScreen(new JournalScreen(payload));
    }

    /** À la toute première arrivée, le réveil d'abord ; le choix de la classe ensuite. */
    public static void openClassChoice() {
        Minecraft.getInstance().setScreen(profile.playerClass() == null
                ? new AwakeningScreen() : new ClassChoiceScreen());
    }

    public static void openScreen(String name) {
        Minecraft mc = Minecraft.getInstance();
        if ("gift".equals(name) && profile.gift() == null) {
            if (mc.screen == null || mc.screen instanceof ColonieScreen) mc.setScreen(new GiftChoiceScreen());
        }
    }

    public static void notice(net.minecraft.network.chat.Component text, boolean big) {
        StatusHud.push(text, big);
    }

    /** Touche « fiche de personnage » : choix de classe si le joueur n'en a pas encore. */
    public static void openCharacter() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(profile.playerClass() == null ? new ClassChoiceScreen()
                : profile.gift() == null ? new GiftChoiceScreen() : new CharacterScreen());
    }
}
