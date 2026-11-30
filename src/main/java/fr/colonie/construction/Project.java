package fr.colonie.construction;

import fr.colonie.colony.JobType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;

import javax.annotation.Nullable;

/** Le chantier en cours d'une colonie : quoi, où, et jusqu'où il est avancé. */
public final class Project {
    public final BuildingType type;
    @Nullable
    public final JobType job;
    public final long seed;
    /** Origine du plan (au niveau du plancher) et rotation. */
    public final BlockPos origin;
    public final Rotation rotation;
    /** Pour une amélioration : l'atelier visé. */
    @Nullable
    public final BlockPos hut;
    /** Indice de l'étape en cours. */
    public int step;
    /** Objet qui manque en ce moment (pour la fiche et les commandes), ou null. */
    @Nullable
    public transient net.minecraft.world.item.Item missing;
    public transient int missingCount;

    public Project(BuildingType type, @Nullable JobType job, long seed, BlockPos origin, Rotation rotation, @Nullable BlockPos hut) {
        this.type = type;
        this.job = job;
        this.seed = seed;
        this.origin = origin;
        this.rotation = rotation;
        this.hut = hut;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("type", type.id);
        if (job != null) t.putString("job", job.id());
        t.putLong("seed", seed);
        t.putLong("origin", origin.asLong());
        t.putString("rot", rotation.name());
        if (hut != null) t.putLong("hut", hut.asLong());
        t.putInt("step", step);
        return t;
    }

    @Nullable
    public static Project load(CompoundTag t) {
        BuildingType type = BuildingType.byId(t.getString("type"));
        if (type == null) return null;
        Rotation rot;
        try {
            rot = Rotation.valueOf(t.getString("rot"));
        } catch (IllegalArgumentException e) {
            rot = Rotation.NONE;
        }
        Project p = new Project(type, t.contains("job") ? JobType.byName(t.getString("job")) : null, t.getLong("seed"),
                BlockPos.of(t.getLong("origin")), rot, t.contains("hut") ? BlockPos.of(t.getLong("hut")) : null);
        p.step = t.getInt("step");
        return p;
    }
}
