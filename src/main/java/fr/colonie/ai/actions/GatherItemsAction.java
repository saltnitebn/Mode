package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;

/** Ramasser ce qui traîne près de son lieu de travail (pousses et pommes tombées des arbres, butin…). */
public class GatherItemsAction extends Action {
    private static final double RANGE = 14;
    @Nullable
    private ItemEntity target;

    public GatherItemsAction(ColonistEntity npc) {
        super(npc);
    }

    @Nullable
    private ItemEntity find() {
        BlockPos center = npc.record().workplace() != null ? npc.record().workplace() : npc.blockPosition();
        List<ItemEntity> items = npc.level().getEntitiesOfClass(ItemEntity.class,
                new net.minecraft.world.phys.AABB(center).inflate(RANGE, 6, RANGE),
                e -> e.isAlive() && !e.hasPickUpDelay() && npc.wantsToPickUp(e.getItem()));
        return items.stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(npc))).orElse(null);
    }

    @Override
    public double score() {
        return npc.emptySlots() > 2 && find() != null ? 0.25 : 0;
    }

    @Override
    public String key() {
        return "gather";
    }

    @Override
    public void start() {
        target = find();
    }

    @Override
    protected Status tick() {
        if (target == null || !target.isAlive()) {
            target = find();
            if (target == null) return Status.SUCCESS;
        }
        moveNear(target.blockPosition(), 1.0);
        return ticks > 600 ? Status.SUCCESS : Status.RUNNING;
    }
}
