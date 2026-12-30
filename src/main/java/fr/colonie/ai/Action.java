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
    /** Ticks avant de rechercher un chemin, recherches de suite qui n'ont mené nulle part, et d'où est partie la dernière. */
    private int repathIn;
    private int deadEnds;
    private boolean closer;
    private Vec3 pathFrom = Vec3.ZERO;
    /** Où il était il y a une seconde, et depuis combien de ticks il piétine au même endroit. */
    private Vec3 lastSpot = Vec3.ZERO;
    private int still;

    /** Le pas d'un habitant qui vaque à ses affaires : celui d'un villageois, un joueur qui marche le rattrape. */
    private static final double WALK = 0.85;
    /** Au bout de trois secondes sans avancer, il est coincé. */
    private static final int STUCK = 60;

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
     * Le chemin n'est cherché que s'il n'en a plus (budget limité). Coincé, il se hisse par-dessus l'obstacle ;
     * si cela dure et que personne ne le voit, il est replacé à côté de sa destination (la colonie ne doit pas se
     * bloquer). Jamais sous les yeux d'un joueur : on le verrait disparaître.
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
            deadEnds = 0;
            closer = false;
            still = 0;
            lastSpot = npc.position();
            npc.getNavigation().stop(); // il change de but : l'ancien chemin ne compte plus
        }
        moveTicks++;
        if (moveTicks % 20 == 0) {
            still = npc.position().distanceToSqr(lastSpot) < 0.5 * 0.5 ? still + 20 : 0;
            lastSpot = npc.position();
        }
        repathIn--;
        // son chemin est fini (ou il n'en a pas) : le suivant tout de suite s'il a avancé, sinon après une pause de plus en plus
        // longue. Un endroit inaccessible coûte la recherche la plus chère : la refaire à chaque tick faisait ramer le jeu.
        if (npc.getNavigation().isDone() && (repathIn <= 0 || npc.position().distanceToSqr(pathFrom) > 3 * 3)
                && PathBudget.take(npc.level())) {
            boolean advanced = npc.position().distanceToSqr(pathFrom) > 3 * 3;
            pathFrom = npc.position();
            // il s'arrête dès qu'il est à portée ; si ce n'était pas assez près, la fois suivante il va jusqu'au bout
            boolean going = npc.getNavigation().moveTo(c.x, c.y, c.z, closer ? 1 : Math.max(1, (int) dist - 1), pace());
            var path = npc.getNavigation().getPath();
            boolean reaches = path != null && path.canReach();
            if (reaches) closer = true;
            if (reaches || going && advanced) deadEnds = 0;
            else if (npc.onGround()) deadEnds = Math.min(deadEnds + 1, 3); // en l'air, on ne cherche pas : ce n'est pas un échec
            repathIn = 10 << deadEnds;
        }
        if (still >= STUCK && moveTicks % 40 == 0 && climbs()) climb(target);
        if (moveTicks > 500 && moveTicks % 20 == 0 && npc.position().distanceToSqr(c) < 64 * 64 && !watched()) {
            teleportNear(target);
            moveTicks = 0;
        }
        return false;
    }

    /** Vitesse de marche de cette action (1 : le pas pressé des voyageurs et des brigands). */
    protected double pace() {
        return WALK;
    }

    /** Coincé, a-t-il le droit de passer par-dessus l'obstacle ? (non pour un brigand devant un rempart) */
    protected boolean climbs() {
        return true;
    }

    /** Un joueur le voit-il ? (à moins de 5 blocs, ou en vue directe à moins de 64) */
    private boolean watched() {
        for (net.minecraft.world.entity.player.Player p : npc.level().players()) {
            if (p.isSpectator()) continue;
            double d = p.distanceToSqr(npc);
            if (d < 5 * 5 || (d < 64 * 64 && p.hasLineOfSight(npc))) return true;
        }
        return false;
    }

    /** Se hisse sur la case libre toute proche qui le rapproche le plus de sa destination (deux ou trois blocs au plus). */
    private void climb(BlockPos target) {
        Level level = npc.level();
        BlockPos from = npc.blockPosition();
        BlockPos best = null;
        double bestD = Math.sqrt(from.distSqr(target)) - 0.5;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos p = from.offset(dx, dy, dz);
                    double d = Math.sqrt(p.distSqr(target));
                    if (d >= bestD || !free(level, p)) continue;
                    bestD = d;
                    best = p;
                }
            }
        }
        if (best == null) return;
        npc.teleportTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        npc.getNavigation().stop();
        repathIn = 0;
        still = 0;
    }

    /** Une case où tenir debout, au sec. */
    private static boolean free(Level level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                && footing(level, p.below())
                && level.getFluidState(p).isEmpty();
    }

    /**
     * Peut-on tenir debout dessus ? Un sol large et pas plus haut que son bloc : ni barrière, ni muret, ni trappe ouverte,
     * ni échelle, ni feuillage (celui qui s'y hissait passait par-dessus la rambarde et tombait de la tour).
     */
    private static boolean footing(Level level, BlockPos p) {
        var state = level.getBlockState(p);
        var shape = state.getCollisionShape(level, p);
        if (shape.isEmpty() || state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock) return false;
        var box = shape.bounds();
        return box.maxY <= 1.0 && box.minX <= 0.2 && box.maxX >= 0.8 && box.minZ <= 0.2 && box.maxZ >= 0.8;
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
                        if (free(level, p)) {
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
