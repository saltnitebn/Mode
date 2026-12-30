package fr.colonie.client;

import com.mojang.blaze3d.platform.InputConstants;
import fr.colonie.core.network.CastAbilityPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

/** Touches du mod : 4 compétences actives et la fiche de personnage (modifiables dans les options). */
public final class ColonieKeys {
    private ColonieKeys() {}

    public static final String CATEGORY = "key.categories.colonie";

    public static final KeyMapping[] ABILITIES = {
            key("key.colonie.ability1", GLFW.GLFW_KEY_R),
            key("key.colonie.ability2", GLFW.GLFW_KEY_G),
            key("key.colonie.ability3", GLFW.GLFW_KEY_V),
            key("key.colonie.ability4", GLFW.GLFW_KEY_B),
    };
    public static final KeyMapping CHARACTER = key("key.colonie.character", GLFW.GLFW_KEY_K);
    public static final KeyMapping JOURNAL = key("key.colonie.journal", GLFW.GLFW_KEY_J);
    public static final KeyMapping TUTORIAL = key("key.colonie.tutorial", GLFW.GLFW_KEY_H);
    public static final KeyMapping BAG = key("key.colonie.bag", GLFW.GLFW_KEY_Y);

    private static KeyMapping key(String name, int code) {
        return new KeyMapping(name, KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, code, CATEGORY);
    }

    /** Appelé à chaque tick client. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        for (int i = 0; i < ABILITIES.length; i++) {
            while (ABILITIES[i].consumeClick()) fr.colonie.core.network.ColonieNetwork.toServer(new CastAbilityPayload(i));
        }
        while (CHARACTER.consumeClick()) ClientHooks.openCharacter();
        while (BAG.consumeClick()) fr.colonie.core.network.ColonieNetwork.toServer(new fr.colonie.core.network.PlayerChoicePayload("bag", ""));
        while (TUTORIAL.consumeClick()) {
            if (net.minecraft.client.gui.screens.Screen.hasShiftDown() && !TutorialHud.hidden) {
                fr.colonie.core.network.ColonieNetwork.toServer(new fr.colonie.core.network.PlayerChoicePayload("tuto_skip", ""));
            } else {
                TutorialHud.hidden = !TutorialHud.hidden;
            }
        }
        while (JOURNAL.consumeClick()) fr.colonie.core.network.ColonieNetwork.toServer(fr.colonie.core.network.RequestJournalPayload.INSTANCE);
    }
}
