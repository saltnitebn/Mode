package fr.colonie.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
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
        nodeEvaluator = new WalkNodeEvaluator() {
            @Override
            public PathType getPathType(PathfindingContext ctx, int x, int y, int z) {
                PathType t = super.getPathType(ctx, x, y, z);
                if (t == PathType.WALKABLE && ctx.getBlockState(new BlockPos(x, y - 1, z)).getBlock() instanceof LeavesBlock) {
                    return PathType.BLOCKED;
                }
                return t;
            }
        };
        nodeEvaluator.setCanPassDoors(true);
        nodeEvaluator.setCanOpenDoors(true);
        return new PathFinder(nodeEvaluator, maxVisitedNodes);
    }
}
