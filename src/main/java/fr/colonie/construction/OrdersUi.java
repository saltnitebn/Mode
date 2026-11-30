package fr.colonie.construction;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.network.BuildOrderEditPayload;
import fr.colonie.core.network.BuildOrdersPayload;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Côté serveur de l'écran des ordres : contenu affiché et modifications. */
public final class OrdersUi {
    private OrdersUi() {}

    public static List<Component> status(ServerLevel level, ColonyData.Colony c) {
        List<Component> out = new ArrayList<>();
        Project p = c.project;
        if (p == null) {
            BuildOrder o = ConstructionService.current(level, c);
            out.add(Component.translatable(o == null ? "build.colonie.idle" : "build.colonie.next", o == null ? "" : o.type.displayName(o.job))
                    .withStyle(ChatFormatting.GRAY));
        } else {
            int pct = 0;
            if (p.type != BuildingType.UPGRADE) {
                var all = ConstructionService.steps(level, c, p);
                int done = p.step;
                for (int i = p.step; i < all.size(); i++) if (ConstructionService.satisfied(level, all.get(i))) done++;
                pct = all.isEmpty() ? 0 : Math.min(100, done * 100 / all.size());
            }
            out.add(Component.translatable("build.colonie.current", p.type.displayName(p.job), pct, p.origin.toShortString())
                    .withStyle(ChatFormatting.AQUA));
            if (p.type != BuildingType.UPGRADE) {
                var steps = ConstructionService.steps(level, c, p);
                if (p.step < steps.size()) {
                    var st = steps.get(p.step);
                    out.add(Component.translatable("build.colonie.next_block",
                            st.state() == null ? Component.translatable("build.colonie.clearing") : st.state().getBlock().getName(),
                            st.pos().toShortString()).withStyle(ChatFormatting.DARK_AQUA));
                }
            }
            if (p.missing != null) {
                out.add(Component.translatable("build.colonie.waiting", p.missingCount, p.missing.getDescription())
                        .withStyle(ChatFormatting.GOLD));
            }
        }
        out.add(Component.translatable("build.colonie.beds", ConstructionService.freeBeds(level, c)).withStyle(ChatFormatting.DARK_GRAY));
        return out;
    }

    public static List<Component> orders(ServerLevel level, ColonyData.Colony c) {
        List<Component> out = new ArrayList<>();
        long day = fr.colonie.npc.NpcInteractions.today(level);
        int i = 1;
        for (BuildOrder o : c.orders) {
            Component count = o.type == BuildingType.UPGRADE ? Component.translatable("build.colonie.level", o.count)
                    : o.count < 0 ? Component.translatable("build.colonie.auto") : Component.literal(o.built + "/" + o.count);
            boolean done = ConstructionService.done(level, c, o);
            MutableComponent line = Component.literal(i++ + ". ").append(o.type.displayName(o.job)).append(" – ").append(count);
            if (o.type != BuildingType.UPGRADE) line.append(" – ").append(o.placement.displayName());
            if (done) line.append(Component.translatable("build.colonie.done_tag").withStyle(ChatFormatting.GREEN));
            else if (o.blockedUntil > day) line.append(Component.translatable("build.colonie.blocked_tag").withStyle(ChatFormatting.RED));
            out.add(line.withStyle(done ? ChatFormatting.GRAY : ChatFormatting.WHITE));
        }
        return out;
    }

    public static void open(ServerPlayer p, ColonistEntity builder) {
        ColonyData.Colony c = builder.colony();
        if (c == null) return;
        ServerLevel level = p.serverLevel();
        PacketDistributor.sendToPlayer(p, new BuildOrdersPayload(builder.getId(), status(level, c), orders(level, c)));
    }

    public static void edit(ServerPlayer p, BuildOrderEditPayload e) {
        ServerLevel level = p.serverLevel();
        if (!(level.getEntity(e.entityId()) instanceof ColonistEntity b) || b.distanceToSqr(p) > 12 * 12) return;
        ColonyData.Colony c = b.colony();
        if (c == null || !c.isLord(p.getUUID())) return;
        switch (e.op()) {
            case 0 -> {
                BuildingType t = BuildingType.byId(e.part(0));
                if (t == null || c.orders.size() >= 20) break;
                JobType job = t.needsJob ? JobType.byName(e.part(1)) : null;
                if (t.needsJob && job == null) break;
                int count = t == BuildingType.UPGRADE ? Math.max(2, Math.min(3, e.count()))
                        : t == BuildingType.HOUSE && e.count() < 0 ? -1 : Math.max(1, Math.min(20, e.count()));
                c.orders.add(new BuildOrder(t, job, count, Placement.byId(e.part(2))));
            }
            case 1 -> {
                if (e.index() >= 0 && e.index() < c.orders.size()) c.orders.remove(e.index());
            }
            case 2 -> {
                if (e.index() > 0 && e.index() < c.orders.size()) c.orders.add(e.index() - 1, c.orders.remove(e.index()));
            }
            case 3 -> c.project = null;
            default -> {
            }
        }
        // un ordre retiré débloque les autres
        for (BuildOrder o : c.orders) o.blockedUntil = 0;
        ColonyData.get(level).markDirty();
        open(p, b);
    }
}
