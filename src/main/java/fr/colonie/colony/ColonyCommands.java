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
import java.util.List;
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
                .then(Commands.literal("fermes").requires(s -> s.hasPermission(2)).executes(ctx -> {
                    ColonyData.Colony c = nearest(ctx.getSource());
                    if (c == null) return 0;
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(Farms.test(ctx.getSource().getLevel(), c)), false);
                    return 1;
                }))
                .then(Commands.literal("chronique").executes(ctx -> chronicle(ctx.getSource())))
                .then(Commands.literal("degats").executes(ctx -> damage(ctx.getSource())))
                .then(Commands.literal("guide").executes(ctx -> {
                    fr.colonie.player.Guide.give(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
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
                .then(Commands.literal("chantier").executes(ctx -> {
                            ColonyData.Colony c = nearest(ctx.getSource());
                            if (c == null) return 0;
                            ServerLevel level = ctx.getSource().getLevel();
                            for (Component l : fr.colonie.construction.OrdersUi.status(level, c)) ctx.getSource().sendSuccess(() -> l, false);
                            for (Component l : fr.colonie.construction.OrdersUi.orders(level, c)) ctx.getSource().sendSuccess(() -> l, false);
                            return c.orders.size();
                        })
                        .then(Commands.literal("defaut").executes(ctx -> {
                            ColonyData.Colony c = nearest(ctx.getSource());
                            if (c == null || !isLord(ctx.getSource(), c)) return 0;
                            fr.colonie.construction.ConstructionService.defaultOrders(ctx.getSource().getLevel(), c);
                            ctx.getSource().sendSuccess(() -> Component.translatable("msg.colonie.default_orders"), false);
                            return 1;
                        }))
                        .then(Commands.literal("ajouter").then(Commands.argument("genre", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(fr.colonie.construction.BuildingType.values()).map(t -> t.id), b))
                                .then(Commands.argument("nombre", IntegerArgumentType.integer(-1, 20))
                                        .executes(ctx -> addOrder(ctx.getSource(), StringArgumentType.getString(ctx, "genre"), "",
                                                IntegerArgumentType.getInteger(ctx, "nombre"), "grid"))
                                        .then(Commands.argument("placement", StringArgumentType.word())
                                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("grid", "road", "random"), b))
                                                .executes(ctx -> addOrder(ctx.getSource(), StringArgumentType.getString(ctx, "genre"), "",
                                                        IntegerArgumentType.getInteger(ctx, "nombre"), StringArgumentType.getString(ctx, "placement")))))
                                .then(Commands.argument("metier", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(JobType.values()).map(JobType::id), b))
                                        .then(Commands.argument("nombre", IntegerArgumentType.integer(1, 20))
                                                .executes(ctx -> addOrder(ctx.getSource(), StringArgumentType.getString(ctx, "genre"),
                                                        StringArgumentType.getString(ctx, "metier"), IntegerArgumentType.getInteger(ctx, "nombre"), "grid")))))))
                .then(Commands.literal("quetes").executes(ctx -> {
                    for (Component line : fr.colonie.quest.QuestService.journal(ctx.getSource().getPlayerOrException())) {
                        ctx.getSource().sendSuccess(() -> line, false);
                    }
                    return 1;
                }))
                .then(Commands.literal("quete")
                        .then(Commands.literal("abandonner").then(Commands.argument("id", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(
                                        fr.colonie.player.PlayerData.get(ctx.getSource().getPlayerOrException()).quests().active().keySet(), b))
                                .executes(ctx -> {
                                    var id = net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "id");
                                    boolean ok = fr.colonie.quest.QuestService.abandon(ctx.getSource().getPlayerOrException(), id);
                                    if (ok) ctx.getSource().sendSuccess(() -> Component.translatable("msg.colonie.quest_abandoned", id.toString()), false);
                                    else ctx.getSource().sendFailure(Component.translatable("msg.colonie.quest_cannot_abandon"));
                                    return ok ? 1 : 0;
                                })))
                        .then(Commands.literal("liste").requires(s -> s.hasPermission(2)).executes(ctx -> {
                            for (var q : fr.colonie.quest.QuestLoader.all()) {
                                ctx.getSource().sendSuccess(() -> Component.literal(q.id() + " – " + q.title() + " [" + q.giver()
                                        + (q.job() != null ? ", " + q.job().id() : "") + ", confiance " + q.minTrust() + "]"), false);
                            }
                            return fr.colonie.quest.QuestLoader.all().size();
                        }))
                        .then(Commands.literal("donner").requires(s -> s.hasPermission(2))
                                .then(Commands.argument("id", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(
                                                fr.colonie.quest.QuestLoader.all().stream().map(fr.colonie.quest.QuestDef::id), b))
                                        .then(Commands.argument("pnj", EntityArgument.entity())
                                                .executes(ctx -> EntityArgument.getEntity(ctx, "pnj") instanceof ColonistEntity npc
                                                        && fr.colonie.quest.QuestService.forceStart(ctx.getSource().getPlayerOrException(), npc,
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "id")) ? 1 : 0))))
                        .then(Commands.literal("terminer").requires(s -> s.hasPermission(2))
                                .then(Commands.argument("id", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .executes(ctx -> fr.colonie.quest.QuestService.forceComplete(ctx.getSource().getPlayerOrException(),
                                                net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "id")) ? 1 : 0))))
                .then(Commands.literal("donjon").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("creer").then(Commands.argument("modele", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(
                                        fr.colonie.dungeon.DungeonLoader.all().stream().map(fr.colonie.dungeon.DungeonDef::id), b))
                                .executes(ctx -> {
                                    var def = fr.colonie.dungeon.DungeonLoader.get(net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "modele"));
                                    if (def == null) return 0;
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    BlockPos at = p.blockPosition().relative(p.getDirection(), 4);
                                    var inst = fr.colonie.dungeon.DungeonService.createAt(ctx.getSource().getLevel(), def, at, p.getUUID());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Donjon " + inst.id + " « " + inst.name + " » : entrée "
                                            + inst.entrance.toShortString() + ", boss " + inst.bossCenter.toShortString()), true);
                                    return inst.id;
                                })))
                        .then(Commands.literal("liste").executes(ctx -> {
                            var all = fr.colonie.dungeon.DungeonData.get(ctx.getSource().getLevel()).all();
                            for (var i : all) {
                                ctx.getSource().sendSuccess(() -> Component.literal(i.id + " " + i.name + " – entrée " + i.entrance.toShortString()
                                        + " – boss " + i.bossCenter.toShortString() + " – étage " + i.floor + "/" + i.floors
                                        + (i.cleared ? " – vaincu" : i.bossSpawned ? " – boss présent" : "")), false);
                            }
                            return all.size();
                        }))
                        .then(Commands.literal("deborder").then(Commands.argument("id", IntegerArgumentType.integer(1))
                                .executes(ctx -> fr.colonie.dungeon.DungeonLife.forceOverflow(ctx.getSource().getLevel(),
                                        IntegerArgumentType.getInteger(ctx, "id")) ? 1 : 0))))
                .then(Commands.literal("nommer").then(Commands.argument("nom", StringArgumentType.greedyString())
                        .executes(ctx -> rename(ctx.getSource(), StringArgumentType.getString(ctx, "nom")))))
                .then(Commands.literal("renommee").executes(ctx -> renown(ctx.getSource()))
                        .then(Commands.literal("ajouter").requires(s -> s.hasPermission(2))
                                .then(Commands.argument("points", IntegerArgumentType.integer())
                                        .executes(ctx -> {
                                            ColonyData.Colony c = nearest(ctx.getSource());
                                            if (c == null) return 0;
                                            Nobility.addRenown(ctx.getSource().getLevel(), c, IntegerArgumentType.getInteger(ctx, "points"), "renown.colonie.command");
                                            return 1;
                                        }))))
                .then(Commands.literal("reputation").executes(ctx -> reputation(ctx.getSource())))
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
        return src.getEntity() instanceof ServerPlayer p && c.isLord(p.getUUID());
    }

    private static int addOrder(CommandSourceStack src, String type, String job, int count, String placement) {
        ColonyData.Colony c = nearest(src);
        if (c == null || !isLord(src, c)) {
            src.sendFailure(Component.translatable("msg.colonie.not_lord"));
            return 0;
        }
        var t = fr.colonie.construction.BuildingType.byId(type);
        JobType j = job.isEmpty() ? null : JobType.byName(job);
        if (t == null || (t.needsJob && j == null)) {
            src.sendFailure(Component.translatable("msg.colonie.bad_order"));
            return 0;
        }
        c.orders.add(new fr.colonie.construction.BuildOrder(t, j, t == fr.colonie.construction.BuildingType.HOUSE && count < 0 ? -1 : Math.max(1, count),
                fr.colonie.construction.Placement.byId(placement)));
        ColonyData.get(src.getLevel()).markDirty();
        src.sendSuccess(() -> Component.translatable("msg.colonie.order_added", t.displayName(j)), false);
        return 1;
    }

    private static int rename(CommandSourceStack src, String name) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        if (!isLord(src, c)) {
            src.sendFailure(Component.translatable("msg.colonie.not_lord"));
            return 0;
        }
        String clean = name.trim();
        if (clean.isEmpty() || clean.length() > 32) {
            src.sendFailure(Component.translatable("msg.colonie.bad_name"));
            return 0;
        }
        ColonyData data = ColonyData.get(src.getLevel());
        if (!clean.equals(c.name) && data.names().contains(clean)) {
            src.sendFailure(Component.translatable("msg.colonie.name_taken", clean));
            return 0;
        }
        c.name = clean;
        data.markDirty();
        src.sendSuccess(() -> Component.translatable("msg.colonie.renamed", clean), true);
        return 1;
    }

    private static int renown(CommandSourceStack src) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        ServerLevel level = src.getLevel();
        int pop = WorkSite.members(level, c.hall).size();
        Nobility.Title t = Nobility.titleOf(c, pop);
        src.sendSuccess(() -> Component.translatable("quest.colonie.title_line", t.displayName(), ColonyData.displayName(c), c.renown), false);
        for (Nobility.Title n : Nobility.Title.values()) {
            if (!n.noble) continue;
            boolean got = n.ordinal() <= t.ordinal();
            src.sendSuccess(() -> Component.literal(got ? "✔ " : "  ").append(n.displayName())
                    .append(Component.translatable("msg.colonie.title_req", n.renown, n.population)), false);
        }
        return (int) c.renown;
    }

    private static int reputation(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return 0;
        ColonyData data = ColonyData.get(src.getLevel());
        int n = 0;
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || p.getUUID().equals(c.owner)) continue;
            int rep = c.reputationOf(p.getUUID());
            src.sendSuccess(() -> Component.translatable("msg.colonie.reputation_entry", ColonyData.displayName(c), rep), false);
            n++;
        }
        if (n == 0) src.sendSuccess(() -> Component.translatable("msg.colonie.reputation_none"), false);
        return n;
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
        src.sendSuccess(() -> Component.translatable("msg.colonie.colony_info", ColonyData.displayName(c) + " (" + c.hall.toShortString() + ")", finalOwner,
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
    /** La chronique de la ville la plus proche : ce qui s'y est passé avant l'arrivée du joueur. */
    private static int chronicle(CommandSourceStack src) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        if (c.chronicle.isEmpty()) {
            src.sendSuccess(() -> Component.translatable("chronicle.colonie.none"), false);
            return 1;
        }
        String name = c.name.isEmpty() ? "?" : c.name;
        src.sendSuccess(() -> Component.translatable("chronicle.colonie.title", name).withStyle(net.minecraft.ChatFormatting.GOLD), false);
        for (String l : c.chronicle) {
            src.sendSuccess(() -> fr.colonie.population.Chronicle.chronicleLine(l).withStyle(net.minecraft.ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int residents(CommandSourceStack src) {
        ColonyData.Colony c = nearest(src);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.no_colony"));
            return 0;
        }
        ServerLevel level = src.getLevel();
        int r = Math.max(ColonyData.radius(c.hall) + 32, 160); // les bûcherons et les mineurs travaillent loin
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
                    + (rec.pregnant() ? " enceinte" : "") + (n.isDowned() ? " À-TERRE" : "")
                    + (n.isChild() ? " parents:" + parentLine(level, rec.mother()) + "/" + parentLine(level, rec.father()) : "");
            // son poste : atelier (A) ou coin de travail (P), et à quelle distance il s'en trouve
            BlockPos wp = rec.workplace();
            String post = wp == null ? " poste:-" : " poste" + (rec.hut() != null ? "A" : "P") + ":" + wp.toShortString()
                    + " à " + (int) Math.sqrt(wp.distSqr(n.blockPosition()))
                    + (rec.role() != fr.colonie.npc.NpcRole.NONE ? " rôle:" + rec.role().id : "");
            Component line = Component.literal(rec.firstName() + fam + " [").append(n.jobName()).append("] ")
                    .append(n.brain().describe()).append(post)
                    .append(" @" + n.blockPosition().toShortString()).append(String.format(" | faim %.0f | %d pièces | eff %d%% | %s%s%s | %s",
                            rec.food(), rec.coins(), Math.round(n.workEfficiency() * 100), chest, table, furnace, inv.toString().trim()))
                    .append(n.brain().lastFailure().isEmpty() ? "" : " | échec: " + n.brain().lastFailure());
            src.sendSuccess(() -> line, false);
        }
        return list.size();
    }

    /** Un parent pour le débogage : prénom et métier, ou « - ». */
    private static String parentLine(ServerLevel level, @javax.annotation.Nullable java.util.UUID id) {
        NpcRecord p = id == null ? null : fr.colonie.npc.NpcRegistry.get(level.getServer()).find(id);
        if (p == null) return "-";
        return p.firstName() + (p.status() != NpcRecord.Status.VIVANT ? "†" : "") + "(" + (p.job() == null ? p.role().id : p.job().id()) + ")";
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
        // de loin aussi : la fiche s'ouvre depuis l'atelier
        if (!(player.level().getEntity(entityId) instanceof ColonistEntity npc) || npc.distanceToSqr(player) > 160 * 160) return;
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

    /** Les dégâts à réparer dans chaque ville (blocs perdus, bâtisseur, ce qui a déjà été remis et payé). */
    private static int damage(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        fr.colonie.construction.Repairs rep = fr.colonie.construction.Repairs.get(level);
        ColonyData data = ColonyData.get(level);
        int shown = 0;
        for (BlockPos hall : rep.halls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || rep.count(hall) == 0) continue;
            var t = rep.town(hall);
            // les bâtisseurs de la ville : où ils sont, ce qu'ils font
            StringBuilder who = new StringBuilder();
            for (NpcRecord r : fr.colonie.ai.WorkSite.members(level, hall)) {
                if (r.job() != JobType.BUILDER) continue;
                if (!who.isEmpty()) who.append(", ");
                who.append(r.fullName());
                if (level.getEntity(r.id()) instanceof ColonistEntity e) {
                    who.append(" (").append(e.brain().currentKey()).append(" @").append(e.blockPosition().toShortString()).append(")");
                }
            }
            String builders = who.isEmpty() ? "-" : who.toString();
            src.sendSuccess(() -> Component.translatableWithFallback("cmd.colonie.damage.line",
                    "%1$s : %2$s blocs à réparer (déjà remis : %3$s, payés %4$s pièces) — bâtisseur : %5$s", ColonyData.displayName(c),
                    rep.count(hall), t == null ? 0 : t.fixed, t == null ? 0 : t.paid, builders), false);
            shown++;
        }
        if (shown == 0) src.sendSuccess(() -> Component.translatableWithFallback("cmd.colonie.damage.none",
                "Aucune ville n'a de dégâts à réparer."), false);
        return shown;
    }
}
