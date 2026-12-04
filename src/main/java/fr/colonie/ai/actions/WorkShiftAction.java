package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkDay;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

/**
 * La journée de travail : de 7 h à 18 h, un habitant qui a un toit et rien de plus pressé à faire reste à son
 * poste et s'y occupe, au lieu de flâner en ville. Le forgeron à son fourneau, la marchande à son étal, le
 * bûcheron à sa coupe, le maire à l'hôtel de ville, le prêtre à l'église… Le fermier va de rang en rang
 * soigner ses cultures : désherbées et arrosées, elles poussent un peu plus vite.
 * Le vrai travail (récolter, abattre, forger, vendre…) passe toujours avant : cette action ne sert qu'à
 * ce que personne ne reste les bras ballants loin de son poste.
 */
public class WorkShiftAction extends Action {
    /** Durée d'une tâche à un endroit (ticks), avant d'aller un peu plus loin. */
    private static final int BOUT = 100;
    /** Au bout de 30 secondes, le cerveau réfléchit de nouveau (un vrai travail a pu se présenter). */
    private static final int SHIFT = 600;

    @Nullable
    private BlockPos post;
    @Nullable
    private BlockPos spot;
    @Nullable
    private BlockPos focus;
    private int bout;
    private boolean tending;
    private boolean equipped;
    @Nullable
    private Vec3 gaze;

    public WorkShiftAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public double score() {
        return WorkDay.onDuty(npc) ? 0.08 : 0;
    }

    @Override
    public String key() {
        return "work";
    }

    @Override
    public void start() {
        post = post(npc);
        spot = null;
    }

    @Override
    protected Status tick() {
        if (!WorkDay.onDuty(npc)) return Status.SUCCESS;
        if (post == null) return Status.FAILURE;
        if (ticks > SHIFT) return Status.SUCCESS;
        if (spot == null) pick();
        if (!moveNear(spot, tending ? 2.0 : 1.5)) {
            if (moveTicks() > 700) spot = null; // endroit inaccessible : un autre
            return Status.RUNNING;
        }
        if (!equipped) {
            JobType job = npc.record().job();
            if (job != null && job.tool() != fr.colonie.colony.ToolKind.NONE) npc.equip(job.tool()::matches);
            equipped = true;
        }
        if (focus != null) npc.getLookControl().setLookAt(Vec3.atCenterOf(focus));
        else {
            // rien de précis à travailler : il surveille les alentours de son poste
            if (gaze == null || bout % 50 == 0) {
                gaze = new Vec3(npc.getX() + npc.getRandom().nextInt(9) - 4, npc.getEyeY() - 0.4, npc.getZ() + npc.getRandom().nextInt(9) - 4);
            }
            npc.getLookControl().setLookAt(gaze);
        }
        if (--bout % 18 == 0 && (focus != null || tending)) npc.swing(InteractionHand.MAIN_HAND);
        if (bout <= 0) {
            if (tending && focus != null) FarmAction.tend(npc, focus);
            spot = null;
        }
        return Status.RUNNING;
    }

    @Override
    public Component detail() {
        return tending ? Component.translatable("work.colonie.tend") : null;
    }

    /**
     * Où travaille-t-il ? Le fermier à son champ ; la marchande à son étal ; le forgeron à son fourneau ;
     * le cuisinier à son établi ; les autres à leur lieu de travail (atelier, coupe, mine, porte, église,
     * château…) ; un habitant sans métier à l'hôtel de ville, où le maire lui en trouvera un.
     */
    @Nullable
    static BlockPos post(ColonistEntity npc) {
        NpcRecord r = npc.record();
        JobType job = r.job();
        if (job == JobType.FARMER) return FarmAction.field(npc);
        if (job == JobType.MERCHANT) {
            BlockPos stall = WorkSite.utility(npc, WorkSite.Utility.CHEST);
            if (stall != null) return stall;
        }
        if (job == JobType.SMITH || job == JobType.COOK) {
            for (WorkSite.Utility u : job == JobType.SMITH
                    ? new WorkSite.Utility[]{WorkSite.Utility.FURNACE, WorkSite.Utility.TABLE, WorkSite.Utility.CHEST}
                    : new WorkSite.Utility[]{WorkSite.Utility.TABLE, WorkSite.Utility.FURNACE, WorkSite.Utility.CHEST}) {
                BlockPos p = WorkSite.utility(npc, u);
                if (p != null) return p;
            }
        }
        if (r.workplace() != null) return r.workplace();
        return npc.getTownHall();
    }

    /** Le prochain endroit où s'occuper, tout près du poste. */
    private void pick() {
        tending = false;
        focus = null;
        bout = (int) Math.max(40, BOUT / Math.max(0.5, npc.workEfficiency())) + npc.getRandom().nextInt(40);
        if (npc.record().job() == JobType.FARMER) {
            BlockPos crop = FarmAction.tendable(npc);
            if (crop != null) {
                spot = crop;
                focus = crop;
                tending = true;
                return;
            }
        }
        Level level = npc.level();
        // ce qu'il travaille : son établi, son fourneau, son coffre, le bloc de son atelier (sinon il regarde autour)
        if (!WorkSite.standable(level, post)) focus = post;
        else if (npc.record().hut() != null && npc.record().hut().distSqr(post) < 36) focus = npc.record().hut();
        spot = near(level, post);
    }

    /** Une case où se tenir à moins de 3 blocs du poste (le poste lui-même s'il n'y en a pas). */
    private BlockPos near(Level level, BlockPos around) {
        for (int i = 0; i < 12; i++) {
            int dx = npc.getRandom().nextInt(7) - 3, dz = npc.getRandom().nextInt(7) - 3;
            if (dx == 0 && dz == 0) continue;
            for (int dy : new int[]{0, 1, -1, 2, -2}) {
                BlockPos p = around.offset(dx, dy, dz);
                if (WorkSite.standable(level, p)) return p;
            }
        }
        return around;
    }
}
