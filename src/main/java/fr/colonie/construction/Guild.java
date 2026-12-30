package fr.colonie.construction;

import fr.colonie.ai.WorkSite;
import fr.colonie.build.Blueprint;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Nobility;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.npc.TrustEvent;
import fr.colonie.population.Households;
import fr.colonie.population.PopulationService;
import fr.colonie.world.Site;
import fr.colonie.world.SiteKind;
import fr.colonie.world.WorldPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * La Guilde des bâtisseurs : les villes s'agrandissent par des projets de construction commandés et payés, par
 * le joueur (maire de sa colonie) et par les chefs des villes de PNJ (maire, seigneur, roi).
 * <ul>
 *   <li>le catalogue (« Table des plans ») : ce qu'on peut commander selon le rang de la ville, au prix de la
 *   main-d'œuvre (une pièce par bloc, comme les réparations, ×1,5 au niveau 2, ×2 au niveau 3) ;</li>
 *   <li>la file : 3 commandes actives au plus par ville ({@link ProjectOrder}) ;</li>
 *   <li>les requêtes des habitants (colonie du joueur) et la revue mensuelle des chefs PNJ, avec les mêmes règles ;</li>
 *   <li>la fin du chantier : le bâtiment est inscrit au registre de la ville ({@link Built}), on peut l'améliorer.</li>
 * </ul>
 * Le chantier lui-même est mené par {@link BuildAction}.
 */
public final class Guild {
    private Guild() {}

    /** Commandes actives au plus par ville. */
    public static final int MAX_QUEUE = 3;
    /** Chaque bâtisseur de plus dans la ville : +50 % de vitesse. */
    public static final double HELPER_BONUS = 0.5;
    /** Une requête d'habitant oubliée au bout de 5 jours. */
    public static final long REQUEST_DAYS = 5;
    /** Au plus autant de requêtes au tableau. */
    public static final int MAX_REQUESTS = 6;

    /** Le rang d'une ville : ce qu'elle peut commander. */
    public enum Rank {
        VILLAGE("village"), BOURG("bourg"), CITE("cite");

        public final String id;

        Rank(String id) {
            this.id = id;
        }

        public Component displayName() {
            return Component.translatable("guild.colonie.rank." + id);
        }
    }

    /** Une ligne du catalogue. */
    public record Entry(BuildingType type, @Nullable JobType job, Rank rank) {}

    /** Les ateliers qu'on peut commander (la forge du forgeron est au rang de bourg, la caserne loge les gardes). */
    private static final JobType[] WORKSHOP_JOBS = {JobType.LUMBERJACK, JobType.MINER, JobType.FARMER, JobType.COOK,
            JobType.MERCHANT, JobType.ARTISAN, JobType.BREEDER, JobType.BUILDER};

    public static final List<Entry> CATALOG = new ArrayList<>();

    static {
        // village (maire)
        CATALOG.add(new Entry(BuildingType.HOUSE, null, Rank.VILLAGE));
        CATALOG.add(new Entry(BuildingType.REFUGE, null, Rank.VILLAGE));
        CATALOG.add(new Entry(BuildingType.FARM, null, Rank.VILLAGE));
        CATALOG.add(new Entry(BuildingType.FARMSTEAD, null, Rank.VILLAGE));
        CATALOG.add(new Entry(BuildingType.WELL, null, Rank.VILLAGE));
        for (JobType j : WORKSHOP_JOBS) CATALOG.add(new Entry(BuildingType.WORKSHOP, j, Rank.VILLAGE));
        CATALOG.add(new Entry(BuildingType.STALL, null, Rank.VILLAGE));
        CATALOG.add(new Entry(BuildingType.CEMETERY, null, Rank.VILLAGE));
        // bourg (seigneur)
        CATALOG.add(new Entry(BuildingType.FORGE, null, Rank.BOURG));
        CATALOG.add(new Entry(BuildingType.TAVERN, null, Rank.BOURG));
        CATALOG.add(new Entry(BuildingType.BARRACKS, null, Rank.BOURG));
        CATALOG.add(new Entry(BuildingType.CHURCH, null, Rank.BOURG));
        CATALOG.add(new Entry(BuildingType.MANOR, null, Rank.BOURG));
        // cité (roi)
        CATALOG.add(new Entry(BuildingType.WALLS, null, Rank.CITE));
        CATALOG.add(new Entry(BuildingType.WATCHTOWER, null, Rank.CITE));
        CATALOG.add(new Entry(BuildingType.CATHEDRAL, null, Rank.CITE));
        CATALOG.add(new Entry(BuildingType.PORT, null, Rank.CITE));
    }

    @Nullable
    public static Entry entry(BuildingType type, @Nullable JobType job) {
        for (Entry e : CATALOG) if (e.type == type && e.job == job) return e;
        return null;
    }

    // ================================================================ registre des bâtiments livrés

    /** Un bâtiment livré par la Guilde : on peut le commander au niveau suivant. */
    public static final class Built {
        public final BuildingType type;
        @Nullable
        public final JobType job;
        public int level;
        public final BlockPos origin;
        public final Rotation rotation;
        public long seed;

        public Built(BuildingType type, @Nullable JobType job, int level, BlockPos origin, Rotation rotation, long seed) {
            this.type = type;
            this.job = job;
            this.level = level;
            this.origin = origin;
            this.rotation = rotation;
            this.seed = seed;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("type", type.id);
            if (job != null) t.putString("job", job.id());
            t.putInt("level", level);
            t.putLong("origin", origin.asLong());
            t.putString("rot", rotation.name());
            t.putLong("seed", seed);
            return t;
        }

        @Nullable
        public static Built load(CompoundTag t) {
            BuildingType type = BuildingType.byId(t.getString("type"));
            if (type == null) return null;
            Rotation rot;
            try {
                rot = Rotation.valueOf(t.getString("rot"));
            } catch (IllegalArgumentException e) {
                rot = Rotation.NONE;
            }
            return new Built(type, t.contains("job") ? JobType.byName(t.getString("job")) : null, Math.max(1, t.getInt("level")),
                    BlockPos.of(t.getLong("origin")), rot, t.getLong("seed"));
        }
    }

    // ================================================================ requêtes des habitants

