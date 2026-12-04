package fr.colonie.politics;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Ranks;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.WorldPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Les puissances du monde et leurs terres.
 * <p>
 * Une <b>puissance</b> est une colonie qui ne doit rien à personne : un château, une ville (celle du roi comprise),
 * le bourg, ou la colonie d'un joueur qui n'a pas prêté serment. Ses <b>terres</b> sont elle-même et toutes les
 * colonies qui lui doivent tribut, directement ou par un vassal. Les abbayes et les villages libres ne sont pas des
 * puissances : ils ne font pas la guerre. Les <b>ressources rares</b> (mines et ports) sont ce pour quoi l'on se
 * bat : celui qui les tient en reçoit le tribut, donc l'argent.
 */
public final class Realms {
    private Realms() {
    }

    /** La puissance dont dépend cette colonie (en remontant les suzerains), ou null s'il n'y en a pas. */
    @Nullable
    public static BlockPos sovereign(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return null;
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = data.colony(hall);
        for (int i = 0; i < 8 && c != null; i++) {
            if (c.suzerain == null) return isPower(level, c) ? c.hall : null;
            ColonyData.Colony up = data.colony(c.suzerain);
            if (up == null) return isPower(level, c) ? c.hall : null;
            c = up;
        }
        return null;
    }

    /** Une colonie qui ne doit rien à personne et qui peut lever une armée. */
    public static boolean isPower(ServerLevel level, @Nullable ColonyData.Colony c) {
        if (c == null || c.suzerain != null || !c.founded) return false;
        if (!c.npcOwned) return c.owner != null;
        Site s = WorldPlan.get(level).byHall(c.hall);
        return s != null && (s.kind == SiteKind.CHATEAU || s.kind == SiteKind.VILLE || s.kind == SiteKind.BOURG);
    }

    public static List<ColonyData.Colony> powers(ServerLevel level) {
        ColonyData data = ColonyData.get(level);
        List<ColonyData.Colony> out = new ArrayList<>();
        for (BlockPos h : data.townHalls()) {
            ColonyData.Colony c = data.colony(h);
            if (isPower(level, c)) out.add(c);
        }
        return out;
    }

    /** La puissance et toutes ses terres. */
    public static List<ColonyData.Colony> lands(ServerLevel level, BlockPos power) {
        ColonyData data = ColonyData.get(level);
        List<ColonyData.Colony> out = new ArrayList<>();
        for (BlockPos h : data.townHalls()) {
            ColonyData.Colony c = data.colony(h);
            if (c != null && power.equals(sovereign(level, h))) out.add(c);
        }
        return out;
    }

    /** Mines et ports : les ressources rares qu'on se dispute. */
    public static boolean prize(@Nullable Site s) {
        return s != null && s.built && s.hall != null && (s.kind == SiteKind.MINE || s.kind == SiteKind.PORT);
    }

    /** Le nom de la puissance, tel qu'on le dit : « le domaine de Rougebois », « Valbrune ». */
    public static String name(ServerLevel level, @Nullable BlockPos power) {
        ColonyData.Colony c = power == null ? null : ColonyData.get(level).colony(power);
        if (c == null) return "?";
        Site s = WorldPlan.get(level).byHall(c.hall);
        if (s != null && s.kind == SiteKind.CHATEAU) return "domaine " + ColonyData.ofDomain(c);
        return ColonyData.displayName(c);
    }

    /** Le chef de la puissance (seigneur, roi ou bourgmestre), ou null. */
    @Nullable
    public static NpcRecord leader(ServerLevel level, BlockPos power) {
        NpcRecord best = null;
        for (NpcRecord r : WorkSite.members(level, power)) {
            NpcRole ro = r.role();
            if (ro == NpcRole.KING || ro == NpcRole.LORD) return r;
            if (ro == NpcRole.CHEF) best = r;
        }
        return best;
    }

    /**
     * Les combattants qu'une colonie peut envoyer à la guerre : ses gardes formés, ses chevaliers et ses barons,
     * moins deux gardes qui restent aux portes. Ceux qui sont partis en caravane, en compagnie d'un joueur ou chez
     * les brigands ne comptent pas. Les colonies d'un joueur ne se battent que pour leur propre guerre.
     */
    public static List<NpcRecord> fighters(ServerLevel level, ColonyData.Colony c, @Nullable BlockPos leader) {
        List<NpcRecord> out = new ArrayList<>();
        if (!c.npcOwned && !c.hall.equals(leader)) return out;
        List<NpcRecord> guards = new ArrayList<>();
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.caravan() != 0 || r.clan() != 0 || r.companion() != null) continue;
            if (r.role() == NpcRole.KNIGHT || r.role() == NpcRole.BARON) out.add(r);
            else if (r.job() == JobType.GUARD && r.training() <= 0 && r.role() == NpcRole.NONE) guards.add(r);
        }
        guards.sort((a, b) -> Integer.compare(Ranks.level(a), Ranks.level(b)));
        // les deux plus faibles gardent la ville
        for (int i = Math.min(2, guards.size()); i < guards.size(); i++) out.add(guards.get(i));
        return out;
    }

    /** Toute l'armée d'une puissance (ses terres). */
    public static List<NpcRecord> army(ServerLevel level, BlockPos power) {
        List<NpcRecord> out = new ArrayList<>();
        for (ColonyData.Colony c : lands(level, power)) out.addAll(fighters(level, c, power));
        return out;
    }

    /** La force d'un combattant (comme pour les embuscades des brigands). */
    public static double strength(NpcRecord r) {
        return Ranks.level(r) + 3;
    }

    public static double strength(List<NpcRecord> army) {
        double s = 0;
        for (NpcRecord r : army) s += strength(r);
        return s;
    }

    /** Trouve un PNJ par son identifiant (vivant), ou null. */
    @Nullable
    static NpcRecord alive(ServerLevel level, java.util.UUID id) {
        NpcRecord r = NpcRegistry.get(level.getServer()).find(id);
        return r != null && r.status() == NpcRecord.Status.VIVANT ? r : null;
    }
}
