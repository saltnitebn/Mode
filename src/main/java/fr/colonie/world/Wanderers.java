package fr.colonie.world;

import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Les gens qui ne vivent dans aucune ville (marchands des caravanes, bandits des forêts) n'existent « en vrai »
 * que près des joueurs ; loin d'eux, ils vivent sur le papier (leur fiche) et leurs services les font avancer.
 * Leurs corps ne sont jamais sauvegardés avec le monde : ils réapparaissent quand un joueur revient.
 */
public final class Wanderers {
    private Wanderers() {}

    /** Fait apparaître le corps d'un PNJ (même identité que sa fiche). */
    @Nullable
    public static ColonistEntity spawn(ServerLevel level, NpcRecord rec, BlockPos at) {
        Entity old = level.getEntity(rec.id());
        if (old instanceof ColonistEntity c && c.isAlive()) return c;
        ColonistEntity npc = Reg.COLONIST.get().create(level);
        if (npc == null) return null;
        npc.setUUID(rec.id());
        npc.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
        if (!level.addFreshEntity(npc)) return null;
        npc.refreshName();
        return npc;
    }

    @Nullable
    public static ColonistEntity body(ServerLevel level, @Nullable UUID id) {
        if (id == null) return null;
        Entity e = level.getEntity(id);
        return e instanceof ColonistEntity c && c.isAlive() ? c : null;
    }

    /** Le sol à cette verticale (le chunk doit être chargé). */
    public static BlockPos surface(ServerLevel level, int x, int z) {
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    /** Un sol sec ? (pas d'eau ni de lave à cet endroit) */
    public static boolean dry(ServerLevel level, BlockPos feet) {
        return level.getFluidState(feet).isEmpty() && level.getFluidState(feet.below()).isEmpty();
    }

    /** Un joueur (pas spectateur) à moins de {@code r} blocs à l'horizontale. */
    public static boolean playerNear(ServerLevel level, double x, double z, double r) {
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) continue;
            double dx = p.getX() - x, dz = p.getZ() - z;
            if (dx * dx + dz * dz < r * r) return true;
        }
        return false;
    }

    public static boolean playerNear(ServerLevel level, BlockPos pos, double r) {
        return playerNear(level, pos.getX() + 0.5, pos.getZ() + 0.5, r);
    }

    /** Une nouvelle pour tous les joueurs (ce qu'on raconte dans les auberges). */
    public static void news(ServerLevel level, Component msg) {
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) p.sendSystemMessage(msg);
    }

    /** Un message pour les joueurs à moins de {@code r} blocs. */
    public static void tellNear(ServerLevel level, BlockPos at, double r, Component msg) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(at) < r * r) p.sendSystemMessage(msg);
        }
    }
}
