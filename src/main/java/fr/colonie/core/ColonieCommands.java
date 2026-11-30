package fr.colonie.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import fr.colonie.colony.ColonyData;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Commandes {@code /colonie …} : informations et outils de test. */
public final class ColonieCommands {
    private ColonieCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("colonie")
                .then(Commands.literal("date").executes(ctx -> showDate(ctx.getSource())))
                .then(Commands.literal("temps").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("avancer")
                                .then(Commands.argument("jours", IntegerArgumentType.integer(1, 100_000))
                                        .executes(ctx -> advance(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "jours") * ColonieCalendar.TICKS_PER_DAY))))
                        .then(Commands.literal("avancerTicks")
                                .then(Commands.argument("ticks", LongArgumentType.longArg(1, 1_000_000_000L))
                                        .executes(ctx -> advance(ctx.getSource(), LongArgumentType.getLong(ctx, "ticks"))))))
                .then(Commands.literal("colonies").requires(s -> s.hasPermission(2))
                        .executes(ctx -> listColonies(ctx.getSource()))));
    }

    private static int showDate(CommandSourceStack src) {
        ColonieCalendar cal = ColonieCalendar.get(src.getServer());
        ColonieCalendar.Date date = cal.date();
        src.sendSuccess(() -> Component.translatable("msg.colonie.date", date.describe(), date.totalDays() + 1, cal.totalTicks()), false);
        return (int) Math.min(Integer.MAX_VALUE, date.totalDays());
    }

    private static int advance(CommandSourceStack src, long ticks) {
        ColonieCalendar cal = ColonieCalendar.get(src.getServer());
        cal.advance(src.getServer().overworld(), ticks);
        src.sendSuccess(() -> Component.translatable("msg.colonie.time_advanced", ticks, cal.date().describe()), true);
        return 1;
    }

    private static int listColonies(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        ColonyData data = ColonyData.get(level);
        int n = 0;
        for (BlockPos hall : data.townHalls()) {
            n++;
            int huts = data.hutsOf(hall).size();
            src.sendSuccess(() -> Component.translatable("msg.colonie.colony_line", hall.toShortString(), huts), false);
        }
        int count = n;
        src.sendSuccess(() -> Component.translatable("msg.colonie.colony_count", count), false);
        return n;
    }
}
