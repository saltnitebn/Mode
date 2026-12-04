package fr.colonie.social;

import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.core.ColonieConfig;
import fr.colonie.population.PopulationService;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Les fêtes : le dernier jour de chaque mois, la ville fait la fête le soir devant l'hôtel de ville, et une noce
 * réunit tout le monde le soir d'un mariage. On y danse, on y cause (les liens se nouent, des couples se forment),
 * et on y mange : chacun prend une portion au grenier de la ville.
 * <p>
 * Le banquet n'est pas tiré du néant : il sort du grenier, et seulement de ce qui dépasse la réserve de la ville
 * ({@link #RESERVE_PER_HEAD} portions par habitant). Un grenier trop maigre, et la fête du mois est annulée ; une noce
 * a lieu quand même, mais sans banquet.
 */
public final class Festivals {
    private Festivals() {}

    /** Portions que le grenier garde par habitant, fête ou pas. */
    public static final int RESERVE_PER_HEAD = 2;

    /** Une fois par jour (au changement de jour) : est-ce le soir de la fête du mois ? */
    static void daily(ServerLevel level, long day) {
        int perMonth = ColonieConfig.DAYS_PER_MONTH.get();
        ColonieCalendar.Date date = ColonieCalendar.Date.of(ColonieCalendar.get(level.getServer()).totalTicks());
        if (date.day() != perMonth) return; // le dernier jour du mois
        ColonyData data = ColonyData.get(level);
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !(c.founded || c.npcOwned)) continue;
            int people = WorkSite.members(level, hall).size();
            if (people < 3) continue;
            boolean enough = spare(level, hall, people) >= people;
            if (!enough) {
                if (!c.npcOwned) PopulationService.tellLord(level.getServer(), c,
                        Component.translatable("feast.colonie.cancelled", ColonyData.displayName(c)).withStyle(ChatFormatting.GRAY));
                continue;
            }
            if (!SocialLife.plan(level, hall, "month", "")) continue;
            Component msg = Component.translatable("feast.colonie.month", ColonyData.displayName(c)).withStyle(ChatFormatting.GOLD);
            if (!c.npcOwned) PopulationService.tellLord(level.getServer(), c, msg);
            Wanderers.tellNear(level, hall, ColonyData.radius(hall) + 80, msg);
        }
    }

    /** Portions du grenier au-delà de la réserve de la ville. */
    public static int spare(ServerLevel level, BlockPos hall, int people) {
        Container granary = WorkSite.container(level, hall);
        if (granary == null) return 0;
        return Economy.count(granary, JobRules::isFood) - RESERVE_PER_HEAD * people;
    }

    /** La fête de ce soir dans cette ville, s'il y en a une. */
    @Nullable
    public static SocialLife.Festival tonight(ServerLevel level, @Nullable BlockPos hall) {
        return hall == null ? null : SocialLife.festival(level, hall);
    }

    /**
     * Une portion du banquet : prise au grenier de la ville, s'il reste plus que la réserve. Vide sinon.
     * C'est le seul « cadeau » de la fête, et il sort d'un vrai coffre.
     */
    public static ItemStack serve(ServerLevel level, BlockPos hall) {
        Container granary = WorkSite.container(level, hall);
        if (granary == null) return ItemStack.EMPTY;
        int people = WorkSite.members(level, hall).size();
        if (spare(level, hall, people) <= 0) return ItemStack.EMPTY;
        return Economy.take(granary, JobRules::isFood, 1);
    }
}
