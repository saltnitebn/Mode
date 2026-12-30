package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Buildings;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Garrison;
import fr.colonie.colony.Ranks;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * La vie de la garde des villes : chaque garde formé reçoit un poste (une porte), une ronde (à deux : un chef
 * et son second) ou reste libre ; les recrues s'entraînent à la caserne. Une fois par jour, la caserne prend
 * une recrue si la garde n'est pas au complet (un sans-emploi de la ville, sinon un jeune venu de la campagne),
 * et chaque recrue gagne un jour de formation : au bout de {@link #TRAINING_DAYS}, elle devient garde.
 */
public final class GarrisonService {
    private GarrisonService() {}

    public static final int TRAINING_DAYS = 3;

    /** Toutes les 5 secondes. */
    public static void tick(ServerLevel level) {
        ColonyData data = ColonyData.get(level);
        long day = level.getDayTime() / 24000L;
        for (BlockPos hall : new ArrayList<>(data.townHalls())) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !level.isLoaded(hall)) continue;
            Site site = WorldPlan.get(level).byId(c.siteId);
            if (site != null && !site.built) continue; // la ville n'est pas encore peuplée
            if (c.garrison == null) {
                c.garrison = forTown(level, c);
                if (c.garrison == null) continue;
                data.markDirty();
                ColonieMod.LOGGER.info("Garde de {} : {} portes, {} gardes voulus", c.name, c.garrison.posts.size(), c.garrison.strength);
            }
            Garrison g = c.garrison;
            int r = Math.max(32, c.radius + 16);
            List<ColonistEntity> guards = new ArrayList<>(level.getEntitiesOfClass(ColonistEntity.class, new AABB(hall).inflate(r, 48, r),
                    e -> e.isAlive() && e.isGuard() && !e.isChild() && !e.ephemeral() && hall.equals(e.getTownHall())));
            // tous les gardes de la ville, même ceux qui sont loin : les postes ne changent pas quand le joueur bouge
            List<NpcRecord> roll = roll(level, hall);
            if (g.lastTrainingDay != day) {
                g.lastTrainingDay = day;
                for (NpcRecord rec : roll) {
                    if (rec.training() <= 0) continue;
                    rec.setTraining(rec.training() - 1);
                    if (rec.training() == 0) graduate(level, c, rec, guards);
                }
                data.markDirty();
            }
            // chaque matin, la caserne prend jusqu'à deux recrues : pour compléter la garde, et pour qu'il y ait
            // toujours des jeunes à l'entraînement (la relève), sans dépasser l'effectif de quatre de plus
            if (g.barracks != null && g.lastRecruitDay != day && level.isLoaded(g.barracks) && level.isDay()) {
                g.lastRecruitDay = day;
                for (int n = 0; n < 2; n++) {
                    long recruits = roll.stream().filter(rr -> rr.training() > 0).count();
                    boolean wanted = roll.size() < g.strength || (recruits < 2 && roll.size() < g.strength + 4);
                    if (!wanted) break;
                    ColonistEntity recruit = enlist(level, c, g, roll.size());
                    if (recruit == null) break;
                    roll.add(recruit.record());
                }
                data.markDirty();
            }
            // village ou ville sans caserne : le maire confie la lance à un habitant (au début, toute la garde d'un coup)
            if (g.barracks == null && c.npcOwned && g.lastRecruitDay != day && level.isDay()) {
                int allow = g.lastRecruitDay < 0 ? g.strength : 1;
                g.lastRecruitDay = day;
                for (int n = 0; n < allow && roll.size() < g.strength; n++) {
                    ColonistEntity recruit = appoint(level, c, g);
                    if (recruit == null) break;
                    roll.add(recruit.record());
                    guards.add(recruit);
                }
                data.markDirty();
            }
            for (ColonistEntity e : guards) gear(level, c, e);
            assign(g, roll, day);
        }
    }

    /** Gardes vivants de la colonie (même ceux qui sont loin), recrues comprises. */
    private static List<NpcRecord> roll(ServerLevel level, BlockPos hall) {
        List<NpcRecord> list = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && r.job() == JobType.GUARD && hall.equals(r.hall()) && r.caravan() == 0) list.add(r);
        }
        return list;
    }

    /**
     * Les gardes formés tiennent d'abord les portes, puis partent en rondes à deux ; les postes tournent chaque
     * jour. Les recrues vont aux mannequins.
     */
    static void assign(Garrison g, List<NpcRecord> roll, long day) {
        g.duties.clear();
        List<UUID> trained = new ArrayList<>(), recruits = new ArrayList<>();
        for (NpcRecord r : roll) (r.training() > 0 ? recruits : trained).add(r.id());
        trained.sort(null);
        recruits.sort(null);
        if (!trained.isEmpty()) java.util.Collections.rotate(trained, (int) (day % trained.size()));
        int i = 0;
        if (g.barracks == null && !g.posts.isEmpty() && trained.size() <= g.posts.size() && trained.size() >= 2) {
            // garde incomplète (un garde est mort, la relève n'est pas encore là) : une ronde contre les monstres,
            // des gardes aux portes, et l'un d'eux va et vient entre les deux portes restantes
            int n = trained.size();
            boolean patrol = !g.routes.isEmpty();
            int atGates = patrol ? n - 1 : n;
            int fixed = atGates >= g.posts.size() ? g.posts.size() : atGates - 1;
            for (int p = 0; p < fixed; p++, i++) g.duties.put(trained.get(i), new Garrison.Assignment(Garrison.Duty.GATE, p, 0, null));
            if (fixed < atGates && fixed + 1 < g.posts.size()) {
                g.duties.put(trained.get(i++), new Garrison.Assignment(Garrison.Duty.SHUTTLE, fixed, fixed + 1, null));
            } else if (fixed < atGates) {
                g.duties.put(trained.get(i++), new Garrison.Assignment(Garrison.Duty.GATE, fixed, 0, null));
            }
            if (patrol && i < n) g.duties.put(trained.get(i), new Garrison.Assignment(Garrison.Duty.PATROL, 0, 0, null));
            return;
        }
        for (int p = 0; p < g.posts.size() && i < trained.size(); p++, i++) {
            g.duties.put(trained.get(i), new Garrison.Assignment(Garrison.Duty.GATE, p, 0, null));
        }
        // chaque jour, deux gardes formés (à tour de rôle) retournent s'entraîner à la caserne
        int drill = Math.min(Math.min(2, g.dummies.size() - Math.min(recruits.size(), g.dummies.size())), Math.max(0, trained.size() - i));
        for (int k = 0; k < drill; k++, i++) {
            g.duties.put(trained.get(i), new Garrison.Assignment(Garrison.Duty.TRAIN, recruits.size() + k, 0, null));
        }
        // tous les autres gardes formés partent en ronde, deux par deux
        int groups = g.routes.isEmpty() ? 0 : Math.max(0, trained.size() - i) / 2;
        for (int k = 0; k < groups && i + 1 < trained.size(); k++, i += 2) {
            List<BlockPos> route = g.routes.get(k % g.routes.size());
            int nr = g.routes.size(), onRoute = (groups - k % nr + nr - 1) / nr; // patrouilles sur cette ronde
            int start = (k / nr) * route.size() / Math.max(1, onRoute); // réparties à égale distance le long de la ronde
            UUID lead = trained.get(i);
            g.duties.put(lead, new Garrison.Assignment(Garrison.Duty.PATROL, k % g.routes.size(), start, null));
            g.duties.put(trained.get(i + 1), new Garrison.Assignment(Garrison.Duty.FOLLOW, k, 0, lead));
        }
        // un garde de reste : il fait sa ronde seul
        if (i < trained.size() && !g.routes.isEmpty()) {
            g.duties.put(trained.get(i), new Garrison.Assignment(Garrison.Duty.PATROL, groups % g.routes.size(), 0, null));
        }
        for (int k = 0; k < recruits.size() && !g.dummies.isEmpty(); k++) {
            g.duties.put(recruits.get(k), new Garrison.Assignment(Garrison.Duty.TRAIN, k % g.dummies.size(), 0, null));
        }
    }

    /** L'affectation d'un garde, ou null (pas de garnison, ou garde libre). */
    @Nullable
    public static Garrison.Assignment duty(ColonistEntity npc) {
        ColonyData.Colony c = npc.colony();
        return c == null || c.garrison == null ? null : c.garrison.duty(npc.getUUID());
    }

    // ------------------------------------------------------------------ recrues

    @Nullable
    private static ColonistEntity enlist(ServerLevel level, ColonyData.Colony c, Garrison g, int count) {
        BlockPos at = g.barracks;
        // un sans-emploi de la ville, le plus proche de la caserne
        int r = Math.max(32, c.radius + 16);
        ColonistEntity recruit = level.getEntitiesOfClass(ColonistEntity.class, new AABB(c.hall).inflate(r, 48, r),
                        e -> e.isAlive() && !e.isChild() && !e.ephemeral() && c.hall.equals(e.getTownHall()) && e.record().job() == null
                                && e.record().role() == NpcRole.NONE && e.record().attire() == 0)
                .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(at.getX(), at.getY(), at.getZ()))).orElse(null);
        boolean fromTown = recruit != null;
        if (recruit == null) {
            // un jeune venu de la campagne se présente à la caserne, s'il y a un logement pour lui
            if (!fr.colonie.population.Households.vacancy(level, c.hall)
                    && fr.colonie.construction.ConstructionService.freeBeds(level, c) <= 0) return null;
            recruit = Populator.spawn(level, c.hall, at, null, null, NpcRole.NONE, null);
            if (recruit == null) return null;
        }
        recruit.assignJob(JobType.GUARD);
        recruit.record().setTraining(TRAINING_DAYS);
        recruit.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.WOODEN_SWORD));
        recruit.setDropChance(EquipmentSlot.MAINHAND, 0f);
        recruit.refreshName();
        tell(level, at, Component.translatable(fromTown ? "msg.colonie.guard_enlisted" : "msg.colonie.guard_arrived",
                recruit.getDisplayName(), c.name, TRAINING_DAYS));
        ColonieMod.LOGGER.info("Garde de {} : {} s'engage ({} gardes)", c.name, recruit.record().fullName(), count + 1);
        return recruit;
    }

    private static void graduate(ServerLevel level, ColonyData.Colony c, NpcRecord rec, List<ColonistEntity> near) {
        ColonistEntity e = near.stream().filter(n -> n.getUUID().equals(rec.id())).findFirst().orElse(null);
        if (e != null) equip(e);
        BlockPos at = e != null ? e.blockPosition() : c.garrison != null && c.garrison.barracks != null ? c.garrison.barracks : c.hall;
        tell(level, at, Component.translatable("msg.colonie.guard_graduated", rec.fullName(), c.name));
        ColonieMod.LOGGER.info("Garde de {} : {} a fini sa formation", c.name, rec.fullName());
    }

    /** Équipement selon le grade ; on annonce les promotions (sergent, capitaine). */
    private static void gear(ServerLevel level, ColonyData.Colony c, ColonistEntity e) {
        NpcRecord r = e.record();
        Ranks.Rank rank = Ranks.rank(r);
        String key = "colonie_rank";
        var tag = e.getPersistentData();
        int before = tag.contains(key) ? tag.getInt(key) : -1;
        boolean armed = rank == Ranks.Rank.RECRUIT || e.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET);
        if (before == rank.ordinal() && armed) return;
        Ranks.equipGuard(e, rank);
        tag.putInt(key, rank.ordinal());
        e.refreshName();
        if (before >= Ranks.Rank.GUARD.ordinal() && rank.ordinal() > before) {
            tell(level, e.blockPosition(), Component.translatable("msg.colonie.guard_promoted", r.fullName(),
                    Component.translatable("rank.colonie." + rank.id), c.name, Ranks.level(r)));
            ColonieMod.LOGGER.info("Garde de {} : {} devient {}", c.name, r.fullName(), rank.id);
        }
    }

    public static void equip(ColonistEntity e) {
        Ranks.equipGuard(e, Ranks.rank(e.record()));
    }

    private static void tell(ServerLevel level, BlockPos at, Component msg) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(at) < 96 * 96) p.sendSystemMessage(msg);
        }
    }

    // ------------------------------------------------------------------ villages et villes sans caserne

    /** Un habitant prend la lance : un sans-emploi, sinon quelqu'un du métier le plus nombreux, sinon un jeune de la campagne. */
    @Nullable
    private static ColonistEntity appoint(ServerLevel level, ColonyData.Colony c, Garrison g) {
        int r = Math.max(32, c.radius + 16);
        List<ColonistEntity> people = level.getEntitiesOfClass(ColonistEntity.class, new AABB(c.hall).inflate(r, 48, r),
                e -> e.isAlive() && !e.isChild() && !e.ephemeral() && c.hall.equals(e.getTownHall())
                        && e.record().role() == NpcRole.NONE && e.record().attire() == 0 && e.record().job() != JobType.GUARD);
        ColonistEntity pick = people.stream().filter(e -> e.record().job() == null).findFirst().orElse(null);
        if (pick == null) {
            java.util.Map<JobType, List<ColonistEntity>> byJob = new java.util.EnumMap<>(JobType.class);
            for (ColonistEntity e : people) {
                JobType j = e.record().job();
                if (j != null && j != JobType.BUILDER && fr.colonie.colony.Farm.of(e.record()) == null) byJob.computeIfAbsent(j, k -> new ArrayList<>()).add(e);
            }
            List<ColonistEntity> most = null;
            for (List<ColonistEntity> l : byJob.values()) if (l.size() >= 2 && (most == null || l.size() > most.size())) most = l;
            if (most != null) {
                pick = most.stream().max(Comparator.comparingInt(e -> e.record().skills().level(fr.colonie.skills.Skill.COMBAT))).orElse(null);
            }
        }
        boolean fromTown = pick != null;
        if (pick == null) {
            // un jeune de la campagne arrive par une des portes, sans être vu, s'il y a un logement pour lui
            if (!fr.colonie.population.Households.vacancy(level, c.hall)) return null;
            for (Garrison.Post post : g.posts) {
                if (!level.isLoaded(post.pos()) || !Wanderers.unseen(level, post.pos())) continue;
                pick = Populator.spawn(level, c.hall, post.pos(), null, null, NpcRole.NONE, null);
                break;
            }
            if (pick == null) return null;
        }
        pick.assignJob(JobType.GUARD);
        pick.record().setTraining(0);
        equip(pick);
        pick.refreshName();
        tell(level, pick.blockPosition(), Component.translatable(fromTown ? "msg.colonie.village_guard" : "msg.colonie.village_guard_arrived",
                pick.record().fullName(), c.name));
        ColonieMod.LOGGER.info("Garde de {} : {} prend la lance", c.name, pick.record().fullName());
        return pick;
    }

    /**
     * La garde d'un village ou d'une ville qui n'en a pas : un garde à chaque sortie (là où les chemins quittent
     * le lieu, quatre au plus), et une ronde tout autour pour chasser les monstres. Cinq gardes pour un village.
     */
    @Nullable
    static Garrison forTown(ServerLevel level, ColonyData.Colony c) {
        if (!c.npcOwned) return null;
        Site site = WorldPlan.get(level).byId(c.siteId);
        if (site == null) return null;
        boolean city = site.kind == SiteKind.VILLE;
        if (!city && site.kind != SiteKind.VILLAGE && site.kind != SiteKind.PORT && site.kind != SiteKind.MINE) return null;
        int ring = fr.colonie.colony.TownLife.extent(level, c) + 3;
        BlockPos h = c.hall;
        for (int k = 0; k < 4; k++) { // tout le tour doit être chargé
            double a = Math.PI / 2 * k;
            if (!level.isLoaded(h.offset((int) (Math.cos(a) * ring), 0, (int) (Math.sin(a) * ring)))) return null;
        }
        // les chemins qui sortent du lieu
        int steps = 120;
        boolean[] road = new boolean[steps];
        for (int k = 0; k < steps; k++) {
            double a = Math.PI * 2 * k / steps;
            for (int d = ring - 4; d <= ring + 4 && !road[k]; d += 2) {
                BlockPos p = stand(level, h.offset((int) Math.round(Math.cos(a) * d), 0, (int) Math.round(Math.sin(a) * d)));
                var below = level.getBlockState(p.below());
                road[k] = Math.abs(p.getY() - h.getY()) < 16 && (below.is(net.minecraft.world.level.block.Blocks.DIRT_PATH)
                        || below.is(net.minecraft.world.level.block.Blocks.GRAVEL) || below.is(net.minecraft.world.level.block.Blocks.COBBLESTONE));
            }
        }
        List<double[]> exits = new ArrayList<>(); // {angle, largeur}
        for (int k = 0; k < steps; k++) {
            if (!road[k] || road[(k + steps - 1) % steps] && k != 0) continue;
            int len = 0;
            while (len < steps && road[(k + len) % steps]) len++;
            if (len >= steps) break;
            exits.add(new double[]{Math.PI * 2 * (k + (len - 1) / 2.0) / steps, len});
        }
        exits.sort((x, y) -> Double.compare(y[1], x[1]));
        List<Double> gates = new ArrayList<>();
        for (double[] e : exits) {
            boolean far = gates.stream().allMatch(a -> Math.abs(Math.atan2(Math.sin(a - e[0]), Math.cos(a - e[0]))) > Math.PI / 3.5);
            if (far && gates.size() < 4) gates.add(e[0]);
        }
        // pas assez de chemins : on garde aussi les côtés ouverts (nord, sud, est, ouest)
        for (int k = 0; k < 4 && gates.size() < 2; k++) {
            double a = Math.PI / 2 * k;
            if (gates.stream().allMatch(b -> Math.abs(Math.atan2(Math.sin(b - a), Math.cos(b - a))) > Math.PI / 3.5)) gates.add(a);
        }
        Garrison g = new Garrison();
        for (double a : gates) {
            BlockPos p = stand(level, h.offset((int) Math.round(Math.cos(a) * ring), 0, (int) Math.round(Math.sin(a) * ring)));
            // regard vers la campagne : (dx, dz) = (cos a, sin a), yaw = atan2(-dx, dz)
            float yaw = (float) Math.toDegrees(Math.atan2(-Math.cos(a), Math.sin(a)));
            g.posts.add(new Garrison.Post(p, yaw));
        }
        List<BlockPos> round = new ArrayList<>();
        for (int k = 0; k < 12; k++) {
            double a = Math.PI * 2 * k / 12;
            BlockPos p = stand(level, h.offset((int) Math.round(Math.cos(a) * ring), 0, (int) Math.round(Math.sin(a) * ring)));
            if (Math.abs(p.getY() - h.getY()) < 16 && level.getFluidState(p.below()).isEmpty()) round.add(p);
        }
        if (round.size() >= 3) g.routes.add(round);
        g.strength = city ? g.posts.size() + 3 : Math.max(5, g.posts.size() + 1);
        return g;
    }

    // ------------------------------------------------------------------ garnisons des lieux

    /**
     * Ville du pape (ville ronde agrandie) : deux gardes de chaque côté de chacune des quatre portes, dehors ;
     * une ronde le long des remparts, une autour du parvis ; la caserne au sud de l'avenue de l'est.
     * {@code origin} : coin de la schématique posée ; {@code g} : hauteur du sol de la ville.
     */
    static Garrison ringCity(ServerLevel level, BlockPos center, BlockPos barracksOrigin) {
        Garrison g = new Garrison();
        int out = 123; // devant les portes, hors les murs
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int side : new int[]{-3, 3}) {
                BlockPos p = center.relative(d, out).relative(d.getClockWise(), side);
                g.posts.add(new Garrison.Post(stand(level, p), d.toYRot()));
            }
        }
        List<BlockPos> walls = new ArrayList<>();
        for (int k = 0; k < 24; k++) {
            double a = Math.PI * 2 * k / 24;
            walls.add(stand(level, center.offset((int) Math.round(Math.cos(a) * 111), 0, (int) Math.round(Math.sin(a) * 111))));
        }
        g.routes.add(walls);
        List<BlockPos> plaza = new ArrayList<>();
        // autour de la cathédrale (décalée de 25 au sud), puis par la place du marché
        int hx = 37, north = -33, south = 83;
        int[][] pts = {{0, -79}, {24, -79}, {24, north}, {hx, north}, {hx, south}, {0, south}, {-hx, south}, {-hx, north}, {-24, north}, {-24, -79}};
        for (int[] q : pts) plaza.add(stand(level, center.offset(q[0], 0, q[1])));
        g.routes.add(plaza);
        addBarracks(g, barracksOrigin);
        g.strength = g.posts.size() + 2 * 3 + 2;
        return g;
    }

    /** Bourg de départ : un garde de chaque côté de chaque porte ; une ronde le long des murs (pas de caserne). */
    static Garrison bourg(ServerLevel level, BlockPos center, int half, java.util.Set<Direction> gates) {
        Garrison g = new Garrison();
        for (Direction d : gates) {
            for (int side : new int[]{-3, 3}) {
                BlockPos p = center.relative(d, half + 4).relative(d.getClockWise(), side);
                g.posts.add(new Garrison.Post(stand(level, p), d.toYRot()));
            }
        }
        List<BlockPos> ring = new ArrayList<>();
        int r = half - 4;
        int[][] pts = {{-r, -r}, {0, -r}, {r, -r}, {r, 0}, {r, r}, {0, r}, {-r, r}, {-r, 0}};
        for (int[] q : pts) ring.add(stand(level, center.offset(q[0], 0, q[1])));
        g.routes.add(ring);
        g.strength = g.posts.size() + 2;
        return g;
    }

    /** La caserne posée sans rotation en {@code o} (son plancher) : cour, mannequins et places des recrues. */
    static void addBarracks(Garrison g, BlockPos o) {
        g.barracks = o.offset(Buildings.CASERNE_W / 2, 1, 3);
        for (int x : Buildings.CASERNE_DUMMIES) {
            g.dummies.add(new Garrison.Post(o.offset(x, 1, Buildings.CASERNE_DRILL_Z), Direction.NORTH.toYRot()));
        }
    }

    /** Case où se tenir au-dessus du sol, à la verticale de {@code p}. */
    private static BlockPos stand(ServerLevel level, BlockPos p) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ());
        return new BlockPos(p.getX(), y, p.getZ());
    }
}
