package fr.colonie.construction;

import fr.colonie.colony.JobType;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;

/**
 * Un ordre donné au bâtisseur : « construis 3 maisons en quadrillage ». Pour les maisons, {@code count = -1}
 * veut dire « jusqu'à ce que tout le monde soit logé ». Pour une amélioration, {@code count} est le niveau visé.
 */
public final class BuildOrder {
    public BuildingType type;
    @Nullable
    public JobType job;
    public int count;
    public Placement placement;
    /** Constructions déjà terminées pour cet ordre. */
    public int built;
    /** Jour de la dernière recherche d'emplacement ratée (on réessaie plus tard). */
    public long blockedUntil;

    public BuildOrder(BuildingType type, @Nullable JobType job, int count, Placement placement) {
        this.type = type;
        this.job = job;
        this.count = count;
        this.placement = placement;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("type", type.id);
        if (job != null) t.putString("job", job.id());
        t.putInt("count", count);
        t.putString("placement", placement.id);
        t.putInt("built", built);
        t.putLong("blocked", blockedUntil);
        return t;
    }

    @Nullable
    public static BuildOrder load(CompoundTag t) {
        BuildingType type = BuildingType.byId(t.getString("type"));
        if (type == null) return null;
        BuildOrder o = new BuildOrder(type, t.contains("job") ? JobType.byName(t.getString("job")) : null,
                t.getInt("count"), Placement.byId(t.getString("placement")));
        o.built = t.getInt("built");
        o.blockedUntil = t.getLong("blocked");
        return o;
    }
}
