package fr.colonie.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** Plan du monde Colonie : tous les lieux prévus (construits quand un joueur approche). */
public class WorldPlan extends SavedData {
    private static final String NAME = "colonie_world_plan";

    private final List<Site> sites = new ArrayList<>();
    /** Vrai une fois le plan établi (monde Colonie, ou activé par commande). */
    private boolean planned;
    /** Routes déjà tracées entre les lieux. */
    private final java.util.Set<String> builtRoads = new java.util.HashSet<>();

    /** Tracé des routes (un point tous les dix blocs environ), pour les caravanes. */
    private final java.util.Map<String, List<BlockPos>> roadPaths = new java.util.HashMap<>();

    @Nullable
    public List<BlockPos> roadPath(String id) {
        return roadPaths.get(id);
    }

    public void setRoadPath(String id, List<BlockPos> path) {
        roadPaths.put(id, List.copyOf(path));
        setDirty();
    }

    public boolean roadBuilt(String id) {
        return builtRoads.contains(id);
    }

    public void markRoadBuilt(String id) {
        builtRoads.add(id);
        setDirty();
    }

    public static WorldPlan get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(WorldPlan::new, WorldPlan::load, null), NAME);
    }

    public boolean planned() {
        return planned;
    }

    public void setPlanned(List<Site> newSites) {
        sites.clear();
        sites.addAll(newSites);
        planned = true;
        setDirty();
    }

    public List<Site> sites() {
        return sites;
    }

    @Nullable
    public Site byId(int id) {
        for (Site s : sites) if (s.id == id) return s;
        return null;
    }

    @Nullable
    public Site byHall(@Nullable BlockPos hall) {
        if (hall == null) return null;
        for (Site s : sites) if (hall.equals(s.hall)) return s;
        return null;
    }

    /** Le lieu dont la zone contient cette position (horizontalement), ou null. */
    @Nullable
    public Site at(BlockPos pos, int margin) {
        Site best = null;
        double bestD = Double.MAX_VALUE;
        for (Site s : sites) {
            double dx = s.center.getX() - pos.getX(), dz = s.center.getZ() - pos.getZ();
            double d = dx * dx + dz * dz;
            int r = s.radius() + margin;
            if (d <= r * r && d < bestD) {
                best = s;
                bestD = d;
            }
        }
        return best;
    }

    public void markDirty() {
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Site s : sites) list.add(s.save());
        tag.put("sites", list);
        tag.putBoolean("planned", planned);
        net.minecraft.nbt.ListTag roads = new net.minecraft.nbt.ListTag();
        for (String r : builtRoads) roads.add(net.minecraft.nbt.StringTag.valueOf(r));
        tag.put("roads", roads);
        CompoundTag paths = new CompoundTag();
        roadPaths.forEach((id, pts) -> paths.putLongArray(id, pts.stream().mapToLong(BlockPos::asLong).toArray()));
        tag.put("roadPaths", paths);
        return tag;
    }

    public static WorldPlan load(CompoundTag tag, HolderLookup.Provider registries) {
        WorldPlan p = new WorldPlan();
        for (Tag raw : tag.getList("sites", Tag.TAG_COMPOUND)) p.sites.add(Site.load((CompoundTag) raw));
        p.planned = tag.getBoolean("planned");
        for (Tag raw : tag.getList("roads", Tag.TAG_STRING)) p.builtRoads.add(raw.getAsString());
        CompoundTag paths = tag.getCompound("roadPaths");
        for (String id : paths.getAllKeys()) {
            List<BlockPos> pts = new ArrayList<>();
            for (long v : paths.getLongArray(id)) pts.add(BlockPos.of(v));
            p.roadPaths.put(id, pts);
        }
        return p;
    }
}
