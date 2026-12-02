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
        int size = ColonieConfig.MAP_SIZE.get();
        // les schématiques des villes sont lues en arrière-plan (sinon une seconde de gel quand on approche)
        var blocks = level.holderLookup(Registries.BLOCK);
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            for (Templates.Piece p : Templates.CITIES) fr.colonie.build.Schematic.get(p.file(), blocks);
        });
        if (!plan.planned()) {
            // la carte (limitée) est centrée sur une grande terre proche du point de départ, pas sur l'océan
            BlockPos origin = SitePlanner.landCenter(level, colonie ? BlockPos.ZERO : level.getSharedSpawnPos(), size);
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
            job.release(level);
            job.site().built = true;
            WorldPlan.get(level).markDirty();
        }
        JOBS.clear();
        ROADS.clear();
    }

    // ================= routes =================

    private static final Deque<RoadJob> ROADS = new ArrayDeque<>();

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
                    double d = c.center.distSqr(l.center);
                    if (d < best) {
                        best = d;
                        bestFrom = l;
                        bestTo = c;
                    }
                }
            }
            cities.remove(bestTo);
            linked.add(bestTo);
            links.add(new Site[]{bestFrom, bestTo});
        }
        return links;
    }

    private static void queueRoads(ServerLevel level) {
        ROADS.clear();
        WorldPlan plan = WorldPlan.get(level);
        WorldBorder wb = level.getWorldBorder();
        List<int[]> towns = new java.util.ArrayList<>();
        for (Site s : plan.sites()) {
            if (s.kind != SiteKind.BOURG && s.kind != SiteKind.VILLE) continue;
            Templates.Piece piece = s.kind == SiteKind.VILLE ? Templates.city(s.template) : null;
            int hx = piece == null ? s.radius() + 6 : piece.width() / 2 + 4, hz = piece == null ? s.radius() + 6 : piece.length() / 2 + 4;
            towns.add(new int[]{s.center.getX() - hx, s.center.getZ() - hz, s.center.getX() + hx, s.center.getZ() + hz});
        }
        for (Site[] link : roadLinks(plan)) {
            Site from = link[0], to = link[1];
            String id = from.id + "-" + to.id;
            if (plan.roadBuilt(id)) continue;
            ROADS.add(new RoadJob(id, level, roadEnd(plan, from, to), roadEnd(plan, to, from), from.seed ^ to.seed,
                    (int) wb.getMinX() + 16, (int) wb.getMinZ() + 16, (int) wb.getMaxX() - 16, (int) wb.getMaxZ() - 16, towns));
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

    /** Où la route touche un lieu : la porte du bourg, le bord (ou la porte) d'une ville. */
    private static BlockPos roadEnd(WorldPlan plan, Site site, Site other) {
        if (site.kind == SiteKind.BOURG) {
            return site.center.relative(axisToward(site.center, other.center), site.radius() + 4 + 14);
        }
        Direction d = axisToward(site.center, other.center);
        Templates.Piece piece = Templates.city(site.template);
        int half = piece == null ? site.radius() : (d.getAxis() == Direction.Axis.X ? piece.width() : piece.length()) / 2;
        return site.center.relative(d, half + 2);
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
        JOBS.addFirst(new SettlementJob(site));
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
        if (job == null && !ROADS.isEmpty()) {
            // routes : seulement quand aucun lieu n'est en chantier
            RoadJob road = ROADS.peekFirst();
            if (road.run(level, System.nanoTime() + ColonieConfig.BUILD_BUDGET_MS.get() * 1_000_000L)) {
                ROADS.pollFirst();
                plan.markRoadBuilt(road.id);
                ColonieMod.LOGGER.info("Route tracée : {}", road.id);
            }
        }
        if (job != null) {
            long deadline = System.nanoTime() + ColonieConfig.BUILD_BUDGET_MS.get() * 1_000_000L;
            if (job.run(level, deadline)) {
                JOBS.pollFirst();
                job.release(level);
                job.site().built = true;
                plan.markDirty();
                ColonieMod.LOGGER.info("Lieu construit : {} ({})", job.site().name, job.site().kind.id);
            }
        }
        if (time % 20 != 0) return;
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
        if (first) {
            p.sendSystemMessage(Component.translatable("msg.colonie.site_discovered", site.name, site.kind.displayName())
                    .withStyle(ChatFormatting.YELLOW));
        }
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