    /** Une requête d'habitant au tableau de l'hôtel de ville. */
    public static final class Request {
        public final int id;
        public final BuildingType type;
        @Nullable
        public final JobType job;
        public final int level;
        public final UUID requester;
        public final String requesterName;
        /** Clé du motif : homeless, birth, refuge_full, workshop, guards. */
        public final String reason;
        public final long day;
        @Nullable
        public final BlockPos upgradeOf;

        public Request(int id, BuildingType type, @Nullable JobType job, int level, UUID requester, String requesterName, String reason,
                       long day, @Nullable BlockPos upgradeOf) {
            this.id = id;
            this.type = type;
            this.job = job;
            this.level = level;
            this.requester = requester;
            this.requesterName = requesterName;
            this.reason = reason;
            this.day = day;
            this.upgradeOf = upgradeOf;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("id", id);
            t.putString("type", type.id);
            if (job != null) t.putString("job", job.id());
            t.putInt("level", level);
            t.putUUID("requester", requester);
            t.putString("name", requesterName);
            t.putString("reason", reason);
            t.putLong("day", day);
            if (upgradeOf != null) t.putLong("upgradeOf", upgradeOf.asLong());
            return t;
        }

        @Nullable
        public static Request load(CompoundTag t) {
            BuildingType type = BuildingType.byId(t.getString("type"));
            if (type == null || !t.hasUUID("requester")) return null;
            return new Request(t.getInt("id"), type, t.contains("job") ? JobType.byName(t.getString("job")) : null, t.getInt("level"),
                    t.getUUID("requester"), t.getString("name"), t.getString("reason"), t.getLong("day"),
                    t.contains("upgradeOf") ? BlockPos.of(t.getLong("upgradeOf")) : null);
        }
    }

    // ================================================================ rang, chef, prix

