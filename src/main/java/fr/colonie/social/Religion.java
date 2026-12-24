package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.Motivation;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.population.PopulationService;
import fr.colonie.time.ColonieCalendar;
import fr.colonie.time.Season;
import fr.colonie.world.Caravans;
import fr.colonie.world.Wanderers;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La religion et le calendrier : le prêtre, la messe, les fêtes saisonnières et les pèlerinages.
 * <p>
 * <b>La messe.</b> Tous les sept jours (le dimanche) et chaque jour saint, de 9 h à 10 h 30, le prêtre célèbre la
 * messe dans son église (son lieu de travail, là où le plan de la ville l'a envoyé). Les habitants y vont, plus ou
 * moins selon leur foi. À la quête, chacun donne une ou quelques pièces <i>de sa bourse à celle du prêtre</i>, selon
 * ce qu'il a ; le pauvre ne donne rien. Le lendemain, le prêtre fait l'aumône : ce qu'il a au-delà de sa réserve va,
 * pièce à pièce, aux plus pauvres de la ville. L'argent tourne : rien ne se crée, rien ne se perd.
 * <p>
 * <b>Les fêtes saisonnières.</b> Au milieu de chaque saison, un jour saint : Pâques au printemps, la Saint-Jean
 * l'été, la fête des Moissons l'automne, Noël l'hiver. Messe le matin, banquet le soir devant l'hôtel de ville
 * (le même que celui de la fête du mois, voir {@link Festivals} : il sort du grenier, au-delà de la réserve ; un
 * grenier trop maigre, pas de banquet, mais la messe a lieu).
 * <p>
 * <b>Les pèlerinages.</b> Chaque jour saint, les plus pieux de chaque ville partent en pèlerinage vers le sanctuaire :
 * la ville du pape si elle n'est pas trop loin, sinon la ville voisine qui a une église. Le trajet prend le temps de
 * la marche. Arrivé, le pèlerin laisse son offrande (de sa bourse au clergé du sanctuaire), apporte les nouvelles de
 * chez lui et repart avec celles du sanctuaire ; si un joueur est là, on le voit prier à l'église. Puis il rentre à
 * pied. Celui qui n'a pas de quoi payer l'offrande ne part pas.
 */
public class Religion extends SavedData {
    private static final String NAME = "colonie_religion";

    /** Le dimanche : un jour sur sept. */
    public static final int WEEK = 7;
    /** La messe : 9 h à 10 h 30 ; on s'y rend dès 8 h (horloge du jour : 0 = 6 h). */
    public static final int BELL = 2000, MASS_START = 3000, MASS_END = 4500;
    /** L'offrande d'un pèlerin (pièces). */
    public static final int OFFERING = 5;
    /** Ce que le prêtre garde pour lui avant de faire l'aumône. */
    public static final int CLERGY_RESERVE = 120;
    /** Un habitant qui a moins que cela reçoit l'aumône. */
    public static final int POOR = 10;
    /** Le sanctuaire du pape attire les pèlerins jusqu'à cette distance ; une église voisine, jusqu'à celle-ci. */
    private static final int HOLY_SEE_RANGE = 3000, CHURCH_RANGE = 1200;
    /** Pèlerins au plus par ville et par jour saint. */
    private static final int PILGRIMS_PER_TOWN = 2;
    /** Le temps que le pèlerin passe au sanctuaire (ticks) : cinq minutes. */
    private static final long STAY = 6000;
    /** Vitesse de marche (blocs par seconde), comme une caravane. */
    private static final double SPEED = 2.2;
    /** Marque d'un pèlerin en route (dans {@link NpcRecord#caravan()}, comme {@link Caravans#HOMEWARD}). */
    public static final int PILGRIM = -3;

    /** Un pèlerin : d'où il vient, où il va, quand il arrive et quand il repart. */
    public static final class Pilgrim {
        public final UUID id;
        public final BlockPos home, shrine;
        final long arriveAt;
        long leaveAt;
        boolean arrived;

        Pilgrim(UUID id, BlockPos home, BlockPos shrine, long arriveAt) {
            this.id = id;
            this.home = home;
            this.shrine = shrine;
            this.arriveAt = arriveAt;
        }
    }

    private final Map<UUID, Pilgrim> pilgrims = new HashMap<>();

    public static Religion get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(Religion::new, Religion::load, null), NAME);
    }

    private static boolean enabled() {
        return ColonieConfig.RELIGION.get();
    }

    // ================================================================ le calendrier

    private static long today(MinecraftServer server) {
        return ColonieCalendar.get(server).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    private static Season seasonOf(long day) {
        return ColonieCalendar.Date.of(day * ColonieCalendar.TICKS_PER_DAY).season();
    }

    /** Le jour saint de la saison, s'il tombe ce jour-là : le jour du milieu de la saison. Null sinon. */
    @Nullable
    public static Season holyDay(long day) {
        int seasonDays = ColonieConfig.DAYS_PER_MONTH.get() * ColonieConfig.MONTHS_PER_YEAR.get() / 4;
        if (seasonDays < 1) return null;
        long half = seasonDays / 2;
        Season s = seasonOf(day);
        if (day - half - 1 < 0) return null;
        // exactement « half » jours après le premier jour de la saison
        return seasonOf(day - half) == s && seasonOf(day - half - 1) != s ? s : null;
    }

    /** Y a-t-il messe ce jour-là (dimanche ou jour saint) ? */
    public static boolean massDay(long day) {
        return day % WEEK == WEEK - 1 || holyDay(day) != null;
    }

    private static long time(Level level) {
        return Math.floorMod(level.getDayTime(), 24000L);
    }

    /** On se rend à l'église (8 h – 10 h 30) un jour de messe. */
    public static boolean churchTime(ServerLevel level) {
        if (!enabled()) return false;
        long t = time(level);
        if (t < BELL || t >= MASS_END) return false;
        long day = today(level.getServer());
        if (day != cachedDay) { // demandé par chaque habitant à chaque réflexion : calculé une fois par jour
            cachedMass = massDay(day);
            cachedDay = day;
        }
        return cachedMass;
    }

    private static long cachedDay = Long.MIN_VALUE;
    private static boolean cachedMass;

    /** La messe elle-même (9 h – 10 h 30) : la quête se fait pendant. */
    public static boolean massNow(ServerLevel level) {
        long t = time(level);
        return t >= MASS_START && t < MASS_END && churchTime(level);
    }

    // ================================================================ l'église

    /** Le prêtre d'une ville et son église (son lieu de travail). */
    public record Church(UUID priest, BlockPos nave) {}

    private record Cached(@Nullable Church church, long at) {}

    private static final Map<BlockPos, Cached> CACHE = new HashMap<>();

    /** L'église de la ville : son prêtre (ou le pape) et sa nef. Null : pas d'église desservie. Revu toutes les 30 s. */
    @Nullable
    public static Church church(ServerLevel level, @Nullable BlockPos hall) {
        if (hall == null) return null;
        long now = level.getGameTime();
        Cached c = CACHE.get(hall);
        if (c != null && now - c.at < 600) return c.church;
        Church found = findChurch(level, hall);
        if (CACHE.size() > 512) CACHE.clear();
        CACHE.put(hall.immutable(), new Cached(found, now));
        return found;
    }

    @Nullable
    private static Church findChurch(ServerLevel level, BlockPos hall) {
        NpcRecord best = null;
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (!clergy(r) || r.caravan() != 0) continue;
            BlockPos at = r.workplace() != null ? r.workplace() : r.hut();
            if (at == null) continue;
            // le pape d'abord (la cathédrale), puis le prêtre le plus proche du centre
            if (best == null || r.role() == NpcRole.POPE && best.role() != NpcRole.POPE
                    || (r.role() == best.role() && at.distSqr(hall) < where(best).distSqr(hall))) best = r;
        }
        return best == null ? null : new Church(best.id(), where(best).immutable());
    }

    private static BlockPos where(NpcRecord r) {
        return r.workplace() != null ? r.workplace() : r.hut();
    }

    public static boolean clergy(NpcRecord r) {
        return r.role() == NpcRole.PRIEST || r.role() == NpcRole.POPE || r.role() == NpcRole.ABBOT;
    }

    /** Va-t-il à la messe aujourd'hui ? Tiré une fois par jour et par personne : plus souvent s'il a la foi. */
    public static boolean goesToMass(ColonistEntity npc, long day) {
        NpcRecord r = npc.record();
        if (r.job() == JobType.GUARD && !npc.isChild()) return false; // la garde reste à son poste
        long h = r.id().getMostSignificantBits() ^ (day * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 31;
        double roll = Math.floorMod(h, 1000) / 1000.0;
        return roll < 0.45 + 0.5 * r.personality().weight(Motivation.FOI);
    }

    public static long day(ServerLevel level) {
        return today(level.getServer());
    }

    /**
     * La quête : ce qu'un fidèle donne, selon sa bourse, passe à celle du prêtre. Le pauvre ne donne rien.
     * Retourne le montant donné.
     */
    public static long collect(ServerLevel level, NpcRecord giver, Church church) {
        if (giver.id().equals(church.priest())) return 0;
        long c = giver.coins();
        long gift = c >= 200 ? 3 : c >= 60 ? 2 : c >= 15 ? 1 : 0;
        if (gift == 0) return 0;
        NpcRecord priest = NpcRegistry.get(level.getServer()).find(church.priest());
        if (priest == null || priest.status() != NpcRecord.Status.VIVANT) return 0;
        giver.addCoins(-gift);
        priest.addCoins(gift);
        return gift;
    }

    // ================================================================ chaque jour

    /** Une fois par jour (au changement de jour, avec les autres fêtes). */
    static void daily(ServerLevel level, long day) {
        if (!enabled()) return;
        ColonyData data = ColonyData.get(level);
        // le lendemain de la messe, l'aumône
        if (massDay(day - 1)) {
            for (BlockPos hall : data.townHalls()) alms(level, hall);
        }
        Season holy = holyDay(day);
        if (holy == null) return;
        Religion rel = get(level);
        Component feastName = Component.translatable("holy.colonie.name." + holy.name().toLowerCase(java.util.Locale.ROOT));
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !(c.founded || c.npcOwned)) continue;
            List<NpcRecord> people = WorkSite.members(level, hall);
            if (people.size() < 3) continue;
            // la fête du soir, si le grenier le permet (sinon : la messe seulement)
            boolean banquet = Festivals.spare(level, hall, people.size()) >= people.size()
                    && SocialLife.plan(level, hall, "holy_" + holy.name().toLowerCase(java.util.Locale.ROOT), "");
            Component msg = Component.translatable(banquet ? "holy.colonie.feast" : "holy.colonie.lean", feastName, ColonyData.displayName(c))
                    .withStyle(banquet ? ChatFormatting.GOLD : ChatFormatting.GRAY);
            if (!c.npcOwned) PopulationService.tellLord(level.getServer(), c, msg);
            Wanderers.tellNear(level, hall, ColonyData.radius(hall) + 80, msg);
            rel.sendPilgrims(level, hall, people, feastName);
        }
    }

    /** L'aumône : ce que chaque prêtre a au-delà de sa réserve va, deux pièces à la fois, aux plus pauvres. */
    private static void alms(ServerLevel level, BlockPos hall) {
        List<NpcRecord> people = WorkSite.members(level, hall);
        List<NpcRecord> poor = new ArrayList<>();
        for (NpcRecord r : people) if (!clergy(r) && r.coins() < POOR && r.caravan() == 0 && r.clan() == 0) poor.add(r);
        if (poor.isEmpty()) return;
        poor.sort((a, b) -> Long.compare(a.coins(), b.coins()));
        for (NpcRecord priest : people) {
            if (!clergy(priest)) continue;
            int i = 0;
            while (priest.coins() - 2 >= CLERGY_RESERVE && i < poor.size()) {
                priest.addCoins(-2);
                poor.get(i++).addCoins(2);
            }
        }
    }

    // ================================================================ les pèlerinages

    /** Le sanctuaire où vont les pèlerins de cette ville : la ville du pape, sinon l'église voisine. Null : aucun. */
    @Nullable
    private static BlockPos shrine(ServerLevel level, BlockPos home) {
        ColonyData data = ColonyData.get(level);
        BlockPos holySee = null, nearest = null;
        double dSee = Double.MAX_VALUE, dNear = Double.MAX_VALUE;
        for (BlockPos other : data.townHalls()) {
            if (other.equals(home)) continue;
            Church ch = church(level, other);
            if (ch == null) continue;
            double d = other.distSqr(home);
            NpcRecord p = NpcRegistry.get(level.getServer()).find(ch.priest());
            if (p != null && p.role() == NpcRole.POPE && d < (double) HOLY_SEE_RANGE * HOLY_SEE_RANGE && d < dSee) {
                holySee = other;
                dSee = d;
            }
            if (d < (double) CHURCH_RANGE * CHURCH_RANGE && d < dNear) {
                nearest = other;
                dNear = d;
            }
        }
        return holySee != null ? holySee : nearest;
    }

    /** Les plus pieux de la ville partent pour le sanctuaire, s'ils ont de quoi payer l'offrande. */
    private void sendPilgrims(ServerLevel level, BlockPos home, List<NpcRecord> people, Component feastName) {
        BlockPos to = shrine(level, home);
        if (to == null) return;
        long now = level.getGameTime();
        List<NpcRecord> pious = new ArrayList<>();
        for (NpcRecord r : people) {
            if (r.stage(now) != NpcRecord.LifeStage.ADULTE || r.role() != NpcRole.NONE || r.job() == JobType.GUARD) continue;
            if (r.caravan() != 0 || r.clan() != 0 || r.hunting() != null || r.companion() != null || r.fence() || r.training() > 0) continue;
            if (r.coins() < OFFERING * 2L || r.personality().weight(Motivation.FOI) < 0.5f) continue;
            pious.add(r);
        }
        if (pious.isEmpty()) return;
        pious.sort((a, b) -> Float.compare(b.personality().weight(Motivation.FOI), a.personality().weight(Motivation.FOI)));
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony from = data.colony(home), dest = data.colony(to);
        if (from == null || dest == null) return;
        long walk = (long) (Math.sqrt(home.distSqr(to)) / SPEED * 20);
        for (int i = 0; i < Math.min(PILGRIMS_PER_TOWN, pious.size()); i++) {
            NpcRecord r = pious.get(i);
            ColonistEntity body = Wanderers.body(level, r.id());
            r.setCaravan(PILGRIM);
            Wanderers.fade(level, body);
            pilgrims.put(r.id(), new Pilgrim(r.id(), home.immutable(), to.immutable(), now + walk));
            Component news = Component.translatable("pilgrim.colonie.leave", r.fullName(),
                    ColonyData.displayName(from), ColonyData.displayName(dest), feastName);
            SocialLife.rumor(level, home, news);
            // le seigneur sait où passent ses habitants : sans cela, il croirait l'un d'eux disparu
            if (!from.npcOwned) fr.colonie.population.PopulationService.tellLord(level.getServer(), from,
                    news.copy().withStyle(ChatFormatting.AQUA));
        }
        setDirty();
    }

    /** Le pèlerinage en cours de ce PNJ, ou null. */
    @Nullable
    public static Pilgrim pilgrim(ServerLevel level, UUID id) {
        return get(level).pilgrims.get(id);
    }

    /** Appelé chaque minute de jeu (avec la vie sociale) : les arrivées au sanctuaire et les départs. */
    static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        Religion rel = get(level);
        if (rel.pilgrims.isEmpty()) return;
        long now = level.getGameTime();
        NpcRegistry reg = NpcRegistry.get(server);
        ColonyData data = ColonyData.get(level);
        boolean changed = false;
        for (var it = rel.pilgrims.values().iterator(); it.hasNext(); ) {
            Pilgrim p = it.next();
            NpcRecord r = reg.find(p.id);
            if (r == null || r.status() != NpcRecord.Status.VIVANT || r.caravan() != PILGRIM) {
                it.remove();
                changed = true;
                continue;
            }
            if (!p.arrived && now >= p.arriveAt) {
                arrive(level, data, reg, p, r);
                p.arrived = true;
                p.leaveAt = now + STAY;
                changed = true;
            } else if (p.arrived && now >= p.leaveAt) {
                // il rentre à pied : son corps (s'il est là) s'en va hors de vue, et il réapparaîtra chez lui
                Caravans.walkHome(level, r, p.shrine);
                it.remove();
                changed = true;
            }
        }
        if (changed) rel.setDirty();
    }

    /** Arrivé au sanctuaire : l'offrande, les nouvelles, et, si quelqu'un regarde, il va prier à l'église. */
    private static void arrive(ServerLevel level, ColonyData data, NpcRegistry reg, Pilgrim p, NpcRecord r) {
        ColonyData.Colony shrine = data.colony(p.shrine), home = data.colony(p.home);
        if (shrine == null) return; // le sanctuaire n'est plus : il rentre sans rien laisser
        long gift = Math.min(OFFERING, r.coins());
        Church ch = church(level, p.shrine);
        NpcRecord priest = ch == null ? null : reg.find(ch.priest());
        if (priest != null && priest.status() == NpcRecord.Status.VIVANT) {
            r.addCoins(-gift);
            priest.addCoins(gift);
        } else {
            // plus de clergé : l'offrande va au tronc de la ville (son trésor)
            r.addCoins(-gift);
            shrine.treasury += gift;
            data.markDirty();
        }
        SocialLife.carry(level, p.home, p.shrine);
        SocialLife.carry(level, p.shrine, p.home);
        Component msg = Component.translatable("pilgrim.colonie.arrive", r.fullName(),
                home == null ? "?" : ColonyData.displayName(home), ColonyData.displayName(shrine), gift);
        Wanderers.tellNear(level, p.shrine, ColonyData.radius(p.shrine) + 48, msg.copy().withStyle(ChatFormatting.AQUA));
        // on le voit prier, si la ville est chargée et qu'il y a une place hors de vue
        if (ch != null && level.isLoaded(p.shrine) && Wanderers.playerNear(level, p.shrine, ColonyData.radius(p.shrine) + 96)) {
            BlockPos spot = Wanderers.homeSpot(level, p.shrine, ColonyData.radius(p.shrine));
            if (spot != null) Wanderers.spawn(level, r, spot);
        }
        ColonieMod.LOGGER.debug("Pèlerin {} arrivé à {}", r.fullName(), ColonyData.displayName(shrine));
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Pilgrim p : pilgrims.values()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("id", p.id);
            t.putLong("home", p.home.asLong());
            t.putLong("shrine", p.shrine.asLong());
            t.putLong("arriveAt", p.arriveAt);
            t.putLong("leaveAt", p.leaveAt);
            t.putBoolean("arrived", p.arrived);
            list.add(t);
        }
        tag.put("pilgrims", list);
        return tag;
    }

    public static Religion load(CompoundTag tag, HolderLookup.Provider registries) {
        Religion r = new Religion();
        for (Tag e : tag.getList("pilgrims", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) e;
            if (!t.hasUUID("id") || !t.contains("home") || !t.contains("shrine")) continue;
            BlockPos home = BlockPos.of(t.getLong("home")), shrine = BlockPos.of(t.getLong("shrine"));
            Pilgrim p = new Pilgrim(t.getUUID("id"), home, shrine, t.getLong("arriveAt"));
            p.leaveAt = t.getLong("leaveAt");
            p.arrived = t.getBoolean("arrived");
            r.pilgrims.put(p.id, p);
        }
        return r;
    }
}
