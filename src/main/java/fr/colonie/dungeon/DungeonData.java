package fr.colonie.dungeon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Les donjons créés dans le monde : position, boss, état. */
public class DungeonData extends SavedData {
    private static final String NAME = "colonie_dungeons";

    public static final class Instance {
        public final int id;
        public final ResourceLocation def;
        public final String name;
        public final BlockPos entrance;
        public final BlockPos bossCenter;
        public boolean cleared;
        public boolean bossSpawned;
        @Nullable
        public UUID boss;
        @Nullable
        public UUID owner;

        Instance(int id, ResourceLocation def, String name, BlockPos entrance, BlockPos bossCenter) {
            this.id = id;
            this.def = def;
            this.name = name;
            this.entrance = entrance;
            this.bossCenter = bossCenter;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putString("def", def.toString());
            t.putString("name", name);
            t.putLong("entrance", entrance.asLong());
            t.putLong("boss_pos", bossCenter.asLong());
            t.putBoolean("cleared", cleared);
            t.putBoolean("spawned", bossSpawned);
            if (boss != null) t.putUUID("boss", boss);
            if (owner != null) t.putUUID("owner", owner);
            return t;
        }

        static Instance load(CompoundTag t) {
            Instance i = new Instance(t.getInt("id"), ResourceLocation.parse(t.getString("def")), t.getString("name"),
                    BlockPos.of(t.getLong("entrance")), BlockPos.of(t.getLong("boss_pos")));
            i.cleared = t.getBoolean("cleared");
            i.bossSpawned = t.getBoolean("spawned");
            if (t.hasUUID("boss")) i.boss = t.getUUID("boss");
            if (t.hasUUID("owner")) i.owner = t.getUUID("owner");
            return i;
        }
    }

    private final List<Instance> instances = new ArrayList<>();
    private int nextId = 1;

    public static DungeonData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(DungeonData::new, DungeonData::load, null), NAME);
    }

    public List<Instance> all() {
        return instances;
    }

    @Nullable
    public Instance byId(int id) {
        for (Instance i : instances) if (i.id == id) return i;
        return null;
    }

    public Instance add(ResourceLocation def, String name, BlockPos entrance, BlockPos bossCenter) {
        Instance i = new Instance(nextId++, def, name, entrance, bossCenter);
        instances.add(i);
        setDirty();
        return i;
    }

    public void markDirty() {
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Instance i : instances) list.add(i.save());
        tag.put("instances", list);
        tag.putInt("next", nextId);
        return tag;
    }

    public static DungeonData load(CompoundTag tag, HolderLookup.Provider registries) {
        DungeonData d = new DungeonData();
        for (Tag raw : tag.getList("instances", Tag.TAG_COMPOUND)) d.instances.add(Instance.load((CompoundTag) raw));
        d.nextId = Math.max(1, tag.getInt("next"));
        return d;
    }
}
