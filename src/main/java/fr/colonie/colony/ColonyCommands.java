package fr.colonie.colony;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import fr.colonie.ai.WorkSite;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Stream;

/** Commandes et actions du seigneur sur sa colonie : taxes, état, métiers. */
public final class ColonyCommands {
    private ColonyCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> extend(LiteralArgumentBuilder<CommandSourceStack> root) {
        return root
                .then(Commands.literal("colonie").executes(ctx -> info(ctx.getSource())))
                .then(Commands.literal("habitants").executes(ctx -> residents(ctx.getSource())))
                .then(Commands.literal("population").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("arrivee").executes(ctx -> {
                            ColonyData.Colony c = nearest(ctx.getSource());
                            if (c == null) return 0;
                            fr.colonie.population.PopulationService.spawnArrival(ctx.getSource().getLevel(), c);
                            return 1;
                        }))
                        .then(Commands.literal("attrait").executes(ctx -> {
                            ColonyData.Colony c = nearest(ctx.getSource());
                            if (c == null) return 0;
                            double a = fr.colonie.population.PopulationService.attractiveness(ctx.getSource().getLevel(), c, 0);
                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.colonie.attractiveness",
                                    String.format("%.2f", a), c.unburied), false);
                            return (int) (a * 100);
                        }))
                        .then(Commands.literal("couple")
                                .then(Commands.argument("a", EntityArgument.entity()).then(Commands.argument("b", EntityArgument.entity())
                                        .executes(ctx -> {
                                            if (!(EntityArgument.getEntity(ctx, "a") instanceof ColonistEntity a)
                                                    || !(EntityArgument.getEntity(ctx, "b") instanceof ColonistEntity b)) return 0;
                                            a.record().addAffinity(b.getUUID(), 100);
                                            b.record().addAffinity(a.getUUID(), 100);
                                            ctx.getSource().sendSuccess(() -> Component.literal(a.record().firstName() + " ♥ " + b.record().firstName()), true);
                                            return 1;
                                        }))))
                        .then(Commands.literal("vieillir")
                                .then(Commands.argument("cible", EntityArgument.entity())
                                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1))
                                                .executes(ctx -> {
                                                    if (!(EntityArgument.getEntity(ctx, "cible") instanceof ColonistEntity n)) return 0;
                                                    n.record().ageBy(fr.colonie.core.ColonieConfig.minutesToTicks(IntegerArgumentType.getInteger(ctx, "minutes")));
                                                    return 1;
                                                }))))
                        .then(Commands.literal("blesser")
                                .then(Commands.argument("cible", EntityArgument.entity())
                                        .executes(ctx -> {
                                            if (!(EntityArgument.getEntity(ctx, "cible") instanceof ColonistEntity n)) return 0;
                                            n.hurt(n.damageSources().magic(), 1000f);
                                            return 1;
                                        }))))
                .then(Commands.literal("fonder").executes(ctx -> {
                    ColonyData.Colony c = nearest(ctx.getSource());
                    if (c == null) {
                        ctx.getSource().sendFailure(Component.translatable("msg.colonie.no_colony"));
                        return 0;
                    }
                    return Founding.tryFound(ctx.getSource().getLevel(), c, ctx.getSource().getPlayerOrException()) ? 1 : 0;
                }))
                .then(Commands.literal("impots")
                        .then(Commands.argument("pourcent", IntegerArgumentType.integer(0, 50))
                                .executes(ctx -> setTax(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "pourcent")))))
                .then(Commands.literal("metier").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("cible", EntityArgument.entity())
                                .then(Commands.argument("metier", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                                Stream.concat(Arrays.stream(JobType.values()).map(JobType::id), Stream.of("aucun")), b))
                                        .executes(ctx -> {
                                            Entity e = EntityArgument.getEntity(ctx, "cible");
                                            if (!(e instanceof ColonistEntity npc)) return 0;
                                            JobType job = JobType.byName(StringArgumentType.getString(ctx, "metier"));
                                            npc.assignJob(job);
                                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.colonie.job_set",
                                                    npc.record().firstName(), npc.jobName()), true);
                                            return 1;
                                        }))));
    }

    @Nullable
    private static ColonyData.Colony nearest(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        ColonyData data = ColonyData.get(level);
        BlockPos hall = data.nearestTownHall(BlockPos.containing(src.getPosition()), 512);
        return data.colony(hall);
    }

    private static boolean isLord(CommandSourceStack src, ColonyData.Colony c) {
        if (src.hasPermission(2)) return true;
        return src.getEntity() instanceof ServerPlayer p && (c.owner == null || c.owner.equals(p.getUUID()));
    }

    private static int info(CommandSourceStack src) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        ServerLevel level = src.getLevel();
        Component owner = Component.literal("–");
        if (c.owner != null) {
            ServerPlayer p = src.getServer().getPlayerList().getPlayer(c.owner);
            owner = p != null ? p.getName() : Component.literal(c.owner.toString().substring(0, 8));
        }
        Map<JobType, Integer> jobs = new EnumMap<>(JobType.class);
        int members = 0;
        long wealth = 0;
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            members++;
            wealth += r.coins();
            if (r.job() != null) jobs.merge(r.job(), 1, Integer::sum);
        }
        StringBuilder sb = new StringBuilder();
        jobs.forEach((j, n) -> sb.append(j.id()).append('=').append(n).append(' '));
        Component finalOwner = owner;
        int finalMembers = members;
        long finalWealth = wealth;
        src.sendSuccess(() -> Component.translatable("msg.colonie.colony_info", c.hall.toShortString(), finalOwner,
                Math.round(c.taxRate * 100), c.treasury, finalMembers, finalWealth), false);
        if (!c.founded) {
            src.sendSuccess(() -> Component.translatable("msg.colonie.camp_hint"), false);
            src.sendSuccess(() -> Founding.progress(level, c).describe(), false);
        }
        String jobLine = sb.toString().trim();
        src.sendSuccess(() -> Component.literal(jobLine.isEmpty() ? "–" : jobLine), false);
        for (ColonyData.Request r : c.requests) {
            src.sendSuccess(() -> Component.translatable("msg.colonie.request_line", r.item().getDescription()), false);
        }
        return members;
    }

    /** Une ligne par colon chargé : métier, activité, faim, bourse, efficacité, contenu du sac. */
    private static int residents(CommandSourceStack src) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        ServerLevel level = src.getLevel();
        int r = ColonyData.radius() + 32;
        var list = level.getEntitiesOfClass(ColonistEntity.class, new net.minecraft.world.phys.AABB(c.hall).inflate(r, 96, r),
                n -> c.hall.equals(n.getTownHall()));
        for (ColonistEntity n : list) {
            NpcRecord rec = n.record();
            StringBuilder inv = new StringBuilder();
            java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
            if (!n.getMainHandItem().isEmpty()) counts.merge(n.getMainHandItem().getItem().toString().replace("minecraft:", "") + "*", 1, Integer::sum);
            for (int i = 0; i < n.getInventory().getContainerSize(); i++) {
                var st = n.getInventory().getItem(i);
                if (!st.isEmpty()) counts.merge(st.getItem().toString().replace("minecraft:", ""), st.getCount(), Integer::sum);
            }
            counts.forEach((k, v) -> inv.append(k).append('x').append(v).append(' '));
            String chest = rec.chest() == null ? "-" : "C";
            String table = rec.table() == null ? "-" : "T";
            String furnace = rec.furnace() == null ? "-" : "F";
            String fam = (rec.home() != null ? " lit" : " SDF") + (rec.female() ? " F" : " H")
                    + " " + rec.years(fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks()) + "a"
                    + (rec.partner() != null ? " ♥" + java.util.Optional.ofNullable(fr.colonie.npc.NpcRegistry.get(level.getServer()).find(rec.partner())).map(NpcRecord::firstName).orElse("?") : "")
                    + (rec.pregnant() ? " enceinte" : "") + (n.isDowned() ? " À-TERRE" : "");
            Component line = Component.literal(rec.firstName() + fam + " [").append(n.jobName()).append("] ")
                    .append(n.brain().describe())
                    .append(" @" + n.blockPosition().toShortString()).append(String.format(" | faim %.0f | %d pièces | eff %d%% | %s%s%s | %s",
                            rec.food(), rec.coins(), Math.round(n.workEfficiency() * 100), chest, table, furnace, inv.toString().trim()))
                    .append(n.brain().lastFailure().isEmpty() ? "" : " | échec: " + n.brain().lastFailure());
            src.sendSuccess(() -> line, false);
        }
        return list.size();
    }

    private static int setTax(CommandSourceStack src, int percent) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        if (!isLord(src, c)) {
            src.sendFailure(Component.translatable("msg.colonie.not_lord"));
            return 0;
        }
        c.taxRate = percent / 100.0;
        ColonyData.get(src.getLevel()).markDirty();
        src.sendSuccess(() -> Component.translatable("msg.colonie.tax_set", percent), true);
        return percent;
    }

    /** Le seigneur change le métier d'un colon depuis sa fiche. */
    public static void assignFromScreen(ServerPlayer player, int entityId, String jobId) {
        if (!(player.level().getEntity(entityId) instanceof ColonistEntity npc) || npc.distanceToSqr(player) > 12 * 12) return;
        ColonyData.Colony c = npc.colony();
        if (c == null || (c.owner != null && !c.owner.equals(player.getUUID()))) {
            player.displayClientMessage(Component.translatable("msg.colonie.not_lord"), true);
            return;
        }
        if (npc.isChild()) {
            player.displayClientMessage(Component.translatable("msg.colonie.child_no_job", npc.record().firstName()), true);
            return;
        }
        npc.assignJob(JobType.byName(jobId));
        player.displayClientMessage(Component.translatable("msg.colonie.job_set", npc.record().firstName(), npc.jobName()), true);
    }
}
