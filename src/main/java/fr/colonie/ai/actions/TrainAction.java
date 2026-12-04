package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Garrison;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.world.GarrisonService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.SwordItem;

import javax.annotation.Nullable;

/** Recrue à la caserne : devant son mannequin de paille, elle frappe à l'épée de bois, encore et encore. */
public class TrainAction extends Action {
    @Nullable
    private Garrison.Post spot;
    private int nextSwing;
    private int index = -1;

    public TrainAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        if (fr.colonie.ai.WorkDay.night(npc.level())) return 0; // les recrues dorment la nuit
        Garrison.Assignment a = GarrisonService.duty(npc);
        return a != null && a.duty() == Garrison.Duty.TRAIN ? 0.75 : 0;
    }

    @Override
    public String key() {
        return "train";
    }

    @Override
    public void start() {
        npc.equip(s -> s.getItem() instanceof SwordItem);
        Garrison.Assignment a = GarrisonService.duty(npc);
        ColonyData.Colony c = npc.colony();
        if (a == null || c == null || c.garrison == null || c.garrison.dummies.isEmpty()) return;
        index = a.index();
        spot = c.garrison.dummies.get(index % c.garrison.dummies.size());
    }

    @Override
    protected Status tick() {
        if (spot == null) return Status.FAILURE;
        if (fr.colonie.ai.WorkDay.night(npc.level())) return Status.SUCCESS;
        Garrison.Assignment a = GarrisonService.duty(npc);
        if (a == null || a.duty() != Garrison.Duty.TRAIN || a.index() != index) return Status.SUCCESS; // formé, ou autre mannequin
        BlockPos p = spot.pos();
        if (!moveNear(p, 0.9)) {
            unstuck(p);
            return ticks > 1600 ? Status.SUCCESS : Status.RUNNING;
        }
        // le mannequin est à deux pas devant (vers le nord)
        double dx = p.getX() + 0.5, dz = p.getZ() + 0.5 - 2;
        npc.getLookControl().setLookAt(dx, p.getY() + 1.5, dz);
        if (--nextSwing <= 0) {
            npc.swing(InteractionHand.MAIN_HAND);
            if (npc.level() instanceof ServerLevel sl) {
                boolean hit = npc.getRandom().nextInt(3) > 0;
                sl.playSound(null, npc.blockPosition(), hit ? SoundEvents.PLAYER_ATTACK_WEAK : SoundEvents.PLAYER_ATTACK_NODAMAGE,
                        SoundSource.NEUTRAL, 0.35f, 0.9f + npc.getRandom().nextFloat() * 0.2f);
                if (hit) {
                    sl.sendParticles(ParticleTypes.CRIT, dx, p.getY() + 1.6, dz + 0.4, 3, 0.15, 0.2, 0.15, 0.05);
                    // chaque coup au but apprend un peu (jusqu'au niveau 20 : au-delà, il faut de vrais combats)
                    int up = fr.colonie.colony.Ranks.train(npc.record(), 1);
                    if (up > 0) {
                        fr.colonie.colony.Ranks.applyStats(npc, up);
                        npc.refreshName();
                        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, npc.getX(), npc.getY() + 2.1, npc.getZ(), 6, 0.3, 0.2, 0.3, 0.0);
                    }
                }
            }
            nextSwing = 12 + npc.getRandom().nextInt(18);
        }
        return ticks > 2400 ? Status.SUCCESS : Status.RUNNING;
    }
}
