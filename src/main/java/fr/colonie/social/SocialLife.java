package fr.colonie.social;

import fr.colonie.colony.ColonyData;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * La vie sociale des villes : les rumeurs qui circulent et les fêtes prévues.
 * <p>
 * <b>Les rumeurs.</b> Une nouvelle (une caravane pillée, un camp de brigands, une noce…) naît dans la ville la plus
 * proche de l'endroit où c'est arrivé. Elle n'est connue que là. Elle voyage ensuite comme les gens : les caravanes
 * emportent tout ce que savait leur ville de départ, et chaque jour le bouche-à-oreille la porte aux villes voisines
 * (plus vite depuis une ville qui a une taverne). Au bout de {@link #RUMOR_DAYS} jours, on n'en parle plus.
 * Un joueur n'apprend une nouvelle lointaine qu'en passant dans une ville qui la connaît : un habitant la lui
 * raconte, à la taverne le soir surtout. Rien n'arrive par magie à l'oreille de tout le monde.
 * <p>
 * <b>Les fêtes.</b> Une fête par mois dans chaque ville (le dernier jour du mois), et une noce à chaque mariage.
 * Le banquet sort du grenier de la ville : s'il n'y a pas assez de réserves, pas de fête (voir {@link Festivals}).
 */
public class SocialLife extends SavedData {
    private static final String NAME = "colonie_social";
    /** Durée de vie d'une rumeur (jours). */
    public static final int RUMOR_DAYS = 30;
    /** Une nouvelle naît dans la ville la plus proche, à moins de tant de blocs ; au-delà, personne ne l'a vue. */
    private static final int WITNESS_RANGE = 640;
    /** Le bouche-à-oreille va d'une ville à ses voisines à moins de tant de blocs. */
    private static final int NEIGHBOUR_RANGE = 700;

    /** Une rumeur : le texte (au format des messages du jeu), le jour où elle est née, la ville où elle est née. */
    static final class Rumor {
        final int id;
        final String json;
        final long day;
        final BlockPos origin;
        /** Pour une rumeur sur un joueur (voir {@link Reputation}) : qui, quel acte, et qui l'a vu de ses yeux. */
        @Nullable UUID about;
        String deed = "";
        Set<UUID> seen = new HashSet<>();
        /** Combien de jours on en parle. */
        int days = RUMOR_DAYS;

        Rumor(int id, String json, long day, BlockPos origin) {
            this.id = id;
            this.json = json;
            this.day = day;
            this.origin = origin;
        }
    }

    /** Une ville apprend une rumeur : si elle parle d'un joueur, la ville et ses habitants réagissent. */
    private static void learned(ServerLevel level, Rumor r, BlockPos town) {
        if (r.about != null) Reputation.heard(level, town, r.about, r.deed, town.equals(r.origin), r.seen);
    }

    /** Une fête prévue : le jour, la raison (fête du mois ou noce) et, pour une noce, les mariés. */
    public record Festival(long day, String reason, String names) {
        public boolean wedding() {
            return reason.equals("wedding");
        }
    }

    private final Map<Integer, Rumor> rumors = new LinkedHashMap<>();
    /** Ce que sait chaque ville (hôtel de ville) : rumeur → jour où elle l'a apprise. */
    private final Map<BlockPos, Map<Integer, Long>> known = new HashMap<>();
    private final Map<BlockPos, Festival> festivals = new HashMap<>();
    private int nextId = 1;
    private long lastDay = -1;

    public static SocialLife get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(SocialLife::new, SocialLife::load, null), NAME);
    }

    static long today(MinecraftServer server) {
        return ColonieCalendar.get(server).totalTicks() / ColonieCalendar.TICKS_PER_DAY;
    }

    // ================================================================ rumeurs

    /**
     * Une nouvelle vient d'arriver à {@code at} : elle naît dans la ville la plus proche (si une ville est assez
     * près pour l'avoir vue). Retourne cette ville, ou null.
     */
    @Nullable
    public static BlockPos rumor(ServerLevel level, BlockPos at, Component msg) {
        BlockPos town = ColonyData.get(level).nearestTownHall(at, WITNESS_RANGE);
        if (town == null) return null;
        SocialLife s = get(level);
        String json;
        try {
            json = Component.Serializer.toJson(msg, level.registryAccess());
        } catch (RuntimeException e) {
            return null;
        }
        long day = today(level.getServer());
        Rumor r = new Rumor(s.nextId++, json, day, town.immutable());
        s.rumors.put(r.id, r);
        s.known.computeIfAbsent(r.origin, k -> new HashMap<>()).put(r.id, day);
        s.setDirty();
        return town;
    }

    /**
     * Une rumeur sur un acte du joueur, qui naît directement dans la ville {@code town} (celle qui l'a vu).
     * Retourne son numéro, ou 0.
     */
    static int rumorAbout(ServerLevel level, BlockPos town, Component msg, UUID player, String deed, int days, Set<UUID> seen) {
        SocialLife s = get(level);
        String json;
        try {
            json = Component.Serializer.toJson(msg, level.registryAccess());
        } catch (RuntimeException e) {
            return 0;
        }
        long day = today(level.getServer());
        Rumor r = new Rumor(s.nextId++, json, day, town.immutable());
        r.about = player;
        r.deed = deed;
        r.days = days;
        r.seen = seen;
        s.rumors.put(r.id, r);
        s.known.computeIfAbsent(r.origin, k -> new HashMap<>()).put(r.id, day);
        s.setDirty();
        learned(level, r, r.origin);
        return r.id;
    }

    /** Ce que sait {@code from}, {@code to} l'apprend (une caravane, un voyageur, un marié qui déménage). */
    public static void carry(ServerLevel level, @Nullable BlockPos from, @Nullable BlockPos to) {
        if (from == null || to == null || from.equals(to)) return;
        SocialLife s = get(level);
        Map<Integer, Long> src = s.known.get(from);
        if (src == null || src.isEmpty()) return;
        long day = today(level.getServer());
        Map<Integer, Long> dst = s.known.computeIfAbsent(to.immutable(), k -> new HashMap<>());
        boolean changed = false;
        for (Integer id : src.keySet()) {
            if (dst.putIfAbsent(id, day) == null) {
                changed = true;
                Rumor r = s.rumors.get(id);
                if (r != null) learned(level, r, to.immutable());
            }
        }
        if (changed) s.setDirty();
    }

    /**
     * Une rumeur que connaît cette ville, pour la raconter à un joueur (les plus fraîches d'abord, un peu au
     * hasard), sans redire celle qu'il vient d'entendre. Null si la ville ne sait rien.
     */
    @Nullable
    public static Component tell(ServerLevel level, BlockPos town, RandomSource rnd, int notId) {
        SocialLife s = get(level);
        Map<Integer, Long> k = s.known.get(town);
        if (k == null || k.isEmpty()) return null;
        List<Rumor> list = new ArrayList<>();
        for (Integer id : k.keySet()) {
            Rumor r = s.rumors.get(id);
            if (r != null && r.id != notId) list.add(r);
        }
        if (list.isEmpty()) return null;
        list.sort((a, b) -> Long.compare(b.day, a.day));
        Rumor pick = list.get(rnd.nextInt(Math.min(3, list.size())));
        s.lastTold = pick.id;
        Component msg;
        try {
            msg = Component.Serializer.fromJson(pick.json, level.registryAccess());
        } catch (RuntimeException e) {
            return null;
        }
        if (msg == null) return null;
        long ago = today(level.getServer()) - pick.day;
        return Component.translatable(ago <= 0 ? "rumor.colonie.today" : ago == 1 ? "rumor.colonie.yesterday" : "rumor.colonie.days_ago",
                msg, ago);
    }

    /** La dernière rumeur racontée (pour ne pas la répéter tout de suite). */
    transient int lastTold;

    public static int lastTold(ServerLevel level) {
        return get(level).lastTold;
    }

    /** Nombre de rumeurs qui courent dans cette ville (pour la fiche et le débogage). */
    public static int count(ServerLevel level, BlockPos town) {
        Map<Integer, Long> k = get(level).known.get(town);
        return k == null ? 0 : k.size();
    }

    /** Une fois par jour : on oublie les vieilles nouvelles, le bouche-à-oreille gagne les villes voisines. */
    private void dailyRumors(ServerLevel level, long day) {
        Iterator<Rumor> it = rumors.values().iterator();
        while (it.hasNext()) {
            Rumor r = it.next();
            if (day - r.day > r.days) it.remove();
        }
        for (Iterator<Map.Entry<BlockPos, Map<Integer, Long>>> e = known.entrySet().iterator(); e.hasNext(); ) {
            Map.Entry<BlockPos, Map<Integer, Long>> en = e.next();
            en.getValue().keySet().removeIf(id -> !rumors.containsKey(id));
            if (en.getValue().isEmpty() || ColonyData.get(level).colony(en.getKey()) == null) e.remove();
        }
        // le bouche-à-oreille : chaque nouvelle apprise avant aujourd'hui a une chance de gagner chaque ville voisine
        ColonyData data = ColonyData.get(level);
        List<BlockPos> halls = new ArrayList<>(data.townHalls());
        Map<BlockPos, Map<Integer, Long>> learned = new HashMap<>();
        for (Map.Entry<BlockPos, Map<Integer, Long>> en : known.entrySet()) {
            BlockPos from = en.getKey();
            double chance = Taverns.keeper(level, from) != null ? 0.5 : 0.25; // à la taverne, on cause davantage
            for (BlockPos to : halls) {
                if (to.equals(from) || to.distSqr(from) > (double) NEIGHBOUR_RANGE * NEIGHBOUR_RANGE) continue;
                Map<Integer, Long> dst = known.get(to);
                for (Map.Entry<Integer, Long> r : en.getValue().entrySet()) {
                    if (r.getValue() >= day) continue; // une nouvelle du jour n'a pas encore voyagé
                    if (dst != null && dst.containsKey(r.getKey())) continue;
                    if (level.random.nextDouble() < chance) learned.computeIfAbsent(to, k -> new HashMap<>()).put(r.getKey(), day);
                }
            }
        }
        for (Map.Entry<BlockPos, Map<Integer, Long>> en : learned.entrySet()) {
            Map<Integer, Long> dst = known.computeIfAbsent(en.getKey(), k -> new HashMap<>());
            for (Map.Entry<Integer, Long> r : en.getValue().entrySet()) {
                if (dst.putIfAbsent(r.getKey(), r.getValue()) == null) {
                    Rumor rumor = rumors.get(r.getKey());
                    if (rumor != null) learned(level, rumor, en.getKey());
                }
            }
        }
        setDirty();
    }

    // ================================================================ fêtes

    @Nullable
    public static Festival festival(ServerLevel level, BlockPos hall) {
        Festival f = get(level).festivals.get(hall);
        return f != null && f.day == today(level.getServer()) ? f : null;
    }

    /** Prévoit une fête ce soir dans cette ville (une noce passe avant la fête du mois). */
    public static boolean plan(ServerLevel level, BlockPos hall, String reason, String names) {
        SocialLife s = get(level);
        long day = today(level.getServer());
        Festival f = s.festivals.get(hall);
        if (f != null && f.day == day && (f.wedding() || !reason.equals("wedding"))) return false;
        s.festivals.put(hall.immutable(), new Festival(day, reason, names));
        s.setDirty();
        return true;
    }

    // ================================================================ chaque minute

    /** Appelé chaque minute de jeu (avec la population). */
    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        SocialLife s = get(level);
        long day = today(server);
        Religion.tick(server); // les pèlerins en route
        if (s.lastDay == day) return;
        s.lastDay = day;
        s.festivals.values().removeIf(f -> f.day < day);
        s.dailyRumors(level, day);
        Festivals.daily(level, day);
        Religion.daily(level, day); // l'aumône, les jours saints et les pèlerinages
        Marriages.daily(level, day);
        Ambitions.daily(level, day);
        Bank.daily(level, day); // les échéances des prêts, les dépôts et les nouvelles demandes
        fr.colonie.population.Apprenticeship.daily(level, day); // les apprentis et la transmission des ateliers
        s.setDirty();
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("nextId", nextId);
        tag.putLong("lastDay", lastDay);
        ListTag list = new ListTag();
        for (Rumor r : rumors.values()) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", r.id);
            t.putString("text", r.json);
            t.putLong("day", r.day);
            t.putLong("origin", r.origin.asLong());
            if (r.about != null) {
                t.putUUID("about", r.about);
                t.putString("deed", r.deed);
                t.putInt("days", r.days);
                ListTag seen = new ListTag();
                for (UUID u : r.seen) {
                    CompoundTag st = new CompoundTag();
                    st.putUUID("u", u);
                    seen.add(st);
                }
                t.put("seen", seen);
            }
            list.add(t);
        }
        tag.put("rumors", list);
        ListTag towns = new ListTag();
        for (Map.Entry<BlockPos, Map<Integer, Long>> en : known.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("hall", en.getKey().asLong());
            int[] ids = new int[en.getValue().size()];
            long[] days = new long[ids.length];
            int i = 0;
            for (Map.Entry<Integer, Long> r : en.getValue().entrySet()) {
                ids[i] = r.getKey();
                days[i++] = r.getValue();
            }
            t.putIntArray("ids", ids);
            t.putLongArray("days", days);
            towns.add(t);
        }
        tag.put("known", towns);
        ListTag fest = new ListTag();
        for (Map.Entry<BlockPos, Festival> en : festivals.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("hall", en.getKey().asLong());
            t.putLong("day", en.getValue().day());
            t.putString("reason", en.getValue().reason());
            t.putString("names", en.getValue().names());
            fest.add(t);
        }
        tag.put("festivals", fest);
        return tag;
    }

    public static SocialLife load(CompoundTag tag, HolderLookup.Provider registries) {
        SocialLife s = new SocialLife();
        s.nextId = Math.max(1, tag.getInt("nextId"));
        s.lastDay = tag.contains("lastDay") ? tag.getLong("lastDay") : -1;
        for (Tag raw : tag.getList("rumors", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Rumor r = new Rumor(t.getInt("id"), t.getString("text"), t.getLong("day"), BlockPos.of(t.getLong("origin")));
            if (t.hasUUID("about")) {
                r.about = t.getUUID("about");
                r.deed = t.getString("deed");
                r.days = t.getInt("days") > 0 ? t.getInt("days") : RUMOR_DAYS;
                for (Tag st : t.getList("seen", Tag.TAG_COMPOUND)) r.seen.add(((CompoundTag) st).getUUID("u"));
            }
            s.rumors.put(r.id, r);
        }
        for (Tag raw : tag.getList("known", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            int[] ids = t.getIntArray("ids");
            long[] days = t.getLongArray("days");
            Map<Integer, Long> m = new HashMap<>();
            for (int i = 0; i < ids.length && i < days.length; i++) m.put(ids[i], days[i]);
            s.known.put(BlockPos.of(t.getLong("hall")), m);
        }
        for (Tag raw : tag.getList("festivals", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            s.festivals.put(BlockPos.of(t.getLong("hall")), new Festival(t.getLong("day"), t.getString("reason"), t.getString("names")));
        }
        return s;
    }
}
