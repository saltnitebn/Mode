package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Garrison;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.world.GarrisonService;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;

/** Garde en faction à une porte : il rejoint son poste, puis s'y tient droit, le regard vers la campagne. */
public class GateWatchAction extends Action {
    @Nullable
    private Garrison.Post post;
    private float glance;
    private int index = -1;

    public GateWatchAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        Garrison.Assignment a = GarrisonService.duty(npc);
        return a != null && a.duty() == Garrison.Duty.GATE ? 0.85 : 0;
    }

    @Override
    public String key() {
        return "gate";
    }

    @Override
    public void start() {
        npc.equip(ToolKind.SWORD::matches);
        Garrison.Assignment a = GarrisonService.duty(npc);
        ColonyData.Colony c = npc.colony();
        if (a == null || c == null || c.garrison == null || a.index() >= c.garrison.posts.size()) return;
        index = a.index();
        post = c.garrison.posts.get(index);
    }

    @Override
    protected Status tick() {
        if (post == null) return Status.FAILURE;
        Garrison.Assignment a = GarrisonService.duty(npc);
        if (a == null || a.duty() != Garrison.Duty.GATE || a.index() != index) return Status.SUCCESS; // relevé, ou changé de poste
        BlockPos p = post.pos();
        if (!moveNear(p, 0.9)) {
            unstuck(p);
            return ticks > 1600 ? Status.SUCCESS : Status.RUNNING;
        }
        // au poste : face à la campagne, un coup d'œil de temps en temps
        if (ticks % 80 == 0) glance = npc.getRandom().nextInt(5) == 0 ? (npc.getRandom().nextFloat() - 0.5f) * 90f : 0f;
        float yaw = post.yaw() + glance;
        double lx = p.getX() + 0.5 - Mth.sin(yaw * Mth.DEG_TO_RAD) * 8;
        double lz = p.getZ() + 0.5 + Mth.cos(yaw * Mth.DEG_TO_RAD) * 8;
        npc.getLookControl().setLookAt(lx, npc.getEyeY(), lz);
        if (glance == 0f) {
            npc.setYRot(post.yaw());
            npc.yBodyRot = post.yaw();
        }
        return ticks > 2400 ? Status.SUCCESS : Status.RUNNING;
    }
}
