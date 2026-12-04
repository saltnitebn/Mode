package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkSite;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Sheep;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Garde : quand la colonie a faim, il chasse (vache, cochon, poulet, mouton adultes, en laissant
 * au moins un animal de l'espèce pour qu'elle se reproduise). La viande tombe au sol et est ramassée.
 */
public class HuntAction extends Action {
    private static final double RANGE = 32;

    public HuntAction(ColonistEntity npc) {
        super(npc);
    }

    private boolean colonyHungry() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null) return false;
        for (NpcRecord r : WorkSite.members(sl, npc.getTownHall())) {
            if (r.food() < 8) return true;
        }
        return false;
    }

    @Nullable
    private Animal prey() {
        List<Animal> animals = npc.level().getEntitiesOfClass(Animal.class, npc.getBoundingBox().inflate(RANGE),
                a -> a.isAlive() && !a.isBaby()
                        && (npc.getTownHall() == null || a.blockPosition().closerThan(npc.getTownHall(), fr.colonie.colony.ColonyData.radius(npc.getTownHall()))) && !a.hasCustomName() && !a.isLeashed()
                        && (a instanceof Cow || a instanceof Pig || a instanceof Chicken || a instanceof Sheep));
        Animal best = null;
        double bestD = Double.MAX_VALUE;
        for (Animal a : animals) {
            long sameKind = animals.stream().filter(o -> o.getType() == a.getType()).count();
            if (sameKind < 2) continue; // on laisse de quoi repeupler
            double d = a.distanceToSqr(npc);
            if (d < bestD) {
                bestD = d;
                best = a;
            }
        }
        return best;
    }

    @Override
    public double score() {
        return colonyHungry() && prey() != null ? 0.55 : 0;
    }

    @Override
    public String key() {
        return "hunt";
    }

    @Override
    protected Status tick() {
        Animal a = prey();
        if (a == null) return Status.FAILURE;
        npc.setTarget(a); // les buts de combat du garde prennent le relais
        return Status.SUCCESS;
    }
}
