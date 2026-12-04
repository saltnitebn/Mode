package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;

/** Garde : patrouille d'un point à l'autre de la colonie, de jour comme de nuit (il attaque les monstres qu'il voit). */
public class PatrolAction extends Action {
    @Nullable
    private BlockPos point;

    public PatrolAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return 0.3;
    }

    @Override
    public String key() {
        return "patrol";
    }

    @Override
    public void start() {
        npc.equip(ToolKind.SWORD::matches);
        BlockPos hall = npc.getTownHall();
        if (hall == null) return;
        int r = Math.max(8, ColonyData.radius(npc.getTownHall()) / 2);
        int x = hall.getX() + npc.getRandom().nextInt(2 * r + 1) - r;
        int z = hall.getZ() + npc.getRandom().nextInt(2 * r + 1) - r;
        point = new BlockPos(x, npc.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    @Override
    protected Status tick() {
        if (point == null) return Status.FAILURE;
        if (!moveNear(point, 3.0)) return ticks > 600 ? Status.SUCCESS : Status.RUNNING;
        return ticks > 80 + npc.getRandom().nextInt(80) ? Status.SUCCESS : Status.RUNNING;
    }
}
