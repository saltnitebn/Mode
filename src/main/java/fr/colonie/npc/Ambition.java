package fr.colonie.npc;

import fr.colonie.colony.JobType;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le rêve d'un habitant (voir {@code fr.colonie.social.Ambitions}) : ce qu'il veut devenir, combien il lui faut,
 * ce qu'il a déjà mis de côté, et qui l'a aidé.
 * <p>
 * L'épargne est une vraie somme, sortie de sa bourse : elle n'est ni créée ni perdue. S'il renonce, s'il part ou
 * s'il meurt, elle retourne dans sa bourse (et donc à ses héritiers), et les objets déjà réunis (l'épée, la cotte
 * du futur chevalier) vont avec ses affaires.
 */
public final class Ambition {
    /** Les rêves possibles. */
    public enum Dream {
        /** Ouvrir sa boutique, sa forge, sa taverne ou son élevage : un atelier libre de ce métier, et le droit d'établissement. */
        ATELIER("workshop"),
        /** Devenir chevalier : un garde aguerri, son épée et sa cotte de mailles, et l'adoubement payé au seigneur. */
        CHEVALIER("knight"),
        /** Quitter la ville pour tenter sa chance dans une ville plus prospère. */
        DEPART("leave"),
        /** Doter son enfant : une somme qu'on lui donnera quand il sera grand. */
        DOT("dowry");

        public final String id;

        Dream(String id) {
            this.id = id;
        }

        public static Dream byId(String id) {
            for (Dream d : values()) if (d.id.equals(id)) return d;
            return null;
        }
    }

    private final Dream dream;
    /** Somme à réunir (pièces). */
    private final long goal;
    /** Métier visé (rêve ATELIER). */
    @Nullable
    private final JobType job;
    /** Enfant à doter (rêve DOT). */
    @Nullable
    private final UUID child;
    /** Jour où le rêve est né. */
    private final long since;
    private long saved;
    /** Dernier jour où l'épargne a avancé (sert à voir qu'un rêve s'enlise). */
    private long progressDay;
    /** Objets réunis pour le rêve (l'équipement du futur chevalier). */
    private final List<ItemStack> kit = new ArrayList<>();
    /** Qui a aidé, et de combien (pièces, ou valeur des objets donnés). */
    private final Map<UUID, Long> helpers = new LinkedHashMap<>();

    public Ambition(Dream dream, long goal, @Nullable JobType job, @Nullable UUID child, long day) {
        this.dream = dream;
        this.goal = goal;
        this.job = job;
        this.child = child;
        this.since = day;
        this.progressDay = day;
    }

    public Dream dream() {
        return dream;
    }

    public long goal() {
        return goal;
    }

    @Nullable
    public JobType job() {
        return job;
    }

    @Nullable
    public UUID child() {
        return child;
    }

    public long since() {
        return since;
    }

    public long saved() {
        return saved;
    }

    public long missing() {
        return Math.max(0, goal - saved);
    }

    public long progressDay() {
        return progressDay;
    }

    /** Met de côté (ou reprend, si négatif) : la somme passe de la bourse à l'épargne. Le montant doit déjà avoir quitté la bourse. */
    public void deposit(long amount, long day) {
        if (amount == 0) return;
        saved = Math.max(0, saved + amount);
        if (amount > 0) progressDay = day;
    }

    /** Vide l'épargne et retourne la somme (qu'il faut remettre quelque part : rien ne se perd). */
    public long empty() {
        long s = saved;
        saved = 0;
        return s;
    }

    public List<ItemStack> kit() {
        return kit;
    }

    public Map<UUID, Long> helpers() {
        return helpers;
    }

    public void helped(UUID player, long value, long day) {
        if (value <= 0) return;
        helpers.merge(player, value, Long::sum);
        progressDay = day;
    }

    /** Le nom du rêve, pour la fiche et les messages : « ouvrir sa forge », « devenir chevalier »… */
    public Component describe() {
        if (dream == Dream.ATELIER && job != null) return Component.translatable("dream.colonie.workshop." + job.id());
        return Component.translatable("dream.colonie." + dream.id);
    }

    // ---- sauvegarde ----

    public CompoundTag save(@Nullable HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putString("dream", dream.id);
        t.putLong("goal", goal);
        if (job != null) t.putString("job", job.id());
        if (child != null) t.putUUID("child", child);
        t.putLong("since", since);
        t.putLong("saved", saved);
        t.putLong("progress", progressDay);
        if (registries != null && !kit.isEmpty()) {
            ListTag list = new ListTag();
            for (ItemStack s : kit) if (!s.isEmpty()) list.add(s.save(registries));
            t.put("kit", list);
        }
        CompoundTag h = new CompoundTag();
        helpers.forEach((k, v) -> h.putLong(k.toString(), v));
        t.put("helpers", h);
        return t;
    }

    @Nullable
    public static Ambition load(CompoundTag t, @Nullable HolderLookup.Provider registries) {
        Dream d = Dream.byId(t.getString("dream"));
        if (d == null) return null;
        Ambition a = new Ambition(d, t.getLong("goal"), t.contains("job") ? JobType.byName(t.getString("job")) : null,
                t.hasUUID("child") ? t.getUUID("child") : null, t.getLong("since"));
        a.saved = t.getLong("saved");
        a.progressDay = t.getLong("progress");
        if (registries != null) {
            for (Tag raw : t.getList("kit", Tag.TAG_COMPOUND)) ItemStack.parse(registries, raw).ifPresent(a.kit::add);
        }
        CompoundTag h = t.getCompound("helpers");
        for (String k : h.getAllKeys()) {
            try {
                a.helpers.put(UUID.fromString(k), h.getLong(k));
            } catch (IllegalArgumentException ignored) {
                // clé invalide
            }
        }
        return a;
    }
}
