package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;

/** Flâner près de son lieu de travail quand il n'y a rien à faire. */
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

    @Override
    protected Status tick() {
        if (ticks == 1) {
            BlockPos wp = npc.record().workplace() != null ? npc.record().workplace() : npc.getTownHall();
            if (wp != null) {
                Vec3 p = LandRandomPos.getPosTowards(npc, 6, 3, Vec3.atBottomCenterOf(wp));
                if (p != null) npc.getNavigation().moveTo(p.x, p.y, p.z, 0.7);
            }
        }
        return ticks > 120 ? Status.SUCCESS : Status.RUNNING;
    }
}
