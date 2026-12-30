package fr.colonie.npc;

import fr.colonie.time.ColonieCalendar;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Registre de tous les PNJ du monde (vivants, partis, morts), indexé par l'UUID de leur entité. */
public class NpcRegistry extends SavedData {
    private static final String NAME = "colonie_npcs";

    private final Map<UUID, NpcRecord> records = new HashMap<>();

    public static NpcRegistry get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(NpcRegistry::new, NpcRegistry::load, null), NAME);
    }

    @Nullable
    public NpcRecord find(UUID id) {
        return records.get(id);
    }

    /** Retourne la fiche du PNJ, ou en crée une (adulte aléatoire) s'il n'en a pas encore. */
    public NpcRecord getOrCreate(MinecraftServer server, UUID id, RandomSource random) {
        NpcRecord r = records.get(id);
        if (r == null) {
            r = NpcRecord.randomAdult(id, random, ColonieCalendar.get(server).totalTicks());
            records.put(id, r);
            setDirty();
        }
        return r;
    }

    /** Ajoute une fiche déjà construite (ex. un nouveau-né). */
    public void register(NpcRecord r) {
        records.put(r.id(), r);
    }

    public Collection<NpcRecord> all() {
        return Collections.unmodifiableCollection(records.values());
    }

    /** Les fiches sont modifiées en place (confiance, XP…) : on sauvegarde à chaque fois. */
    @Override
    public boolean isDirty() {
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        long t0 = System.nanoTime();
        ListTag list = new ListTag();
        for (NpcRecord r : records.values()) list.add(r.save(registries));
        tag.put("npcs", list);
        fr.colonie.core.Perf.add("sauvegarde des fiches", System.nanoTime() - t0);
        return tag;
    }

    public static NpcRegistry load(CompoundTag tag, HolderLookup.Provider registries) {
        NpcRegistry reg = new NpcRegistry();
        for (Tag raw : tag.getList("npcs", Tag.TAG_COMPOUND)) {
            NpcRecord r = NpcRecord.load((CompoundTag) raw, registries);
            reg.records.put(r.id(), r);
        }
        return reg;
    }
}