    /**
     * Rang de la ville. Colonie du joueur : village au départ, bourg quand il est baron (ou plus) avec un fief ; le
     * rang de cité reste réservé à la ville du roi. Ville de PNJ : cité s'il y vit un roi, bourg s'il y a un
     * seigneur (château, bourg de départ), village sinon.
     */
    public static Rank rank(ServerLevel level, ColonyData.Colony c) {
        if (!c.npcOwned) {
            Nobility.Title t = c.owner == null ? null : Nobility.titleOf(level, c.owner);
            return t != null && t.ordinal() >= Nobility.Title.BARON.ordinal() ? Rank.BOURG : Rank.VILLAGE;
        }
        boolean lord = c.lordNpc != null;
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.role() == NpcRole.KING) return Rank.CITE;
            if (r.role() == NpcRole.LORD) lord = true;
        }
        Site site = WorldPlan.get(level).byId(c.siteId);
        if (lord || (site != null && (site.kind == SiteKind.CHATEAU || site.kind == SiteKind.BOURG))) return Rank.BOURG;
        return Rank.VILLAGE;
    }

    /** Le chef d'une ville de PNJ qui commande : le roi, sinon le seigneur, sinon le maire (null : personne). */
    @Nullable
    public static NpcRecord chief(ServerLevel level, ColonyData.Colony c) {
        NpcRecord king = null, lord = null, mayor = null;
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            if (r.role() == NpcRole.KING) king = r;
            else if (r.role() == NpcRole.LORD) lord = r;
            else if (r.role() == NpcRole.CHEF) mayor = r;
        }
        if (king == null && lord == null && c.lordNpc != null) {
            NpcRecord l = NpcRegistry.get(level.getServer()).find(c.lordNpc);
            if (l != null && l.status() == NpcRecord.Status.VIVANT) lord = l;
        }
        return king != null ? king : lord != null ? lord : mayor;
    }

    public static ProjectOrder.Sponsor sponsorOf(NpcRecord chief) {
        return chief.role() == NpcRole.KING ? ProjectOrder.Sponsor.KING
                : chief.role() == NpcRole.CHEF ? ProjectOrder.Sponsor.MAYOR : ProjectOrder.Sponsor.LORD;
    }

    /** « le maire Pierre Lefort », « le roi … » : qui a payé. */
    public static Component payer(ProjectOrder o) {
        return Component.translatable("guild.colonie.payer." + (o.sponsor == null ? "mayor" : o.sponsor.id), o.sponsorName);
    }

    /** Graine du plan du prochain bâtiment de ce genre dans cette ville : l'aperçu du catalogue est ce qui sera bâti. */
    public static long seedFor(ColonyData.Colony c, BuildingType type, @Nullable JobType job) {
        int n = 0;
        for (Built b : c.built) if (b.type == type && b.job == job) n++;
        for (ProjectOrder o : c.guild) if (o.type == type && o.job == job) n++;
        return Objects.hash(c.hall.asLong(), type.id, job == null ? "" : job.id(), n);
    }

    /** Blocs posés par le plan (ce qui compte pour le prix et la durée). */
    public static int blockCount(Blueprint bp) {
        int n = 0;
        for (BlockState s : bp.blocks().values()) if (!s.isAir() && !ConstructionService.secondary(s) && !soil(s)) n++;
        if (bp.foundation) {
            for (int x = 0; x < bp.w; x++) for (int z = 0; z < bp.d; z++) if (bp.get(x, 0, z) == null) n++;
        }
        return n;
    }

    /** La terre d'un champ ou d'une cour, déjà là : presque rien à faire. */
    private static boolean soil(BlockState s) {
        return s.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK) || s.is(net.minecraft.world.level.block.Blocks.FARMLAND)
                || s.is(net.minecraft.world.level.block.Blocks.WATER);
    }

    /** Prix de la main-d'œuvre : une pièce par bloc (comme les réparations), ×1,5 au niveau 2, ×2 au niveau 3. */
    public static long cost(Blueprint bp, int level) {
        double f = level >= 3 ? 2.0 : level == 2 ? 1.5 : 1.0;
        if (bp.use == Blueprint.Use.FARMSTEAD) f *= 0.25; // une chaumière et des clôtures : la famille aide au chantier
        return Math.max(10, Math.round(blockCount(bp) * f));
    }

    /** Les matériaux du plan (objet représentatif → nombre). */
    public static Map<Item, Integer> materials(Blueprint bp, int level) {
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (BlockState s : bp.blocks().values()) {
            if (s.isAir() || ConstructionService.secondary(s)) continue;
            if (level < 3 && ConstructionService.optional(s)) continue; // décorations facultatives (obligatoires au niveau 3)
            Item it = ConstructionService.itemFor(s);
            if (it != null) m.merge(it, 1, Integer::sum);
        }
        if (bp.foundation) {
            Item f = ConstructionService.itemFor(bp.foundationBlock);
            int n = 0;
            for (int x = 0; x < bp.w; x++) for (int z = 0; z < bp.d; z++) if (bp.get(x, 0, z) == null) n++;
            if (f != null && n > 0) m.merge(f, n, Integer::sum);
        }
        return m;
    }

    /** Les bâtisseurs vivants de la ville. */
    public static int builders(ServerLevel level, ColonyData.Colony c) {
        int n = 0;
        for (NpcRecord r : WorkSite.members(level, c.hall)) if (r.job() == JobType.BUILDER && r.status() == NpcRecord.Status.VIVANT) n++;
        return n;
    }

    /** Vitesse du chantier : 1 pour un bâtisseur, +50 % par bâtisseur de plus. */
    public static double speed(int builders) {
        return 1.0 + HELPER_BONUS * Math.max(0, builders - 1);
    }

    /** Durée estimée en secondes de travail (environ un bloc par seconde et par chantier, accéléré par les aides). */
    public static int seconds(Blueprint bp, int builders) {
        return (int) Math.ceil(blockCount(bp) / speed(Math.max(1, builders)));
    }

    public static int active(ColonyData.Colony c) {
        int n = 0;
        for (ProjectOrder o : c.guild) if (o.status.active()) n++;
        return n;
    }

    @Nullable
    public static ProjectOrder byId(ColonyData.Colony c, int id) {
        for (ProjectOrder o : c.guild) if (o.id == id) return o;
        return null;
    }

    /**
     * Pour un niveau 2 ou 3 : le bâtiment à améliorer (un atelier de ce métier pour un atelier, sinon un bâtiment
     * de la Guilde de ce genre au niveau précédent), ou null.
     */
    @Nullable
    public static BlockPos upgradeTarget(ServerLevel level, ColonyData.Colony c, BuildingType type, @Nullable JobType job, int lvl) {
        if (lvl <= 1) return null;
        for (ProjectOrder o : c.guild) {
            if (o.status.active() && o.upgradeOf != null && o.type == type && o.job == job) return null; // déjà commandé
        }
        if (type == BuildingType.WORKSHOP || type == BuildingType.FORGE) {
            JobType j = type == BuildingType.FORGE ? JobType.SMITH : job;
            ColonyData data = ColonyData.get(level);
            for (BlockPos h : data.hutsOf(c.hall)) {
                ColonyData.Hut hut = data.hut(h);
                if (hut != null && hut.job == j && hut.level == lvl - 1) return h;
            }
            return null;
        }
        for (Built b : c.built) if (b.type == type && b.job == job && b.level == lvl - 1) return b.origin;
        return null;
    }

    @Nullable
    private static Built builtAt(ColonyData.Colony c, BlockPos origin) {
        for (Built b : c.built) if (b.origin.equals(origin)) return b;
        return null;
    }

    /** Le plan d'une commande, ou null. */
    @Nullable
    public static Blueprint blueprint(ServerLevel level, ColonyData.Colony c, ProjectOrder o) {
        return ConstructionService.blueprint(level, c, o.type, o.job, o.seed, o.level);
    }

    /**
     * Pourquoi on ne peut pas commander (clé de traduction), ou null si c'est possible. {@code treasuryCheck} : le
     * trésor doit pouvoir payer tout de suite.
     */
    @Nullable
    public static String refusal(ServerLevel level, ColonyData.Colony c, BuildingType type, @Nullable JobType job, int lvl, long cost) {
        Entry e = entry(type, job);
        if (e == null) return "guild.colonie.refuse.unknown";
        if (rank(level, c).ordinal() < e.rank.ordinal()) return "guild.colonie.refuse.rank";
        if (active(c) >= MAX_QUEUE) return "guild.colonie.refuse.queue";
        if (lvl > 1 && upgradeTarget(level, c, type, job, lvl) == null) return "guild.colonie.refuse.no_target";
        if (c.treasury < cost) return "guild.colonie.refuse.treasury";
        return null;
    }

    // ================================================================ commander, annuler

    /**
     * Passe une commande et la paie sur le trésor de la ville. Retourne la commande, ou null si elle est refusée
     * (rang, file pleine, trésor insuffisant…).
     */
    @Nullable
    public static ProjectOrder order(ServerLevel level, ColonyData.Colony c, BuildingType type, @Nullable JobType job, int lvl,
                                     ProjectOrder.Sponsor sponsor, @Nullable UUID sponsorId, String sponsorName, @Nullable UUID requester) {
        long seed;
        BlockPos target = upgradeTarget(level, c, type, job, lvl);
        Built old = target == null ? null : builtAt(c, target);
        seed = old != null ? old.seed : seedFor(c, type, job);
        Blueprint bp = ConstructionService.blueprint(level, c, type, job, seed, lvl);
        if (bp == null) return null;
        long cost = cost(bp, lvl);
        if (refusal(level, c, type, job, lvl, cost) != null) return null;
        ProjectOrder o = new ProjectOrder(c.nextGuildId++, type, job, lvl);
        o.seed = seed;
        o.sponsor = sponsor;
        o.sponsorId = sponsorId;
        o.sponsorName = sponsorName;
        o.cost = cost;
        o.requester = requester;
        o.day = NpcInteractions.today(level);
        o.upgradeOf = target;
        c.guild.add(o);
        // le paiement : pris sur le trésor, gardé sur la commande, versé au bâtisseur au fil du chantier
        c.treasury -= cost;
        o.escrow = cost;
        o.status = ProjectOrder.Status.PAYE;
        if (target != null) {
            // une amélioration se fait sur place : pas d'emplacement à choisir
            if (old != null) {
                o.pos = old.origin;
                o.rotation = old.rotation;
            } else {
                o.pos = target; // l'atelier
            }
        }
        ColonyData.get(level).markDirty();
        return o;
    }

    /** Annule une commande : ce qui reste du paiement revient au trésor ; un chantier commencé reste en l'état. */
    public static void cancel(ServerLevel level, ColonyData.Colony c, ProjectOrder o) {
        if (!o.status.active()) return;
        long refund = o.escrow;
        c.treasury += refund;
        fr.colonie.colony.Farms.cancelled(level, c, o);
        o.escrow = 0;
        o.status = ProjectOrder.Status.ANNULE;
        if (c.project != null && c.project.guildId == o.id) {
            SiteLife.packUp(level, c, c.project, null);
            c.project = null;
        }
        c.guild.remove(o);
        ColonyData.get(level).markDirty();
        PopulationService.tellLord(level.getServer(), c, Component.translatable("guild.colonie.cancelled", o.displayName(), refund)
                .withStyle(ChatFormatting.YELLOW));
    }

    /** La prochaine commande à bâtir : payée, placée, dans l'ordre de la file. */
    @Nullable
    public static ProjectOrder next(ColonyData.Colony c) {
        for (ProjectOrder o : c.guild) {
            if (o.status == ProjectOrder.Status.EN_CHANTIER) return o;
        }
        for (ProjectOrder o : c.guild) {
            if (o.status == ProjectOrder.Status.PAYE && o.pos != null) return o;
        }
        return null;
    }

    /** Le chantier d'une commande : même plan que l'aperçu, à l'emplacement choisi. */
    public static Project start(ServerLevel level, ColonyData.Colony c, ProjectOrder o) {
        Project p;
        if (isHutUpgrade(o)) {
            // amélioration d'atelier : comme avant (outillage posé dans l'atelier, voir BuildAction#upgrade)
            p = new Project(BuildingType.UPGRADE, o.type == BuildingType.FORGE ? JobType.SMITH : o.job, 0, o.upgradeOf, Rotation.NONE, o.upgradeOf);
        } else {
            p = new Project(o.type, o.job, o.seed, Objects.requireNonNull(o.pos), o.rotation, null);
        }
        p.level = o.level;
        p.guildId = o.id;
        o.status = ProjectOrder.Status.EN_CHANTIER;
        ColonyData.get(level).markDirty();
        return p;
    }

    /**
     * Le chantier avance : on note le % et on verse au bâtisseur la part de son salaire déjà gagnée
     * (le prix est payé au fil des blocs posés, le reste à la fin).
     */
    public static void progress(ServerLevel level, ColonyData.Colony c, ProjectOrder o, int pct, @Nullable ColonistEntity builder) {
        pct = Math.max(0, Math.min(100, pct));
        if (pct == o.progress) return;
        o.progress = pct;
        long earned = o.cost * pct / 100;
        long paid = o.cost - o.escrow;
        long due = Math.min(o.escrow, earned - paid);
        if (due > 0 && builder != null) {
            o.escrow -= due;
            builder.record().addCoins(due);
        }
        ColonyData.get(level).markDirty();
    }

    /** La commande est livrée : registre des bâtiments, solde du salaire, message de fin (qui a bâti, qui a payé). */
    public static void complete(ServerLevel level, ColonyData.Colony c, ProjectOrder o, @Nullable ColonistEntity builder) {
        progress(level, c, o, 100, builder);
        if (o.escrow > 0) {
            if (builder != null) builder.record().addCoins(o.escrow);
            else c.treasury += o.escrow; // personne à payer : l'argent reste à la ville
            o.escrow = 0;
        }
        o.status = ProjectOrder.Status.TERMINE;
        boolean hutUpgrade = isHutUpgrade(o);
        if (hutUpgrade) {
            // l'atelier lui-même est inscrit s'il a été bâti par la Guilde
            Built b = o.upgradeOf == null ? null : nearestBuilt(c, o.upgradeOf, o.type, o.job);
            if (b != null) b.level = o.level;
        } else if (o.pos != null) {
            Built b = builtAt(c, o.pos);
            if (b != null && b.type == o.type) {
                b.level = o.level;
            } else {
                c.built.add(new Built(o.type, o.job, o.level, o.pos, o.rotation, o.seed));
            }
        }
        c.guild.remove(o);
        fr.colonie.colony.Farms.built(level, c, o);
        ColonyData.get(level).markDirty();
        Component msg = Component.translatable("guild.colonie.done", o.displayName(), ColonyData.displayName(c),
                builder == null ? Component.translatable("guild.colonie.someone") : Component.literal(builder.record().fullName()),
                payer(o), o.cost).withStyle(ChatFormatting.GREEN);
        announce(level, c, msg);
    }

    /** Une amélioration d'atelier (outillage posé dans l'atelier existant) plutôt qu'un bâtiment rebâti. */
    static boolean isHutUpgrade(ProjectOrder o) {
        return (o.type == BuildingType.WORKSHOP || o.type == BuildingType.FORGE) && o.upgradeOf != null && o.level > 1;
    }

    /** L'atelier de la Guilde qui contient cette hutte (à 12 blocs près), ou null. */
    @Nullable
    private static Built nearestBuilt(ColonyData.Colony c, BlockPos hut, BuildingType type, @Nullable JobType job) {
        for (Built b : c.built) if (b.type == type && b.job == job && b.origin.distSqr(hut) < 12 * 12) return b;
        return null;
    }

    /** Un message pour la ville : au seigneur (colonie du joueur), aux joueurs présents (ville de PNJ). */
    public static void announce(ServerLevel level, ColonyData.Colony c, Component msg) {
        if (!c.npcOwned) {
            PopulationService.tellLord(level.getServer(), c, msg);
            return;
        }
        for (ServerPlayer p : level.players()) {
            if (ColonyData.inColony(c.hall, p.blockPosition())) p.sendSystemMessage(msg);
        }
    }

    // ================================================================ emplacement

    private record Sites(long tick, List<BoundingBox> boxes) {}

    private static final Map<ColonyData.Colony, Sites> SITES = new java.util.WeakHashMap<>();

    /**
     * Les chantiers (en cours ou déjà placés) des villes autour d'un endroit : emprise, palissade et fondations
     * comprises. Personne d'autre que le bâtisseur ne doit y couper ni y planter. Relu toutes les 5 secondes.
     */
    public static List<BoundingBox> sites(ServerLevel level, BlockPos near) {
        ColonyData data = ColonyData.get(level);
        long now = level.getGameTime();
        List<BoundingBox> out = new ArrayList<>();
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            int reach = ColonyData.radius(hall) + 64;
            if (c == null || Math.abs(hall.getX() - near.getX()) > reach || Math.abs(hall.getZ() - near.getZ()) > reach) continue;
            Sites s = SITES.get(c);
            if (s == null || now - s.tick >= 100 || now < s.tick) {
                s = new Sites(now, readSites(level, c));
                SITES.put(c, s);
            }
            out.addAll(s.boxes);
        }
        return out;
    }

    private static List<BoundingBox> readSites(ServerLevel level, ColonyData.Colony c) {
        List<BoundingBox> out = new ArrayList<>();
        Project p = c.project;
        if (p != null && p.hut != null) out.add(new BoundingBox(p.hut).inflatedBy(8));
        else if (p != null) {
            Blueprint bp = ConstructionService.blueprint(level, c, p);
            if (bp != null) out.add(siteBox(p.origin, p.rotation, bp));
        }
        for (ProjectOrder o : c.guild) {
            if (o.pos == null || !o.status.active() || o.upgradeOf != null) continue;
            Blueprint bp = blueprint(level, c, o);
            if (bp != null) out.add(siteBox(o.pos, o.rotation, bp));
        }
        return out;
    }

    private static BoundingBox siteBox(BlockPos origin, Rotation rot, Blueprint bp) {
        BoundingBox b = box(origin, rot, bp, 2);
        return new BoundingBox(b.minX(), b.minY() - 8, b.minZ(), b.maxX(), b.maxY() + 6, b.maxZ());
    }

    /** L'emprise d'un plan posé (avec une marge), pour qu'il ne chevauche rien. */
    static BoundingBox box(BlockPos origin, Rotation rot, Blueprint bp, int margin) {
        BlockPos a = origin.offset(Blueprint.rotate(new BlockPos(-margin, 0, -margin), rot));
        BlockPos b = origin.offset(Blueprint.rotate(new BlockPos(bp.w - 1 + margin, bp.h, bp.d - 1 + margin), rot));
        return BoundingBox.fromCorners(a, b);
    }

    /** L'emplacement chevauche-t-il une autre commande placée ou un bâtiment déjà livré ? */
    public static boolean overlapsPlanned(ServerLevel level, ColonyData.Colony c, Blueprint bp, BlockPos origin, Rotation rot, int ignoreId) {
        BoundingBox mine = box(origin, rot, bp, 1);
        for (ProjectOrder o : c.guild) {
            if (o.id == ignoreId || o.pos == null || !o.status.active() || o.upgradeOf != null) continue;
            Blueprint other = blueprint(level, c, o);
            if (other != null && box(o.pos, o.rotation, other, 1).intersects(mine)) return true;
        }
        for (Built b : c.built) {
            Blueprint other = ConstructionService.blueprint(level, c, b.type, b.job, b.seed, b.level);
            if (other != null && box(b.origin, b.rotation, other, 0).intersects(mine)) return true;
        }
        return false;
    }

    /**
     * Le joueur valide l'emplacement avec le parchemin : origine du plan et rotation. Vérifié ici (trop loin de
     * l'hôtel de ville, sur un bâtiment, terrain trop inégal) ; retourne la clé de l'erreur, ou null si c'est placé.
     */
    @Nullable
    public static String place(ServerLevel level, ColonyData.Colony c, ProjectOrder o, BlockPos origin, Rotation rot) {
        if (o.status != ProjectOrder.Status.PAYE || o.pos != null) return "guild.colonie.place.already";
        Blueprint bp = blueprint(level, c, o);
        if (bp == null) return "guild.colonie.place.invalid";
        Integer floor = ConstructionService.validateAt(level, c, bp, origin, rot);
        if (floor == null) return "guild.colonie.place.invalid";
        if (overlapsPlanned(level, c, bp, origin.atY(floor), rot, o.id)) return "guild.colonie.place.overlap";
        o.pos = origin.atY(floor);
        o.rotation = rot;
        ColonyData.get(level).markDirty();
        return null;
    }

    // ================================================================ besoins (requêtes et chefs PNJ)

    /** Un besoin de la ville, avec l'habitant qui le porte et sa priorité (plus haut = plus urgent). */
    public record Need(BuildingType type, @Nullable JobType job, int level, UUID requester, String requesterName, String reason,
                       @Nullable BlockPos upgradeOf, int priority) {}

    /**
     * Les besoins de la ville, avec les règles des requêtes : une famille sans maison → une maison ; le refuge
     * plein → un refuge ; un ouvrier plus doué que son atelier (atelier au plus haut niveau qu'il lui permet) → son
     * amélioration ; pas assez de gardes → une caserne.
     */
    public static List<Need> needs(ServerLevel level, ColonyData.Colony c) {
        List<Need> out = new ArrayList<>();
        List<NpcRecord> people = WorkSite.members(level, c.hall);
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        NpcRecord homeless = null;
        int guards = 0, adults = 0;
        for (NpcRecord r : people) {
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            boolean child = r.stage(now) == NpcRecord.LifeStage.ENFANT;
            if (!child) adults++;
            if (r.job() == JobType.GUARD) guards++;
            if (!child && r.home() == null && r.caravan() == 0 && r.clan() == 0 && homeless == null) homeless = r;
        }
        if (homeless != null) {
            out.add(new Need(BuildingType.HOUSE, null, 1, homeless.id(), homeless.fullName(), "homeless", null, 40));
        }
        // un jeune couple encore chez les parents, faute de maison libre : c'est ainsi que la ville s'agrandit
        NpcRecord young = homeless != null ? null : Households.waitingForHouse(level, c.hall);
        if (young != null) {
            out.add(new Need(BuildingType.HOUSE, null, 1, young.id(), young.fullName(), "homeless", null, 35));
        }
        // le refuge est plein (tous ses lits pris)
        Households.House refuge = Households.refuge(level, c.hall, c.hall);
        if (refuge != null && homeless != null) {
            boolean free = false;
            for (BlockPos b : refuge.beds()) if (level.getPoiManager().getFreeTickets(b) > 0) free = true;
            if (!free) out.add(new Need(BuildingType.REFUGE, null, 1, homeless.id(), homeless.fullName(), "refuge_full", null, 30));
        }
        // pas assez de gardes : une caserne (un garde pour huit habitants)
        int wanted = Math.max(1, adults / 8);
        int barracks = 0;
        for (Built b : c.built) if (b.type == BuildingType.BARRACKS) barracks++;
        if (guards < wanted && barracks == 0) {
            NpcRecord who = null;
            for (NpcRecord r : people) if (r.job() == JobType.GUARD && r.status() == NpcRecord.Status.VIVANT) who = r;
            if (who == null) for (NpcRecord r : people) if (r.role() == NpcRole.CHEF && r.status() == NpcRecord.Status.VIVANT) who = r;
            if (who == null && homeless != null) who = homeless;
            if (who == null && !people.isEmpty()) who = people.get(0);
            if (who != null) out.add(new Need(BuildingType.BARRACKS, null, 1, who.id(), who.fullName(), "guards", null, 20));
        }
        // un ouvrier plus doué que son atelier : l'améliorer (10 niveaux de métier par niveau d'atelier)
        ColonyData data = ColonyData.get(level);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (BlockPos h : data.hutsOf(c.hall)) {
            ColonyData.Hut hut = data.hut(h);
            if (hut == null || hut.worker == null || hut.level >= 3) continue;
            NpcRecord w = reg.find(hut.worker);
            if (w == null || w.status() != NpcRecord.Status.VIVANT || w.job() == null) continue;
            if (w.skills().level(w.job().skill()) < 10 * hut.level) continue;
            BuildingType t = hut.job == JobType.SMITH ? BuildingType.FORGE : BuildingType.WORKSHOP;
            JobType j = t == BuildingType.FORGE ? null : hut.job;
            if (entry(t, j) == null) continue;
            out.add(new Need(t, j, hut.level + 1, w.id(), w.fullName(), "workshop", h, 10));
        }
        out.sort((a, b) -> Integer.compare(b.priority, a.priority));
        return out;
    }

    /**
     * Une fois par jour, colonie du joueur : les habitants affichent leurs demandes au tableau des requêtes
     * (une par genre de bâtiment, oubliées au bout de 5 jours). Appelé par {@link fr.colonie.colony.ColonySimulation}.
     */
    public static void dailyRequests(ServerLevel level, ColonyData.Colony c) {
        if (c.npcOwned || !c.founded) return;
        long day = NpcInteractions.today(level);
        if (c.lastGuildDay == day) return;
        c.lastGuildDay = day;
        c.guildRequests.removeIf(r -> day - r.day >= REQUEST_DAYS || !stillAsks(level, r));
        for (Need n : needs(level, c)) addRequest(level, c, n, day);
        ColonyData.get(level).markDirty();
    }

    /** Le demandeur est toujours en vie (sinon sa requête tombe). */
    public static boolean stillAsks(ServerLevel level, Request r) {
        NpcRecord who = NpcRegistry.get(level.getServer()).find(r.requester);
        return who != null && who.status() == NpcRecord.Status.VIVANT;
    }

    private static void addRequest(ServerLevel level, ColonyData.Colony c, Need n, long day) {
        if (c.guildRequests.size() >= MAX_REQUESTS) return;
        for (Request r : c.guildRequests) if (r.type == n.type && r.job == n.job) return; // déjà demandé
        for (ProjectOrder o : c.guild) if (o.status.active() && o.type == n.type && o.job == n.job) return; // déjà commandé
        Entry e = entry(n.type, n.job);
        if (e == null || rank(level, c).ordinal() < e.rank.ordinal()) return; // la ville ne peut pas encore le commander
        Request r = new Request(c.nextGuildId++, n.type, n.job, n.level, n.requester, n.requesterName, n.reason, day, n.upgradeOf);
        c.guildRequests.add(r);
        fr.colonie.colony.HallMenu.ping(level, c);
    }

    /** Colonie du joueur : une famille voudrait un enfant et n'a pas de lit pour lui ; elle demande une maison. */
    public static void onCrowded(ServerLevel level, ColonyData.Colony c, NpcRecord mother) {
        if (c.npcOwned || !c.founded) return;
        addRequest(level, c, new Need(BuildingType.HOUSE, null, 1, mother.id(), mother.fullName(), "birth", null, 40),
                NpcInteractions.today(level));
        ColonyData.get(level).markDirty();
    }

    /** Le joueur accepte une requête : commande et paiement, et le demandeur lui fait davantage confiance (+5). */
    public static void accept(ServerPlayer sp, ColonyData.Colony c, int requestId) {
        ServerLevel level = sp.serverLevel();
        Request r = null;
        for (Request q : c.guildRequests) if (q.id == requestId) r = q;
        if (r == null) return;
        ProjectOrder o = order(level, c, r.type, r.job, r.level, ProjectOrder.Sponsor.PLAYER, sp.getUUID(), sp.getName().getString(), r.requester);
        if (o == null) {
            Blueprint bp = ConstructionService.blueprint(level, c, r.type, r.job, seedFor(c, r.type, r.job), r.level);
            String why = bp == null ? "guild.colonie.refuse.unknown" : refusal(level, c, r.type, r.job, r.level, cost(bp, r.level));
            sp.sendSystemMessage(Component.translatable(why == null ? "guild.colonie.refuse.unknown" : why).withStyle(ChatFormatting.RED));
            return;
        }
        c.guildRequests.remove(r);
        trust(level, r.requester, sp.getUUID(), TrustEvent.REQUETE_ACCEPTEE);
        sp.sendSystemMessage(Component.translatable("guild.colonie.request.accepted", r.requesterName, o.displayName(), o.cost)
                .withStyle(ChatFormatting.GREEN));
        afterPlayerOrder(sp, c, o);
    }

    /** Le joueur refuse : la requête est retirée, et le demandeur lui fait moins confiance (−3). */
    public static void refuse(ServerPlayer sp, ColonyData.Colony c, int requestId) {
        Request r = null;
        for (Request q : c.guildRequests) if (q.id == requestId) r = q;
        if (r == null) return;
        c.guildRequests.remove(r);
        trust(sp.serverLevel(), r.requester, sp.getUUID(), TrustEvent.REQUETE_REFUSEE);
        ColonyData.get(sp.serverLevel()).markDirty();
        sp.sendSystemMessage(Component.translatable("guild.colonie.request.refused", r.requesterName).withStyle(ChatFormatting.YELLOW));
    }

    static void trust(ServerLevel level, UUID npc, UUID player, TrustEvent event) {
        NpcRecord r = NpcRegistry.get(level.getServer()).find(npc);
        if (r == null) return;
        r.applyTrust(player, event, 1.0, NpcInteractions.today(level));
        NpcRegistry.get(level.getServer()).setDirty();
    }

    /** Après une commande du joueur : le parchemin de chantier pour choisir l'emplacement (sauf une amélioration). */
    public static void afterPlayerOrder(ServerPlayer sp, ColonyData.Colony c, ProjectOrder o) {
        if (o.pos != null) {
            sp.sendSystemMessage(Component.translatable("guild.colonie.ordered_upgrade", o.displayName(), o.cost).withStyle(ChatFormatting.GREEN));
            return;
        }
        ItemStack scroll = SiteScrollItem.create(c, o);
        if (!sp.getInventory().add(scroll)) sp.drop(scroll, false);
        sp.sendSystemMessage(Component.translatable("guild.colonie.ordered", o.displayName(), o.cost).withStyle(ChatFormatting.GREEN));
    }

    // ================================================================ chefs des villes de PNJ (étape 5)

    /**
     * Appelé par le maire ({@link fr.colonie.colony.TownLife}) : chaque mois (5 jours), le chef de la ville examine
     * ses besoins avec les mêmes règles que les requêtes, commande le plus urgent s'il en a les moyens, et choisit
     * seul l'emplacement (le terrain libre le plus plat, le plus près du centre). La file appartient à la ville : à la
     * mort d'un chef, son successeur la reprend.
     */
    public static void chiefReview(ServerLevel level, ColonyData.Colony c) {
        if (!c.npcOwned) return;
        NpcRecord chief = chief(level, c);
        if (chief == null) return;
        // un nouveau chef reprend les commandes de son prédécesseur
        for (ProjectOrder o : c.guild) {
            if (!o.status.active() || chief.id().equals(o.sponsorId)) continue;
            NpcRecord before = o.sponsorId == null ? null : NpcRegistry.get(level.getServer()).find(o.sponsorId);
            if (before != null && before.status() == NpcRecord.Status.VIVANT && (before.role() == NpcRole.KING || before.role() == NpcRole.LORD
                    || before.role() == NpcRole.CHEF)) continue;
            String old = o.sponsorName;
            o.sponsor = sponsorOf(chief);
            o.sponsorId = chief.id();
            o.sponsorName = chief.fullName();
            ColonyData.get(level).markDirty();
            announce(level, c, Component.translatable("guild.colonie.successor", chief.fullName(), old, o.displayName())
                    .withStyle(ChatFormatting.GOLD));
        }
        long day = NpcInteractions.today(level);
        int month = ColonieConfig.DAYS_PER_MONTH.get();
        if (c.lastChiefDay >= 0 && day - c.lastChiefDay < month) return;
        c.lastChiefDay = day;
        ColonyData.get(level).markDirty();
        if (active(c) >= MAX_QUEUE) return;
        for (Need n : needs(level, c)) {
            boolean dup = false;
            for (ProjectOrder o : c.guild) if (o.status.active() && o.type == n.type && o.job == n.job) dup = true;
            if (dup) continue;
            Entry e = entry(n.type, n.job);
            if (e == null || rank(level, c).ordinal() < e.rank.ordinal()) continue;
            // le plan et son emplacement d'abord : pas de place, pas de commande
            BlockPos target = upgradeTarget(level, c, n.type, n.job, n.level);
            if (n.level > 1 && target == null) continue;
            ConstructionService.Placed spot = null;
            if (target == null) {
                Blueprint bp = ConstructionService.blueprint(level, c, n.type, n.job, seedFor(c, n.type, n.job), n.level);
                if (bp == null || c.treasury < cost(bp, n.level)) continue;
                spot = ConstructionService.autoPlace(level, c, bp, -1);
                if (spot == null) continue;
            }
            ProjectOrder o = order(level, c, n.type, n.job, n.level, sponsorOf(chief), chief.id(), chief.fullName(), n.requester);
            if (o == null) continue;
            if (spot != null) {
                o.pos = spot.origin();
                o.rotation = spot.rotation();
            }
            Repairs.appointBuilder(level, c); // une ville sans bâtisseur en nomme un
            announce(level, c, Component.translatable("guild.colonie.chief_order", chief.fullName(), o.displayName(), o.cost,
                    Component.translatable("guild.colonie.reason." + n.reason)).withStyle(ChatFormatting.GOLD));
            return; // une commande par mois : le plus urgent
        }
    }

    // ================================================================ écrans (Table des plans, tableau des requêtes)

    /** Le contenu de la Table des plans (et du tableau des requêtes) envoyé au client. */
    public static CompoundTag screen(ServerPlayer sp, ColonyData.Colony c, String tab) {
        ServerLevel level = sp.serverLevel();
        CompoundTag t = new CompoundTag();
        t.putString("tab", tab);
        t.putLong("hall", c.hall.asLong());
        t.putString("town", ColonyData.displayName(c));
        t.putLong("treasury", c.treasury);
        Rank rank = rank(level, c);
        t.putInt("rank", rank.ordinal());
        boolean mine = c.isLord(sp.getUUID()) && !c.npcOwned;
        t.putBoolean("mine", mine);
        int builders = builders(level, c);
        t.putInt("builders", builders);
        t.putInt("queue", active(c));
        ListTag entries = new ListTag();
        for (Entry e : CATALOG) {
            CompoundTag et = new CompoundTag();
            et.putString("type", e.type.id);
            if (e.job != null) et.putString("job", e.job.id());
            et.putInt("rank", e.rank.ordinal());
            ListTag levels = new ListTag();
            for (int lvl = 1; lvl <= 3; lvl++) {
                CompoundTag lt = new CompoundTag();
                BlockPos target = upgradeTarget(level, c, e.type, e.job, lvl);
                Built old = target == null ? null : builtAt(c, target);
                long seed = old != null ? old.seed : seedFor(c, e.type, e.job);
                Blueprint bp = ConstructionService.blueprint(level, c, e.type, e.job, seed, lvl);
                if (bp == null) continue;
                long cost = cost(bp, lvl);
                lt.putInt("level", lvl);
                lt.putLong("cost", cost);
                lt.putInt("w", bp.w);
                lt.putInt("d", bp.d);
                lt.putInt("h", bp.h);
                lt.putInt("blocks", blockCount(bp));
                lt.putInt("seconds", seconds(bp, builders));
                ListTag mats = new ListTag();
                for (Map.Entry<Item, Integer> m : materials(bp, lvl).entrySet()) {
                    CompoundTag mt = new CompoundTag();
                    mt.putString("item", BuiltInRegistries.ITEM.getKey(m.getKey()).toString());
                    mt.putInt("n", m.getValue());
                    mats.add(mt);
                }
                lt.put("mats", mats);
                String why = mine ? refusal(level, c, e.type, e.job, lvl, cost) : "guild.colonie.refuse.not_yours";
                if (why != null) lt.putString("why", why);
                levels.add(lt);
            }
            et.put("levels", levels);
            entries.add(et);
        }
        t.put("entries", entries);
        ListTag orders = new ListTag();
        for (ProjectOrder o : c.guild) {
            CompoundTag ot = new CompoundTag();
            ot.putInt("id", o.id);
            ot.putString("type", o.type.id);
            if (o.job != null) ot.putString("job", o.job.id());
            ot.putInt("level", o.level);
            ot.putString("status", o.status.id);
            ot.putInt("progress", o.progress);
            ot.putString("sponsor", o.sponsor == null ? "mayor" : o.sponsor.id);
            ot.putString("sponsorName", o.sponsorName == null ? "" : o.sponsorName);
            ot.putLong("cost", o.cost);
            ot.putBoolean("placed", o.pos != null);
            ot.putBoolean("paused", o.paused);
            ot.putString("missing", o.missing);
            orders.add(ot);
        }
        t.put("orders", orders);
        ListTag reqs = new ListTag();
        for (Request r : c.guildRequests) {
            CompoundTag rt = new CompoundTag();
            rt.putInt("id", r.id);
            rt.putString("type", r.type.id);
            if (r.job != null) rt.putString("job", r.job.id());
            rt.putInt("level", r.level);
            rt.putString("name", r.requesterName);
            rt.putString("reason", r.reason);
            Blueprint bp = ConstructionService.blueprint(level, c, r.type, r.job, seedFor(c, r.type, r.job), r.level);
            long cost = bp == null ? 0 : cost(bp, r.level);
            rt.putLong("cost", cost);
            String why = !mine ? "guild.colonie.refuse.not_yours" : bp == null ? "guild.colonie.refuse.unknown"
                    : refusal(level, c, r.type, r.job, r.level, cost);
            if (why != null) rt.putString("why", why);
            reqs.add(rt);
        }
        t.put("requests", reqs);
        return t;
    }

    public static void open(ServerPlayer sp, ColonyData.Colony c, String tab) {
        fr.colonie.core.network.ColonieNetwork.toPlayer(sp, new fr.colonie.core.network.GuildScreenPayload(screen(sp, c, tab)));
    }

    /** Les boutons de l'écran : commander, annuler, accepter ou refuser une requête. */
    public static void handle(ServerPlayer sp, CompoundTag t) {
        ServerLevel level = sp.serverLevel();
        ColonyData.Colony c = ColonyData.get(level).colony(BlockPos.of(t.getLong("hall")));
        if (c == null || c.npcOwned || !c.isLord(sp.getUUID())) return;
        if (sp.blockPosition().distSqr(c.hall) > (double) (ColonyData.radius(c.hall) + 32) * (ColonyData.radius(c.hall) + 32)) return;
        String op = t.getString("op");
        switch (op) {
            case "order" -> {
                BuildingType type = BuildingType.byId(t.getString("type"));
                JobType job = t.contains("job") ? JobType.byName(t.getString("job")) : null;
                int lvl = t.getInt("level");
                if (type == null) return;
                ProjectOrder o = order(level, c, type, job, lvl, ProjectOrder.Sponsor.PLAYER, sp.getUUID(), sp.getName().getString(), null);
                if (o == null) {
                    sp.sendSystemMessage(Component.translatable("guild.colonie.refuse.generic").withStyle(ChatFormatting.RED));
                } else {
                    afterPlayerOrder(sp, c, o);
                }
            }
            case "cancel" -> {
                ProjectOrder o = byId(c, t.getInt("id"));
                if (o != null) cancel(level, c, o);
            }
            case "accept" -> accept(sp, c, t.getInt("id"));
            case "refuse" -> refuse(sp, c, t.getInt("id"));
            case "scroll" -> {
                // un parchemin perdu : en refaire un pour une commande payée pas encore placée
                ProjectOrder o = byId(c, t.getInt("id"));
                if (o != null && o.status == ProjectOrder.Status.PAYE && o.pos == null && !SiteScrollItem.holds(sp, o.id)) {
                    ItemStack s = SiteScrollItem.create(c, o);
                    if (!sp.getInventory().add(s)) sp.drop(s, false);
                }
            }
            default -> {
                return;
            }
        }
        open(sp, c, t.getString("tab").isEmpty() ? "plans" : t.getString("tab"));
    }

    /** Le plan d'une commande pour l'hologramme du parchemin (positions relatives et états de bloc). */
    @Nullable
    public static CompoundTag hologram(ServerLevel level, ColonyData.Colony c, ProjectOrder o) {
        Blueprint bp = blueprint(level, c, o);
        if (bp == null) return null;
        CompoundTag t = new CompoundTag();
        t.putInt("id", o.id);
        t.putLong("hall", c.hall.asLong());
        t.putInt("radius", ColonyData.radius(c.hall) - 2);
        t.putInt("w", bp.w);
        t.putInt("d", bp.d);
        t.putInt("h", bp.h);
        t.putBoolean("water", bp.use == Blueprint.Use.DOCK);
        List<Long> pos = new ArrayList<>();
        List<Integer> states = new ArrayList<>();
        for (Map.Entry<BlockPos, BlockState> e : bp.blocks().entrySet()) {
            if (e.getValue().isAir()) continue;
            pos.add(e.getKey().asLong());
            states.add(Block.getId(e.getValue()));
        }
        t.putLongArray("pos", pos.stream().mapToLong(Long::longValue).toArray());
        t.putIntArray("states", states.stream().mapToInt(Integer::intValue).toArray());
        // les emprises déjà prises (autres commandes placées, bâtiments livrés) : l'hologramme rougit dessus
        ListTag taken = new ListTag();
        for (ProjectOrder other : c.guild) {
            if (other.id == o.id || other.pos == null || !other.status.active()) continue;
            Blueprint ob = blueprint(level, c, other);
            if (ob != null) taken.add(boxTag(box(other.pos, other.rotation, ob, 1)));
        }
        for (Built b : c.built) {
            Blueprint ob = ConstructionService.blueprint(level, c, b.type, b.job, b.seed, b.level);
            if (ob != null) taken.add(boxTag(box(b.origin, b.rotation, ob, 0)));
        }
        t.put("taken", taken);
        return t;
    }

    private static net.minecraft.nbt.IntArrayTag boxTag(BoundingBox b) {
        return new net.minecraft.nbt.IntArrayTag(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
    }
}
