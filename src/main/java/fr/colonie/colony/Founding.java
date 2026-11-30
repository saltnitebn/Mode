package fr.colonie.colony;

import fr.colonie.ai.WorkSite;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/**
 * Fondation d'une colonie. Poser un hôtel de ville crée un simple <b>camp</b> : les voyageurs peuvent s'y
 * installer, mais il n'y a ni taxes ni naissances. Le seigneur le fonde quand il réunit
 * assez de personnes (lui compris), dont au moins un bâtisseur, et des provisions dans l'hôtel de ville.
 */
public final class Founding {
    private Founding() {}

    /** État des conditions de fondation. */
    public record Progress(int members, int membersNeeded, boolean builder, int provisions, int provisionsNeeded) {
        public boolean ready() {
            return members >= membersNeeded && builder && provisions >= provisionsNeeded;
        }

        public Component describe() {
            return Component.translatable("msg.colonie.founding_progress",
                    mark(members >= membersNeeded), members, membersNeeded,
                    mark(builder),
                    mark(provisions >= provisionsNeeded), provisions, provisionsNeeded);
        }

        private static String mark(boolean ok) {
            return ok ? "§a✔§r" : "§c✘§r";
        }
    }

    public static Progress progress(ServerLevel level, ColonyData.Colony c) {
        int members = 1; // le seigneur (actuel ou futur) compte
        boolean builder = false;
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            members++;
            if (r.job() == JobType.BUILDER) builder = true;
        }
        Container hall = WorkSite.container(level, c.hall);
        return new Progress(members, ColonieConfig.FOUNDING_MIN_MEMBERS.get(), builder,
                provisions(hall), ColonieConfig.FOUNDING_PROVISIONS.get());
    }

    /** Points de nourriture stockés (somme des valeurs nutritives). */
    public static int provisions(Container c) {
        if (c == null) return 0;
        int total = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            FoodProperties food = s.get(DataComponents.FOOD);
            if (food != null) total += food.nutrition() * s.getCount();
        }
        return total;
    }

    /** Le seigneur tente de fonder la colonie. Retourne vrai si elle est (ou était déjà) fondée. */
    public static boolean tryFound(ServerLevel level, ColonyData.Colony c, ServerPlayer player) {
        if (c.founded) {
            player.sendSystemMessage(Component.translatable("msg.colonie.already_founded"));
            return true;
        }
        if (c.owner != null && !c.owner.equals(player.getUUID()) && !player.hasPermissions(2)) {
            player.sendSystemMessage(Component.translatable("msg.colonie.not_lord"));
            return false;
        }
        Progress p = progress(level, c);
        if (!p.ready()) {
            player.sendSystemMessage(Component.translatable("msg.colonie.founding_missing"));
            player.sendSystemMessage(p.describe());
            return false;
        }
        if (c.owner == null) c.owner = player.getUUID();
        c.founded = true;
        ColonyData.get(level).markDirty();
        level.playSound(null, c.hall, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 1.5f, 1f);
        level.getServer().getPlayerList().broadcastSystemMessage(
                Component.translatable("msg.colonie.founded", player.getName(), ColonyData.displayName(c), c.hall.toShortString()), false);
        Nobility.addRenown(level, c, 10, "renown.colonie.founding");
        fr.colonie.construction.ConstructionService.defaultOrders(level, c);
        fr.colonie.quest.QuestService.offerColonyQuests(level, player);
        return true;
    }
}
