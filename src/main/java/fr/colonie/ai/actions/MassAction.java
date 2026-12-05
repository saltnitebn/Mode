package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.social.Religion;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * La messe, le dimanche et les jours saints (8 h – 10 h 30) : le prêtre à l'autel (son lieu de travail dans
 * l'église), les fidèles dans la nef autour de lui. À la quête, chacun donne selon sa bourse, de sa bourse à celle
 * du prêtre (voir {@link Religion#collect}). Rien ne se crée.
 */
public class MassAction extends Action {
    @Nullable
    private Religion.Church church;
    @Nullable
    private BlockPos spot;
    private boolean priest;
    private boolean gave;
    private boolean rang;

    public MassAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "mass";
    }

    @Override
    public double score() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null || npc.isDowned()) return 0;
        if (!Religion.churchTime(sl)) return 0;
        if (npc.record().sick()) return 0; // malade, on garde le lit (le prêtre aussi)
        Religion.Church ch = Religion.church(sl, npc.getTownHall());
        if (ch == null) return 0;
        if (ch.priest().equals(npc.getUUID())) return 0.92; // le prêtre célèbre
        NpcRecord r = npc.record();
        if (r.food() < 4) return 0; // on mange d'abord
        return Religion.goesToMass(npc, Religion.day(sl)) ? 0.8 : 0;
    }

    @Override
    public void start() {
        spot = null;
        gave = false;
        rang = false;
        if (!(npc.level() instanceof ServerLevel sl)) return;
        church = Religion.church(sl, npc.getTownHall());
        if (church == null) return;
        priest = church.priest().equals(npc.getUUID());
        if (priest) {
            spot = church.nave();
        } else {
            // chacun sa place dans la nef, autour de l'autel (pas tous sur la même case)
            int h = npc.getUUID().hashCode();
            spot = church.nave().offset(Math.floorMod(h, 9) - 4, 0, Math.floorMod(h >> 8, 9) - 4);
        }
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || spot == null || church == null) return Status.FAILURE;
        if (!Religion.churchTime(sl)) return Status.SUCCESS;
        if (!moveNear(spot, priest ? 1.5 : 3.0)) {
            return ticks > travelLimit(spot) ? Status.FAILURE : Status.RUNNING;
        }
        boolean mass = Religion.massNow(sl);
        if (priest) {
            if (mass && !rang) {
                // les cloches : le début de la messe
                sl.playSound(null, spot, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2.0f, 0.9f);
                rang = true;
            }
            if (ticks % 30 == 0) npc.swing(InteractionHand.MAIN_HAND);
            if (ticks % 60 == 0) {
                npc.getLookControl().setLookAt(new Vec3(npc.getX() + npc.getRandom().nextInt(7) - 3, npc.getEyeY(), npc.getZ() + npc.getRandom().nextInt(7) - 3));
            }
            return Status.RUNNING;
        }
        // les fidèles regardent l'autel, et se recueillent (accroupis) pendant la messe
        npc.getLookControl().setLookAt(Vec3.atCenterOf(church.nave()));
        npc.setShiftKeyDown(mass && (ticks / 100) % 3 == 0);
        if (mass && !gave && ticks % 200 == 0 && !npc.isChild()) {
            Religion.collect(sl, npc.record(), church);
            gave = true;
        }
        return Status.RUNNING;
    }

    @Override
    public void stop() {
        npc.setShiftKeyDown(false);
        super.stop();
    }

    @Override
    public Component detail() {
        return Component.translatable(priest ? "mass.colonie.priest" : "mass.colonie.faithful");
    }
}
