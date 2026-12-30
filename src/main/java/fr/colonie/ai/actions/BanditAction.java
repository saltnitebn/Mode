package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.world.Bandits;
import fr.colonie.world.Wanderers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;

/**
 * La vie d'un bandit : au camp, il flâne autour du feu ; en embuscade, il fond sur le marchand de la caravane ;
 * pendant une attaque, il marche sur l'hôtel de ville et s'en prend à qui il croise.
 */
public class BanditAction extends Action {
    @Nullable
    private BlockPos wander;
    private int pause;
    private boolean passedGate;

    public BanditAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return npc.isBandit() ? 0.9 : 0;
    }

    @Override
    public String key() {
        return "bandit";
    }

    @Override
    protected double pace() {
        return 1.0;
    }

    /** Un rempart arrête les brigands : il faut forcer la porte. */
    @Override
    protected boolean climbs() {
        return false;
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl)) return Status.FAILURE;
        Bandits.Clan c = Bandits.get(sl).byId(npc.record().clan());
        if (c == null) return Status.FAILURE;
        if (c.order == Bandits.ORDER_AMBUSH) {
            ColonistEntity m = Wanderers.body(sl, c.ambushMerchant);
            if (m != null && !m.isDowned()) {
                if (npc.distanceToSqr(m) < 14 * 14) {
                    if (npc.getTarget() == null || !npc.getTarget().isAlive()) npc.setTarget(m);
                } else if (ticks % 20 == 1 || ticks % 5 == 0 && npc.getNavigation().isDone()) {
                    npc.getNavigation().moveTo(m, 1.15);
                }
                return Status.RUNNING;
            }
        }
        if (c.order == Bandits.ORDER_HOLDUP && c.party.contains(npc.getUUID())
                && c.prey != null && sl.getPlayerByUUID(c.prey) instanceof net.minecraft.world.entity.player.Player prey && prey.isAlive()) {
            if (npc.distanceToSqr(prey) < 16 * 16) {
                if (npc.getTarget() == null || !npc.getTarget().isAlive()) npc.setTarget(prey);
            } else if (ticks % 20 == 1 || ticks % 5 == 0 && npc.getNavigation().isDone()) {
                npc.getNavigation().moveTo(prey, 1.15);
            }
            return Status.RUNNING;
        }
        if (c.order == Bandits.ORDER_RAID && c.raidHall != null) {
            // d'abord forcer la porte, puis marcher sur l'hôtel de ville
            if (c.raidGate != null && !passedGate
                    && npc.blockPosition().distSqr(c.raidHall) + 9 < c.raidGate.distSqr(c.raidHall)) {
                passedGate = true; // déjà dans les murs
            }
            if (c.raidGate != null && !passedGate) {
                passedGate = moveNear(c.raidGate, 3);
                if (!passedGate) unstuck(c.raidGate);
            } else {
                moveNear(c.raidHall, 4);
            }
            return Status.RUNNING;
        }
        // au camp
        if (pause > 0) {
            pause--;
            return Status.RUNNING;
        }
        if (wander == null || moveNear(wander, 1.5)) {
            if (wander != null) {
                pause = 60 + npc.getRandom().nextInt(200);
                // regarder le feu
                npc.getLookControl().setLookAt(c.camp.getX() + 0.5, c.camp.getY() + 0.5, c.camp.getZ() + 0.5);
            }
            int r = sl.isNight() ? 3 : 8;
            wander = Wanderers.surface(sl, c.camp.getX() - r + npc.getRandom().nextInt(2 * r + 1),
                    c.camp.getZ() - r + npc.getRandom().nextInt(2 * r + 1));
        }
        if (moveTicks() > 300) wander = null;
        return ticks > 2400 ? Status.SUCCESS : Status.RUNNING;
    }
}
