package fr.colonie.player;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

import javax.annotation.Nullable;

/**
 * Le tutoriel « Premiers pas » : une suite d'étapes affichées en haut à gauche de l'écran (avec la vraie
 * grille de fabrication), qui avancent toutes seules quand le joueur fabrique ou pose les blocs.
 * Le serveur suit l'étape ; le client l'affiche ({@code TutorialHud}).
 */
public final class Tutorial {
    private Tutorial() {}

    public static final int CRAFT_HALL = 0, PLACE_HALL = 1, CRAFT_BUILDER = 2, PLACE_BUILDER = 3, OTHER_HUTS = 4, FOUND = 5, DONE = 6;

    /** Vérifié une fois par seconde. */
    static void update(ServerPlayer player, PlayerProfile p) {
        int step = p.tutorialStep();
        if (step >= DONE) return;
        ColonyData data = ColonyData.get(player.serverLevel());
        ColonyData.Colony mine = ownColony(data, player);
        int huts = mine == null ? 0 : data.hutsOf(mine.hall).size();
        boolean builderHut = mine != null && data.hutsOf(mine.hall).stream().anyMatch(h -> data.jobOf(h) == JobType.BUILDER);
        int before = step;
        if (step == CRAFT_HALL && (has(player, Reg.TOWN_HALL_ITEM.get()) || mine != null)) step = PLACE_HALL;
        if (step == PLACE_HALL && mine != null) step = CRAFT_BUILDER;
        if (step == CRAFT_BUILDER && (has(player, Reg.HUT_BUILDER_ITEM.get()) || builderHut)) step = PLACE_BUILDER;
        if (step == PLACE_BUILDER && builderHut) step = OTHER_HUTS;
        if (step == OTHER_HUTS && huts >= 2) step = FOUND;
        if (step == FOUND && mine != null && mine.founded) step = DONE;
        if (step != before) {
            p.setTutorialStep(step);
            if (step == DONE) player.sendSystemMessage(Component.translatable("tuto.colonie.done"));
        }
    }

    @Nullable
    private static ColonyData.Colony ownColony(ColonyData data, ServerPlayer player) {
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c != null && !c.npcOwned && player.getUUID().equals(c.owner)) return c;
        }
        return null;
    }

    private static boolean has(ServerPlayer player, Item item) {
        return player.getInventory().contains(new net.minecraft.world.item.ItemStack(item));
    }
}
