package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.skills.Skill;
import fr.colonie.social.Breeders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Le travail de l'éleveur, à son enclos :
 * <ul>
 *   <li><b>attraper</b> : il lui manque un couple d'ânes ou de chevaux ; il va apprivoiser une bête sauvage du pays
 *       et la ramène à l'enclos (elle le suit) ;</li>
 *   <li><b>marier</b> : deux adultes reposés ; il les rassemble au milieu de l'enclos et leur donne chacun un ballot
 *       de foin (de son sac) ; bien nourris, ils sont en chaleur, et le jeu fait naître le petit.</li>
 * </ul>
 * Le foin, il l'achète au marché ou le fait de blé (voir Candidates) : sans foin, pas de petits.
 */
public class BreedAction extends Action {
    private static final String SCAN = "breed.scan", WILD = "breed.wild";

    private enum Mode { CAPTURE, MATE }

    @Nullable
    private Mode mode;
    @Nullable
    private UUID target, a, b;
    private boolean caught;

    public BreedAction(ColonistEntity npc) {
        super(npc);
    }

    /** Une bête sauvage à attraper (cherchée toutes les 30 secondes au plus), si l'éleveur n'a pas ses couples. */
    @Nullable
    private AbstractHorse wanted(ServerLevel sl, NpcRecord r, List<AbstractHorse> herd) {
        Breeders.Kind kind = Breeders.missing(sl, r, herd);
        if (kind == null || npc.getTownHall() == null) return null;
        long now = sl.getGameTime();
        Object id = npc.brain().memory().get(WILD);
        if (id instanceof UUID u && sl.getEntity(u) instanceof AbstractHorse h && h.isAlive() && !h.isTamed()
                && Breeders.Kind.of(h) == kind) return h;
        Object next = npc.brain().memory().get(SCAN);
        if (next instanceof Long t && t > now) return null;
        npc.brain().memory().put(SCAN, now + 600);
        AbstractHorse h = Breeders.wild(sl, npc.getTownHall(), npc.blockPosition(), kind);
        if (h != null) npc.brain().memory().put(WILD, h.getUUID());
        else npc.brain().memory().remove(WILD);
        return h;
    }

    /** Ballots de foin sur lui. */
    public static int hay(ColonistEntity npc) {
        return npc.count(s -> s.is(Items.HAY_BLOCK));
    }

    @Override
    public double score() {
        NpcRecord r = npc.record();
        if (r.job() != JobType.BREEDER || npc.level().isNight() || !(npc.level() instanceof ServerLevel sl)) return 0;
        BlockPos pen = Breeders.pen(sl, r);
        if (pen == null || !sl.isLoaded(pen)) return 0;
        List<AbstractHorse> herd = Breeders.herd(sl, r, pen);
        if (hay(npc) >= Breeders.HAY_PER_PAIR && Breeders.pair(sl, r, herd) != null) return 0.45;
        return wanted(sl, r, herd) != null ? 0.4 : 0;
    }

    @Override
    public String key() {
        return "breed";
    }

    @Override
    public void start() {
        mode = null;
        target = a = b = null;
        caught = false;
        if (!(npc.level() instanceof ServerLevel sl)) return;
        NpcRecord r = npc.record();
        BlockPos pen = Breeders.pen(sl, r);
        List<AbstractHorse> herd = Breeders.herd(sl, r, pen);
        AbstractHorse[] pair = hay(npc) >= Breeders.HAY_PER_PAIR ? Breeders.pair(sl, r, herd) : null;
        if (pair != null) {
            mode = Mode.MATE;
            a = pair[0].getUUID();
            b = pair[1].getUUID();
            return;
        }
        AbstractHorse w = wanted(sl, r, herd);
        if (w != null) {
            mode = Mode.CAPTURE;
            target = w.getUUID();
        }
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || mode == null || ticks > 2400) return Status.FAILURE;
        BlockPos pen = Breeders.pen(sl, npc.record());
        if (pen == null) return Status.FAILURE;
        return mode == Mode.CAPTURE ? capture(sl, pen) : mate(sl, pen);
    }

    private Status capture(ServerLevel sl, BlockPos pen) {
        if (!(target != null && sl.getEntity(target) instanceof AbstractHorse h) || !h.isAlive()) return Status.FAILURE;
        if (!caught) {
            if (h.isTamed()) return Status.FAILURE; // quelqu'un l'a prise avant lui
            if (npc.distanceToSqr(h) < 8 * 8) h.getNavigation().stop(); // elle se laisse approcher
            if (!moveNear(h.blockPosition(), 2.5)) return Status.RUNNING;
            npc.getLookControl().setLookAt(h, 30f, 30f);
            npc.swing(InteractionHand.MAIN_HAND);
            Breeders.adopt(h, npc.record());
            npc.brain().memory().remove(WILD);
            h.playSound(SoundEvents.HORSE_AMBIENT, 1.0f, 1.0f);
            sl.sendParticles(ParticleTypes.HEART, h.getX(), h.getY() + 1.2, h.getZ(), 4, 0.4, 0.3, 0.4, 0.0);
            npc.record().skills().addXp(Skill.AGRICULTURE, 15);
            caught = true;
        }
        // il la ramène : elle le suit jusqu'à l'enclos
        fr.colonie.social.Peddlers.follow(sl, h, npc);
        if (!moveNear(pen, 3)) return Status.RUNNING;
        return h.blockPosition().distSqr(pen) < Breeders.PEN * Breeders.PEN ? Status.SUCCESS : Status.RUNNING;
    }

    private Status mate(ServerLevel sl, BlockPos pen) {
        if (!(a != null && sl.getEntity(a) instanceof AbstractHorse x) || !(b != null && sl.getEntity(b) instanceof AbstractHorse y)
                || !x.isAlive() || !y.isAlive() || x.isVehicle() || y.isVehicle()) return Status.FAILURE;
        if (hay(npc) < Breeders.HAY_PER_PAIR) return Status.FAILURE;
        // les deux bêtes au milieu de l'enclos, l'éleveur avec elles
        for (AbstractHorse h : new AbstractHorse[]{x, y}) {
            if (h.blockPosition().distSqr(pen) > 9) h.getNavigation().moveTo(pen.getX() + 0.5, pen.getY(), pen.getZ() + 0.5, 1.0);
        }
        boolean here = moveNear(pen, 3);
        boolean together = x.distanceToSqr(y) < 6 * 6 && x.blockPosition().distSqr(pen) < 7 * 7 && y.blockPosition().distSqr(pen) < 7 * 7;
        if (!here || !together) {
            if (ticks > 1200 && here) {
                // une bête rétive : il la mène par la bride (personne ne regarde)
                for (AbstractHorse h : new AbstractHorse[]{x, y}) {
                    if (h.blockPosition().distSqr(pen) > 49 && fr.colonie.world.Wanderers.unseen(sl, h)) {
                        h.teleportTo(pen.getX() + 0.5, pen.getY(), pen.getZ() + 0.5);
                    }
                }
            }
            return Status.RUNNING;
        }
        if (npc.remove(s -> s.is(Items.HAY_BLOCK), Breeders.HAY_PER_PAIR) < Breeders.HAY_PER_PAIR) return Status.FAILURE;
        npc.swing(InteractionHand.MAIN_HAND);
        Breeders.mate(x, y);
        x.playSound(SoundEvents.HORSE_EAT, 1.0f, 1.0f);
        npc.record().skills().addXp(Skill.AGRICULTURE, 25);
        return Status.SUCCESS;
    }
}
