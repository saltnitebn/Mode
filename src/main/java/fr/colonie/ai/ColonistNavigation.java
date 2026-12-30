package fr.colonie.ai;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/**
 * Navigation des colons : comme celle des villageois, mais ils ne marchent pas sur les feuillages
 * (sinon ils se perchent sur la canopée des grands arbres et ne redescendent plus).
 */
public class ColonistNavigation extends GroundPathNavigation {
    public ColonistNavigation(Mob mob, Level level) {
        super(mob, level);
        setCanOpenDoors(true);
        setCanFloat(true);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        nodeEvaluator = new Evaluator();
        nodeEvaluator.setCanPassDoors(true);
        nodeEvaluator.setCanOpenDoors(true);
        return new PathFinder(nodeEvaluator, maxVisitedNodes);
    }

    /**
     * Même lecture du terrain que le jeu de base, en bien moins cher : le jeu relit jusqu'à 25 blocs par case, plusieurs
     * fois de suite pour la même case. Ici chaque case n'est lue qu'une fois par recherche, et ses voisines viennent du
     * cache du monde.
     */
    private static final class Evaluator extends WalkNodeEvaluator {
        private final Long2ObjectOpenHashMap<PathType> seen = new Long2ObjectOpenHashMap<>();

        @Override
        public void prepare(PathNavigationRegion region, Mob mob) {
            super.prepare(region, mob);
            seen.clear();
        }

        @Override
        public void done() {
            super.done();
            seen.clear();
        }

        @Override
        public PathType getPathType(PathfindingContext ctx, int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            PathType t = seen.get(key);
            if (t == null) {
                t = read(ctx, x, y, z);
                seen.put(key, t);
            }
            return t;
        }

        private static PathType read(PathfindingContext ctx, int x, int y, int z) {
            PathType here = ctx.getPathTypeFromState(x, y, z);
            if (here != PathType.OPEN || y < ctx.level().getMinBuildHeight() + 1) return here;
            return switch (ctx.getPathTypeFromState(x, y - 1, z)) {
                case OPEN, WATER, LAVA, WALKABLE -> PathType.OPEN;
                case DAMAGE_FIRE -> PathType.DAMAGE_FIRE;
                case DAMAGE_OTHER -> PathType.DAMAGE_OTHER;
                case STICKY_HONEY -> PathType.STICKY_HONEY;
                case POWDER_SNOW -> PathType.DANGER_POWDER_SNOW;
                case DAMAGE_CAUTIOUS -> PathType.DAMAGE_CAUTIOUS;
                case TRAPDOOR -> PathType.DANGER_TRAPDOOR;
                default -> {
                    PathType t = nearby(ctx, x, y, z);
                    // pas sur les feuillages
                    yield t == PathType.WALKABLE && ctx.getPathTypeFromState(x, y - 1, z) == PathType.LEAVES ? PathType.BLOCKED : t;
                }
            };
        }

        /** Le danger des cases voisines (feu, lave, cactus, eau). */
        private static PathType nearby(PathfindingContext ctx, int x, int y, int z) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        switch (ctx.getPathTypeFromState(x + dx, y + dy, z + dz)) {
                            case DAMAGE_OTHER -> { return PathType.DANGER_OTHER; }
                            case DAMAGE_FIRE, LAVA -> { return PathType.DANGER_FIRE; }
                            case WATER -> { return PathType.WATER_BORDER; }
                            case DAMAGE_CAUTIOUS -> { return PathType.DAMAGE_CAUTIOUS; }
                            default -> { }
                        }
                    }
                }
            }
            return PathType.WALKABLE;
        }
    }
}
