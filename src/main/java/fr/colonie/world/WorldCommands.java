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
                                    return 1;
                                }))));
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
