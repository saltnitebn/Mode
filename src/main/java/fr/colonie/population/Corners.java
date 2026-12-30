package fr.colonie.population;

import fr.colonie.colony.ColonyData;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Où vont les sans-abri : dans les angles des murs, jamais au milieu d'une rue ni de la place. Un angle est une case de
 * sol à ciel ouvert, au pied de deux murs qui se rejoignent ; les plus hauts d'abord, donc le pied des remparts et des
 * tours quand la ville en a. S'il n'y a plus d'angle, il s'adosse à un rempart. Chacun a sa place et la garde.
 */
public final class Corners {
    private Corners() {}

    /** On ne cherche pas plus loin de l'hôtel de ville (les grandes villes ont bien assez d'angles d'ici là). */
    private static final int REACH = 72;
    /** Les murs changent peu : on refait le tour de la ville une fois par jour de jeu. */
    private static final long CACHE_TICKS = 24000;
    /** On ne s'installe pas à moins de deux blocs d'un autre sans-abri. */
    private static final double TAKEN_SQR = 4.0;
    /** Un mur seul, sans angle : il faut qu'il ait au moins cette hauteur (un rempart, pas une façade). */
    private static final int RAMPART = 6;

    private record Corner(BlockPos pos, int height) {}

    private record Town(long at, List<Corner> corners) {}

    /** La place d'un sans-abri, jusqu'à quand il la garde, et celles qu'il n'a pas réussi à atteindre. */
    private static final class Claim {
        @Nullable
        BlockPos pos;
        long until;
        final Set<BlockPos> unreachable = new HashSet<>();
    }

    private static final Map<BlockPos, Town> CACHE = new HashMap<>();
    private static final Map<UUID, Claim> CLAIMS = new HashMap<>();

    /** Un habitant de la ville sans lit ni foyer (pas quelqu'un de passage, ni un compagnon du joueur). */
    public static boolean homeless(NpcRecord r) {
        return r.home() == null && r.house() == null && r.hall() != null && r.caravan() == 0 && r.clan() == 0
                && r.hunting() == null && r.companion() == null;
    }

    /** L'angle où ce sans-abri s'installe, ou null (aucun angle libre, ou ville pas chargée). */
    @Nullable
    public static BlockPos find(ColonistEntity npc) {
        BlockPos hall = npc.getTownHall();
        if (hall == null || !(npc.level() instanceof ServerLevel level) || !level.isLoaded(hall)) return null;
        long now = level.getGameTime();
        Town t = CACHE.get(hall);
        if (t == null || now < t.at || now - t.at > CACHE_TICKS) {
            if (CACHE.size() > 64) CACHE.clear();
            t = new Town(now, scan(level, hall));
            CACHE.put(hall.immutable(), t);
        }
        CLAIMS.values().removeIf(c -> c.until < now || c.until > now + CACHE_TICKS); // parti, logé, ou d'un autre monde
        Claim mine = CLAIMS.computeIfAbsent(npc.getUUID(), k -> new Claim());
        mine.until = now + CACHE_TICKS;
        if (mine.pos != null && (!level.isLoaded(mine.pos) || height(level, mine.pos) > 0)) return mine.pos;
        mine.pos = null;
        double bd = Double.MAX_VALUE;
        for (Corner c : t.corners) {
            double d = Math.sqrt(c.pos.distSqr(npc.blockPosition())) - 12 * c.height + (c.height == 1 ? 60 : 0);
            if (d >= bd || mine.unreachable.contains(c.pos) || !level.isLoaded(c.pos) || height(level, c.pos) == 0) continue;
            boolean taken = false;
            for (Claim o : CLAIMS.values()) if (o != mine && o.pos != null && o.pos.distSqr(c.pos) < TAKEN_SQR) taken = true;
            if (taken) continue;
            bd = d;
            mine.pos = c.pos;
        }
        return mine.pos;
    }

    /** Il n'arrive pas jusqu'à sa place : il en cherchera une autre. */
    public static void unreachable(ColonistEntity npc) {
        Claim c = CLAIMS.get(npc.getUUID());
        if (c == null || c.pos == null) return;
        c.unreachable.add(c.pos);
        c.pos = null;
    }

    private static List<Corner> scan(ServerLevel level, BlockPos hall) {
        int r = Math.min(REACH, ColonyData.radius(hall));
        List<Corner> out = new ArrayList<>();
        for (int x = hall.getX() - r; x <= hall.getX() + r; x++) {
            for (int z = hall.getZ() - r; z <= hall.getZ() + r; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (Math.abs(p.getY() - hall.getY()) > 5) continue; // ni les toits, ni le chemin de ronde
                int h = height(level, p);
                if (h > 0) out.add(new Corner(p, h));
            }
        }
        return out;
    }

    /** Hauteur (2 à 8) du plus bas des deux murs qui font l'angle à cette case ; 1 au pied d'un rempart, sans angle ; sinon 0. */
    private static int height(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getBlockState(p.above()).isAir()
                || !level.getFluidState(p).isEmpty()) return 0;
        // du vrai sol sous les pieds, pas un toit ni un plancher
        for (int k = 1; k <= 3; k++) if (!level.getBlockState(p.below(k)).isSolidRender(level, p.below(k))) return 0;
        int best = 0, highest = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(p.relative(d)).is(BlockTags.DOORS)) return 0; // pas devant une porte
            int here = wall(level, p, d);
            highest = Math.max(highest, here);
            best = Math.max(best, Math.min(here, wall(level, p, d.getClockWise())));
        }
        return best >= 2 ? best : highest >= RAMPART ? 1 : 0;
    }

    private static int wall(ServerLevel level, BlockPos p, Direction d) {
        BlockPos.MutableBlockPos q = p.relative(d).mutable();
        int h = 0;
        while (h < 8) {
            if (!level.getBlockState(q).isSolidRender(level, q)) break;
            h++;
            q.move(0, 1, 0);
        }
        return h;
    }
}
