package fr.colonie.ai;

import fr.colonie.npc.ColonistEntity;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cerveau utilitaire d'un colon. Environ une fois par seconde (décalé d'un colon à l'autre),
 * il note les actions possibles — besoins, métier, commandes de la colonie — et exécute la meilleure.
 * Une action en cours n'est remplacée que par une nettement meilleure (pas de valse-hésitation) ;
 * une action qui échoue est mise de côté un moment.
 */
public class NpcBrain {
    private static final int THINK_INTERVAL = 20;
    private static final double SWITCH_MARGIN = 0.15;
    private static final int FAILURE_COOLDOWN = 400;

    private final ColonistEntity npc;
    @Nullable
    private Action current;
    private double currentScore;
    private final Map<String, Long> failedUntil = new HashMap<>();
    private int age;
    private String lastFailure = "";
    /** Mémoire de travail des actions (cibles en cache, etc.). */
    private final Map<String, Object> memory = new HashMap<>();

    public NpcBrain(ColonistEntity npc) {
        this.npc = npc;
    }

    public void tick() {
        age++;
        if (current != null) {
            long t0 = System.nanoTime();
            Action.Status s = current.update();
            slow("action ", current, t0);
            if (s != Action.Status.RUNNING) {
                current.stop();
                if (s == Action.Status.FAILURE) {
                    failedUntil.put(current.key(), npc.level().getGameTime() + FAILURE_COOLDOWN);
                    Component d = current.detail();
                    lastFailure = current.key() + (d == null ? "" : " " + d.getString());
                    current.onFailure();
                }
                current = null;
                think();
                return;
            }
        }
        if ((age + npc.getId()) % THINK_INTERVAL == 0) think();
    }

    /** Une action qui prend plus de 5 ms d'un coup : à montrer dans /colonie fluidite. */
    private static void slow(String what, Action a, long since) {
        long took = System.nanoTime() - since;
        if (took > 5_000_000L) fr.colonie.core.Perf.add(what + a.key(), took);
    }

    private void think() {
        if (current != null && !current.interruptible()) return;
        long now = npc.level().getGameTime();
        List<Action> candidates = Candidates.of(npc);
        Action best = null;
        double bestScore = 0;
        for (Action a : candidates) {
            Long until = failedUntil.get(a.key());
            if (until != null && until > now) continue;
            long t0 = System.nanoTime();
            double s = a.score();
            slow("choix ", a, t0);
            if (s > bestScore) {
                bestScore = s;
                best = a;
            }
        }
        if (best == null) return;
        if (current == null) {
            start(best, bestScore);
        } else if (best.key().equals(current.key())) {
            currentScore = bestScore;
        } else if (bestScore > currentScore + SWITCH_MARGIN) {
            current.stop();
            start(best, bestScore);
        }
    }

    private void start(Action a, double score) {
        current = a;
        currentScore = score;
        a.start();
    }

    /** Le but Minecraft a été interrompu (combat, fuite) : on arrête l'action en cours. */
    public void interrupt() {
        if (current != null) current.stop();
        current = null;
    }

    public void reset() {
        interrupt();
        failedUntil.clear();
    }

    /** L'action en cours (pour le débogage). */
    public String currentKey() {
        return current == null ? "-" : current.key();
    }

    /** Dernier échec (pour le débogage : /colonie habitants). */
    public String lastFailure() {
        return lastFailure;
    }

    public Map<String, Object> memory() {
        return memory;
    }

    /** Ce que fait le colon en ce moment (pour sa fiche). */
    public Component describe() {
        if (current == null) return Component.translatable("action.colonie.none");
        Component base = Component.translatable("action.colonie." + current.key().split(":")[0]);
        Component detail = current.detail();
        return detail == null ? base : Component.empty().append(base).append(" (").append(detail).append(")");
    }
}
