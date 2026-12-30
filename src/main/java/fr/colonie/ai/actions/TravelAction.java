package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.world.Caravans;
import fr.colonie.world.Wanderers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** En caravane : le marchand suit la route vers la prochaine ville ; son escorte marche à ses côtés. */
public class TravelAction extends Action {
    @javax.annotation.Nullable
    private BlockPos next;
    private int waited;

    public TravelAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return npc.isTraveller() ? 0.9 : 0;
    }

    @Override
    public String key() {
        return "travel";
    }

    /** Le pas des caravanes ne change pas : leur trajet « sur le papier » est réglé dessus. */
    @Override
    protected double pace() {
        return 1.0;
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl)) return Status.FAILURE;
        if (npc.record().caravan() == Caravans.HOMEWARD) return headHome(sl);
        Caravans data = Caravans.get(sl);
        Caravans.Caravan c = data.byId(npc.record().caravan());
        if (c == null) return Status.FAILURE;
        if (c.resting()) return Status.RUNNING;
        if (npc.getUUID().equals(c.merchant)) {
            // il attend son escorte si elle est restée en arrière (pas indéfiniment)
            boolean behind = false, fight = false;
            for (java.util.UUID u : c.escorts) {
                ColonistEntity e = Wanderers.body(sl, u);
                if (e != null && e.distanceToSqr(npc) > 12 * 12) behind = true;
                if (e != null && e.getTarget() != null && e.getTarget().isAlive()) fight = true;
            }
            if (fight) {
                // on se bat autour de lui : il ne bouge pas
                waited = 0;
                npc.getNavigation().stop();
                return Status.RUNNING;
            }
            if (c.donkey != null && sl.getEntity(c.donkey) instanceof net.minecraft.world.entity.LivingEntity d
                    && d.isAlive() && d.distanceToSqr(npc) > 10 * 10) behind = true;
            // le joueur qui l'escorte : il l'attend (plus longtemps)
            net.minecraft.server.level.ServerPlayer guard = Caravans.contractor(sl, c);
            boolean playerBehind = guard != null && guard.distanceToSqr(npc) > 16 * 16 && guard.distanceToSqr(npc) < 96 * 96;
            if (playerBehind && waited < 900) {
                waited++;
                npc.getNavigation().stop();
                npc.getLookControl().setLookAt(guard, 30f, 30f);
                return Status.RUNNING;
            }
            if (behind && waited < 300) {
                waited++;
                npc.getNavigation().stop();
                return Status.RUNNING;
            }
            if (!behind && !playerBehind) waited = 0;
            if (Caravans.camping(sl, c)) {
                // la nuit : on s'arrête au bord de la route, autour du feu
                npc.getNavigation().stop();
                Caravans.lightCamp(sl, c, npc);
                if (c.fire != null) npc.getLookControl().setLookAt(c.fire.getX() + 0.5, c.fire.getY() + 0.5, c.fire.getZ() + 0.5);
                return Status.RUNNING;
            }
            // le point visé, quelques blocs plus loin sur la route, est remis à jour de temps en temps
            if (next == null || ticks % 60 == 0 || npc.distanceToSqr(next.getX() + 0.5, npc.getY(), next.getZ() + 0.5) < 9) {
                next = data.nextStep(sl, c);
            }
            if (next != null && !moveNear(next, 2.0)) unstuck(next);
            if (sl.isRaining()) npc.getNavigation().setSpeedModifier(0.7); // la boue, la pluie : on avance moins vite
            return ticks > 1200 ? Status.SUCCESS : Status.RUNNING;
        }
        // escorte : sur les talons du marchand
        ColonistEntity m = Wanderers.body(sl, c.merchant);
        if (m == null) return Status.FAILURE;
        double d = npc.distanceToSqr(m);
        if (d > 28 * 28 && !sl.hasNearbyAlivePlayer(npc.getX(), npc.getY(), npc.getZ(), 32)) {
            // perdu dans les bois, loin des regards : il rejoint la caravane
            BlockPos p = Wanderers.surface(sl, m.getBlockX() + (npc.getId() % 2 == 0 ? 2 : -2), m.getBlockZ());
            if (!Wanderers.dry(sl, p) || Math.abs(p.getY() - m.getBlockY()) > 3) p = m.blockPosition();
            npc.getNavigation().stop();
            npc.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        } else if (d > 20 * 20) {
            // trop loin pour un seul trajet : par étapes de quatorze pas vers lui
            if (ticks % 20 == 0 || ticks % 5 == 0 && npc.getNavigation().isDone()) {
                net.minecraft.world.phys.Vec3 dir = m.position().subtract(npc.position()).multiply(1, 0, 1).normalize().scale(14);
                BlockPos p = Wanderers.surface(sl, (int) Math.floor(npc.getX() + dir.x), (int) Math.floor(npc.getZ() + dir.z));
                npc.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.25);
            }
        } else if (d > 4 * 4) {
            if (ticks % 10 == 0 || ticks % 5 == 0 && npc.getNavigation().isDone()) npc.getNavigation().moveTo(m, d > 10 * 10 ? 1.25 : 1.05);
        } else {
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(m, 30f, 30f);
        }
        return ticks > 1200 ? Status.SUCCESS : Status.RUNNING;
    }

    /** Il rentre chez lui (ou rejoint sa nouvelle colonie) : on le voit s'éloigner dans cette direction. */
    private Status headHome(ServerLevel sl) {
        BlockPos hall = npc.record().hall();
        if (hall == null) return Status.FAILURE;
        if (ticks % 40 == 1 || ticks % 5 == 0 && npc.getNavigation().isDone()) {
            net.minecraft.world.phys.Vec3 dir = net.minecraft.world.phys.Vec3.atBottomCenterOf(hall).subtract(npc.position()).multiply(1, 0, 1);
            if (dir.length() < 6) return Status.SUCCESS;
            dir = dir.normalize().scale(Math.min(14, dir.length()));
            BlockPos p = Wanderers.surface(sl, (int) Math.floor(npc.getX() + dir.x), (int) Math.floor(npc.getZ() + dir.z));
            if (fr.colonie.ai.PathBudget.take(sl)) npc.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, pace());
        }
        return ticks > 1200 ? Status.SUCCESS : Status.RUNNING;
    }
}
