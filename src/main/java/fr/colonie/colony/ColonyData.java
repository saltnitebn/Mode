package fr.colonie.colony;

import fr.colonie.core.ColonieConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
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
 * Registre des hôtels de ville et des huttes d'une dimension.
 * Évite de scanner le monde : les colons interrogent ce registre.
 */
public class ColonyData extends SavedData {
    private static final String NAME = "colonie_data";

    public static final class Hut {
        public final JobType job;
        @Nullable
        public UUID worker;

        Hut(JobType job, @Nullable UUID worker) {
            this.job = job;
            this.worker = worker;
        }
    }

    private final Set<BlockPos> townHalls = new HashSet<>();
    private final Map<BlockPos, Hut> huts = new HashMap<>();

    public static ColonyData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(ColonyData::new, ColonyData::load, null), NAME);
    }

    /** Rayon d'une colonie (config). */
    public static int radius() {
        return ColonieConfig.COLONY_RADIUS.get();
    }

    // ---- hôtels de ville ----

    public Set<BlockPos> townHalls() {
        return java.util.Collections.unmodifiableSet(townHalls);
    }

    public void addTownHall(BlockPos pos) {
        if (townHalls.add(pos.immutable())) setDirty();
    }

    public void removeTownHall(BlockPos pos) {
        if (townHalls.remove(pos)) setDirty();
    }

    @Nullable
    public BlockPos nearestTownHall(BlockPos from, int maxDist) {
        BlockPos best = null;
        double bestD = (double) maxDist * maxDist;
        for (BlockPos t : townHalls) {
            double d = t.distSqr(from);
            if (d <= bestD) {
                bestD = d;
                best = t;
            }
        }
        return best;
    }

    // ---- huttes ----

    public void addHut(BlockPos pos, JobType job) {
        huts.put(pos.immutable(), new Hut(job, null));
        setDirty();
    }

    public void removeHut(BlockPos pos) {
        if (huts.remove(pos) != null) setDirty();
    }

    public static boolean inColony(BlockPos townHall, BlockPos other) {
        int dx = townHall.getX() - other.getX();
        int dz = townHall.getZ() - other.getZ();
        int r = radius();
        return dx * dx + dz * dz <= r * r && Math.abs(townHall.getY() - other.getY()) <= r;
    }

    public List<BlockPos> hutsOf(BlockPos townHall) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : huts.keySet()) {
            if (inColony(townHall, p)) out.add(p);
        }
        return out;
    }

    @Nullable
    public UUID workerOf(BlockPos hut) {
        Hut h = huts.get(hut);
        return h == null ? null : h.worker;
    }

    /** Cherche une hutte du colonie sans ouvrier (ou dont l'ouvrier a disparu). */
    @Nullable
    public BlockPos findFreeHut(ServerLevel level, BlockPos townHall, BlockPos nearTo) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (Map.Entry<BlockPos, Hut> e : huts.entrySet()) {
            BlockPos p = e.getKey();
            if (!inColony(townHall, p)) continue;
            Hut h = e.getValue();
            if (h.worker != null) {
                Entity w = level.getEntity(h.worker);
                if (w != null && w.isAlive()) continue;
            }
            double d = p.distSqr(nearTo);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    public boolean claim(BlockPos hut, UUID worker) {
        Hut h = huts.get(hut);
        if (h == null) return false;
        h.worker = worker;
        setDirty();
        return true;
    }

    public void release(BlockPos hut, UUID worker) {
        Hut h = huts.get(hut);
        if (h != null && worker.equals(h.worker)) {
            h.worker = null;
            setDirty();
        }
    }

    @Nullable
    public JobType jobOf(BlockPos hut) {
        Hut h = huts.get(hut);
        return h == null ? null : h.job;
    }

    // ---- sauvegarde ----

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag halls = new ListTag();
        for (BlockPos p : townHalls) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", p.asLong());
            halls.add(t);
        }
        tag.put("halls", halls);

        ListTag hutList = new ListTag();
        for (Map.Entry<BlockPos, Hut> e : huts.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", e.getKey().asLong());
            t.putString("job", e.getValue().job.getSerializedName());
            if (e.getValue().worker != null) t.putUUID("worker", e.getValue().worker);
            hutList.add(t);
        }
        tag.put("huts", hutList);
        return tag;
    }

    public static ColonyData load(CompoundTag tag, HolderLookup.Provider registries) {
        ColonyData data = new ColonyData();
        for (Tag raw : tag.getList("halls", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            data.townHalls.add(BlockPos.of(t.getLong("pos")));
        }
        for (Tag raw : tag.getList("huts", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            JobType job = JobType.byName(t.getString("job"));
            if (job == null) continue;
            UUID worker = t.hasUUID("worker") ? t.getUUID("worker") : null;
            data.huts.put(BlockPos.of(t.getLong("pos")), new Hut(job, worker));
        }
        return data;
    }
}
