package fr.colonie.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;

/** Un lieu prévu sur la carte : genre, nom, position, état de construction, suzerain. */
public final class Site {
    public final int id;
    public final SiteKind kind;
    public final String name;
    public final BlockPos center;
    public final long seed;
    /** Pour un port : direction de la mer. */
    @Nullable
    public final Direction sea;
    public boolean built;
    /** Hôtel de ville une fois construit. */
    @Nullable
    public BlockPos hall;
    /** Lieu suzerain (château), ou -1. */
    public int suzerain = -1;
    /** Construction importée d'une schématique ({@link Templates#CITIES}), ou null (lieu généré). */
    @Nullable
    public String template;

    /** Pays de « La Terre » ({@link EarthMap}), ou null dans les autres mondes. */
    @Nullable
    public String country;

    public Site(int id, SiteKind kind, String name, BlockPos center, long seed, @Nullable Direction sea) {
        this.id = id;
        this.kind = kind;
        this.name = name;
        this.center = center;
        this.seed = seed;
        this.sea = sea;
    }

    public int radius() {
        Templates.Piece p = Templates.piece(template);
        return p != null ? p.radius() : kind.radius;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        t.putString("kind", kind.name());
        t.putString("name", name);
        t.putLong("center", center.asLong());
        t.putLong("seed", seed);
        if (sea != null) t.putString("sea", sea.getName());
        t.putBoolean("built", built);
        if (hall != null) t.putLong("hall", hall.asLong());
        t.putInt("suzerain", suzerain);
        if (template != null) t.putString("template", template);
        if (country != null) t.putString("country", country);
        return t;
    }

    static Site load(CompoundTag t) {
        Site s = new Site(t.getInt("id"), SiteKind.valueOf(t.getString("kind")), t.getString("name"),
                BlockPos.of(t.getLong("center")), t.getLong("seed"),
                t.contains("sea") ? Direction.byName(t.getString("sea")) : null);
        s.built = t.getBoolean("built");
        if (t.contains("hall")) s.hall = BlockPos.of(t.getLong("hall"));
        s.suzerain = t.contains("suzerain") ? t.getInt("suzerain") : -1;
        if (t.contains("template")) s.template = t.getString("template");
        if (t.contains("country")) s.country = t.getString("country");
        return s;
    }
}
