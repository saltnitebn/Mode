package fr.colonie.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import fr.colonie.colony.ColonyCommands;
import fr.colonie.colony.ColonyData;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcDescriber;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.TrustEvent;
import fr.colonie.skills.Skill;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.ProfileService;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Commandes {@code /colonie …} : informations et outils de test. */
public final class ColonieCommands {
    private ColonieCommands() {}

    /** Commandes de test : le dernier PNJ approché. */
    private static java.util.UUID APPROACHED;

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(fr.colonie.world.WorldCommands.extend(ColonyCommands.extend(Commands.literal("colonie")))
                .then(Commands.literal("date").executes(ctx -> showDate(ctx.getSource())))
                // test : la ville la plus proche tombe malade (/colonie epidemie fever|flux|plague)
                .then(Commands.literal("fluidite").requires(s -> s.hasPermission(2)).executes(ctx -> Perf.report(ctx.getSource())))
                .then(Commands.literal("epidemie").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("maladie", StringArgumentType.word()).executes(ctx -> {
                            var src = ctx.getSource();
                            fr.colonie.health.Disease disease = fr.colonie.health.Disease.byId(StringArgumentType.getString(ctx, "maladie"));
                            if (disease == null) {
                                src.sendFailure(Component.literal("maladie inconnue : fever, flux ou plague"));
                                return 0;
                            }
                            var level = src.getServer().overworld();
                            var hall = fr.colonie.colony.ColonyData.get(level).nearestTownHall(net.minecraft.core.BlockPos.containing(src.getPosition()), 256);
                            if (hall == null || !fr.colonie.health.Epidemics.strike(level, hall, disease)) {
                                src.sendFailure(Component.literal("aucune ville habitée à moins de 256 blocs"));
                                return 0;
                            }
                            src.sendSuccess(() -> Component.literal("épidémie lancée : " + disease.id), true);
                            return 1;
                        })))
                .then(Commands.literal("politique").executes(ctx -> fr.colonie.politics.Politics.command(ctx.getSource())))
                .then(Commands.literal("echoppes").requires(s -> s.hasPermission(2)).executes(ctx -> {
                    var src = ctx.getSource();
                    var level = src.getLevel();
                    BlockPos hall = ColonyData.get(level).nearestTownHall(BlockPos.containing(src.getPosition()), 400);
                    if (hall == null) {
                        src.sendFailure(Component.literal("aucune ville"));
                        return 0;
                    }
                    var shops = fr.colonie.social.Trades.shops(level, hall);
                    var town = ColonyData.get(level).colony(hall);
                    if (town != null) src.sendSuccess(() -> Component.literal("trésor : " + town.treasury + " pièces"), false);
                    for (var r : shops) {
                        var stall = fr.colonie.ai.WorkSite.container(level, r.chest());
                        if (stall == null) continue;
                        var line = Component.empty().append(fr.colonie.social.Trades.title(r)).append(" " + r.firstName() + " ("
                                + r.chest().toShortString() + ", " + r.coins() + " pièces) vend :");
                        java.util.Set<net.minecraft.world.item.Item> sold = new java.util.HashSet<>();
                        for (var w : fr.colonie.social.Trades.wares(level, r, stall)) {
                            sold.add(w.sample().getItem());
                            line.append(" " + w.count() + " ").append(w.sample().getHoverName()).append(",");
                        }
                        line.append(" | en réserve :");
                        java.util.Map<net.minecraft.world.item.Item, Integer> back = new java.util.LinkedHashMap<>();
                        for (int i = 0; i < stall.getContainerSize(); i++) {
                            var s = stall.getItem(i);
                            if (!s.isEmpty() && !sold.contains(s.getItem())) back.merge(s.getItem(), s.getCount(), Integer::sum);
                        }
                        back.forEach((it, n) -> line.append(" " + n + " ").append(it.getDescription()).append(","));
                        src.sendSuccess(() -> line, false);
                    }
                    return shops.size();
                }))
                .then(Commands.literal("banque").requires(s -> s.hasPermission(2)).executes(ctx -> bank(ctx.getSource(), 0))
                        .then(Commands.literal("terrain").then(Commands.argument("prix", IntegerArgumentType.integer(1, 10_000))
                                .executes(ctx -> bank(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "prix"))))))
                .then(Commands.literal("activite").requires(s -> s.hasPermission(2)).executes(ctx -> {
                    var src = ctx.getSource();
                    var level = src.getLevel();
                    BlockPos at = BlockPos.containing(src.getPosition());
                    BlockPos hall = ColonyData.get(level).nearestTownHall(at, 400);
                    if (hall == null) {
                        src.sendFailure(Component.literal("aucune ville"));
                        return 0;
                    }
                    java.util.Map<String, Integer> acts = new java.util.TreeMap<>();
                    java.util.Map<String, Integer> fails = new java.util.TreeMap<>();
                    int n = 0, starving = 0;
                    for (var r : NpcRegistry.get(src.getServer()).all()) {
                        if (r.status() != NpcRecord.Status.VIVANT || !hall.equals(r.hall())) continue;
                        n++;
                        if (r.food() < 5) starving++;
                        String job = r.job() == null ? "sans" : r.job().name();
                        if (level.getEntity(r.id()) instanceof ColonistEntity e) {
                            acts.merge(job + ":" + e.brain().currentKey(), 1, Integer::sum);
                            if (r.job() != null && r.job() != fr.colonie.colony.JobType.GUARD && r.workplace() != null) {
                                var tk = r.job().tool();
                                acts.merge("~" + job + " wp" + (int) Math.sqrt(r.workplace().distSqr(hall)) + " outil"
                                        + (tk == fr.colonie.colony.ToolKind.NONE ? "-" : String.valueOf(e.count(tk::matches)))
                                        + (r.chest() == null ? " sanscoffre" : " pieces" + r.coins()
                                                + (r.job() == fr.colonie.colony.JobType.MERCHANT ? " echoppe " + r.chest().toShortString() : "")), 1, Integer::sum);
                            }
                            String f = e.brain().lastFailure();
                            if (f != null && !f.isEmpty()) fails.merge(job + ":" + f, 1, Integer::sum);
                        } else acts.merge(job + ":(non chargé)", 1, Integer::sum);
                    }
                    int fn = n, fs = starving;
                    src.sendSuccess(() -> Component.literal(fn + " habitants, " + fs + " affamés"), false);
                    String a1 = acts.toString(), f1 = fails.toString();
                    src.sendSuccess(() -> Component.literal("actions " + a1), false);
                    src.sendSuccess(() -> Component.literal("échecs " + f1), false);
                    return n;
                }))
                .then(Commands.literal("plan").requires(s -> s.hasPermission(2)).executes(ctx -> {
                    var src = ctx.getSource();
                    var lines = fr.colonie.world.TownLayout.describe(src.getLevel(), BlockPos.containing(src.getPosition()));
                    for (String l : lines) src.sendSuccess(() -> Component.literal(l), false);
                    return lines.size();
                }).then(Commands.literal("refaire").executes(ctx -> {
                    var src = ctx.getSource();
                    var data = ColonyData.get(src.getLevel());
                    var c = data.colony(data.nearestTownHall(BlockPos.containing(src.getPosition()), 400));
                    if (c == null) return 0;
                    c.laidOut = false;
                    fr.colonie.world.TownLayout.ensure(src.getLevel(), c);
                    src.sendSuccess(() -> Component.literal("plan refait"), false);
                    return 1;
                })))
                .then(Commands.literal("cercle").executes(ctx -> {
                    fr.colonie.social.Commerce.showCircle(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("prison").then(Commands.literal("payer")
                        .executes(ctx -> fr.colonie.player.Justice.payJail(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("temps").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("avancer")
                                .then(Commands.argument("jours", IntegerArgumentType.integer(1, 100_000))
                                        .executes(ctx -> advance(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "jours") * ColonieCalendar.TICKS_PER_DAY))))
                        .then(Commands.literal("avancerTicks")
                                .then(Commands.argument("ticks", LongArgumentType.longArg(1, 1_000_000_000L))
                                        .executes(ctx -> advance(ctx.getSource(), LongArgumentType.getLong(ctx, "ticks"))))))
                .then(Commands.literal("colonies").requires(s -> s.hasPermission(2))
                        .executes(ctx -> listColonies(ctx.getSource())))
                .then(Commands.literal("joueur").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .then(Commands.literal("info").executes(ctx -> playerInfo(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"))))
                                .then(Commands.literal("classe")
                                        .then(Commands.argument("classe", StringArgumentType.word())
                                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                                        Arrays.stream(PlayerClass.values()).map(PlayerClass::id), b))
                                                .executes(ctx -> playerClass(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"),
                                                        StringArgumentType.getString(ctx, "classe")))))
                                .then(Commands.literal("reinitialiser").executes(ctx -> playerReset(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"))))
                                .then(Commands.literal("meurtre").executes(ctx -> {
                                    fr.colonie.player.Outlaw.murder(EntityArgument.getPlayer(ctx, "joueur"));
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("meurtre compté"), false);
                                    return 1;
                                }))
                                .then(Commands.literal("chasseur").executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    var r = fr.colonie.player.Bounties.hire(pl.serverLevel(), pl, fr.colonie.player.PlayerData.get(pl));
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(r == null ? "aucun chasseur disponible" : "chasseur : " + r.fullName()), false);
                                    return 1;
                                }))
                                .then(Commands.literal("vole").executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    fr.colonie.player.Justice.markStolen(pl.getMainHandItem());
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("marqué volé"), false);
                                    return 1;
                                }))
                                .then(Commands.literal("approcher").then(Commands.argument("qui", StringArgumentType.word()).executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    String qui = StringArgumentType.getString(ctx, "qui");
                                    var level = pl.serverLevel();
                                    var cands = new java.util.ArrayList<fr.colonie.npc.NpcRecord>(fr.colonie.npc.NpcRegistry.get(pl.server).all());
                                    cands.sort(java.util.Comparator.comparingDouble(r -> (level.getEntity(r.id()) != null ? 0 : 1e12)
                                            + (level.getEntity(r.id()) != null ? level.getEntity(r.id()).distanceToSqr(pl) : r.hall() == null ? 1e11 : r.hall().distSqr(pl.blockPosition()))));
                                    for (var r : cands) {
                                        if (r.status() != fr.colonie.npc.NpcRecord.Status.VIVANT || (r.hall() == null && level.getEntity(r.id()) == null)) continue;
                                        if (!(qui.equals("fence") ? r.fence() : r.role().id.equals(qui)
                                                || (r.job() != null && r.job().name().equalsIgnoreCase(qui)))) continue;
                                        if (r.hall() != null) {
                                            level.getChunk(r.hall().getX() >> 4, r.hall().getZ() >> 4);
                                            pl.teleportTo(level, r.hall().getX() + 0.5, r.hall().getY() + 1, r.hall().getZ() + 0.5, 0, 0);
                                        }
                                        var e = level.getEntity(r.id());
                                        if (e != null) pl.teleportTo(level, e.getX() + 1.5, e.getY(), e.getZ(), 90, 0);
                                        APPROACHED = r.id();
                                        String msg = r.fullName() + (e == null ? " (corps non chargé, tp à l'hôtel de ville)" : " ici");
                                        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(msg), false);
                                        return 1;
                                    }
                                    ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("introuvable"));
                                    return 0;
                                })))
                                .then(Commands.literal("guilde").then(Commands.argument("points", IntegerArgumentType.integer(1)).executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    fr.colonie.social.Guilds.addPoints(pl, fr.colonie.social.Guilds.ADVENTURER, IntegerArgumentType.getInteger(ctx, "points"));
                                    return 1;
                                })))
                                .then(Commands.literal("exploits").then(Commands.argument("rang", IntegerArgumentType.integer(0, 6))
                                        .then(Commands.argument("boss", IntegerArgumentType.integer(0)).then(Commands.argument("quetes", IntegerArgumentType.integer(0)).executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    var prof = fr.colonie.player.PlayerData.get(pl);
                                    prof.setAdvRank(IntegerArgumentType.getInteger(ctx, "rang"));
                                    for (int i = prof.bossKills(); i < IntegerArgumentType.getInteger(ctx, "boss"); i++) prof.addBossKill();
                                    for (int i = prof.questsDone(); i < IntegerArgumentType.getInteger(ctx, "quetes"); i++) prof.addQuestDone();
                                    fr.colonie.player.ProfileService.sync(pl);
                                    return 1;
                                })))))
                                .then(Commands.literal("action").then(Commands.argument("id", StringArgumentType.greedyString()).executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    var list = pl.serverLevel().getEntitiesOfClass(fr.colonie.npc.ColonistEntity.class, pl.getBoundingBox().inflate(6));
                                    list.sort(java.util.Comparator.comparingDouble(e -> e.getUUID().equals(APPROACHED) ? -1 : e.distanceToSqr(pl)));
                                    if (list.isEmpty()) {
                                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("personne à moins de 6 blocs"));
                                        return 0;
                                    }
                                    var npc = list.get(0);
                                    StringBuilder sb = new StringBuilder(npc.record().fullName() + " propose :");
                                    for (var o : fr.colonie.social.NpcActions.list(pl, npc)) sb.append(" [").append(o.id()).append("]");
                                    String id = StringArgumentType.getString(ctx, "id");
                                    if (!id.equals("liste")) fr.colonie.social.NpcActions.handle(pl, npc, fr.colonie.social.NpcActions.PREFIX + id);
                                    String out = sb.toString();
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(out), false);
                                    return 1;
                                })))
                                .then(Commands.literal("receleurs").executes(ctx -> {
                                    var pl = EntityArgument.getPlayer(ctx, "joueur");
                                    fr.colonie.player.Justice.tickFences(pl.serverLevel());
                                    StringBuilder sb = new StringBuilder();
                                    for (var r : fr.colonie.npc.NpcRegistry.get(pl.server).all()) {
                                        if (r.fence() && r.status() == fr.colonie.npc.NpcRecord.Status.VIVANT)
                                            sb.append(r.fullName()).append(" @ ").append(r.hall().toShortString()).append("; ");
                                    }
                                    String out = sb.toString();
                                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(out.isEmpty() ? "aucun" : out), false);
                                    return 1;
                                }))
                                .then(Commands.literal("competence")
                                        .then(Commands.argument("competence", StringArgumentType.word())
                                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                                        Arrays.stream(Skill.values()).map(Skill::id), b))
                                                .then(Commands.argument("xp", IntegerArgumentType.integer(1))
                                                        .executes(ctx -> playerXp(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"),
                                                                StringArgumentType.getString(ctx, "competence"),
                                                                IntegerArgumentType.getInteger(ctx, "xp"))))))
                                .then(Commands.literal("lancer")
                                        .then(Commands.argument("emplacement", IntegerArgumentType.integer(1, 4))
                                                .executes(ctx -> {
                                                    ProfileService.cast(EntityArgument.getPlayer(ctx, "joueur"),
                                                            IntegerArgumentType.getInteger(ctx, "emplacement") - 1);
                                                    return playerInfo(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"));
                                                })))
                                .then(Commands.literal("talent")
                                        .then(Commands.argument("branche", IntegerArgumentType.integer(1, 3))
                                                .executes(ctx -> {
                                                    ProfileService.spendTalent(EntityArgument.getPlayer(ctx, "joueur"),
                                                            IntegerArgumentType.getInteger(ctx, "branche") - 1);
                                                    return playerInfo(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"));
                                                })))))
                .then(Commands.literal("pnjs").requires(s -> s.hasPermission(2))
                        .executes(ctx -> npcCensus(ctx.getSource())))
                .then(Commands.literal("pnj").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("cible", EntityArgument.entity())
                                .then(Commands.literal("info")
                                        .executes(ctx -> npcInfo(ctx.getSource(), npc(ctx), viewer(ctx.getSource(), null)))
                                        .then(Commands.argument("joueur", StringArgumentType.word())
                                                .executes(ctx -> npcInfo(ctx.getSource(), npc(ctx),
                                                        viewer(ctx.getSource(), StringArgumentType.getString(ctx, "joueur"))))))
                                .then(Commands.literal("confiance")
                                        .then(Commands.argument("joueur", StringArgumentType.word())
                                                .then(Commands.argument("evenement", StringArgumentType.word())
                                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                                                Arrays.stream(TrustEvent.values()).map(TrustEvent::id), b))
                                                        .executes(ctx -> npcTrust(ctx.getSource(), npc(ctx),
                                                                StringArgumentType.getString(ctx, "joueur"),
                                                                StringArgumentType.getString(ctx, "evenement"))))))
                                .then(Commands.literal("competence")
                                        .then(Commands.argument("competence", StringArgumentType.word())
                                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                                        Arrays.stream(Skill.values()).map(Skill::id), b))
                                                .then(Commands.argument("xp", IntegerArgumentType.integer(1))
                                                        .executes(ctx -> npcXp(ctx.getSource(), npc(ctx),
                                                                StringArgumentType.getString(ctx, "competence"),
                                                                IntegerArgumentType.getInteger(ctx, "xp")))))))));
    }

    // ---- PNJ ----

    private static ColonistEntity npc(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Entity e = EntityArgument.getEntity(ctx, "cible");
        if (e instanceof ColonistEntity c) return c;
        throw NOT_NPC.create();
    }

    private static final SimpleCommandExceptionType NOT_NPC =
            new SimpleCommandExceptionType(Component.translatable("msg.colonie.not_npc"));

    /** UUID du joueur : connecté, sinon UUID « hors ligne » dérivé du nom ; sans nom, le joueur qui tape la commande. */
    @Nullable
    private static UUID viewer(CommandSourceStack src, @Nullable String name) {
        if (name == null) return src.getEntity() instanceof ServerPlayer p ? p.getUUID() : null;
        ServerPlayer online = src.getServer().getPlayerList().getPlayerByName(name);
        return online != null ? online.getUUID() : UUIDUtil.createOfflinePlayerUUID(name);
    }

    // ---- joueurs ----

    private static int playerInfo(CommandSourceStack src, ServerPlayer player) {
        PlayerProfile p = PlayerData.get(player);
        PlayerClass c = p.playerClass();
        Component cls = c == null ? Component.translatable("class.colonie.none") : c.displayName();
        src.sendSuccess(() -> Component.translatable("msg.colonie.player_info", player.getName(), cls,
                String.format("%.1f", p.mana()), (int) p.maxMana(), p.talentPoints(), p.earnedLevels()), false);
        if (c != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(c.abilities().get(i).id()).append('=').append(p.cooldown(i)).append(' ');
            for (int i = 0; i < 3; i++) sb.append(c.branches().get(i).id()).append(':').append(p.talentRank(i)).append(' ');
            String detail = sb.toString().trim();
            src.sendSuccess(() -> Component.literal(detail), false);
        }
        StringBuilder sk = new StringBuilder();
        for (Skill s : Skill.values()) sk.append(s.id()).append('=').append(p.level(s)).append(' ');
        String skills = sk.toString().trim();
        src.sendSuccess(() -> Component.literal(skills), false);
        return p.talentPoints();
    }

    private static int playerClass(CommandSourceStack src, ServerPlayer player, String id) {
        PlayerClass c = PlayerClass.byId(id);
        if (c == null) {
            src.sendFailure(Component.translatable("msg.colonie.unknown_class", id));
            return 0;
        }
        ProfileService.chooseClass(player, c, true);
        return playerInfo(src, player);
    }

    private static int playerReset(CommandSourceStack src, ServerPlayer player) {
        PlayerData.get(player).reset();
        ProfileService.refreshAttributes(player);
        ProfileService.onLogin(player);
        return playerInfo(src, player);
    }

    private static int playerXp(CommandSourceStack src, ServerPlayer player, String skillId, int xp) {
        Skill skill = Skill.byId(skillId);
        if (skill == null) {
            src.sendFailure(Component.translatable("msg.colonie.unknown_skill", skillId));
            return 0;
        }
        ProfileService.grantXp(player, skill, xp);
        return playerInfo(src, player);
    }

    private static int npcCensus(CommandSourceStack src) {
        java.util.EnumMap<NpcRecord.Status, Integer> counts = new java.util.EnumMap<>(NpcRecord.Status.class);
        for (NpcRecord r : NpcRegistry.get(src.getServer()).all()) counts.merge(r.status(), 1, Integer::sum);
        for (NpcRecord.Status st : NpcRecord.Status.values()) {
            int n = counts.getOrDefault(st, 0);
            src.sendSuccess(() -> Component.translatable("msg.colonie.census_line",
                    Component.translatable("npc.colonie.status." + st.name().toLowerCase()), n), false);
        }
        return counts.getOrDefault(NpcRecord.Status.VIVANT, 0);
    }

    private static int npcInfo(CommandSourceStack src, ColonistEntity npc, @Nullable UUID viewer) {
        long now = ColonieCalendar.get(src.getServer()).totalTicks();
        List<Component> lines = new ArrayList<>(NpcDescriber.describe(npc.record(), now, npc.jobName(), viewer, npc));
        // comme sur la fiche du joueur : apprenti de qui, maître de qui, retraité
        List<Component> trade = new ArrayList<>();
        fr.colonie.population.Apprenticeship.infoLines(src.getPlayer(), npc, trade);
        lines.addAll(Math.min(lines.size(), 3), trade);
        for (Component line : lines) {
            src.sendSuccess(() -> line, false);
        }
        return 1;
    }

    private static int npcTrust(CommandSourceStack src, ColonistEntity npc, String player, String eventId) {
        TrustEvent event = TrustEvent.byId(eventId);
        if (event == null) {
            src.sendFailure(Component.translatable("msg.colonie.unknown_event", eventId));
            return 0;
        }
        NpcRecord r = npc.record();
        UUID id = viewer(src, player);
        int delta = r.applyTrust(id, event, 1.0, NpcInteractions.today(src.getServer().overworld()));
        src.sendSuccess(() -> Component.translatable("msg.colonie.trust_change", r.firstName(), event.displayName(),
                (delta >= 0 ? "+" : "") + delta, r.relation(id).level().displayName()), true);
        return r.trust(id);
    }

    private static int npcXp(CommandSourceStack src, ColonistEntity npc, String skillId, int xp) {
        Skill skill = Skill.byId(skillId);
        if (skill == null) {
            src.sendFailure(Component.translatable("msg.colonie.unknown_skill", skillId));
            return 0;
        }
        NpcRecord r = npc.record();
        r.skills().addXp(skill, xp);
        src.sendSuccess(() -> Component.translatable("msg.colonie.skill_set", r.firstName(), skill.displayName(), r.level(skill)), true);
        return r.level(skill);
    }

    private static int showDate(CommandSourceStack src) {
        ColonieCalendar cal = ColonieCalendar.get(src.getServer());
        ColonieCalendar.Date date = cal.date();
        src.sendSuccess(() -> Component.translatable("msg.colonie.date", date.describe(), date.totalDays() + 1, cal.totalTicks()), false);
        return (int) Math.min(Integer.MAX_VALUE, date.totalDays());
    }

    /** Les prêts et la banque de la ville la plus proche ; {@code land} > 0 : essai d'un terrain vendu par le maire à ce prix. */
    private static int bank(CommandSourceStack src, int land) {
        ServerLevel level = src.getLevel();
        BlockPos hall = ColonyData.get(level).nearestTownHall(BlockPos.containing(src.getPosition()), 400);
        ColonyData.Colony town = hall == null ? null : ColonyData.get(level).colony(hall);
        if (town == null) {
            src.sendFailure(Component.literal("aucune ville"));
            return 0;
        }
        if (land > 0) {
            Component done = fr.colonie.social.Bank.tryLand(level, town, land);
            src.sendSuccess(() -> done, false);
        }
        for (Component line : fr.colonie.social.Bank.report(level, town)) src.sendSuccess(() -> line, false);
        return 1;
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
