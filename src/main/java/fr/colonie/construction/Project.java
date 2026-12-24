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
    /** Niveau du bâtiment (1 à 3, Guilde des bâtisseurs) : à partir du 2, le plan prend la pierre taillée de la ville. */
    public int level = 1;
    /** La commande de la Guilde des bâtisseurs que ce chantier réalise ({@link ProjectOrder#id}), ou -1 (ordre classique). */
    public int guildId = -1;
    /** Palissade, panneau et échafaudages posés pour ce chantier (rendus à la fin). */
    public final java.util.List<BlockPos> siteBlocks = new java.util.ArrayList<>();
    /** Le panneau du chantier, ou null. */
    @Nullable
    public BlockPos sign;
    /** Barrières qui manquaient pour la palissade (colonie du joueur : demandées au menu de l'hôtel de ville). */
    public int fencesMissing;
    /** Objet qui manque en ce moment (pour la fiche et les commandes), ou null. */
    @Nullable
    public transient net.minecraft.world.item.Item missing;
    public transient int missingCount;
    /** Depuis quand (temps du monde) il manque ; un bâtisseur qui part le fabriquer ne « manque » encore de rien. */
    private transient long missingSince;
    /** Le temps d'aller le chercher ou de le fabriquer, avant de réclamer (une minute). */
    private static final int PATIENCE = 1200;

    public void lacks(net.minecraft.world.item.Item item, int count, long now) {
        if (missing != item) missingSince = now;
        missing = item;
        missingCount = count;
    }

    /** Manque-t-il vraiment : le bâtisseur a eu le temps de chercher partout et n'en a pas trouvé ? */
    public boolean stuck(long now) {
        return missing != null && now - missingSince >= PATIENCE;
    }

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
        t.putInt("level", level);
        t.putInt("guild", guildId);
        t.putLongArray("site", siteBlocks.stream().mapToLong(BlockPos::asLong).toArray());
        if (fencesMissing > 0) t.putInt("fences", fencesMissing);
        if (sign != null) t.putLong("sign", sign.asLong());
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
        p.level = Math.max(1, t.getInt("level"));
        p.guildId = t.contains("guild") ? t.getInt("guild") : -1;
        for (long l : t.getLongArray("site")) p.siteBlocks.add(BlockPos.of(l));
        p.fencesMissing = t.getInt("fences");
        if (t.contains("sign")) p.sign = BlockPos.of(t.getLong("sign"));
        return p;
    }
}
