package fr.colonie.quest;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Journal de quêtes d'un joueur : quêtes en cours (avec leur avancement) et quêtes terminées. */
public class QuestLog {
    public static final int MAX_ACTIVE = 10;

    public static final class Active {
        public final ResourceLocation id;
        public final int[] progress;
        /** PNJ à qui rendre la quête (null pour les quêtes de colonie). */
        @Nullable
        public final UUID giver;
        /** Colonie concernée : celle du donneur, ou celle du joueur. */
        @Nullable
        public final BlockPos hall;
        /** Donjon créé pour cette quête, ou -1. */
        public int dungeon = -1;
        /** Lieu à visiter, ou -1. */
        public int site = -1;
        public final long acceptedDay;

        public Active(ResourceLocation id, int objectives, @Nullable UUID giver, @Nullable BlockPos hall, long acceptedDay) {
            this.id = id;
            this.progress = new int[objectives];
            this.giver = giver;
            this.hall = hall;
            this.acceptedDay = acceptedDay;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("id", id.toString());
            t.putIntArray("progress", progress.clone());
            if (giver != null) t.putUUID("giver", giver);
            if (hall != null) t.putLong("hall", hall.asLong());
            t.putInt("dungeon", dungeon);
            t.putInt("site", site);
            t.putLong("day", acceptedDay);
            return t;
        }

        static Active load(CompoundTag t) {
            int[] p = t.getIntArray("progress");
            Active a = new Active(ResourceLocation.parse(t.getString("id")), p.length,
                    t.hasUUID("giver") ? t.getUUID("giver") : null,
                    t.contains("hall") ? BlockPos.of(t.getLong("hall")) : null, t.getLong("day"));
            System.arraycopy(p, 0, a.progress, 0, p.length);
            a.dungeon = t.contains("dungeon") ? t.getInt("dungeon") : -1;
            a.site = t.contains("site") ? t.getInt("site") : -1;
            return a;
        }
    }

    private final Map<ResourceLocation, Active> active = new LinkedHashMap<>();
    /** Dernier jour où chaque quête a été terminée. */
    private final Map<ResourceLocation, Long> completed = new LinkedHashMap<>();

    public Map<ResourceLocation, Active> active() {
        return active;
    }

    public boolean isActive(ResourceLocation id) {
        return active.containsKey(id);
    }

    public boolean isCompleted(ResourceLocation id) {
        return completed.containsKey(id);
    }

    @Nullable
    public Long completedDay(ResourceLocation id) {
        return completed.get(id);
    }

    public int completedCount() {
        return completed.size();
    }

    public void start(Active a) {
        active.put(a.id, a);
    }

    public void abandon(ResourceLocation id) {
        active.remove(id);
    }

    public void complete(ResourceLocation id, long day) {
        active.remove(id);
        completed.put(id, day);
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        ListTag list = new ListTag();
        for (Active a : active.values()) list.add(a.save());
        t.put("active", list);
        CompoundTag done = new CompoundTag();
        completed.forEach((id, day) -> done.putLong(id.toString(), day));
        t.put("completed", done);
        return t;
    }

    public static QuestLog load(CompoundTag t) {
        QuestLog log = new QuestLog();
        for (Tag raw : t.getList("active", Tag.TAG_COMPOUND)) {
            Active a = Active.load((CompoundTag) raw);
            log.active.put(a.id, a);
        }
        CompoundTag done = t.getCompound("completed");
        for (String k : done.getAllKeys()) log.completed.put(ResourceLocation.parse(k), done.getLong(k));
        return log;
    }
}
