package fr.colonie.npc;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * L'attention d'un habitant pour un joueur : il s'arrête quand on l'aborde, et il reste là tant qu'on lui parle
 * (fiche ouverte, cadeau, paiement). Son travail est mis en pause, pas abandonné : il le reprend ensuite où il en
 * était (voir {@link fr.colonie.ai.BrainGoal}). Un monstre, un combat ou une blessure passent toujours avant.
 */
public final class Attention {
    /** Après un clic, un cadeau ou un paiement, il attend la suite dix secondes. */
    public static final int TALK = 200;
    /** Une conversation ne retient personne plus de deux minutes (un joueur parti en laissant la fiche ouverte). */
    private static final int LONGEST = 2400;
    /** Au-delà de cette distance, le joueur s'en est allé : la conversation est finie. */
    private static final double TOO_FAR = 10;
    /** On l'aborde de près ; de plus loin en lui montrant de l'argent ou en s'accroupissant. */
    private static final double HAIL = 5, HAIL_OFFER = 10;
    /** Combien de temps il s'arrête pour qui le regarde venir, puis le répit avant de s'arrêter de nouveau. */
    private static final int PAUSE = 100, PAUSE_OFFER = 400, RESPITE = 200;

    private final ColonistEntity npc;
    @Nullable
    private UUID with;
    private long since, until, respite;

    Attention(ColonistEntity npc) {
        this.npc = npc;
    }

    /** Est-il arrêté pour un joueur ? */
    public boolean busy() {
        return with != null;
    }

    /** Le joueur lui parle : il s'arrête et l'écoute. */
    public void talk(ServerPlayer p) {
        if (npc.isBandit() || npc.isDowned()) return;
        long now = npc.level().getGameTime();
        if (!p.getUUID().equals(with)) since = now;
        with = p.getUUID();
        until = Math.min(now + TALK, since + LONGEST);
        if (!npc.isSleeping()) npc.getNavigation().stop();
    }

    /** Le joueur a refermé la fiche : encore deux secondes, puis il retourne à ses affaires. */
    public void goodbye(ServerPlayer p) {
        if (p.getUUID().equals(with)) until = Math.min(until, npc.level().getGameTime() + 40);
    }

    /** À chaque tick, côté serveur. */
    void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (with != null) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(with);
            if (now >= until || p == null || p.level() != level || p.isSpectator() || !p.isAlive() || npc.getTarget() != null
                    || p.distanceToSqr(npc) > TOO_FAR * TOO_FAR) {
                with = null;
                respite = now + RESPITE;
            }
            return;
        }
        // seulement s'il marche : qui travaille sur place n'a pas besoin de s'arrêter
        if (now < respite || (now + npc.getId()) % 5 != 0 || npc.getNavigation().isDone()) return;
        if (npc.isSleeping() || npc.isDowned() || npc.getTarget() != null || npc.isBandit() || npc.isCompanion()) return;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            boolean offer = p.isShiftKeyDown() || NpcInteractions.moneyValue(p.getMainHandItem()) > 0;
            double reach = offer ? HAIL_OFFER : HAIL;
            if (p.distanceToSqr(npc) > reach * reach || !looksAt(p)) continue;
            with = p.getUUID();
            since = now;
            until = now + (offer ? PAUSE_OFFER : PAUSE);
            npc.getNavigation().stop();
            return;
        }
    }

    /** Le joueur a-t-il cet habitant dans son viseur (à peu près : il bouge) ? */
    private boolean looksAt(ServerPlayer p) {
        Vec3 to = npc.getBoundingBox().getCenter().subtract(p.getEyePosition());
        return p.getViewVector(1f).dot(to.normalize()) > 0.95 && p.hasLineOfSight(npc);
    }

    /** Pendant la pause, à la place de son travail : il se tient tranquille, tourné vers le joueur. */
    public void listen() {
        if (npc.isSleeping() || with == null || !(npc.level() instanceof ServerLevel level)) return;
        npc.getNavigation().stop();
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(with);
        if (p != null) npc.getLookControl().setLookAt(p, 30f, 30f);
    }
}
