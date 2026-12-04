package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Garrison;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.world.GarrisonService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Ronde de la garde, à deux : le chef de patrouille va de point en point le long de sa ronde (les remparts,
 * le parvis…) en marquant une pause à chacun ; son second le suit à deux pas.
 */
public class PatrolRouteAction extends Action {
    private static final String NEXT = "patrol_next";

    @Nullable
    private List<BlockPos> route;
    @Nullable
    private Entity leader;
    private int pause;
    @Nullable
    private Garrison.Assignment started;

    public PatrolRouteAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        Garrison.Assignment a = GarrisonService.duty(npc);
        return a != null && (a.duty() == Garrison.Duty.PATROL || a.duty() == Garrison.Duty.FOLLOW
                || a.duty() == Garrison.Duty.SHUTTLE) ? 0.85 : 0;
    }

    @Override
    public String key() {
        return "patrol_route";
    }

    @Override
    public void start() {
        npc.equip(ToolKind.SWORD::matches);
        Garrison.Assignment a = GarrisonService.duty(npc);
        ColonyData.Colony c = npc.colony();
        if (a == null || c == null || c.garrison == null) return;
        started = a;
        if (a.duty() == Garrison.Duty.FOLLOW) {
            if (a.leader() != null && npc.level() instanceof ServerLevel sl) leader = sl.getEntity(a.leader());
            return;
        }
        if (a.duty() == Garrison.Duty.SHUTTLE) {
            // d'une porte à l'autre, tant que la garde n'est pas au complet
            if (a.index() >= c.garrison.posts.size() || a.start() >= c.garrison.posts.size()) return;
            route = List.of(c.garrison.posts.get(a.index()).pos(), c.garrison.posts.get(a.start()).pos());
            Object next = npc.brain().memory().get(NEXT);
            if (!(next instanceof Integer) || (Integer) next >= route.size()) npc.brain().memory().put(NEXT, 0);
            return;
        }
        if (a.index() >= c.garrison.routes.size()) return;
        route = c.garrison.routes.get(a.index());
        Object next = npc.brain().memory().get(NEXT);
        if (!(next instanceof Integer) || (Integer) next >= route.size()) {
            npc.brain().memory().put(NEXT, Math.floorMod(a.start(), Math.max(1, route.size())));
        }
    }

    @Override
    protected Status tick() {
        Garrison.Assignment a = GarrisonService.duty(npc);
        if (a == null || !a.equals(started)) return Status.SUCCESS; // la garde a été réorganisée
        if (leader != null) return follow();
        if (route == null || route.isEmpty()) return Status.FAILURE;
        int i = (Integer) npc.brain().memory().getOrDefault(NEXT, 0);
        if (pause > 0) {
            pause--;
            if (pause % 30 == 0) {
                float yaw = npc.getRandom().nextFloat() * 360f;
                npc.getLookControl().setLookAt(npc.getX() + Math.sin(yaw) * 6, npc.getEyeY(), npc.getZ() + Math.cos(yaw) * 6);
            }
            return Status.RUNNING;
        }
        BlockPos target = route.get(i % route.size());
        if (moveNear(target, 2.5)) {
            npc.brain().memory().put(NEXT, (i + 1) % route.size());
            pause = 40 + npc.getRandom().nextInt(40);
        } else {
            unstuck(target);
        }
        return ticks > 3000 ? Status.SUCCESS : Status.RUNNING;
    }

    /** Le second : derrière son chef, à deux pas. */
    private Status follow() {
        if (!leader.isAlive() || leader.distanceToSqr(npc) > 64 * 64) return Status.FAILURE;
        Vec3 back = leader.getLookAngle().multiply(1, 0, 1).normalize().scale(-2.0);
        BlockPos spot = BlockPos.containing(leader.position().add(back));
        if (moveNear(spot, 1.6)) npc.getLookControl().setLookAt(leader, 30f, 30f);
        else unstuck(spot);
        return ticks > 3000 ? Status.SUCCESS : Status.RUNNING;
    }
}
