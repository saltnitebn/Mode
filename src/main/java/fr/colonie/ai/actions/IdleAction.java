package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkDay;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Flâner quand il n'y a rien à faire : près de son lieu de travail pendant la journée, chez soi le soir et à
 * l'aube. L'enfant apprenti passe la journée à l'atelier de son maître ; les autres enfants près d'un parent au
 * travail (ils apprennent le métier), sinon près de la maison.
 */
public class IdleAction extends Action {
    public IdleAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return 0.05;
    }

    @Override
    public String key() {
        return "idle";
    }

    @Nullable
    private BlockPos goal;
    /** Loin de là où il veut être (sorti de chez lui, la mère partie aux champs…) : il y va d'abord. */
    private boolean travelling;
    private boolean atDesk;
    private int strollStart;

    @Override
    protected Status tick() {
        if (ticks == 1) {
            goal = target();
            if (goal == null) return Status.SUCCESS;
            // le banquier ne flâne pas : il attend les clients derrière son guichet
            atDesk = npc.record().role() == fr.colonie.npc.NpcRole.BANKER && goal.equals(npc.record().workplace());
            travelling = atDesk || npc.blockPosition().distSqr(goal) > 12 * 12;
            if (!travelling) stroll();
        }
        if (travelling) {
            if (!moveNear(goal, atDesk ? 1.0 : 6.0)) return ticks > travelLimit(goal) ? Status.SUCCESS : Status.RUNNING;
            travelling = false;
            if (atDesk) strollStart = ticks;
            else stroll();
        }
        return ticks - strollStart > 120 ? Status.SUCCESS : Status.RUNNING;
    }

    /** Quelques pas tranquilles du côté de là où il veut être. */
    private void stroll() {
        strollStart = ticks;
        Vec3 p = LandRandomPos.getPosTowards(npc, 6, 3, Vec3.atBottomCenterOf(goal));
        if (p != null) npc.getNavigation().moveTo(p.x, p.y, p.z, 0.7);
    }

    private BlockPos target() {
        NpcRecord r = npc.record();
        if (r.hunting() != null) return r.workplace() != null ? r.workplace() : npc.getTownHall(); // chasseur de primes
        boolean work = WorkDay.workTime(npc.level());
        if (fr.colonie.population.Corners.homeless(r) && (!work || r.job() == null)) {
            // un sans-abri désœuvré ne traîne pas sur la place : il se tient à l'angle d'un mur
            BlockPos corner = fr.colonie.population.Corners.find(npc);
            if (corner != null) return corner;
        }
        if (npc.isChild()) {
            if (work && npc.level() instanceof ServerLevel sl) {
                // l'apprenti passe la journée à l'atelier de son maître
                BlockPos shop = fr.colonie.population.Apprenticeship.workshopOf(sl, r);
                if (shop != null) return shop;
            }
            if (work) {
                BlockPos parent = parentAtWork(r);
                if (parent != null) return parent;
            }
            return r.home() != null ? r.home() : npc.getTownHall();
        }
        if (!work && r.home() != null) return r.home(); // la journée finie, on rentre chez soi
        return r.workplace() != null ? r.workplace() : npc.getTownHall();
    }

    /** Le lieu de travail de sa mère ou de son père (dans la même ville), ou null. */
    @Nullable
    private BlockPos parentAtWork(NpcRecord r) {
        if (!(npc.level() instanceof ServerLevel sl)) return null;
        for (UUID id : new UUID[]{r.mother(), r.father()}) {
            if (id == null) continue;
            NpcRecord p = NpcRegistry.get(sl.getServer()).find(id);
            if (p != null && p.status() == NpcRecord.Status.VIVANT && p.workplace() != null && p.home() != null
                    && p.hall() != null && p.hall().equals(r.hall()) && p.caravan() == 0 && p.companion() == null) {
                return p.workplace();
            }
        }
        return null;
    }
}
