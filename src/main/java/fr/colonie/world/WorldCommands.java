package fr.colonie.world;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import fr.colonie.quest.QuestService;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** Commandes du monde : lieux découverts, plan, construction forcée. */
public final class WorldCommands {
    private WorldCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> extend(LiteralArgumentBuilder<CommandSourceStack> root) {
        return root
                .then(Commands.literal("lieux").executes(ctx -> places(ctx.getSource(), false))
                        .then(Commands.literal("tous").requires(s -> s.hasPermission(2)).executes(ctx -> places(ctx.getSource(), true))))
                .then(Commands.literal("monde").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("planifier").executes(ctx -> planHere(ctx.getSource(), 2048))
                                .then(Commands.argument("taille", IntegerArgumentType.integer(256, 60000))
                                        .executes(ctx -> planHere(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "taille"))))))
                .then(Commands.literal("bandits").requires(s -> s.hasPermission(2))
                        .executes(ctx -> bandits(ctx.getSource()))
                        .then(Commands.literal("fonder").executes(ctx -> {
                            ServerLevel level = ctx.getSource().getLevel();
                            Bandits.Clan c = Bandits.get(level).found(level, WorldPlan.get(level));
                            if (c == null) ctx.getSource().sendFailure(Component.literal("Pas de place pour un camp."));
                            else ctx.getSource().sendSuccess(() -> Component.literal("Clan n°" + c.id + " : " + c.name + ", camp en "
                                    + c.camp.getX() + " " + c.camp.getZ()), true);
                            return c == null ? 0 : c.id;
                        }))
                        .then(Commands.argument("clan", IntegerArgumentType.integer(1))
                                .then(Commands.literal("recruter").then(Commands.argument("n", IntegerArgumentType.integer(1, 10)).executes(ctx -> {
                                    ServerLevel level = ctx.getSource().getLevel();
                                    Bandits b = Bandits.get(level);
                                    Bandits.Clan c = b.byId(IntegerArgumentType.getInteger(ctx, "clan"));
                                    if (c == null) return 0;
                                    b.grow(level, c, IntegerArgumentType.getInteger(ctx, "n"));
                                    ctx.getSource().sendSuccess(() -> Component.literal("Le clan compte " + b.members(c).size() + " brigands."), true);
                                    return 1;
                                })))
                                .then(Commands.literal("embuscade").executes(ctx -> {
                                    ServerLevel level = ctx.getSource().getLevel();
                                    Bandits b = Bandits.get(level);
                                    Bandits.Clan c = b.byId(IntegerArgumentType.getInteger(ctx, "clan"));
                                    boolean ok = c != null && b.forceAmbush(level, c, BlockPos.containing(ctx.getSource().getPosition()));
                                    ctx.getSource().sendSuccess(() -> Component.literal(ok ? "Embuscade !" : "Aucune caravane visible près d'ici."), true);
                                    return ok ? 1 : 0;
                                }))
                                .then(Commands.literal("detrousser").executes(ctx -> {
                                    ServerLevel level = ctx.getSource().getLevel();
                                    Bandits b = Bandits.get(level);
                                    Bandits.Clan c = b.byId(IntegerArgumentType.getInteger(ctx, "clan"));
                                    boolean ok = c != null && b.holdUp(level, c, ctx.getSource().getPlayerOrException());
                                    ctx.getSource().sendSuccess(() -> Component.literal(ok ? "Embuscade !" : "Pas d'endroit caché près d'ici."), true);
                                    return ok ? 1 : 0;
                                }))
                                .then(Commands.literal("attaque").executes(ctx -> {
                                    ServerLevel level = ctx.getSource().getLevel();
                                    Bandits b = Bandits.get(level);
                                    Bandits.Clan c = b.byId(IntegerArgumentType.getInteger(ctx, "clan"));
                                    BlockPos hall = c == null ? null : fr.colonie.colony.ColonyData.get(level)
                                            .nearestTownHall(BlockPos.containing(ctx.getSource().getPosition()), 400);
                                    if (c == null || hall == null) {
                                        ctx.getSource().sendFailure(Component.literal("Pas de clan ou pas de ville à moins de 400 blocs."));
                                        return 0;
                                    }
                                    b.startRaid(level, c, hall, level.getDayTime() / 24000L);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Attaque lancée."), true);
                                    return 1;
                                }))
                                .then(Commands.literal("tp").executes(ctx -> {
                                    ServerLevel level = ctx.getSource().getLevel();
                                    Bandits.Clan c = Bandits.get(level).byId(IntegerArgumentType.getInteger(ctx, "clan"));
                                    if (c == null) return 0;
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    int x = c.camp.getX() + 40, z = c.camp.getZ();
                                    level.getChunk(x >> 4, z >> 4);
                                    int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                                    p.teleportTo(level, x + 0.5, y, z + 0.5, 90, 10);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Près du camp : " + c.name + "."), false);
                                    return 1;
                                }))))
                .then(Commands.literal("caravanes").requires(s -> s.hasPermission(2)).executes(ctx -> caravans(ctx.getSource()))
                        .then(Commands.literal("piller").then(Commands.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                            ServerLevel level = ctx.getSource().getLevel();
                            Caravans.Caravan c = Caravans.get(level).byId(IntegerArgumentType.getInteger(ctx, "id"));
                            if (c == null) {
                                ctx.getSource().sendFailure(Component.literal("pas de caravane"));
                                return 0;
                            }
                            java.util.List<net.minecraft.world.item.ItemStack> got = new java.util.ArrayList<>();
                            int g = Caravans.rob(level, c, got);
                            // test d'admin : le butin tombe aux pieds de celui qui lance la commande
                            net.minecraft.core.BlockPos here = net.minecraft.core.BlockPos.containing(ctx.getSource().getPosition());
                            for (net.minecraft.world.item.ItemStack it : got) net.minecraft.world.level.block.Block.popResource(level, here, it);
                            for (int left = g; left > 0; left -= 64) net.minecraft.world.level.block.Block.popResource(level, here, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, Math.min(64, left)));
                            ctx.getSource().sendSuccess(() -> Component.literal("pillée : " + g + " ém. et " + got.size() + " piles"), false);
                            return 1;
                        })))
                        .then(Commands.literal("escorter").then(Commands.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                            // prendre un contrat d'escorte sans passer par la guilde (test)
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            Caravans data = Caravans.get(ctx.getSource().getLevel());
                            Caravans.Caravan c = data.byId(IntegerArgumentType.getInteger(ctx, "id"));
                            if (c == null || !data.accept(p, c)) {
                                ctx.getSource().sendFailure(Component.literal("Pas de contrat affiché pour cette caravane."));
                                return 0;
                            }
                            return 1;
                        })))
                        .then(Commands.literal("depart").executes(ctx -> {
                            // fin du repos au marché pour toutes les caravanes (test)
                            int n = 0;
                            for (Caravans.Caravan c : Caravans.get(ctx.getSource().getLevel()).all()) {
                                if (c.resting() && c.contract == Caravans.CONTRACT_NONE) {
                                    c.restUntil = 1;
                                    n++;
                                } else if (c.contract == Caravans.CONTRACT_POSTED) {
                                    c.postedAt = 0;
                                    n++;
                                }
                            }
                            int fn = n;
                            ctx.getSource().sendSuccess(() -> Component.literal(fn + " caravane(s) pressée(s) de partir."), true);
                            return n;
                        })))
                .then(Commands.literal("lieu").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("id", IntegerArgumentType.integer(1))
                                .then(Commands.literal("construire").executes(ctx -> {
                                    Site s = WorldPlan.get(ctx.getSource().getLevel()).byId(IntegerArgumentType.getInteger(ctx, "id"));
                                    if (s == null) return 0;
                                    ColonieWorld.buildNow(s);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Chantier lancé : " + s.name), true);
                                    return 1;
                                }))
                                .then(Commands.literal("tp").executes(ctx -> {
                                    ServerLevel level = ctx.getSource().getLevel();
                                    Site s = WorldPlan.get(level).byId(IntegerArgumentType.getInteger(ctx, "id"));
                                    if (s == null) return 0;
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    int x = s.center.getX() + s.radius() + 6, z = s.center.getZ();
                                    level.getChunk(x >> 4, z >> 4);
                                    int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                                    p.teleportTo(level, x + 0.5, y, z + 0.5, 90, 10);
                                    ctx.getSource().sendSuccess(() -> Component.literal("Près de " + s.name + "."), false);
                                    return 1;
                                }))));
    }

    private static int bandits(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        Bandits b = Bandits.get(level);
        for (Bandits.Clan c : b.all()) {
            int n = b.members(c).size();
            String line = "#" + c.id + " " + c.name + (c.alive ? "" : " (anéantis)") + " : " + n + " brigands, butin " + c.loot
                    + ", camp " + c.camp.getX() + " " + c.camp.getZ() + (c.built ? " (construit)" : "")
                    + ", " + c.robberies + " pillages, " + c.raids + " attaques" + (c.order != 0 ? ", ordre " + c.order : "");
            src.sendSuccess(() -> Component.literal(line), false);
            for (fr.colonie.npc.NpcRecord r : b.members(c)) {
                fr.colonie.npc.ColonistEntity e = Wanderers.body(level, r.id());
                if (e == null) continue;
                String l2 = "  " + r.fullName() + " niv." + fr.colonie.colony.Ranks.level(r) + " @" + e.blockPosition().toShortString()
                        + " " + e.brain().describe().getString() + (e.getTarget() != null ? " → " + e.getTarget().getName().getString() : "")
                        + (e.brain().lastFailure().isEmpty() ? "" : " (échec " + e.brain().lastFailure() + ")")
                        + (e.getNavigation().isDone() ? "" : " marche");
                src.sendSuccess(() -> Component.literal(l2), false);
            }
        }
        if (b.all().isEmpty()) src.sendSuccess(() -> Component.literal("Aucun clan de bandits pour l'instant."), false);
        // les gens sans travail ni rang, dans chaque ville : ceux qui pourraient prendre le maquis
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        java.util.Map<BlockPos, Integer> idle = new java.util.HashMap<>();
        for (fr.colonie.npc.NpcRecord r : fr.colonie.npc.NpcRegistry.get(level.getServer()).all()) {
            if (Wanderers.free(r, now)) idle.merge(r.hall(), 1, Integer::sum);
        }
        StringBuilder sb = new StringBuilder("Sans travail :");
        idle.forEach((hall, n) -> {
            Site s = WorldPlan.get(level).byHall(hall);
            sb.append(' ').append(s == null ? hall.toShortString() : s.name).append(" ").append(n).append(',');
        });
        src.sendSuccess(() -> Component.literal(sb.toString()), false);
        return b.all().size();
    }

    private static int caravans(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        Caravans d = Caravans.get(level);
        for (Caravans.Caravan c : d.all()) {
            BlockPos p = c.at(c.progress);
            fr.colonie.npc.NpcRecord m = fr.colonie.npc.NpcRegistry.get(level.getServer()).find(c.merchant);
            WorldPlan plan = WorldPlan.get(level);
            Site o = plan.byId(c.origin()), t = plan.byId(c.dest());
            String[] contracts = {"", ", contrat affiché", ", escortée par un joueur", ", escortée par un habitant"};
            String line = "#" + c.id + (c.royal() ? " royale" : "") + " " + (m == null ? "?" : m.fullName()) + " " + (o == null ? "?" : o.name)
                    + " → " + (t == null ? "?" : t.name) + " : " + (int) c.progress + "/" + (int) c.total()
                    + " blocs, " + c.goods() + " ém. de marchandises (" + c.stacks() + "/" + c.capacity() + " piles" + (c.cart() ? ", charrette" : "") + "), bourse " + c.purse + ", " + c.escorts.size() + " gardes ("
                    + c.sworn.size() + " à demeure)" + contracts[Math.max(0, Math.min(3, c.contract))]
                    + (c.resting() ? ", au marché" : "") + (c.live ? ", visible" : "") + " @" + p.getX() + " " + p.getZ();
            src.sendSuccess(() -> Component.literal(line), false);
            for (java.util.UUID u : c.escorts) {
                fr.colonie.npc.NpcRecord r = fr.colonie.npc.NpcRegistry.get(level.getServer()).find(u);
                if (r == null) continue;
                Site home = r.hall() == null ? null : plan.byHall(r.hall());
                String l2 = "  " + r.fullName() + " niv." + fr.colonie.colony.Ranks.level(r) + (c.sworn.contains(u) ? " (à demeure)" : "")
                        + ", de " + (home == null ? "?" : home.name) + (r.role() != fr.colonie.npc.NpcRole.NONE ? ", " + r.role().name() : "");
                src.sendSuccess(() -> Component.literal(l2), false);
            }
        }
        if (d.all().isEmpty()) src.sendSuccess(() -> Component.literal("Aucune caravane pour l'instant."), false);
        return d.all().size();
    }

    private static int planHere(CommandSourceStack src, int size) {
        ServerLevel level = src.getLevel();
        BlockPos origin = BlockPos.containing(src.getPosition());
        List<Site> sites = ColonieWorld.plan(level, origin, size, false);
        src.sendSuccess(() -> Component.literal("Plan établi : " + sites.size() + " lieux sur " + size + " blocs."), true);
        return sites.size();
    }

    private static int places(CommandSourceStack src, boolean all) {
        ServerLevel level = src.getLevel();
        WorldPlan plan = WorldPlan.get(level);
        if (!plan.planned()) {
            src.sendFailure(Component.translatable("msg.colonie.no_world_plan"));
            return 0;
        }
        ServerPlayer p = src.getPlayer();
        PlayerProfile prof = p == null ? null : PlayerData.get(p);
        BlockPos from = BlockPos.containing(src.getPosition());
        int n = 0;
        for (Site s : plan.sites()) {
            if (!all && (prof == null || !prof.discovered().contains(s.id))) continue;
            int dist = (int) Math.sqrt(s.center.distSqr(from));
            Component line = Component.literal((all ? "#" + s.id + " " : "") + s.name + " ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("(").append(s.kind.displayName()).append(") ").withStyle(ChatFormatting.GRAY))
                    .append(Component.translatable("msg.colonie.site_distance", dist, QuestService.direction(from, s.center)))
                    .append(all ? Component.literal(s.built ? " ✔" : "") : Component.empty());
            src.sendSuccess(() -> line, false);
            n++;
        }
        if (n == 0) src.sendSuccess(() -> Component.translatable("msg.colonie.no_sites_known"), false);
        return n;
    }
}
