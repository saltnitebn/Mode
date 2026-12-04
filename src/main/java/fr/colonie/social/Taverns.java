package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.Motivation;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

/**
 * La taverne d'une ville, c'est l'atelier de son cuisinier : le tavernier sert ce qu'il a dans son coffre
 * (le pain qu'il a cuit avec le blé qu'il a acheté), et chaque portion est payée, en vraies pièces, de la bourse du
 * client à celle du tavernier. Quand son coffre est vide, on vient quand même : on cause, on boit de l'eau, on
 * repart sans rien avoir mangé. Rien ne s'y crée.
 * <p>
 * La soirée : après le travail (18 h), et jusqu'à 20 h (21 h un soir de fête). Un habitant n'y va pas tous les
 * soirs : un sur trois en moyenne, plus souvent s'il aime la compagnie, et jamais un enfant.
 */
public final class Taverns {
    private Taverns() {}

    /** 18 h, 20 h et 21 h (horloge du jour : 0 = 6 h). */
    public static final int EVENING_START = 12000, EVENING_END = 14000, FEAST_END = 15000;

    private static long time(Level level) {
        return Math.floorMod(level.getDayTime(), 24000L);
    }

    /** La soirée (18 h – 20 h). */
    public static boolean evening(Level level) {
        long t = time(level);
        return t >= EVENING_START && t < EVENING_END;
    }

    /** La soirée d'une fête, qui dure une heure de plus (18 h – 21 h). */
    public static boolean feastEvening(Level level) {
        long t = time(level);
        return t >= EVENING_START && t < FEAST_END;
    }

    /** Le tavernier de la ville : un cuisinier qui a son atelier et son coffre. Null : pas de taverne. */
    @Nullable
    public static NpcRecord keeper(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return null;
        long now = level.getGameTime();
        Cached c = CACHE.get(hall);
        if (c != null && now - c.at < 600) return c.keeper;
        NpcRecord k = findKeeper(level, hall);
        if (CACHE.size() > 512) CACHE.clear();
        CACHE.put(hall.immutable(), new Cached(k, now));
        return k;
    }

    private record Cached(@Nullable NpcRecord keeper, long at) {}

    /** Le tavernier de chaque ville, revu toutes les 30 secondes (on ne parcourt pas tous les habitants à chaque pas). */
    private static final java.util.Map<BlockPos, Cached> CACHE = new java.util.HashMap<>();

    @Nullable
    private static NpcRecord findKeeper(ServerLevel level, BlockPos hall) {
        NpcRecord best = null;
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (r.job() != JobType.COOK || r.hut() == null || r.chest() == null) continue;
            if (best == null || r.hut().distSqr(hall) < best.hut().distSqr(hall)) best = r; // la taverne du centre
        }
        return best;
    }

    /** L'endroit où l'on se retrouve : devant le comptoir (l'atelier du tavernier). */
    @Nullable
    public static BlockPos place(NpcRecord keeper) {
        return keeper.workplace() != null ? keeper.workplace() : keeper.hut();
    }

    /**
     * Va-t-il à la taverne ce soir ? Tiré une fois par jour et par personne (le même toute la soirée) : environ un
     * soir sur trois, jusqu'à un sur deux pour qui aime la compagnie.
     */
    public static boolean goesTonight(ColonistEntity npc, long day) {
        NpcRecord r = npc.record();
        if (npc.isChild()) return false;
        long h = r.id().getLeastSignificantBits() ^ (day * 0x9E3779B97F4A7C15L);
        h ^= h >>> 29;
        double roll = Math.floorMod(h, 1000) / 1000.0;
        double chance = 0.25 + 0.3 * r.personality().weight(Motivation.COMMUNAUTE);
        return roll < chance;
    }
}
