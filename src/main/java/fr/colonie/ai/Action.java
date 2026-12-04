package fr.colonie.ai;

import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Une action du cerveau utilitaire : elle se note ({@link #score()}) puis s'exécute tick après tick
 * comme une petite machine à états, jusqu'à réussir ou échouer.
 */
public abstract class Action {
    public enum Status { RUNNING, SUCCESS, FAILURE }

    protected final ColonistEntity npc;
    protected int ticks;
    private BlockPos moveTarget;
    private int moveTicks;
    private int repathIn;

    protected Action(ColonistEntity npc) {
        this.npc = npc;
    }

    /** Intérêt de l'action maintenant (0 = inutile, 1 = urgent). Appelé environ une fois par seconde. */
    public abstract double score();

    /** Identité de l'action, pour ne pas en changer à chaque réflexion (et pour les échecs récents). */
    public abstract String key();

    public void start() {}

    public final Status update() {
        ticks++;
        return tick();
    }

    protected abstract Status tick();

    /** Peut-on interrompre l'action pour une autre plus urgente ? */
    public boolean interruptible() {
        return true;
    }

    /** Précision affichée sur la fiche (ex. l'objet recherché), ou null. */
    @javax.annotation.Nullable
    public net.minecraft.network.chat.Component detail() {
        return null;
    }

    /** Appelé quand l'action échoue (ex. mettre une cible inaccessible sur liste noire). */
    public void onFailure() {}

    public void stop() {
        npc.getNavigation().stop();
    }

    // ---------- déplacement ----------

    /**
     * S'approche de {@code target} : retourne true une fois à moins de {@code dist} blocs.
     * Les chemins sont recalculés de temps en temps (budget limité) ; si le colon est coincé
     * trop longtemps, il est replacé à côté de sa destination (la colonie ne doit pas se bloquer).
     */
    protected boolean moveNear(BlockPos target, double dist) {
        Vec3 c = Vec3.atBottomCenterOf(target);
        if (npc.position().distanceToSqr(c) <= dist * dist
                || npc.getEyePosition().distanceToSqr(Vec3.atCenterOf(target)) <= dist * dist) {
            npc.getNavigation().stop();
            moveTarget = null;
            return true;
        }
        if (!target.equals(moveTarget)) {
            moveTarget = target;
            moveTicks = 0;
            repathIn = 0;
        }
        moveTicks++;
        if (--repathIn <= 0 || npc.getNavigation().isDone()) {
            if (PathBudget.take(npc.level())) {
                npc.getNavigation().moveTo(c.x, c.y, c.z, 1.0);
                repathIn = 40;
            }
        }
        if (moveTicks > 500 && npc.position().distanceToSqr(c) < 64 * 64) {
            teleportNear(target);
            moveTicks = 0;
        }
        return false;
    }

    /**
     * Pour un colon qui doit absolument rejoindre sa place (un garde à son poste) : s'il n'y arrive pas à pied,
     * il y est replacé — seulement quand aucun joueur ne regarde, ni lui ni sa place.
     */
    protected void unstuck(BlockPos target) {
        if (moveTicks < 400 || npc.position().distanceToSqr(Vec3.atBottomCenterOf(target)) < 4) return;
        Level level = npc.level();
        if (level.hasNearbyAlivePlayer(npc.getX(), npc.getY(), npc.getZ(), 40)
                || level.hasNearbyAlivePlayer(target.getX(), target.getY(), target.getZ(), 40)) return;
        teleportNear(target);
        moveTicks = 0;
    }

    protected int moveTicks() {
        return moveTicks;
    }

    /**
     * Le temps qu'on se donne pour arriver (ticks) : 45 secondes, et plus pour aller loin (le mineur ou le
     * bûcheron qui rapporte sa production en ville marche longtemps : il ne doit pas abandonner en route).
     */
    protected int travelLimit(BlockPos target) {
        // calculé au départ (sinon la marge fondrait à mesure qu'il approche) ; à comparer à {@link #ticks}
        if (!target.equals(limitTarget)) {
            limitTarget = target;
            limit = ticks + (int) Math.max(900, Math.sqrt(npc.blockPosition().distSqr(target)) * 30);
        }
        return limit;
    }

    private BlockPos limitTarget;
    private int limit;

    /** Replace le colon sur une case libre la plus proche possible de la destination (la case elle-même d'abord). */
    private void teleportNear(BlockPos target) {
        Level level = npc.level();
        for (int r = 0; r <= 3; r++) {
            for (int dy = 0; dy <= 4; dy = dy <= 0 ? -dy + 1 : -dy) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        BlockPos p = target.offset(dx, dy, dz);
                        if (level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                                && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                                && level.getFluidState(p).isEmpty()) {
                            npc.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                            npc.getNavigation().stop();
                            return;
                        }
                    }
                }
                if (dy < -3) break;
            }
        }
    }
}
