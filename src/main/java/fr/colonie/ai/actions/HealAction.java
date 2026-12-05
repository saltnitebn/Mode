package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkDay;
import fr.colonie.ai.WorkSite;
import fr.colonie.health.Disease;
import fr.colonie.health.Epidemics;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;

/**
 * Le guérisseur fait la tournée de ses malades. Il prend le remède dans son coffre (les herbes passent dans son sac),
 * va au chevet du malade, le soigne (les herbes sont consommées) et se fait payer la consultation. Il soigne aussi la
 * nuit quand l'épidémie presse, et dans une ville en quarantaine il est le seul à entrer chez les malades.
 */
public class HealAction extends Action {
    @Nullable
    private ColonistEntity patient;
    @Nullable
    private Disease disease;
    private boolean carrying;

    public HealAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "heal";
    }

    @Override
    public double score() {
        if (!(npc.level() instanceof ServerLevel sl) || npc.isDowned() || npc.record().sick()) return 0;
        ColonistEntity p = findPatient(sl);
        if (p == null) return 0;
        // la nuit, seulement en pleine épidémie
        if (WorkDay.night(sl) && Epidemics.outbreak(sl, npc.getTownHall()) == null) return 0;
        return 0.72;
    }

    /** Le malade non soigné le plus proche, pour qui il a (ou trouvera dans son coffre) le remède. */
    @Nullable
    private ColonistEntity findPatient(ServerLevel sl) {
        BlockPos hall = npc.getTownHall();
        if (hall == null) return null;
        Container chest = WorkSite.ownChest(npc);
        int r = fr.colonie.colony.ColonyData.radius(hall) + 32;
        ColonistEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (ColonistEntity e : sl.getEntitiesOfClass(ColonistEntity.class, new AABB(hall).inflate(r, 64, r),
                e -> e != npc && e.isAlive() && hall.equals(e.getTownHall()))) {
            NpcRecord rec = e.record();
            if (!Epidemics.needsCare(rec)) continue;
            Disease d = Epidemics.illness(rec);
            if (d == null || !(Epidemics.hasRemedy(d, npc::count) || Epidemics.hasRemedy(d, chest))) continue;
            double dist = e.distanceToSqr(npc);
            if (dist < bestD) {
                bestD = dist;
                best = e;
            }
        }
        return best;
    }

    @Override
    public void start() {
        patient = npc.level() instanceof ServerLevel sl ? findPatient(sl) : null;
        disease = patient == null ? null : Epidemics.illness(patient.record());
        carrying = disease != null && Epidemics.hasRemedy(disease, npc::count);
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || patient == null || disease == null) return Status.FAILURE;
        if (!patient.isAlive() || !Epidemics.needsCare(patient.record())) return Status.SUCCESS;
        if (!carrying) {
            // d'abord le remède, à son coffre
            BlockPos chestPos = WorkSite.utility(npc, WorkSite.Utility.CHEST);
            Container chest = WorkSite.ownChest(npc);
            if (chestPos == null || chest == null) return Status.FAILURE;
            if (!moveNear(chestPos, 2.5)) return ticks > travelLimit(chestPos) ? Status.FAILURE : Status.RUNNING;
            if (!Epidemics.takeRemedy(disease, chest, npc)) return Status.FAILURE;
            carrying = true;
            return Status.RUNNING;
        }
        BlockPos bedside = patient.blockPosition();
        if (!moveNear(bedside, 2.2)) return ticks > travelLimit(bedside) ? Status.FAILURE : Status.RUNNING;
        npc.getLookControl().setLookAt(patient, 30f, 30f);
        npc.swing(InteractionHand.MAIN_HAND);
        if (!Epidemics.useRemedy(disease, npc)) return Status.FAILURE;
        long paid = Epidemics.treat(patient.record(), npc.record());
        npc.playSound(SoundEvents.BREWING_STAND_BREW, 0.6f, 1.2f);
        Wanderers.tellNear(sl, bedside, 24, Component.translatable("epidemic.colonie.treated", npc.record().fullName(),
                patient.record().fullName(), disease.displayName(), paid).withStyle(ChatFormatting.GREEN));
        return Status.SUCCESS;
    }

    @Override
    public Component detail() {
        return patient == null ? null : Component.literal(patient.record().firstName());
    }
}
