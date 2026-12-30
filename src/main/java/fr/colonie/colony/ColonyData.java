package fr.colonie.colony;

import fr.colonie.core.ColonieConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Registre des colonies (une par hôtel de ville) et des ateliers d'une dimension.
 * Évite de scanner le monde : les colons interrogent ce registre.
 */
public class ColonyData extends SavedData {
    private static final String NAME = "colonie_data";

    /** Un atelier : son métier et l'ouvrier qui l'occupe. */
    public static final class Hut {
        public final JobType job;
        @Nullable
        public UUID worker;
        /** Niveau de l'atelier (1 à 3) : chaque niveau rend son ouvrier plus efficace. */
        public int level = 1;

        Hut(JobType job, @Nullable UUID worker) {
            this.job = job;
            this.worker = worker;
        }
    }

    /** Une commande passée par un colon qui n'arrive pas à obtenir un objet (ex. un outil). */
    public record Request(Item item, UUID requester, long createdTick) {}

    /** Une colonie : son seigneur, ses taxes, son trésor et ses commandes en cours. */
    public static final class Colony {
        public final BlockPos hall;
        @Nullable
        public UUID owner;
        /** Part de la production prélevée pour l'hôtel de ville (0 à 0,5). */
        public double taxRate = 0.10;
        /** Pièces de la colonie (achats faits à l'hôtel de ville). */
        public long treasury;
        /** Les prêts en cours et, dans les villes et les bourgs, la banque. */
        public fr.colonie.social.Bank.Book bank = new fr.colonie.social.Bank.Book();
        public final List<Request> requests = new ArrayList<>();
        /** Bloc du cimetière, ou null. */
        @Nullable
        public BlockPos cemetery;
        /**
         * La chronique de la ville avant le jour 1 (fondation, bâtiments, mariages, deuils, brouilles) : lignes
         * « il y a N ans|clé|arguments », voir {@code population.Chronicle}.
         */
        public final List<String> chronicle = new ArrayList<>();
        /** Morts qui n'ont pas pu être enterrés (pas de cimetière) : la colonie en est moins attirante. */
        public int unburied;
        /** Habitants de la ville à son peuplement (0 : inconnu). Les départs sans retour ne l'entament pas. */
        public int settlers;
        /** Dernier jour du calendrier où une arrivée a été tirée au sort. */
        public long lastArrivalDay = -1;
        /** Faux tant que la colonie n'est qu'un camp : ni taxes ni naissances (voir {@link Founding}). */
        public boolean founded;
        /** Nom de la colonie (généré, puis choisi par le seigneur). */
        public String name = "";
        /** Renommée : quêtes, donjons, taille. Elle fait monter le titre du seigneur (voir {@link Nobility}). */
        public long renown;
        /** Dernier titre annoncé au seigneur (rang de {@link Nobility.Title}). */
        public int titleRank;
        /** Réputation de chaque joueur auprès de cette colonie / ce village (-100 à 100). */
        public final Map<UUID, Integer> reputation = new HashMap<>();
        /**
         * L'accueil fait aux inconnus, hérité du passé de la ville (−20 à +20) : une ville marchande ou une abbaye
         * accueille volontiers, un château ou un village souvent pillé se méfie. C'est la réputation de départ de
         * tout joueur qui arrive ; ses actes la font ensuite monter ou descendre.
         */
        public int welcome;
        /** Colonie suzeraine (vassalité), ou null. Les seigneurs PNJ des châteaux arrivent avec la phase 6. */
        @Nullable
        public BlockPos suzerain;
        /** Colonie de PNJ (lieu généré) : aucun joueur ne la dirige. */
        public boolean npcOwned;
        /** Lieu du plan du monde (-1 : colonie de joueur). */
        public int siteId = -1;
        /** Rayon de la colonie (0 : valeur de la configuration). */
        public int radius;
        /** Titre accordé par un suzerain (rang de {@link Nobility.Title}), 0 si aucun. */
        public int grantedTitle;
        /** Titre du seigneur PNJ d'un château (rang de {@link Nobility.Title}). */
        public int lordTitle;
        /** Seigneur PNJ d'un château, ou null. */
        @Nullable
        public UUID lordNpc;
        /** Dernier jour où le tribut a été versé. */
        public long lastTributeDay = -1;
        /** Ville de PNJ : dernier jour où les fermes des alentours ont rempli le grenier, et dernier ordre du maire. */
        public long lastSupplyDay = -1, lastOrderDay = -1;
        /** Ville de PNJ : hôtel de ville, église et guildes déjà repérés et signalés. */
        public boolean laidOut;
        /** Place du maître dans la maison de chaque guilde bâtie par le mod (marchands, aventuriers), ou null. */
        @Nullable
        public BlockPos merchantGuild, adventurerGuild;
        /** Derrière le guichet de la banque (voir BankHall), ou null si la ville n'a pas ce bâtiment. */
        @Nullable
        public BlockPos bankDesk;
        /** Ordres donnés au bâtisseur, dans l'ordre. */
        public final List<fr.colonie.construction.BuildOrder> orders = new ArrayList<>();
        /** Chantier en cours, ou null. */
        @Nullable
        public fr.colonie.construction.Project project;
        /** Emprise des maisons du seigneur (leurs lits ne sont pas pris par les colons). */
        public final List<net.minecraft.world.level.levelgen.structure.BoundingBox> manors = new ArrayList<>();
        /** La place du marché, ou null : personne n'y pose son coffre, n'y ouvre une mine ni n'y prend son coin de travail. */
        @Nullable
        public net.minecraft.world.level.levelgen.structure.BoundingBox market;
        /** La cathédrale, ou null : réservée au clergé (ni hôtel de ville, ni coffres, ni ateliers des autres). */
        @Nullable
        public net.minecraft.world.level.levelgen.structure.BoundingBox cathedral;

