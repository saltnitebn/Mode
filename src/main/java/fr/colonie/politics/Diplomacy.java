package fr.colonie.politics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Ce que les puissances pensent les unes des autres, les traités qu'elles ont signés et les guerres en cours.
 * Une seule sauvegarde pour tout le monde (dans l'Overworld).
 */
public class Diplomacy extends SavedData {
    private static final String NAME = "colonie_politique";

    public enum Treaty {
        NONE, TREVE, COMMERCE, ALLIANCE;

        public String key() {
            return "politics.colonie.treaty." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Entre deux puissances : l'humeur (-100 haine, +100 amitié) et le traité en vigueur. */
    public static final class Relation {
        public int score;
        public Treaty treaty = Treaty.NONE;
        /** Jour où le traité prend fin. */
        public long until;
        /** Déjà présentées l'une à l'autre (humeur de départ tirée). */
        boolean met;
    }

    /** Une guerre : qui attaque qui, pour quoi, et où elle en est. */
    public static final class War {
        public int id;
        public BlockPos attacker, defender;
        /** Le lieu disputé (une mine, un port) ; -1 : la guerre vise la puissance elle-même. */
        public int goal = -1;
        public long startDay;
        /** Avantage de l'attaquant (-100 à 100) : +25 par bataille gagnée, -25 par bataille perdue. */
        public int score;
        /** Siège en cours, et la ville assiégée. */
        public boolean siege;
        @Nullable
        public BlockPos siegeOf;
        public int siegeDays;
        /** Prochaine bataille : le jour et l'endroit (connus d'avance : on lève les armées, on se donne rendez-vous). */
        public long nextBattleDay;
        public BlockPos battlefield = BlockPos.ZERO;
        /** Les alliés venus au secours de chaque camp. */
        public final Set<BlockPos> attackerAllies = new HashSet<>(), defenderAllies = new HashSet<>();
        /** Les mercenaires engagés : PNJ → vrai s'ils servent l'attaquant. */
        public final Map<UUID, Boolean> mercs = new HashMap<>();
        /** Les joueurs qui ont offert leur épée : joueur → vrai s'ils servent l'attaquant. */
        public final Map<UUID, Boolean> volunteers = new HashMap<>();
        public int battles, deadA, deadD;
        /** Jours sans solde (trésor vide) de chaque camp. */
        public int unpaidA, unpaidD;

        public boolean side(BlockPos power, boolean attackerSide) {
            return attackerSide ? attacker.equals(power) || attackerAllies.contains(power)
                    : defender.equals(power) || defenderAllies.contains(power);
        }

        public boolean involves(BlockPos power) {
            return side(power, true) || side(power, false);
        }

        /** Le camp de cette puissance : vrai = attaquant ; null si elle n'est pas en guerre ici. */
        @Nullable
        public Boolean sideOf(BlockPos power) {
            if (side(power, true)) return true;
            if (side(power, false)) return false;
            return null;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putLong("a", attacker.asLong());
            t.putLong("d", defender.asLong());
            t.putInt("goal", goal);
            t.putLong("start", startDay);
            t.putInt("score", score);
            t.putBoolean("siege", siege);
            if (siegeOf != null) t.putLong("siegeOf", siegeOf.asLong());
            t.putInt("siegeDays", siegeDays);
            t.putLong("next", nextBattleDay);
            t.putLong("field", battlefield.asLong());
            t.put("allA", new LongArrayTag(attackerAllies.stream().mapToLong(BlockPos::asLong).toArray()));
            t.put("allD", new LongArrayTag(defenderAllies.stream().mapToLong(BlockPos::asLong).toArray()));
            t.put("mercs", people(mercs));
            t.put("vol", people(volunteers));
            t.putInt("battles", battles);
            t.putInt("deadA", deadA);
            t.putInt("deadD", deadD);
            t.putInt("unpaidA", unpaidA);
            t.putInt("unpaidD", unpaidD);
            return t;
        }

        static War load(CompoundTag t) {
            War w = new War();
            w.id = t.getInt("id");
            w.attacker = BlockPos.of(t.getLong("a"));
            w.defender = BlockPos.of(t.getLong("d"));
            w.goal = t.getInt("goal");
            w.startDay = t.getLong("start");
            w.score = t.getInt("score");
            w.siege = t.getBoolean("siege");
            if (t.contains("siegeOf")) w.siegeOf = BlockPos.of(t.getLong("siegeOf"));
            w.siegeDays = t.getInt("siegeDays");
            w.nextBattleDay = t.getLong("next");
            w.battlefield = BlockPos.of(t.getLong("field"));
            for (long l : t.getLongArray("allA")) w.attackerAllies.add(BlockPos.of(l));
            for (long l : t.getLongArray("allD")) w.defenderAllies.add(BlockPos.of(l));
            readPeople(t.getList("mercs", Tag.TAG_COMPOUND), w.mercs);
            readPeople(t.getList("vol", Tag.TAG_COMPOUND), w.volunteers);
            w.battles = t.getInt("battles");
            w.deadA = t.getInt("deadA");
            w.deadD = t.getInt("deadD");
            w.unpaidA = t.getInt("unpaidA");
            w.unpaidD = t.getInt("unpaidD");
            return w;
        }

        private static ListTag people(Map<UUID, Boolean> m) {
            ListTag l = new ListTag();
            m.forEach((u, s) -> {
                CompoundTag c = new CompoundTag();
                c.putUUID("id", u);
                c.putBoolean("a", s);
                l.add(c);
            });
            return l;
        }

        private static void readPeople(ListTag l, Map<UUID, Boolean> out) {
            for (Tag raw : l) {
                CompoundTag c = (CompoundTag) raw;
                out.put(c.getUUID("id"), c.getBoolean("a"));
            }
        }
    }

    final Map<String, Relation> relations = new HashMap<>();
    final List<War> wars = new ArrayList<>();
    int nextWar = 1;
    long lastDay = -1;

    public static Diplomacy get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(Diplomacy::new, Diplomacy::load, null), NAME);
    }

    static String key(BlockPos a, BlockPos b) {
        long x = a.asLong(), y = b.asLong();
        return Math.min(x, y) + "|" + Math.max(x, y);
    }

    public Relation relation(BlockPos a, BlockPos b) {
        return relations.computeIfAbsent(key(a, b), k -> new Relation());
    }

    public int score(BlockPos a, BlockPos b) {
        Relation r = relations.get(key(a, b));
        return r == null ? 0 : r.score;
    }

    public void add(BlockPos a, BlockPos b, int delta) {
        if (a.equals(b) || delta == 0) return;
        Relation r = relation(a, b);
        r.score = Math.max(-100, Math.min(100, r.score + delta));
        setDirty();
    }

    public Treaty treaty(BlockPos a, BlockPos b) {
        Relation r = relations.get(key(a, b));
        return r == null ? Treaty.NONE : r.treaty;
    }

    public void sign(BlockPos a, BlockPos b, Treaty t, long until) {
        Relation r = relation(a, b);
        r.treaty = t;
        r.until = until;
        setDirty();
    }

    public List<War> wars() {
        return wars;
    }

    @Nullable
    public War war(int id) {
        for (War w : wars) if (w.id == id) return w;
        return null;
    }

    /** La guerre où ces deux puissances sont dans des camps opposés, ou null. */
    @Nullable
    public War between(BlockPos a, BlockPos b) {
        for (War w : wars) {
            Boolean sa = w.sideOf(a), sb = w.sideOf(b);
            if (sa != null && sb != null && !sa.equals(sb)) return w;
        }
        return null;
    }

    public List<War> warsOf(BlockPos power) {
        List<War> out = new ArrayList<>();
        for (War w : wars) if (w.involves(power)) out.add(w);
        return out;
    }

    /** Ce PNJ est-il déjà mercenaire dans une guerre ? */
    public boolean mercenary(UUID id) {
        for (War w : wars) if (w.mercs.containsKey(id)) return true;
        return false;
    }

    War open(BlockPos attacker, BlockPos defender, int goal, long day) {
        War w = new War();
        w.id = nextWar++;
        w.attacker = attacker.immutable();
        w.defender = defender.immutable();
        w.goal = goal;
        w.startDay = day;
        wars.add(w);
        setDirty();
        return w;
    }

    // ================================================================ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag rel = new ListTag();
        relations.forEach((k, r) -> {
            CompoundTag t = new CompoundTag();
            t.putString("k", k);
            t.putInt("s", r.score);
            t.putString("t", r.treaty.name());
            t.putLong("u", r.until);
            t.putBoolean("m", r.met);
            rel.add(t);
        });
        tag.put("relations", rel);
        ListTag ws = new ListTag();
        for (War w : wars) ws.add(w.save());
        tag.put("wars", ws);
        tag.putInt("next", nextWar);
        tag.putLong("day", lastDay);
        return tag;
    }

    public static Diplomacy load(CompoundTag tag, HolderLookup.Provider registries) {
        Diplomacy d = new Diplomacy();
        for (Tag raw : tag.getList("relations", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Relation r = new Relation();
            r.score = t.getInt("s");
            try {
                r.treaty = Treaty.valueOf(t.getString("t"));
            } catch (IllegalArgumentException e) {
                r.treaty = Treaty.NONE;
            }
            r.until = t.getLong("u");
            r.met = t.getBoolean("m");
            d.relations.put(t.getString("k"), r);
        }
        for (Tag raw : tag.getList("wars", Tag.TAG_COMPOUND)) d.wars.add(War.load((CompoundTag) raw));
        d.nextWar = Math.max(1, tag.getInt("next"));
        d.lastDay = tag.contains("day") ? tag.getLong("day") : -1;
        return d;
    }
}
