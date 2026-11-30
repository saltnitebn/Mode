package fr.colonie.npc;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Personnalité d'un PNJ : ses motivations, ce qu'il aime et ce qu'il déteste. */
public class Personality {
    /** Réaction à un objet offert. */
    public enum Taste { AIME, NEUTRE, DETESTE }

    private final EnumMap<Motivation, Float> motivations = new EnumMap<>(Motivation.class);
    private final Set<ItemCategory> likes = EnumSet.noneOf(ItemCategory.class);
    private final Set<ItemCategory> dislikes = EnumSet.noneOf(ItemCategory.class);

    public float weight(Motivation m) {
        return motivations.getOrDefault(m, 0.3f);
    }

    /** Multiplicateur appliqué aux événements liés à cette motivation : 0,5 (indifférent) à 2,0 (essentiel). */
    public float multiplier(Motivation m) {
        return 0.5f + 1.5f * weight(m);
    }

    public Motivation main() {
        Motivation best = Motivation.ARGENT;
        for (Motivation m : Motivation.values()) {
            if (weight(m) > weight(best)) best = m;
        }
        return best;
    }

    public Set<ItemCategory> likes() {
        return likes;
    }

    public Set<ItemCategory> dislikes() {
        return dislikes;
    }

    public Taste taste(ItemStack stack) {
        for (ItemCategory c : dislikes) if (c.matches(stack)) return Taste.DETESTE;
        for (ItemCategory c : likes) if (c.matches(stack)) return Taste.AIME;
        return Taste.NEUTRE;
    }

    /** Une motivation forte, les autres faibles à moyennes ; 2 goûts, 1 dégoût. */
    public static Personality random(RandomSource random) {
        Personality p = new Personality();
        for (Motivation m : Motivation.values()) p.motivations.put(m, 0.1f + random.nextFloat() * 0.5f);
        Motivation[] all = Motivation.values();
        p.motivations.put(all[random.nextInt(all.length)], 0.8f + random.nextFloat() * 0.2f);

        List<ItemCategory> cats = new ArrayList<>(List.of(ItemCategory.values()));
        for (int i = 0; i < 2; i++) p.likes.add(cats.remove(random.nextInt(cats.size())));
        p.dislikes.add(cats.remove(random.nextInt(cats.size())));
        return p;
    }

    /** Personnalité d'un enfant : un peu de chaque parent, un peu de hasard. */
    public static Personality inherit(RandomSource random, Personality a, Personality b) {
        Personality p = new Personality();
        for (Motivation m : Motivation.values()) {
            float base = random.nextBoolean() ? a.weight(m) : b.weight(m);
            p.motivations.put(m, Math.max(0.05f, Math.min(1f, base + (random.nextFloat() - 0.5f) * 0.3f)));
        }
        List<ItemCategory> pool = new ArrayList<>(a.likes);
        pool.addAll(b.likes);
        if (!pool.isEmpty()) p.likes.add(pool.get(random.nextInt(pool.size())));
        List<ItemCategory> cats = new ArrayList<>(List.of(ItemCategory.values()));
        cats.removeAll(p.likes);
        p.likes.add(cats.remove(random.nextInt(cats.size())));
        cats.removeAll(p.likes);
        p.dislikes.add(cats.get(random.nextInt(cats.size())));
        return p;
    }

    /** Compatibilité de deux personnalités (0 à 1) : motivations proches, goûts communs. */
    public double compatibility(Personality o) {
        double diff = 0;
        for (Motivation m : Motivation.values()) diff += Math.abs(weight(m) - o.weight(m));
        double motiv = 1 - diff / Motivation.values().length;
        long shared = likes.stream().filter(o.likes::contains).count();
        long clash = likes.stream().filter(o.dislikes::contains).count() + o.likes.stream().filter(dislikes::contains).count();
        return Math.max(0, Math.min(1, motiv * 0.7 + shared * 0.15 - clash * 0.1 + 0.1));
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        CompoundTag mot = new CompoundTag();
        motivations.forEach((m, w) -> mot.putFloat(m.id(), w));
        tag.put("motivations", mot);
        tag.putString("likes", String.join(",", likes.stream().map(ItemCategory::id).toList()));
        tag.putString("dislikes", String.join(",", dislikes.stream().map(ItemCategory::id).toList()));
        return tag;
    }

    public static Personality load(CompoundTag tag) {
        Personality p = new Personality();
        CompoundTag mot = tag.getCompound("motivations");
        for (Motivation m : Motivation.values()) {
            if (mot.contains(m.id())) p.motivations.put(m, mot.getFloat(m.id()));
        }
        readCategories(tag.getString("likes"), p.likes);
        readCategories(tag.getString("dislikes"), p.dislikes);
        return p;
    }

    private static void readCategories(String csv, Set<ItemCategory> out) {
        for (String id : csv.split(",")) {
            ItemCategory c = ItemCategory.byId(id);
            if (c != null) out.add(c);
        }
    }
}