        /** Les fermes hors les murs (debout ou en chantier). */
        public final List<Farm> farms = new java.util.concurrent.CopyOnWriteArrayList<>();

        public boolean onMarket(BlockPos p) {
            return market != null && market.isInside(p);
        }

        public boolean inCathedral(BlockPos p) {
            return cathedral != null && cathedral.isInside(p);
        }

        /** La garde de la ville (portes, rondes, caserne), ou null. */
        @Nullable
        public Garrison garrison;
        /** Guilde des bâtisseurs : les commandes de la ville (3 actives au plus), dans l'ordre. */
        public final List<fr.colonie.construction.ProjectOrder> guild = new ArrayList<>();
        /** Les bâtiments déjà livrés par la Guilde (type, niveau, emplacement) : on peut les améliorer. */
        public final List<fr.colonie.construction.Guild.Built> built = new ArrayList<>();
        /** Les requêtes des habitants affichées au tableau de l'hôtel de ville (colonie du joueur). */
        public final List<fr.colonie.construction.Guild.Request> guildRequests = new ArrayList<>();
        public int nextGuildId = 1;
        /** Dernier jour où la ville a revu ses besoins (requêtes des habitants, commande du chef PNJ). */
        public long lastGuildDay = -1, lastChiefDay = -1;

        /** Personne ne peut y agir en seigneur sauf son propriétaire (joueur) ; une colonie de PNJ n'en a pas. */
        public boolean isLord(UUID player) {
            return !npcOwned && (owner == null || owner.equals(player));
        }

        public int reputationOf(UUID player) {
            return reputation.getOrDefault(player, welcome);
        }

        public void addReputation(UUID player, int delta) {
            reputation.put(player, Math.max(-100, Math.min(100, reputationOf(player) + delta)));
        }

