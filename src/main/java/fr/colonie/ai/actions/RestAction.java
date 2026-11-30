package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;

/** La nuit, on rentre près de l'hôtel de ville et on se repose (les gardes, eux, veillent). */
public class RestAction extends Action {
    public RestAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return npc.level().isNight() ? 0.8 : 0;
    }

    @Override
    public String key() {
        return "rest";
    }

    @Override
    protected Status tick() {
        if (!npc.level().isNight()) return Status.SUCCESS;
        BlockPos hall = npc.getTownHall();
        if (hall != null && !moveNear(hall, 5.0)) return Status.RUNNING;
        npc.getNavigation().stop();
        return Status.RUNNING;
    }
}
