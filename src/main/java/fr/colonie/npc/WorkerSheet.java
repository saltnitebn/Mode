package fr.colonie.npc;

import fr.colonie.colony.ColonyData;
import fr.colonie.quest.QuestService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * La fiche de l'ouvrier d'un atelier, ouverte depuis le bloc de l'atelier : inutile de lui courir après. Au loin, la
 * fiche dit où il est ; s'il n'est pas dans les parages (en voyage, avec un joueur…), un message le dit.
 */
public final class WorkerSheet {
    private WorkerSheet() {}

    /** Ouvre la fiche de l'ouvrier de cet atelier ; faux si l'atelier n'a pas d'ouvrier. */
    public static boolean open(ServerPlayer p, BlockPos hut) {
        ServerLevel level = p.serverLevel();
        UUID id = ColonyData.get(level).workerOf(hut);
        NpcRecord r = id == null ? null : NpcRegistry.get(level.getServer()).find(id);
        if (r == null || r.status() != NpcRecord.Status.VIVANT) return false;
        if (level.getEntity(id) instanceof ColonistEntity npc && npc.isAlive()) {
            npc.showSheet(p);
            return true;
        }
        String key = r.companion() != null ? "msg.colonie.worker_away.companion"
                : r.caravan() != 0 ? "msg.colonie.worker_away.travel" : "msg.colonie.worker_away.far";
        p.sendSystemMessage(Component.translatable(key, r.fullName()));
        return true;
    }

    /** « À 43 blocs vers le nord-est », ou null s'il est tout près du joueur. */
    @Nullable
    static Component whereabouts(ServerPlayer p, ColonistEntity npc) {
        double d = Math.sqrt(p.distanceToSqr(npc));
        if (d < fr.colonie.colony.block.GuildDecorBlock.talkRange(npc)) return null;
        return Component.translatable("npc.colonie.whereabouts", Math.round(d),
                QuestService.direction(p.blockPosition(), npc.blockPosition()));
    }
}
