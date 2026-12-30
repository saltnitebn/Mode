package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.population.PopulationService;
import net.minecraft.core.BlockPos;

/**
 * La nuit (d'après l'horloge, voir {@link fr.colonie.ai.WorkDay}) : ceux qui ont un lit rentrent s'y coucher ;
 * ceux qui ont un foyer sans lit libre (un enfant dans une maison pleine, un réfugié quand le refuge est plein)
 * dorment chez eux, par terre ; les sans-abri dans l'angle d'un mur (voir {@link fr.colonie.population.Corners}). Les gardes, eux, veillent.
 */
public class RestAction extends Action {
    /** L'angle de mur du sans-abri pour cette nuit. */
    @javax.annotation.Nullable
    private BlockPos corner;
    private int cornerTries, cornerSince;

    public RestAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return fr.colonie.ai.WorkDay.night(npc.level()) ? 0.8 : 0;
    }

    @Override
    public String key() {
        return "rest";
    }

    @Override
    protected Status tick() {
        if (!fr.colonie.ai.WorkDay.night(npc.level())) return Status.SUCCESS;
        BlockPos bed = PopulationService.ensureHome(npc);
        if (bed != null && npc.level().isLoaded(bed)) {
            if (npc.isSleeping()) return Status.RUNNING;
            if (!moveNear(bed, 2.0)) return Status.RUNNING;
            npc.startSleeping(bed);
            return Status.RUNNING;
        }
        BlockPos house = npc.record().house();
        if (house != null && npc.level().isLoaded(house)) {
            if (!moveNear(house, 2.5)) return ticks > 1200 ? Status.FAILURE : Status.RUNNING;
            npc.getNavigation().stop();
            return Status.RUNNING;
        }
        if (fr.colonie.population.Corners.homeless(npc.record())) {
            // sans-abri : à l'angle d'un mur, au pied des remparts s'il y en a
            if (corner == null && cornerTries < 3) {
                corner = fr.colonie.population.Corners.find(npc);
                cornerTries++;
                cornerSince = ticks;
            }
            if (corner != null) {
                if (npc.blockPosition().distSqr(corner) > 2 && !moveNear(corner, 1.0)) {
                    if (ticks - cornerSince > travelLimit(corner)) { // inaccessible : un autre
                        fr.colonie.population.Corners.unreachable(npc);
                        corner = null;
                    }
                    return Status.RUNNING;
                }
                npc.getNavigation().stop();
                return Status.RUNNING;
            }
        }
        // gens de passage : près de leur lieu de travail (pas tous en tas devant l'hôtel de ville)
        BlockPos spot = npc.record().workplace() != null ? npc.record().workplace() : npc.getTownHall();
        if (spot != null && !moveNear(spot, 5.0)) return Status.RUNNING;
        npc.getNavigation().stop();
        return Status.RUNNING;
    }

    @Override
    public void stop() {
        if (npc.isSleeping()) npc.stopSleeping();
        super.stop();
    }
}
