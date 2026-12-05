package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkDay;
import fr.colonie.health.Epidemics;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.population.PopulationService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Malade, on garde le lit : on ne va ni au travail, ni à la taverne. On rentre chez soi et l'on se couche (la nuit,
 * c'est {@link RestAction} qui s'en charge). On se lève seulement pour manger. Le guérisseur vient au chevet.
 */
public class SickAction extends Action {
    public SickAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "sick";
    }

    @Override
    public double score() {
        NpcRecord r = npc.record();
        if (!r.sick() || npc.isDowned() || WorkDay.night(npc.level())) return 0;
        if (r.food() < 6) return 0; // la faim d'abord : il se lève pour manger
        return 0.88;
    }

    @Override
    protected Status tick() {
        NpcRecord r = npc.record();
        if (!r.sick() || WorkDay.night(npc.level())) return Status.SUCCESS;
        if (r.food() < 6) return Status.SUCCESS;
        BlockPos bed = PopulationService.ensureHome(npc);
        if (bed != null && npc.level().isLoaded(bed)) {
            if (npc.isSleeping()) return Status.RUNNING;
            if (!moveNear(bed, 2.0)) return ticks > travelLimit(bed) ? Status.FAILURE : Status.RUNNING;
            npc.startSleeping(bed); // alité
            return Status.RUNNING;
        }
        BlockPos house = r.house() != null ? r.house() : r.workplace() != null ? r.workplace() : npc.getTownHall();
        if (house != null && !moveNear(house, 2.5)) return ticks > travelLimit(house) ? Status.FAILURE : Status.RUNNING;
        npc.getNavigation().stop();
        return Status.RUNNING;
    }

    @Override
    public void stop() {
        if (npc.isSleeping()) npc.stopSleeping();
        super.stop();
    }

    @Override
    public Component detail() {
        var d = Epidemics.illness(npc.record());
        return d == null ? null : d.displayName();
    }
}
