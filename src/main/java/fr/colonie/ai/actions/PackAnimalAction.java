package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.social.Peddlers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Le marchand sans bête de somme va apprivoiser un âne (ou une mule) sauvage des alentours et le bâte avec un coffre
 * de son sac. Il n'en fait pas apparaître : s'il n'y a pas de bête sauvage dans le pays, il n'a pas d'âne.
 */
public class PackAnimalAction extends Action {
    private static final String SCAN = "pack.scan", WILD = "pack.wild";

    public PackAnimalAction(ColonistEntity npc) {
        super(npc);
    }

    /** Une bête sauvage repérée près de la ville (cherchée toutes les 30 secondes au plus). */
    @Nullable
    public static AbstractChestedHorse spotted(ColonistEntity npc) {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null) return null;
        long now = sl.getGameTime();
        Object next = npc.brain().memory().get(SCAN);
        Object id = npc.brain().memory().get(WILD);
        if (id instanceof UUID u && sl.getEntity(u) instanceof AbstractChestedHorse d && d.isAlive() && !d.isTamed()) return d;
        if (next instanceof Long t && t > now) return null;
        npc.brain().memory().put(SCAN, now + 600);
        AbstractChestedHorse d = Peddlers.wild(sl, npc.getTownHall(), npc.blockPosition());
        if (d != null) npc.brain().memory().put(WILD, d.getUUID());
        else npc.brain().memory().remove(WILD);
        return d;
    }

    /** Le marchand voudrait-il une bête (et en a-t-il les moyens) ? */
    public static boolean wants(ColonistEntity npc) {
        NpcRecord r = npc.record();
        return r.job() == JobType.MERCHANT && r.packAnimal() == null && r.chest() != null
                && r.coins() >= Peddlers.RESERVE + Peddlers.WORTH_TRIP && !npc.level().isNight();
    }

    @Override
    public double score() {
        if (!wants(npc) || npc.count(s -> s.is(Items.CHEST)) == 0) return 0;
        return spotted(npc) != null ? 0.35 : 0;
    }

    @Override
    public String key() {
        return "pack_animal";
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || ticks > 1600) return Status.FAILURE;
        Object id = npc.brain().memory().get(WILD);
        Entity e = id instanceof UUID u ? sl.getEntity(u) : null;
        if (!(e instanceof AbstractChestedHorse d) || !d.isAlive() || d.isTamed()) return Status.FAILURE;
        if (npc.distanceToSqr(d) < 8 * 8) d.getNavigation().stop(); // elle se laisse approcher
        if (!moveNear(d.blockPosition(), 2.5)) return Status.RUNNING;
        npc.getLookControl().setLookAt(d, 30f, 30f);
        if (!Peddlers.tame(npc, d)) return Status.FAILURE;
        npc.brain().memory().remove(WILD);
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        d.playSound(SoundEvents.DONKEY_CHEST, 1.0f, 1.0f);
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART, d.getX(), d.getY() + 1.2, d.getZ(), 4, 0.4, 0.3, 0.4, 0.0);
        return Status.SUCCESS;
    }
}
