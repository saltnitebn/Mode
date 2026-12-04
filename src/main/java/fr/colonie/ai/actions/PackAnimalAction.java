package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.social.Breeders;
import fr.colonie.social.Peddlers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Le marchand sans bête de somme s'en procure une : il l'achète à l'éleveur de sa ville (un âne ou une mule, au
 * prix de l'éleveur, qui reçoit l'argent) ; s'il n'y en a pas à vendre, il apprivoise un âne (ou une mule) sauvage
 * des alentours. Il la bâte avec un coffre de son sac. Il n'en fait jamais apparaître : sans éleveur ni bête sauvage
 * dans le pays, il n'a pas d'âne (et les travailleurs viennent vendre à l'échoppe).
 */
public class PackAnimalAction extends Action {
    private static final String SCAN = "pack.scan", WILD = "pack.wild";

    @Nullable
    private Breeders.Offer offer;

    public PackAnimalAction(ColonistEntity npc) {
        super(npc);
    }

    /** Ce que le marchand peut mettre dans une bête, en gardant de quoi faire sa tournée. */
    private static long budget(NpcRecord r) {
        return r.coins() - Peddlers.RESERVE - Peddlers.WORTH_TRIP;
    }

    /** Un âne ou une mule à vendre chez l'éleveur de la ville, dans ses moyens. */
    @Nullable
    public static Breeders.Offer forSale(ColonistEntity npc) {
        if (!(npc.level() instanceof ServerLevel sl)) return null;
        return Breeders.find(sl, npc.getTownHall(), Breeders.Kind::pack, budget(npc.record()));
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

    /** Une bête à acheter ou à apprivoiser ? */
    public static boolean available(ColonistEntity npc) {
        return forSale(npc) != null || spotted(npc) != null;
    }

    /** Le marchand voudrait-il une bête (et en a-t-il les moyens) ? */
    public static boolean wants(ColonistEntity npc) {
        NpcRecord r = npc.record();
        return r.job() == JobType.MERCHANT && r.packAnimal() == null && r.chest() != null
                && budget(r) >= 0 && !npc.level().isNight();
    }

    @Override
    public double score() {
        if (!wants(npc) || npc.count(s -> s.is(Items.CHEST)) == 0) return 0;
        return available(npc) ? 0.35 : 0;
    }

    @Override
    public String key() {
        return "pack_animal";
    }

    @Override
    public void start() {
        offer = forSale(npc);
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl) || ticks > 1600) return Status.FAILURE;
        return offer != null ? buy(sl) : tame(sl);
    }

    /** Chez l'éleveur : il paie, l'éleveur lui passe la bête, il la bâte. */
    private Status buy(ServerLevel sl) {
        if (!moveNear(offer.pen(), 4)) return Status.RUNNING;
        NpcRecord r = npc.record();
        Breeders.Offer now = forSale(npc); // l'offre tient-elle toujours ? (un autre a pu l'acheter)
        if (now == null) return Status.FAILURE;
        AbstractHorse h = Breeders.buyLive(sl, now, npc.getUUID(), price -> {
            if (r.coins() < price) return false;
            r.addCoins(-price);
            return true;
        }, npc.blockPosition());
        if (!(h instanceof AbstractChestedHorse d)) {
            if (h != null) Breeders.giveBack(sl, npc.getTownHall(), save(h)); // pas une bête de bât : il la rend
            return Status.FAILURE;
        }
        if (!Peddlers.saddle(npc, d)) return Status.FAILURE; // plus de coffre : la bête est à lui, il la bâtera plus tard
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        d.playSound(SoundEvents.DONKEY_CHEST, 1.0f, 1.0f);
        Peddlers.say(sl, npc, net.minecraft.network.chat.Component.translatable("talk.colonie.bought_beast", now.price()));
        return Status.SUCCESS;
    }

    private static net.minecraft.nbt.CompoundTag save(Entity e) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        e.save(t);
        e.discard();
        return t;
    }

    /** Une bête sauvage : il l'approche, l'apprivoise et la bâte. */
    private Status tame(ServerLevel sl) {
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
