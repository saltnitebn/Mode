package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Nobility;
import fr.colonie.core.ColonieConfig;
import fr.colonie.player.PlayerData;
import fr.colonie.player.PlayerProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.TickEvent.ServerTickEvent;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Le monde « Colonie » : carte bornée (bordure), lieux planifiés à la création, construits quand un joueur
 * approche, nom du lieu affiché à l'entrée.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class ColonieWorld {
    private ColonieWorld() {}

    public static final ResourceKey<DimensionType> COLONIE_TYPE =
            ResourceKey.create(Registries.DIMENSION_TYPE, ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "colonie"));

    private static final Deque<SettlementJob> JOBS = new ArrayDeque<>();
    private static final Map<UUID, Integer> LAST_SITE = new HashMap<>();

    public static boolean isColonieWorld(ServerLevel level) {
        return level.dimensionTypeRegistration().is(COLONIE_TYPE);
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        JOBS.clear();
        LAST_SITE.clear();
        ServerLevel level = event.getServer().overworld();
        boolean colonie = isColonieWorld(level);
        // les lieux (et la carte limitée) existent aussi dans les mondes normaux (option)
        if (!colonie && !ColonieConfig.SITES_IN_NORMAL_WORLDS.get()) return;
        WorldPlan plan = WorldPlan.get(level);
        boolean earth = EarthPlanner.isEarth(level);
        int size = earth ? EarthMap.get().size : ColonieConfig.MAP_SIZE.get();
        // les schématiques des villes sont lues en arrière-plan (sinon une seconde de gel quand on approche)
        var blocks = level.holderLookup(Registries.BLOCK);
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            for (Templates.Piece p : Templates.all()) fr.colonie.build.Schematic.get(p.file(), blocks);
            if (earth) for (Templates.Piece p : Templates.countries()) fr.colonie.build.Schematic.get(p.file(), blocks);
        });
        if (!plan.planned()) {
            // la carte (limitée) est centrée sur une grande terre proche du point de départ, pas sur l'océan
            BlockPos origin = earth ? new BlockPos(EarthMap.get().centerX, 0, EarthMap.get().centerZ)
                    : SitePlanner.landCenter(level, colonie ? BlockPos.ZERO : level.getSharedSpawnPos(), size);
            WorldBorder border = level.getWorldBorder();
            border.setCenter(origin.getX(), origin.getZ());
            border.setSize(size);
            border.setWarningBlocks(16);
            List<Site> sites = plan(level, origin, size, true);
            for (Site s : sites) if (s.kind == SiteKind.BOURG) buildStartTown(level, s);
        }
        queueRoads(level);
    }

    /** À l'arrêt du serveur, le chantier commencé est terminé d'un coup (pas de lieu à moitié construit). */
    @SubscribeEvent
    public static void onStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        SettlementJob job = JOBS.peekFirst();
        ServerLevel level = event.getServer().overworld();
        if (job != null && job.started()) {
            job.run(level, Long.MAX_VALUE);
            siteBuilt(level, job, false); // les bouts de route seront refaits au prochain démarrage
        }
        JOBS.clear();
        ROADS.clear();
        laying = null;
    }

    // ================= routes =================

    private static final Deque<RoadJob> ROADS = new ArrayDeque<>();
    /** La route en train d'être posée, ou null. */
    @Nullable
    private static RoadJob laying;
    /** Une route est posée quand un joueur passe à moins de cette distance (au-delà de ce qu'il voit). */
    private static final double ROAD_DISTANCE = 320;

    /**
     * Les routes, quand aucun lieu n'est en chantier. Tous les tracés sont calculés d'abord, en arrière-plan ; la pose,
     * elle, attend qu'un joueur approche : poser d'un coup celles du monde entier faisait générer des milliers de chunks
     * au loin, et ramer tout le début de partie.
     */
    private static void roads(ServerLevel level, WorldPlan plan, long time) {
        for (RoadJob r : ROADS) {
            if (r.partial() || r.traced()) continue;
            if (!r.trace(level)) break; // un tracé à la fois : il suit volontiers les précédents
            if (r.impossible()) {
                ColonieMod.LOGGER.info("Route {} : pas de chemin par la terre, pas de route", r.id);
                ROADS.remove(r);
                plan.markRoadBuilt(r.id);
            }
            break;
        }
        if (laying == null && time % 20 == 0) laying = nextRoad(level);
        if (laying == null || !laying.run(level, System.nanoTime() + ColonieConfig.BUILD_BUDGET_MS.get() * 1_000_000L)) return;
        ROADS.remove(laying);
        if (laying.partial()) {
            plan.roadRepairs().remove(laying.key());
            plan.markDirty();
            ColonieMod.LOGGER.info("Bout de route refait : {}", laying.key());
        } else {
            plan.markRoadBuilt(laying.id);
            ColonieMod.LOGGER.info("Route tracée : {}", laying.id);
        }
        laying = null;
    }

    /** La prochaine route à poser : la première qui passe près d'un joueur (elle se raccorde à celles déjà posées). */
    @Nullable
    private static RoadJob nextRoad(ServerLevel level) {
        for (RoadJob r : ROADS) {
            if (!r.partial() && !r.traced()) continue;
            for (ServerPlayer p : level.players()) if (r.near(p.getX(), p.getZ(), ROAD_DISTANCE)) return r;
        }
        return null;
    }

    /**
     * Les routes à tracer : chaque ville est reliée au lieu déjà relié le plus proche (le bourg de départ au
     * début). On obtient un réseau en arbre, sans deux routes qui se suivent côte à côte.
     */
    static List<Site[]> roadLinks(WorldPlan plan) {
        Site bourg = null;
        List<Site> cities = new java.util.ArrayList<>();
        for (Site s : plan.sites()) {
            if (s.kind == SiteKind.BOURG) bourg = s;
            else if (s.kind == SiteKind.VILLE) cities.add(s);
        }
        List<Site[]> links = new java.util.ArrayList<>();
        if (bourg == null) return links;
        List<Site> linked = new java.util.ArrayList<>(List.of(bourg));
        while (!cities.isEmpty()) {
            Site bestFrom = null, bestTo = null;
            double best = Double.MAX_VALUE;
            for (Site c : cities) {
                for (Site l : linked) {
                    if (!sameLand(c, l)) continue;
                    double d = c.center.distSqr(l.center);
                    if (d < best) {
                        best = d;
                        bestFrom = l;
                        bestTo = c;
                    }
                }
            }
            if (bestTo == null) { // plus rien de ce côté de la mer : la capitale d'une autre terre commence son réseau
                linked.add(cities.remove(0));
                continue;
            }
            cities.remove(bestTo);
            linked.add(bestTo);
            links.add(new Site[]{bestFrom, bestTo});
        }
        return links;
    }

    /** Vrai si l'on va d'un lieu à l'autre à pied (dans « La Terre », les îles ont leurs propres routes). */
    static boolean sameLand(Site a, Site b) {
        if (a.country == null || b.country == null || a.country.equals(b.country)) return true;
        EarthMap.Country ca = EarthMap.byId(a.country), cb = EarthMap.byId(b.country);
        return ca == null || cb == null || ca.land().equals(cb.land());
    }

    private static void queueRoads(ServerLevel level) {
        ROADS.clear();
        laying = null;
        RoadJob.forgetTerrain();
        WorldPlan plan = WorldPlan.get(level);
        plan.upgradeRoads();
        for (String r : List.copyOf(plan.roadRepairs())) {
            RoadJob job = repair(level, plan, r);
            if (job != null) ROADS.add(job);
            else plan.roadRepairs().remove(r);
        }
        // les grandes routes d'abord, puis les embranchements (qui les suivent quand ils peuvent)
        for (Site[] link : RoadNetwork.links(plan)) {
            if (!plan.roadBuilt(RoadNetwork.id(link))) ROADS.add(roadJob(level, plan, link, null));
        }
    }

    private static RoadJob roadJob(ServerLevel level, WorldPlan plan, Site[] link, @Nullable RoadJob.Around around) {
        WorldBorder wb = level.getWorldBorder();
        int[] bounds = {(int) wb.getMinX() + 16, (int) wb.getMinZ() + 16, (int) wb.getMaxX() - 16, (int) wb.getMaxZ() - 16};
        List<int[]> towns = new java.util.ArrayList<>();
        for (Site s : plan.sites()) towns.add(RoadNetwork.footprint(s));
        // les routes contournent aussi les fermes hors les murs
        ColonyData colonies = ColonyData.get(level);
        for (BlockPos hall : colonies.townHalls()) for (fr.colonie.colony.Farm f : ColonyData.farms(hall)) towns.add(f.footprint(8));
        Site a = link[0], b = link[1];
        return new RoadJob(link, new RoadJob.Ends(RoadNetwork.inner(plan, a, b), RoadNetwork.end(plan, a, b), RoadNetwork.end(plan, b, a),
                RoadNetwork.inner(plan, b, a)), bounds, towns, around);
    }

    /** Le travail d'une réfection « route@lieu », ou null si l'un des deux n'existe plus. */
    @Nullable
    private static RoadJob repair(ServerLevel level, WorldPlan plan, String key) {
        int at = key.indexOf('@');
        Site site = plan.byId(Integer.parseInt(key.substring(at + 1)));
        if (site == null) return null;
        int[] f = RoadNetwork.footprint(site);
        // tout ce que le terrassement du lieu a pu recouvrir (la pente de raccord fait 36 blocs)
        int reach = Math.max(f[2] - f[0], f[3] - f[1]) / 2 + 48;
        for (Site[] link : RoadNetwork.links(plan)) {
            if (RoadNetwork.id(link).equals(key.substring(0, at))) return roadJob(level, plan, link, new RoadJob.Around(site.id, site.center.getX(), site.center.getZ(), reach));
        }
        return null;
    }

    /** Un lieu vient d'être bâti : son terrassement a coupé les routes qui y mènent, on en refait les bouts. */
    private static void siteBuilt(ServerLevel level, SettlementJob job, boolean now) {
        WorldPlan plan = WorldPlan.get(level);
        Site site = job.site();
        job.release(level);
        site.built = true;
        plan.markDirty();
        int[] f = RoadNetwork.footprint(site);
        int reach = Math.max(f[2] - f[0], f[3] - f[1]) / 2 + 48;
        for (String id : plan.roadPathIds()) {
            boolean near = false;
            for (BlockPos p : plan.roadPath(id)) near |= Math.hypot(p.getX() - site.center.getX(), p.getZ() - site.center.getZ()) < reach;
            String key = id + "@" + site.id;
            // pas encore posée : elle le sera d'un coup, sur le terrain du lieu
            if (!plan.roadBuilt(id) && (laying == null || !laying.id.equals(id))) continue;
            if (!near || !plan.roadRepairs().add(key) || !now) continue;
            RoadJob redo = repair(level, plan, key);
            if (redo == null) {
                plan.roadRepairs().remove(key);
                continue;
            }
            ROADS.addFirst(redo); // avant les autres, après la route en cours
        }
    }

    /** Le poteau indicateur de la place des lieux bâtis, une fois les grandes routes tracées. */
    private static void plazaPosts(ServerLevel level, WorldPlan plan) {
        for (Site[] l : roadLinks(plan)) if (plan.roadPath(RoadNetwork.id(l)) == null && !plan.roadBuilt(RoadNetwork.id(l))) return;
        for (Site s : plan.sites()) {
            if (!s.built || !s.kind.populated || s.hall == null || plan.plazaPosts().contains(s.id)) continue;
            // au bourg, à côté du point d'apparition ; ailleurs, près de l'hôtel de ville
            BlockPos near = s.kind == SiteKind.BOURG ? level.getSharedSpawnPos().below() : s.hall;
            if (!level.hasChunksAt(near.offset(-28, 0, -28), near.offset(28, 0, 28))) continue;
            SignPosts.onPlaza(level, plan, s, near);
            plan.plazaPosts().add(s.id);
            plan.markDirty();
            return;
        }
    }

    /** Direction (nord, sud, est, ouest) d'un lieu vers un autre. */
    static Direction axisToward(BlockPos a, BlockPos b) {
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        return Math.abs(dx) >= Math.abs(dz) ? (dx >= 0 ? Direction.EAST : Direction.WEST) : (dz >= 0 ? Direction.SOUTH : Direction.NORTH);
    }

    /** Portes du bourg : une du côté de chaque ville (les routes en partent). */
    static java.util.Set<Direction> bourgGates(WorldPlan plan, Site bourg) {
        java.util.Set<Direction> gates = java.util.EnumSet.noneOf(Direction.class);
        for (Site[] link : roadLinks(plan)) {
            if (link[0] == bourg) gates.add(axisToward(bourg.center, link[1].center));
            if (link[1] == bourg) gates.add(axisToward(bourg.center, link[0].center));
        }
        if (gates.isEmpty()) gates.add(Direction.SOUTH);
        return gates;
    }

    /**
     * Construit le bourg de départ tout de suite (à la création du monde, avant l'arrivée des joueurs) et place
     * le point d'apparition sur sa place.
     */
    private static void buildStartTown(ServerLevel level, Site site) {
        long t0 = System.currentTimeMillis();
        SettlementJob job = new SettlementJob(site);
        job.run(level, Long.MAX_VALUE);
        job.release(level);
        site.built = true;
        WorldPlan.get(level).markDirty();
        BlockPos spawn = job.spawnPoint(level);
        if (spawn != null) {
            level.setDefaultSpawnPos(spawn, 0f);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_SPAWN_RADIUS).set(0, level.getServer());
        }
        ColonieMod.LOGGER.info("Bourg de départ construit : {} en {} ms, apparition en {}", site.name,
                System.currentTimeMillis() - t0, spawn);
    }

    /** Établit le plan du monde autour de {@code origin} (création du monde, ou commande d'administration). */
    public static List<Site> plan(ServerLevel level, BlockPos origin, int size, boolean setSpawn) {
        List<Site> sites = SitePlanner.plan(level, origin, size, level.getSeed(), setSpawn);
        WorldPlan.get(level).setPlanned(sites);
        if (setSpawn) {
            // on commence près d'un village : le monde est habité dès le départ
            Site spawnVillage = null;
            for (Site s : sites) {
                if (s.kind == SiteKind.BOURG) {
                    spawnVillage = s;
                    break;
                }
                if (s.kind == SiteKind.VILLAGE && (spawnVillage == null || s.center.distSqr(origin) < spawnVillage.center.distSqr(origin))) {
                    spawnVillage = s;
                }
            }
            if (spawnVillage != null) {
                BlockPos c = spawnVillage.center;
                int x = c.getX() + spawnVillage.radius() + 14, z = c.getZ();
                int y = new Terrain(level).surface(x, z);
                level.setDefaultSpawnPos(new BlockPos(x, y, z), 0f);
            }
        }
        return sites;
    }

    /** Construit un lieu tout de suite (commande, tests). */
    public static void buildNow(Site site) {
        if (site.built || JOBS.stream().anyMatch(j -> j.site() == site)) return;
        JOBS.addLast(new SettlementJob(site));
    }

    public static int pendingJobs() {
        return JOBS.size();
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        WorldPlan plan = WorldPlan.get(level);
        if (!plan.planned()) return;
        long time = level.getGameTime();
        // chantier en cours : quelques millisecondes par tick
        SettlementJob job = JOBS.peekFirst();
        if (job != null && !job.started() && JOBS.size() > 1) { // le plus proche d'un joueur d'abord ; un chantier commencé se termine
            job = JOBS.stream().min(java.util.Comparator.comparingDouble(j -> level.players().stream()
                    .mapToDouble(p -> p.blockPosition().distSqr(j.site().center)).min().orElse(0))).get();
            JOBS.remove(job);
            JOBS.addFirst(job);
        }
        if (job == null && !ROADS.isEmpty()) {
            long t0 = System.nanoTime();
            roads(level, plan, time);
            fr.colonie.core.Perf.add("routes", System.nanoTime() - t0);
        }
        if (job != null) {
            long t0 = System.nanoTime();
            boolean done = job.run(level, t0 + ColonieConfig.BUILD_BUDGET_MS.get() * 1_000_000L);
            fr.colonie.core.Perf.add("chantier", System.nanoTime() - t0);
            if (done) {
                JOBS.pollFirst();
                siteBuilt(level, job, true);
                ColonieMod.LOGGER.info("Lieu construit : {} ({})", job.site().name, job.site().kind.id);
            }
        }
        if (time % 20 != 0) return;
        plazaPosts(level, plan);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level() != level) continue;
            BlockPos pos = p.blockPosition();
            // lieux à construire à l'approche
            for (Site s : plan.sites()) {
                if (s.built) continue;
                double dx = s.center.getX() - pos.getX(), dz = s.center.getZ() - pos.getZ();
                double r = s.radius() + ColonieConfig.BUILD_DISTANCE.get();
                if (dx * dx + dz * dz < r * r) buildNow(s);
            }
            // entrée dans un lieu : titre à l'écran
            Site here = plan.at(pos, 8);
            Integer last = LAST_SITE.get(p.getUUID());
            int id = here == null ? -1 : here.id;
            if (last == null || last != id) {
                LAST_SITE.put(p.getUUID(), id);
                if (here != null) enter(p, here);
            }
        }
    }

    private static void enter(ServerPlayer p, Site site) {
        PlayerProfile prof = PlayerData.get(p);
        boolean first = prof.discovered().add(site.id);
        if (first) prof.markDirty();
        MutableComponent sub = site.kind.displayName().copy();
        EarthMap.Country land = EarthMap.byId(site.country);
        if (land != null) sub.append(" – " + land.name());
        ServerLevel level = p.serverLevel();
        WorldPlan plan = WorldPlan.get(level);
        Site lord = plan.byId(site.suzerain);
        if (site.hall != null) {
            ColonyData.Colony c = ColonyData.get(level).colony(site.hall);
            if (c != null && c.suzerain != null) {
                Site ls = plan.byHall(c.suzerain);
                ColonyData.Colony lc = ColonyData.get(level).colony(c.suzerain);
                if (ls != null) sub.append(Component.translatable("site.colonie.domain_of", ls.name));
                else if (lc != null) sub.append(Component.translatable("site.colonie.domain_of", ColonyData.displayName(lc)));
            } else if (c != null && site.kind == SiteKind.CHATEAU && c.lordTitle > 0) {
                fr.colonie.npc.NpcRecord lr = c.lordNpc == null ? null : fr.colonie.npc.NpcRegistry.get(level.getServer()).find(c.lordNpc);
                sub.append(" – ").append(Nobility.Title.values()[c.lordTitle].displayName(lr != null && lr.female()));
            }
        } else if (lord != null) {
            sub.append(Component.translatable("site.colonie.domain_of", lord.name));
        }
        p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 50, 20));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(site.name).withStyle(ChatFormatting.GOLD)));
        p.connection.send(new ClientboundSetSubtitleTextPacket(sub.withStyle(ChatFormatting.GRAY)));
    }

    /** Le lieu le plus proche d'un genre donné, ou null. */
    @Nullable
    public static Site nearest(ServerLevel level, BlockPos from, @Nullable SiteKind kind, boolean undiscoveredOnly, @Nullable PlayerProfile prof) {
        Site best = null;
        double bestD = Double.MAX_VALUE;
        for (Site s : WorldPlan.get(level).sites()) {
            if (kind != null && s.kind != kind) continue;
            if (undiscoveredOnly && prof != null && prof.discovered().contains(s.id)) continue;
            double d = s.center.distSqr(from);
            if (d < bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }
}
