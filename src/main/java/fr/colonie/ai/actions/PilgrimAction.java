package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.social.Religion;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * Un pèlerin arrivé au sanctuaire, sous les yeux d'un joueur : il va à l'église et y prie, jusqu'à ce qu'il reparte
 * (voir {@link Religion}, qui le renvoie chez lui à pied).
 */
public class PilgrimAction extends Action {
    @Nullable
    private BlockPos spot;

    public PilgrimAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "pilgrimage";
    }

    @Override
    public double score() {
        return npc.record().caravan() == Religion.PILGRIM ? 0.5 : 0;
    }

    @Override
    public void start() {
        spot = null;
        if (!(npc.level() instanceof ServerLevel sl)) return;
        Religion.Pilgrim p = Religion.pilgrim(sl, npc.getUUID());
        if (p == null) return;
        Religion.Church ch = Religion.church(sl, p.shrine);
        BlockPos centre = ch != null ? ch.nave() : p.shrine;
        int h = npc.getUUID().hashCode();
        spot = centre.offset(Math.floorMod(h, 7) - 3, 0, Math.floorMod(h >> 8, 7) - 3);
    }

    @Override
    protected Status tick() {
        if (spot == null) return ticks > 200 ? Status.FAILURE : Status.RUNNING;
        if (npc.record().caravan() != Religion.PILGRIM) return Status.SUCCESS;
        if (!moveNear(spot, 3.0)) return Status.RUNNING;
        npc.getLookControl().setLookAt(Vec3.atCenterOf(spot.above()));
        npc.setShiftKeyDown((ticks / 120) % 2 == 0); // il prie, agenouillé
        return Status.RUNNING;
    }

    @Override
    public void stop() {
        npc.setShiftKeyDown(false);
        super.stop();
    }

    @Override
    public Component detail() {
        return Component.translatable("pilgrim.colonie.praying");
    }
}
