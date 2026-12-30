package fr.colonie.ai;

import fr.colonie.npc.ColonistEntity;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/** Branche le cerveau utilitaire dans le système de buts de Minecraft. */
public class BrainGoal extends Goal {
    private final ColonistEntity npc;

    public BrainGoal(ColonistEntity npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return (npc.getTownHall() != null || npc.ephemeral()) && npc.getTarget() == null && !npc.isDowned() && !npc.isCompanion();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (npc.attention().busy()) { // un joueur lui parle : son travail attend, il le reprendra où il en était
            npc.attention().listen();
            return;
        }
        long t0 = System.nanoTime();
        npc.brain().tick();
        fr.colonie.core.Perf.add("habitants (décisions, chemins)", System.nanoTime() - t0);
    }

    @Override
    public void stop() {
        npc.brain().interrupt();
    }
}
