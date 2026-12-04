package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.npc.NpcRecord;
import fr.colonie.population.PopulationService;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.world.Caravans;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Les mariages. Dans une ville, un couple se forme quand deux habitants s'apprécient assez (voir
 * {@link PopulationService}) : c'est une noce, et la ville fait la fête le soir même.
 * <p>
 * Entre deux villes voisines, les familles arrangent aussi des mariages : un célibataire d'une ville de PNJ épouse
 * celui ou celle qui lui convient le mieux dans une ville voisine, et part vivre chez son conjoint. Il fait le
 * chemin à pied (il disparaît hors de vue, et réapparaît dans sa nouvelle ville au bout du trajet), avec sa bourse :
 * personne n'apparaît de nulle part, et rien ne se perd. Il emporte aussi les nouvelles de sa ville.
 * <p>
 * Seul un habitant libre part (sans atelier, sans rang, ni garde ni marchand en route), et jamais d'une colonie de
 * joueur ni d'une ville de moins de {@link Wanderers#MIN_TOWN} habitants. Une colonie de joueur peut en revanche
 * accueillir le conjoint venu d'ailleurs.
 */
public final class Marriages {
    private Marriages() {}

    /** Chance par jour, pour chaque ville de PNJ, qu'un mariage s'arrange avec une ville voisine. */
    private static final double CHANCE_PER_DAY = 0.2;
    /** On épouse dans les villes à moins de tant de blocs. */
    private static final int RANGE = 600;

    /** Un couple vient de se former dans la ville : la noce, ce soir. */
    public static void localWedding(ServerLevel level, BlockPos hall, NpcRecord a, NpcRecord b) {
        ColonyData.Colony c = ColonyData.get(level).colony(hall);
        if (c == null) return;
        String names = a.firstName() + " & " + b.firstName();
        SocialLife.plan(level, hall, "wedding", names);
        Component news = Component.translatable("wedding.colonie.local", a.fullName(), b.fullName(), ColonyData.displayName(c));
        SocialLife.rumor(level, hall, news);
        Wanderers.tellNear(level, hall, ColonyData.radius(hall) + 80, news.copy().withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    /** Une fois par jour. */
    static void daily(ServerLevel level, long day) {
        ColonyData data = ColonyData.get(level);
        long now = ColonieCalendar.get(level.getServer()).totalTicks();
        for (BlockPos hall : new ArrayList<>(data.townHalls())) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !c.npcOwned || level.random.nextDouble() >= CHANCE_PER_DAY) continue;
            List<NpcRecord> people = WorkSite.members(level, hall);
            if (people.size() < Wanderers.MIN_TOWN) continue;
            List<NpcRecord> singles = new ArrayList<>();
            for (NpcRecord r : people) if (Wanderers.free(r, now) && single(r, now)) singles.add(r);
            if (singles.isEmpty()) continue;
            NpcRecord mover = singles.get(level.random.nextInt(singles.size()));
            NpcRecord spouse = match(level, data, mover, hall, now);
            if (spouse != null) wed(level, mover, spouse);
        }
    }

    private static boolean single(NpcRecord r, long now) {
        return r.status() == NpcRecord.Status.VIVANT && r.partner() == null && !r.pregnant()
                && r.stage(now) == NpcRecord.LifeStage.ADULTE && r.caravan() == 0 && r.clan() == 0;
    }

    /** Le meilleur parti dans une ville voisine (le plus compatible), ou null. */
    @Nullable
    private static NpcRecord match(ServerLevel level, ColonyData data, NpcRecord mover, BlockPos home, long now) {
        NpcRecord best = null;
        double bestScore = 0;
        for (BlockPos other : data.townHalls()) {
            if (other.equals(home) || other.distSqr(home) > (double) RANGE * RANGE) continue;
            ColonyData.Colony oc = data.colony(other);
            if (oc == null || !(oc.founded || oc.npcOwned)) continue;
            for (NpcRecord r : WorkSite.members(level, other)) {
                if (r.female() == mover.female() || !single(r, now) || r.isFamilyOf(mover)) continue;
                if (r.companion() != null || r.hunting() != null) continue;
                double s = mover.personality().compatibility(r.personality()) + level.random.nextDouble() * 0.2;
                if (s > bestScore) {
                    bestScore = s;
                    best = r;
                }
            }
        }
        return best;
    }

    /** Le mariage : {@code mover} part vivre dans la ville de {@code spouse}. */
    private static void wed(ServerLevel level, NpcRecord mover, NpcRecord spouse) {
        ColonyData data = ColonyData.get(level);
        BlockPos from = mover.hall();
        BlockPos to = spouse.hall();
        ColonyData.Colony fromTown = data.colony(from), toTown = data.colony(to);
        if (from == null || to == null || fromTown == null || toTown == null) return;
        mover.setPartner(spouse.id());
        spouse.setPartner(mover.id());
        mover.addAffinity(spouse.id(), 50);
        spouse.addAffinity(mover.id(), 50);
        // il quitte sa ville : son lit et son métier de journalier restent là-bas ; sa bourse part avec lui
        PopulationService.releaseHome(level, mover);
        mover.setJob(null);
        mover.setWorkplace(null);
        mover.setChest(null);
        mover.setHall(to);
        Caravans.walkHome(level, mover, from); // le trajet à pied, puis il réapparaît chez son conjoint
        SocialLife.carry(level, from, to);    // il apporte les nouvelles de chez lui
        String names = mover.firstName() + " & " + spouse.firstName();
        SocialLife.plan(level, to, "wedding", names);
        Component news = Component.translatable("wedding.colonie.between", mover.fullName(), ColonyData.displayName(fromTown),
                spouse.fullName(), ColonyData.displayName(toTown));
        SocialLife.rumor(level, from, news);
        SocialLife.rumor(level, to, news);
        Wanderers.tellNear(level, to, ColonyData.radius(to) + 80, news.copy().withStyle(ChatFormatting.LIGHT_PURPLE));
        if (!toTown.npcOwned) {
            PopulationService.tellLord(level.getServer(), toTown, Component.translatable("wedding.colonie.newcomer",
                    mover.fullName(), ColonyData.displayName(fromTown), spouse.fullName()).withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }
}
