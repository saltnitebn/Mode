package fr.colonie.construction;

import fr.colonie.colony.JobType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Rotation;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Une commande passée à la Guilde des bâtisseurs : un bâtiment d'un certain niveau, à un endroit, payé par un
 * commanditaire (le joueur, maire de sa colonie, ou le maire, le seigneur ou le roi d'une ville de PNJ).
 * <p>
 * Rien ne se crée ni ne se perd : le prix est pris sur le trésor de la ville au paiement et gardé sur la commande
 * ({@link #escrow}) ; il est versé au bâtisseur au fil du chantier, et ce qui reste revient au trésor si la commande
 * est annulée. Les matériaux, eux, viennent de la chaîne des réparations (voir {@link BuildAction}).
 * Sauvegardée avec la ville ({@code ColonyData.Colony#guild}).
 */
public final class ProjectOrder {
    public enum Status {
        /** Commandée, pas encore payée. */
        EN_ATTENTE("waiting"),
        /** Payée : attend son emplacement (parchemin du joueur) ou son tour dans la file. */
        PAYE("paid"),
        EN_CHANTIER("building"),
        TERMINE("done"),
        ANNULE("cancelled");

        public final String id;

        Status(String id) {
            this.id = id;
        }

        public boolean active() {
            return this == EN_ATTENTE || this == PAYE || this == EN_CHANTIER;
        }

        public Component displayName() {
            return Component.translatable("guild.colonie.status." + id);
        }

        public static Status byName(String s) {
            for (Status v : values()) if (v.name().equals(s)) return v;
            return EN_ATTENTE;
        }
    }

    /** Qui commande et paie. */
    public enum Sponsor {
        PLAYER("player"), MAYOR("mayor"), LORD("lord"), KING("king");

        public final String id;

        Sponsor(String id) {
            this.id = id;
        }

        public static Sponsor byName(String s) {
            for (Sponsor v : values()) if (v.name().equals(s)) return v;
            return MAYOR;
        }
    }

    public final int id;
    public final BuildingType type;
    @Nullable
    public final JobType job;
    /** Niveau commandé (1 à 3). Un niveau 2 ou 3 améliore un bâtiment existant ({@link #upgradeOf}). */
    public final int level;
    /** Emplacement (origine du plan, au plancher), ou null tant qu'il n'est pas choisi. */
    @Nullable
    public BlockPos pos;
    public Rotation rotation = Rotation.NONE;
    /** Graine du plan (même graine = même bâtiment que l'aperçu du catalogue). */
    public long seed;
    public Sponsor sponsor;
    @Nullable
    public UUID sponsorId;
    public String sponsorName;
    /** Prix en pièces (main-d'œuvre). */
    public long cost;
    /** Pièces prises au trésor et pas encore versées au bâtisseur. */
    public long escrow;
    public Status status = Status.EN_ATTENTE;
    /** Avancement du chantier en %. */
    public int progress;
    /** L'habitant dont la requête a mené à cette commande (étape 4), ou null. */
    @Nullable
    public UUID requester;
    /** Amélioration : l'origine du bâtiment existant qu'on rebâtit au niveau supérieur, ou l'atelier visé. */
    @Nullable
    public BlockPos upgradeOf;
    /** Jour de la commande. */
    public long day;
    /** Chantier arrêté faute d'un matériau (voir {@link #missing}). */
    public boolean paused;
    /** Ce qui manque, pour l'écran : « 12 × Pierre ». */
    public String missing = "";

    public ProjectOrder(int id, BuildingType type, @Nullable JobType job, int level) {
        this.id = id;
        this.type = type;
        this.job = job;
        this.level = Math.max(1, Math.min(3, level));
    }

    public Component displayName() {
        return Component.translatable("guild.colonie.order_name", type.displayName(job), level);
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        t.putString("type", type.id);
        if (job != null) t.putString("job", job.id());
        t.putInt("level", level);
        if (pos != null) t.putLong("pos", pos.asLong());
        t.putString("rot", rotation.name());
        t.putLong("seed", seed);
        t.putString("sponsor", sponsor == null ? Sponsor.MAYOR.name() : sponsor.name());
        if (sponsorId != null) t.putUUID("sponsorId", sponsorId);
        t.putString("sponsorName", sponsorName == null ? "" : sponsorName);
        t.putLong("cost", cost);
        t.putLong("escrow", escrow);
        t.putString("status", status.name());
        t.putInt("progress", progress);
        if (requester != null) t.putUUID("requester", requester);
        if (upgradeOf != null) t.putLong("upgradeOf", upgradeOf.asLong());
        t.putLong("day", day);
        t.putBoolean("paused", paused);
        t.putString("missing", missing);
        return t;
    }

    @Nullable
    public static ProjectOrder load(CompoundTag t) {
        BuildingType type = BuildingType.byId(t.getString("type"));
        if (type == null) return null;
        ProjectOrder o = new ProjectOrder(t.getInt("id"), type, t.contains("job") ? JobType.byName(t.getString("job")) : null,
                t.getInt("level"));
        if (t.contains("pos")) o.pos = BlockPos.of(t.getLong("pos"));
        try {
            o.rotation = Rotation.valueOf(t.getString("rot"));
        } catch (IllegalArgumentException e) {
            o.rotation = Rotation.NONE;
        }
        o.seed = t.getLong("seed");
        o.sponsor = Sponsor.byName(t.getString("sponsor"));
        if (t.hasUUID("sponsorId")) o.sponsorId = t.getUUID("sponsorId");
        o.sponsorName = t.getString("sponsorName");
        o.cost = t.getLong("cost");
        o.escrow = t.getLong("escrow");
        o.status = Status.byName(t.getString("status"));
        o.progress = t.getInt("progress");
        if (t.hasUUID("requester")) o.requester = t.getUUID("requester");
        if (t.contains("upgradeOf")) o.upgradeOf = BlockPos.of(t.getLong("upgradeOf"));
        o.day = t.getLong("day");
        o.paused = t.getBoolean("paused");
        o.missing = t.getString("missing");
        return o;
    }
}