        Colony(BlockPos hall) {
            this.hall = hall;
        }

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", hall.asLong());
            if (owner != null) t.putUUID("owner", owner);
            t.putDouble("tax", taxRate);
            t.putLong("treasury", treasury);
            if (!bank.isEmpty()) t.put("bank", bank.save());
            ListTag reqs = new ListTag();
            for (Request r : requests) {
                CompoundTag rt = new CompoundTag();
                rt.putString("item", BuiltInRegistries.ITEM.getKey(r.item()).toString());
                rt.putUUID("by", r.requester());
                rt.putLong("t", r.createdTick());
                reqs.add(rt);
            }
            t.put("requests", reqs);
            if (cemetery != null) t.putLong("cemetery", cemetery.asLong());
            if (!chronicle.isEmpty()) {
                ListTag chron = new ListTag();
                for (String l : chronicle) chron.add(net.minecraft.nbt.StringTag.valueOf(l));
                t.put("chronicle", chron);
            }
            t.putInt("unburied", unburied);
            if (settlers > 0) t.putInt("settlers", settlers);
            t.putLong("lastArrivalDay", lastArrivalDay);
            t.putBoolean("founded", founded);
            t.putString("name", name);
            t.putLong("renown", renown);
            t.putInt("titleRank", titleRank);
            ListTag reps = new ListTag();
            reputation.forEach((id, v) -> {
                CompoundTag rt = new CompoundTag();
                rt.putUUID("p", id);
                rt.putInt("v", v);
                reps.add(rt);
            });
            t.put("reputation", reps);
            t.putInt("welcome", welcome);
            if (suzerain != null) t.putLong("suzerain", suzerain.asLong());
            t.putBoolean("npc", npcOwned);
            t.putInt("site", siteId);
            t.putInt("radius", radius);
            t.putInt("granted", grantedTitle);
            t.putInt("lordTitle", lordTitle);
            if (lordNpc != null) t.putUUID("lordNpc", lordNpc);
            t.putLong("tributeDay", lastTributeDay);
            t.putLong("supplyDay", lastSupplyDay);
            t.putLong("orderDay", lastOrderDay);
            t.putBoolean("laidOut", laidOut);
            if (bankDesk != null) t.putLong("bankDesk", bankDesk.asLong());
            if (merchantGuild != null) t.putLong("merchantGuild", merchantGuild.asLong());
            if (adventurerGuild != null) t.putLong("adventurerGuild", adventurerGuild.asLong());
            ListTag ord = new ListTag();
            for (fr.colonie.construction.BuildOrder o : orders) ord.add(o.save());
            t.put("orders", ord);
            if (project != null) t.put("project", project.save());
            if (!farms.isEmpty()) {
                ListTag fl = new ListTag();
                for (Farm f : farms) fl.add(f.save());
                t.put("farms", fl);
            }
            ListTag man = new ListTag();
            for (var b : manors) {
                man.add(new net.minecraft.nbt.IntArrayTag(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()}));
            }
            t.put("manors", man);
            if (market != null) t.putIntArray("market", new int[]{market.minX(), market.minY(), market.minZ(), market.maxX(), market.maxY(), market.maxZ()});
            if (cathedral != null) t.putIntArray("cathedral", new int[]{cathedral.minX(), cathedral.minY(), cathedral.minZ(), cathedral.maxX(), cathedral.maxY(), cathedral.maxZ()});
            if (garrison != null) t.put("garrison", garrison.save());
            ListTag gl = new ListTag();
            for (fr.colonie.construction.ProjectOrder o : guild) gl.add(o.save());
            t.put("guild", gl);
            ListTag bl = new ListTag();
            for (fr.colonie.construction.Guild.Built b : built) bl.add(b.save());
            t.put("built", bl);
            ListTag rl = new ListTag();
            for (fr.colonie.construction.Guild.Request r : guildRequests) rl.add(r.save());
            t.put("guildRequests", rl);
            t.putInt("nextGuildId", nextGuildId);
            t.putLong("guildDay", lastGuildDay);
            t.putLong("chiefDay", lastChiefDay);
            return t;
        }

        static Colony load(CompoundTag t) {
            Colony c = new Colony(BlockPos.of(t.getLong("pos")));
            if (t.hasUUID("owner")) c.owner = t.getUUID("owner");
            if (t.contains("tax")) c.taxRate = t.getDouble("tax");
            c.treasury = t.getLong("treasury");
            if (t.contains("bank")) c.bank = fr.colonie.social.Bank.Book.load(t.getCompound("bank"));
            for (Tag raw : t.getList("requests", Tag.TAG_COMPOUND)) {
                CompoundTag rt = (CompoundTag) raw;
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(rt.getString("item")));
                c.requests.add(new Request(item, rt.getUUID("by"), rt.getLong("t")));
            }
            if (t.contains("cemetery")) c.cemetery = BlockPos.of(t.getLong("cemetery"));
            for (Tag raw : t.getList("chronicle", Tag.TAG_STRING)) c.chronicle.add(raw.getAsString());
            c.unburied = t.getInt("unburied");
            c.settlers = t.getInt("settlers");
            c.lastArrivalDay = t.contains("lastArrivalDay") ? t.getLong("lastArrivalDay") : -1;
            // anciennes sauvegardes : les colonies existantes sont considérées comme fondées
            c.founded = !t.contains("founded") || t.getBoolean("founded");
            c.name = t.getString("name");
            c.renown = t.getLong("renown");
            c.titleRank = t.getInt("titleRank");
            for (Tag raw : t.getList("reputation", Tag.TAG_COMPOUND)) {
                CompoundTag rt = (CompoundTag) raw;
                c.reputation.put(rt.getUUID("p"), rt.getInt("v"));
            }
            c.welcome = t.getInt("welcome");
            if (t.contains("suzerain")) c.suzerain = BlockPos.of(t.getLong("suzerain"));
            c.npcOwned = t.getBoolean("npc");
            c.siteId = t.contains("site") ? t.getInt("site") : -1;
            c.radius = t.getInt("radius");
            c.grantedTitle = t.getInt("granted");
            c.lordTitle = t.getInt("lordTitle");
            if (t.hasUUID("lordNpc")) c.lordNpc = t.getUUID("lordNpc");
            c.lastTributeDay = t.contains("tributeDay") ? t.getLong("tributeDay") : -1;
            c.lastSupplyDay = t.contains("supplyDay") ? t.getLong("supplyDay") : -1;
            c.lastOrderDay = t.contains("orderDay") ? t.getLong("orderDay") : -1;
            c.laidOut = t.getBoolean("laidOut");
            if (t.contains("bankDesk")) c.bankDesk = BlockPos.of(t.getLong("bankDesk"));
            if (t.contains("merchantGuild")) c.merchantGuild = BlockPos.of(t.getLong("merchantGuild"));
            if (t.contains("adventurerGuild")) c.adventurerGuild = BlockPos.of(t.getLong("adventurerGuild"));
            for (Tag raw : t.getList("orders", Tag.TAG_COMPOUND)) {
                var o = fr.colonie.construction.BuildOrder.load((CompoundTag) raw);
                if (o != null) c.orders.add(o);
            }
            for (Tag raw : t.getList("farms", Tag.TAG_COMPOUND)) c.farms.add(Farm.load((CompoundTag) raw));
            if (t.contains("project")) c.project = fr.colonie.construction.Project.load(t.getCompound("project"));
            for (Tag raw : t.getList("manors", Tag.TAG_INT_ARRAY)) {
                int[] a = ((net.minecraft.nbt.IntArrayTag) raw).getAsIntArray();
                if (a.length == 6) c.manors.add(new net.minecraft.world.level.levelgen.structure.BoundingBox(a[0], a[1], a[2], a[3], a[4], a[5]));
            }
            int[] mk = t.getIntArray("market");
            if (mk.length == 6) c.market = new net.minecraft.world.level.levelgen.structure.BoundingBox(mk[0], mk[1], mk[2], mk[3], mk[4], mk[5]);
            int[] ca = t.getIntArray("cathedral");
            if (ca.length == 6) c.cathedral = new net.minecraft.world.level.levelgen.structure.BoundingBox(ca[0], ca[1], ca[2], ca[3], ca[4], ca[5]);
            if (t.contains("garrison")) c.garrison = Garrison.load(t.getCompound("garrison"));
            for (Tag raw : t.getList("guild", Tag.TAG_COMPOUND)) {
                var o = fr.colonie.construction.ProjectOrder.load((CompoundTag) raw);
                if (o != null) c.guild.add(o);
            }
            for (Tag raw : t.getList("built", Tag.TAG_COMPOUND)) {
                var b = fr.colonie.construction.Guild.Built.load((CompoundTag) raw);
                if (b != null) c.built.add(b);
            }
            for (Tag raw : t.getList("guildRequests", Tag.TAG_COMPOUND)) {
                var r = fr.colonie.construction.Guild.Request.load((CompoundTag) raw);
                if (r != null) c.guildRequests.add(r);
            }
            c.nextGuildId = Math.max(1, t.getInt("nextGuildId"));
            c.lastGuildDay = t.contains("guildDay") ? t.getLong("guildDay") : -1;
            c.lastChiefDay = t.contains("chiefDay") ? t.getLong("chiefDay") : -1;
            return c;
        }
    }

    private final Map<BlockPos, Colony> colonies = new HashMap<>();
    private final Map<BlockPos, Hut> huts = new HashMap<>();

    public ColonyData() {
        RADII.clear();
        FARMS.clear();
    }

    public static ColonyData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(ColonyData::new, ColonyData::load, null), NAME);
    }

    /** Rayon d'une colonie (config). */
    public static int radius() {
        return ColonieConfig.COLONY_RADIUS.get();
    }

    /** Rayons particuliers (lieux générés), connus sans accès à la sauvegarde. */
    private static final Map<BlockPos, Integer> RADII = new java.util.concurrent.ConcurrentHashMap<>();

    /** Les fermes de chaque ville, connues sans accès à la sauvegarde. */
    private static final Map<BlockPos, List<Farm>> FARMS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Les fermes hors les murs de cette ville. */
    public static List<Farm> farms(@Nullable BlockPos hall) {
        return hall == null ? List.of() : FARMS.getOrDefault(hall, List.of());
    }

    public void addFarm(Colony c, Farm f) {
        c.farms.add(f);
        FARMS.put(c.hall, c.farms);
        setDirty();
    }

    /** La ferme de cette ville qui contient cet endroit, ou null. */
    @Nullable
    public static Farm farmAt(@Nullable BlockPos hall, BlockPos p, int margin) {
        for (Farm f : farms(hall)) if (f.contains(p, margin)) return f;
        return null;
    }

    /** L'hôtel de ville dont dépend la ferme à cet endroit, ou null. */
    @Nullable
    public static BlockPos farmHall(BlockPos p, int margin) {
        for (Map.Entry<BlockPos, List<Farm>> e : FARMS.entrySet()) for (Farm f : e.getValue()) if (f.contains(p, margin)) return e.getKey();
        return null;
    }

    /** Jusqu'où vivent ses habitants : son rayon, ou plus loin s'il y a des fermes au-delà. */
    public static int reach(BlockPos hall) {
        int r = radius(hall);
        for (Farm f : farms(hall)) r = Math.max(r, (int) Math.sqrt(f.post().distSqr(hall)) + 16);
        return r;
    }

    /** Rayon de la colonie de cet hôtel de ville. */
    public static int radius(@Nullable BlockPos hall) {
        if (hall == null) return radius();
        Integer r = RADII.get(hall);
        return r != null && r > 0 ? r : radius();
    }

    /** Plus grand rayon de colonie (pour chercher l'hôtel de ville d'un bloc). */
    public static int maxRadius() {
        int m = radius();
        for (int r : RADII.values()) m = Math.max(m, r);
        return m;
    }

    public void setRadius(Colony c, int r) {
        c.radius = r;
        if (r > 0) RADII.put(c.hall, r);
        setDirty();
    }

    // ---- colonies ----

    public Collection<BlockPos> townHalls() {
        return Collections.unmodifiableSet(colonies.keySet());
    }

    @Nullable
    public Colony colony(@Nullable BlockPos hall) {
        if (hall == null) return null;
        Colony c = colonies.get(hall);
        return c != null || moved.isEmpty() ? c : colonies.get(forward(hall));
    }

    /** Hôtels de ville déplacés (ancienne place → nouvelle) : ceux qui connaissaient l'ancienne place s'y retrouvent. */
    private final Map<BlockPos, BlockPos> moved = new HashMap<>();

    /** La place actuelle de l'hôtel de ville qui était en {@code pos} (ou {@code pos} s'il n'a pas bougé). */
    public BlockPos forward(BlockPos pos) {
        BlockPos n = moved.get(pos);
        for (int k = 0; n != null && k < 8; k++) {
            pos = n;
            n = moved.get(pos);
        }
        return pos;
    }

    /** Déplace une colonie vers un autre hôtel de ville (le bloc lui-même est déplacé par l'appelant). */
    @Nullable
    public Colony moveHall(BlockPos from, BlockPos to) {
        Colony old = colonies.remove(from);
        if (old == null) return null;
        CompoundTag t = old.save();
        t.putLong("pos", to.asLong());
        Colony c = Colony.load(t);
        colonies.put(c.hall, c);
        RADII.remove(from);
        FARMS.remove(from);
        if (!c.farms.isEmpty()) FARMS.put(c.hall, c.farms);
        if (c.radius > 0) RADII.put(c.hall, c.radius);
        moved.put(from.immutable(), c.hall);
        for (Colony o : colonies.values()) if (from.equals(o.suzerain)) o.suzerain = c.hall;
        setDirty();
        return c;
    }

    public Colony addTownHall(BlockPos pos, @Nullable UUID owner) {
        Colony c = colonies.computeIfAbsent(pos.immutable(), Colony::new);
        if (c.name.isEmpty()) c.name = TownNames.generate(new java.util.Random(pos.asLong()), names());
        if (owner != null && c.owner == null) c.owner = owner;
        setDirty();
        return c;
    }

    /** Noms déjà pris (deux lieux n'ont jamais le même nom). */
    public java.util.Set<String> names() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Colony c : colonies.values()) out.add(c.name);
        return out;
    }

    /** « de Rougebois » pour le domaine d'un château, « de Valbrune », « d'Espbois »… */
    public static String ofDomain(Colony c) {
        return TownNames.de(TownNames.stripCastle(displayName(c)));
    }

    /** Nom affichable d'une colonie (repli sur la position). */
    public static String displayName(Colony c) {
        return c.name.isEmpty() ? c.hall.toShortString() : c.name;
    }

    public void removeTownHall(BlockPos pos) {
        RADII.remove(pos);
        FARMS.remove(pos);
        if (colonies.remove(pos) != null) setDirty();
    }

    @Nullable
    public BlockPos nearestTownHall(BlockPos from, int maxDist) {
        BlockPos best = null;
        double bestD = (double) maxDist * maxDist;
        for (BlockPos t : colonies.keySet()) {
            double d = t.distSqr(from);
            if (d <= bestD) {
                bestD = d;
                best = t;
            }
        }
        return best;
    }

    /** Ajoute une commande (une seule par objet et par demandeur). */
    public void request(BlockPos hall, Item item, UUID requester, long now) {
        Colony c = colonies.get(hall);
        if (c == null) return;
        for (Request r : c.requests) {
            if (r.item() == item && r.requester().equals(requester)) return;
        }
        c.requests.add(new Request(item, requester, now));
        setDirty();
    }

    public void clearRequests(BlockPos hall, UUID requester, Item item) {
        Colony c = colonies.get(hall);
        if (c != null && c.requests.removeIf(r -> r.requester().equals(requester) && r.item() == item)) setDirty();
    }

    /** Il change de métier : ce qu'il avait commandé pour l'ancien n'a plus de raison d'être. */
    public void clearRequests(@Nullable BlockPos hall, UUID requester) {
        Colony c = hall == null ? null : colonies.get(hall);
        if (c != null && c.requests.removeIf(r -> r.requester().equals(requester))) setDirty();
    }

    /** Retire les commandes trop anciennes (une journée et demie). */
    public void expireRequests(long now) {
        for (Colony c : colonies.values()) {
            if (c.requests.removeIf(r -> now - r.createdTick() > 36_000)) setDirty();
        }
    }

    public void markDirty() {
        setDirty();
    }

    // ---- ateliers ----

    public void addHut(BlockPos pos, JobType job) {
        huts.put(pos.immutable(), new Hut(job, null));
        setDirty();
    }

    public void removeHut(BlockPos pos) {
        if (huts.remove(pos) != null) setDirty();
    }

    @Nullable
    public Hut hut(BlockPos pos) {
        return huts.get(pos);
    }

    public static boolean inColony(BlockPos townHall, BlockPos other) {
        int dx = townHall.getX() - other.getX();
        int dz = townHall.getZ() - other.getZ();
        int r = radius(townHall);
        return dx * dx + dz * dz <= r * r && Math.abs(townHall.getY() - other.getY()) <= r || farmAt(townHall, other, 0) != null;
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

    /** Un atelier libre de la colonie (sans ouvrier vivant), éventuellement pour un métier donné. */
    @Nullable
    public BlockPos findFreeHut(ServerLevel level, BlockPos townHall, BlockPos nearTo, @Nullable JobType job) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (Map.Entry<BlockPos, Hut> e : huts.entrySet()) {
            BlockPos p = e.getKey();
            Hut h = e.getValue();
            if (!inColony(townHall, p) || (job != null && h.job != job) || !h.job.autoAssignable() && job == null) continue;
            if (h.worker != null) {
                Entity w = level.getEntity(h.worker);
                if (w == null || w.isAlive()) continue; // occupé (ou ouvrier simplement non chargé)
            }
            // la ferme d'une ville de PNJ ne se prend pas comme un atelier vide : on y vit, ou on l'achète au maire
            Farm farm = farmAt(townHall, p, 0);
            Colony town = farm == null ? null : colonies.get(townHall);
            if (town != null && town.npcOwned && !farm.contains(nearTo, 0)) continue;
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

    /** Libère les ateliers dont l'ouvrier n'existe plus dans le registre des PNJ vivants. */
    public void releaseMissing(java.util.function.Predicate<UUID> alive) {
        for (Iterator<Hut> it = huts.values().iterator(); it.hasNext(); ) {
            Hut h = it.next();
            if (h.worker != null && !alive.test(h.worker)) {
                h.worker = null;
                setDirty();
            }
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
        for (Colony c : colonies.values()) halls.add(c.save());
        tag.put("halls", halls);
        ListTag mv = new ListTag();
        moved.forEach((a, b) -> {
            CompoundTag t = new CompoundTag();
            t.putLong("from", a.asLong());
            t.putLong("to", b.asLong());
            mv.add(t);
        });
        tag.put("moved", mv);

        ListTag hutList = new ListTag();
        for (Map.Entry<BlockPos, Hut> e : huts.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", e.getKey().asLong());
            t.putString("job", e.getValue().job.getSerializedName());
            if (e.getValue().worker != null) t.putUUID("worker", e.getValue().worker);
            t.putInt("level", e.getValue().level);
            hutList.add(t);
        }
        tag.put("huts", hutList);
        return tag;
    }

    public static ColonyData load(CompoundTag tag, HolderLookup.Provider registries) {
        ColonyData data = new ColonyData();
        RADII.clear();
        for (Tag raw : tag.getList("halls", Tag.TAG_COMPOUND)) {
            Colony c = Colony.load((CompoundTag) raw);
            if (c.name.isEmpty()) c.name = TownNames.generate(new java.util.Random(c.hall.asLong()), data.names());
            data.colonies.put(c.hall, c);
            if (!c.farms.isEmpty()) FARMS.put(c.hall, c.farms);
            if (c.radius > 0) RADII.put(c.hall, c.radius);
        }
        for (Tag raw : tag.getList("moved", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            data.moved.put(BlockPos.of(t.getLong("from")), BlockPos.of(t.getLong("to")));
        }
        for (Tag raw : tag.getList("huts", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            JobType job = JobType.byName(t.getString("job"));
            if (job == null) continue;
            UUID worker = t.hasUUID("worker") ? t.getUUID("worker") : null;
            Hut h = new Hut(job, worker);
            h.level = Math.max(1, t.getInt("level"));
            data.huts.put(BlockPos.of(t.getLong("pos")), h);
        }
        return data;
    }
}
