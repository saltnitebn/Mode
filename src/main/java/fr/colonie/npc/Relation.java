package fr.colonie.npc;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayDeque;
import java.util.Deque;

/** Ce qu'un PNJ pense d'un joueur : un niveau de confiance et les souvenirs qui l'expliquent. */
public class Relation {
    public static final int MIN = -100;
    public static final int MAX = 100;
    private static final int MAX_MEMORIES = 20;

    /** Un souvenir : quoi, quand (jour du calendrier), et combien il a compté. */
    public record Memory(TrustEvent event, long day, int delta) {}

    private int trust;
    private final Deque<Memory> memories = new ArrayDeque<>();
    /** Pour les rendements décroissants : jour et nombre d'événements « répétables » ce jour-là. */
    private long repeatDay = -1;
    private int repeatCount;
    private long lastChatDay = -1;

    public int trust() {
        return trust;
    }

    public TrustLevel level() {
        return TrustLevel.of(trust);
    }

    public Iterable<Memory> memories() {
        return memories;
    }

    public boolean chattedToday(long day) {
        return lastChatDay == day;
    }

    /**
     * Applique un événement. {@code delta} est déjà modulé par la personnalité ;
     * ici on gère les rendements décroissants et les bornes. Retourne la variation réelle.
     */
    public int apply(TrustEvent event, int delta, long day) {
        if (event == TrustEvent.DISCUSSION) {
            if (lastChatDay == day) return 0;
            lastChatDay = day;
        }
        if (event.diminishing()) {
            if (repeatDay != day) {
                repeatDay = day;
                repeatCount = 0;
            }
            delta = repeatCount < 2 ? delta : delta / repeatCount; // les deux premiers dons du jour comptent pleinement
            repeatCount++;
        }
        int before = trust;
        trust = Math.max(MIN, Math.min(MAX, trust + delta));
        int real = trust - before;
        if (delta != 0) {
            memories.addFirst(new Memory(event, day, real));
            while (memories.size() > MAX_MEMORIES) memories.removeLast();
        }
        return real;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("trust", trust);
        tag.putLong("repeatDay", repeatDay);
        tag.putInt("repeatCount", repeatCount);
        tag.putLong("lastChatDay", lastChatDay);
        ListTag list = new ListTag();
        for (Memory m : memories) {
            CompoundTag t = new CompoundTag();
            t.putString("event", m.event().id());
            t.putLong("day", m.day());
            t.putInt("delta", m.delta());
            list.add(t);
        }
        tag.put("memories", list);
        return tag;
    }

    public static Relation load(CompoundTag tag) {
        Relation r = new Relation();
        r.trust = tag.getInt("trust");
        r.repeatDay = tag.getLong("repeatDay");
        r.repeatCount = tag.getInt("repeatCount");
        r.lastChatDay = tag.contains("lastChatDay") ? tag.getLong("lastChatDay") : -1;
        for (Tag raw : tag.getList("memories", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            TrustEvent e = TrustEvent.byId(t.getString("event"));
            if (e != null) r.memories.addLast(new Memory(e, t.getLong("day"), t.getInt("delta")));
        }
        return r;
    }
}
