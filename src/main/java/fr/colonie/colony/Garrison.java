package fr.colonie.colony;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La garde d'une ville : les postes aux portes (deux gardes de chaque côté du passage), les rondes que les
 * patrouilles parcourent à deux, et la caserne où les recrues s'entraînent avant de devenir gardes.
 * Les affectations (qui est à quel poste) sont refaites régulièrement par {@code GarrisonService}.
 */
public final class Garrison {
    /** Un poste de garde : où se tenir, et vers où regarder (degrés, comme le regard d'une entité). */
    public record Post(BlockPos pos, float yaw) {}

    public enum Duty {
        GATE, PATROL, FOLLOW, TRAIN,
        /** Garde incomplète : va et vient entre deux portes (index et start : les deux postes). */
        SHUTTLE
    }

    /** Une affectation : poste (n° du poste), ronde (n° de la ronde et du point de départ), escorte (chef suivi). */
    public record Assignment(Duty duty, int index, int start, @Nullable UUID leader) {}

    public final List<Post> posts = new ArrayList<>();
    public final List<List<BlockPos>> routes = new ArrayList<>();
    /** Cour de la caserne (là où l'on attend les recrues), ou null s'il n'y en a pas. */
    @Nullable
    public BlockPos barracks;
    /** Mannequins d'entraînement : la recrue se tient devant et frappe. */
    public final List<Post> dummies = new ArrayList<>();
    /** Nombre de gardes voulu (formés et recrues). */
    public int strength;
    /** Dernier jour où la caserne a pris une recrue, et dernier jour d'entraînement compté. */
    public long lastRecruitDay = -1, lastTrainingDay = -1;

    /** Affectations du moment (non enregistrées : refaites au chargement). */
    public final Map<UUID, Assignment> duties = new HashMap<>();

    @Nullable
    public Assignment duty(UUID npc) {
        return duties.get(npc);
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.put("posts", posts(posts));
        ListTag rs = new ListTag();
        for (List<BlockPos> r : routes) rs.add(new LongArrayTag(r.stream().mapToLong(BlockPos::asLong).toArray()));
        t.put("routes", rs);
        if (barracks != null) t.putLong("barracks", barracks.asLong());
        t.put("dummies", posts(dummies));
        t.putInt("strength", strength);
        t.putLong("recruitDay", lastRecruitDay);
        t.putLong("trainingDay", lastTrainingDay);
        return t;
    }

    public static Garrison load(CompoundTag t) {
        Garrison g = new Garrison();
        readPosts(t.getList("posts", Tag.TAG_COMPOUND), g.posts);
        for (Tag raw : t.getList("routes", Tag.TAG_LONG_ARRAY)) {
            List<BlockPos> r = new ArrayList<>();
            for (long l : ((LongArrayTag) raw).getAsLongArray()) r.add(BlockPos.of(l));
            g.routes.add(r);
        }
        if (t.contains("barracks")) g.barracks = BlockPos.of(t.getLong("barracks"));
        readPosts(t.getList("dummies", Tag.TAG_COMPOUND), g.dummies);
        g.strength = t.getInt("strength");
        g.lastRecruitDay = t.contains("recruitDay") ? t.getLong("recruitDay") : -1;
        g.lastTrainingDay = t.contains("trainingDay") ? t.getLong("trainingDay") : -1;
        return g;
    }

    private static ListTag posts(List<Post> list) {
        ListTag l = new ListTag();
        for (Post p : list) {
            CompoundTag c = new CompoundTag();
            c.putLong("p", p.pos().asLong());
            c.putFloat("yaw", p.yaw());
            l.add(c);
        }
        return l;
    }

    private static void readPosts(ListTag l, List<Post> out) {
        for (Tag raw : l) {
            CompoundTag c = (CompoundTag) raw;
            out.add(new Post(BlockPos.of(c.getLong("p")), c.getFloat("yaw")));
        }
    }
}
