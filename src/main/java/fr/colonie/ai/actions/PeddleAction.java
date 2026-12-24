package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.social.Peddlers;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * La tournée du marchand : avec son âne, il va au poste d'un travailleur (aux bois, aux champs, à la mine), lui
 * propose un prix pour ce qu'il y a dans son coffre, marchande, charge sa bête, rentre et met la marchandise en
 * vente à son échoppe. S'il revient avec une charge (la nuit l'a interrompu, l'échoppe était pleine), il commence
 * par la décharger.
 */
public class PeddleAction extends Action {
    private static final String TARGET = "peddle.target", SCAN = "peddle.scan", REFUSED = "peddle.refused";
    /** Après un refus, le marchand ne revient pas chez ce travailleur avant ce délai (une demi-journée). */
    private static final long REFUSAL_COOLDOWN = 12000;

    private enum Phase { TO_POST, MEET, HAGGLE, LOAD, HOME }

    private Phase phase;
    @Nullable
    private UUID worker;
    @Nullable
    private BlockPos post;
    @Nullable
    private Peddlers.Haggle haggle;
    @Nullable
    private Peddlers.Lot lot;
    private int price;
    private int phaseTicks;

    public PeddleAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "peddle";
    }

    @Override
    public double score() {
        NpcRecord r = npc.record();
        if (r.job() != JobType.MERCHANT || npc.level().isNight() || !(npc.level() instanceof ServerLevel sl)) return 0;
        AbstractChestedHorse d = Peddlers.pack(sl, r);
        Container stall = WorkSite.container(sl, r.chest());
        if (d == null || stall == null) return 0;
        // il rentre chargé : décharger d'abord (s'il y a de la place à l'échoppe)
        if (Peddlers.load(d) > 0) return Peddlers.free(stall) > 0 ? 0.45 : 0;
        if (Peddlers.free(stall) < 4 || r.coins() < Peddlers.RESERVE + Peddlers.WORTH_TRIP) return 0;
        return target(sl) != null ? 0.4 : 0;
    }

    /** Le poste le plus intéressant (le plus garni, pas trop loin) ; cherché toutes les 10 secondes au plus. */
    @Nullable
    private NpcRecord target(ServerLevel sl) {
        Map<String, Object> mem = npc.brain().memory();
        long now = sl.getGameTime();
        NpcRegistry reg = NpcRegistry.get(sl.getServer());
        if (mem.get(TARGET) instanceof UUID u) {
            NpcRecord w = reg.find(u);
            if (w != null && worth(sl, w, now)) return w;
            mem.remove(TARGET);
        }
        if (mem.get(SCAN) instanceof Long t && t > now) return null;
        mem.put(SCAN, now + 200);
        if (npc.getTownHall() == null) return null;
        NpcRecord best = null;
        double bestScore = 0;
        for (NpcRecord w : WorkSite.members(sl, npc.getTownHall())) {
            if (w.id().equals(npc.getUUID()) || !worth(sl, w, now)) continue;
            Container box = WorkSite.container(sl, w.chest());
            double value = box == null ? 0 : Peddlers.stockValue(box, w.job());
            double s = value / (1.0 + Math.sqrt(w.chest().distSqr(npc.blockPosition())) / 32.0);
            if (s > bestScore) {
                bestScore = s;
                best = w;
            }
        }
        if (best != null) mem.put(TARGET, best.id());
        return best;
    }

    /** Ce travailleur a-t-il, à son poste hors de la ville, de quoi valoir le voyage ? */
    private boolean worth(ServerLevel sl, NpcRecord w, long now) {
        if (w.status() != NpcRecord.Status.VIVANT || w.job() == null || w.job() == JobType.MERCHANT || w.chest() == null) return false;
        if (!sl.isLoaded(w.chest())) return false;
        ColonyData.Colony c = npc.colony();
        if (c == null || !c.hall.equals(w.hall()) || !Peddlers.outside(sl, c, w.chest())) return false;
        if (refused().getOrDefault(w.id(), 0L) > now) return false;
        Container box = WorkSite.container(sl, w.chest());
        return box != null && Peddlers.tradeValue(sl, npc.record(), box, w.job()) >= Peddlers.WORTH_TRIP;
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, Long> refused() {
        return (Map<UUID, Long>) npc.brain().memory().computeIfAbsent(REFUSED, k -> new HashMap<UUID, Long>());
    }

    @Override
    public void start() {
        phase = null;
        worker = null;
        post = null;
        haggle = null;
        lot = null;
        phaseTicks = 0;
    }

    private void go(Phase p) {
        phase = p;
        phaseTicks = 0;
    }

    @Override
    public Component detail() {
        if (phase == null || worker == null || !(npc.level() instanceof ServerLevel sl)) return null;
        NpcRecord w = NpcRegistry.get(sl.getServer()).find(worker);
        return phase == Phase.HOME || w == null ? null : Component.literal(w.firstName());
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl)) return Status.FAILURE;
        NpcRecord me = npc.record();
        AbstractChestedHorse d = Peddlers.pack(sl, me);
        if (d == null || me.chest() == null) return Status.FAILURE;
        phaseTicks++;
        if (ticks % 10 == 1) Peddlers.follow(sl, d, npc);
        if (phase == null) {
            if (Peddlers.load(d) > 0) {
                go(Phase.HOME);
            } else {
                NpcRecord w = target(sl);
                if (w == null) return Status.FAILURE;
                worker = w.id();
                post = w.chest();
                go(Phase.TO_POST);
            }
        }
        return switch (phase) {
            case TO_POST -> toPost();
            case MEET -> meet(sl);
            case HAGGLE -> haggle(sl, d);
            case LOAD -> load(sl, d);
            case HOME -> home(sl, d);
        };
    }

    private Status toPost() {
        if (post == null) return Status.FAILURE;
        if (!moveNear(post, 4.0)) return phaseTicks > 2400 ? Status.FAILURE : Status.RUNNING;
        go(Phase.MEET);
        return Status.RUNNING;
    }

    /** Le travailleur doit être là (à son poste, en plein travail) : on ne prend pas sans demander. */
    @Nullable
    private ColonistEntity workerBody(ServerLevel sl) {
        if (worker == null || post == null) return null;
        return sl.getEntity(worker) instanceof ColonistEntity w && w.isAlive() && w.blockPosition().distSqr(post) < 32 * 32 ? w : null;
    }

    private Status meet(ServerLevel sl) {
        ColonistEntity w = workerBody(sl);
        if (w == null) return phaseTicks > 1200 ? giveUp(null) : Status.RUNNING; // il attend qu'il revienne
        if (npc.distanceToSqr(w) < 8 * 8) w.getNavigation().stop(); // il voit venir le marchand et l'attend
        if (!moveNear(w.blockPosition(), 2.5)) return phaseTicks > 600 ? giveUp(null) : Status.RUNNING;
        NpcRecord wr = w.record();
        Container box = WorkSite.container(sl, post);
        AbstractChestedHorse d = Peddlers.pack(sl, npc.record());
        if (box == null || d == null) return Status.FAILURE;
        lot = Peddlers.lot(sl, npc.record(), d, box, wr.job(), npc.record().coins() - Peddlers.RESERVE);
        if (lot.value() <= 0) return giveUp(null);
        haggle = new Peddlers.Haggle(npc.record(), wr, box, lot.value());
        Peddlers.say(sl, npc, Component.translatable("talk.colonie.peddle.open", haggle.offer));
        go(Phase.HAGGLE);
        return Status.RUNNING;
    }

    private Status haggle(ServerLevel sl, AbstractChestedHorse d) {
        ColonistEntity w = workerBody(sl);
        if (w == null || haggle == null) return giveUp(null);
        npc.getLookControl().setLookAt(w, 30f, 30f);
        w.getLookControl().setLookAt(npc, 30f, 30f);
        w.getNavigation().stop(); // il pose sa hache le temps de discuter
        if (phaseTicks % 40 != 0) return Status.RUNNING;
        if (haggle.round == 0) Peddlers.say(sl, w, Component.translatable("talk.colonie.peddle.ask", haggle.ask));
        int result = haggle.next();
        if (result == -2) {
            Peddlers.say(sl, w, Component.translatable("talk.colonie.peddle.refuse"));
            return giveUp(w);
        }
        if (result >= 0) {
            price = result;
            Peddlers.say(sl, w, Component.translatable("talk.colonie.peddle.deal", price));
            go(Phase.LOAD);
            return Status.RUNNING;
        }
        // on continue : chacun fait un pas
        Peddlers.say(sl, npc, Component.translatable("talk.colonie.peddle.raise", haggle.offer));
        Peddlers.say(sl, w, Component.translatable("talk.colonie.peddle.lower", haggle.ask));
        return Status.RUNNING;
    }

    /** Il charge la bête au coffre du poste, sous les yeux du travailleur, et le paie. */
    private Status load(ServerLevel sl, AbstractChestedHorse d) {
        if (post == null || lot == null || worker == null) return Status.FAILURE;
        if (!moveNear(post, 2.5)) return phaseTicks > 600 ? Status.FAILURE : Status.RUNNING;
        if (d.distanceToSqr(npc) > 6 * 6) {
            if (phaseTicks < 400) return Status.RUNNING; // l'âne arrive
            if (!fr.colonie.world.Wanderers.unseen(sl, d)) return Status.FAILURE;
            d.teleportTo(npc.getX(), npc.getY(), npc.getZ());
        }
        Container box = WorkSite.container(sl, post);
        NpcRecord wr = NpcRegistry.get(sl.getServer()).find(worker);
        if (box == null || wr == null) return Status.FAILURE;
        long paid = Peddlers.settle(sl, npc.record(), wr, d, box, lot, price, npc.colony());
        if (paid <= 0 && Peddlers.load(d) == 0) return giveUp(null);
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        npc.playSound(SoundEvents.VILLAGER_TRADE, 0.7f, 1.0f);
        d.playSound(SoundEvents.DONKEY_CHEST, 0.8f, 1.0f);
        npc.brain().memory().remove(TARGET);
        go(Phase.HOME);
        return Status.RUNNING;
    }

    /** De retour à l'échoppe : la marchandise passe du coffre de l'âne à l'étal. */
    private Status home(ServerLevel sl, AbstractChestedHorse d) {
        BlockPos stallPos = npc.record().chest();
        if (stallPos == null) return Status.FAILURE;
        if (!moveNear(stallPos, 2.5)) return phaseTicks > 2400 ? Status.FAILURE : Status.RUNNING;
        if (d.distanceToSqr(npc) > 6 * 6 && phaseTicks < 400) return Status.RUNNING;
        Container stall = WorkSite.container(sl, stallPos);
        if (stall == null) return Status.FAILURE;
        if (d.distanceToSqr(npc) > 6 * 6) {
            if (!fr.colonie.world.Wanderers.unseen(sl, d)) return Status.FAILURE;
            d.teleportTo(npc.getX(), npc.getY(), npc.getZ());
        }
        Peddlers.unload(d, stall);
        npc.playSound(SoundEvents.BARREL_CLOSE, 0.6f, 1.0f);
        return Status.SUCCESS; // ce qui n'a pas tenu reste sur l'âne, déchargé plus tard
    }

    /** Pas de marché : il note le refus (pour ne pas revenir aussitôt) et rentre. */
    private Status giveUp(@Nullable ColonistEntity refusedBy) {
        if (worker != null) refused().put(worker, npc.level().getGameTime() + (refusedBy != null ? REFUSAL_COOLDOWN : 2400));
        if (refusedBy != null && npc.level() instanceof ServerLevel sl) {
            Peddlers.say(sl, npc, Component.translatable("talk.colonie.peddle.leave"));
        }
        npc.brain().memory().remove(TARGET);
        return Status.FAILURE;
    }
}
