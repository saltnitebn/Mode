package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Buildings;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Garrison;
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
            if (c == null || c.garrison == null || !level.isLoaded(hall)) continue;
            Garrison g = c.garrison;
            int r = Math.max(32, c.radius + 16);
            List<ColonistEntity> guards = level.getEntitiesOfClass(ColonistEntity.class, new AABB(hall).inflate(r, 48, r),
                    e -> e.isAlive() && e.isGuard() && !e.isChild() && hall.equals(e.getTownHall()));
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
            for (ColonistEntity e : guards) {
                // garde de la ville formé : en armes
                if (e.record().training() <= 0 && !e.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)) equip(e);
            }
            assign(g, roll, day);
        }
    }

    /** Gardes vivants de la colonie (même ceux qui sont loin), recrues comprises. */
    private static List<NpcRecord> roll(ServerLevel level, BlockPos hall) {
        List<NpcRecord> list = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && r.job() == JobType.GUARD && hall.equals(r.hall())) list.add(r);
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
        for (int p = 0; p < g.posts.size() && i < trained.size(); p++, i++) {
            g.duties.put(trained.get(i), new Garrison.Assignment(Garrison.Duty.GATE, p, 0, null));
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
                        e -> e.isAlive() && !e.isChild() && c.hall.equals(e.getTownHall()) && e.record().job() == null
                                && e.record().role() == NpcRole.NONE && e.record().attire() == 0)
                .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(at.getX(), at.getY(), at.getZ()))).orElse(null);
        boolean fromTown = recruit != null;
        if (recruit == null) {
            // un jeune venu de la campagne se présente à la caserne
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

    /** L'équipement d'un garde formé : épée de fer, casque et cotte de mailles. */
    public static void equip(ColonistEntity e) {
        e.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        e.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        e.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.CHAINMAIL_CHESTPLATE));
        for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST}) e.setDropChance(s, 0f);
    }

    private static void tell(ServerLevel level, BlockPos at, Component msg) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(at) < 96 * 96) p.sendSystemMessage(msg);
        }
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
        int hx = 37, hz = 58;
        int[][] pts = {{0, -hz}, {hx, -hz}, {hx, 0}, {hx, hz}, {0, hz}, {-hx, hz}, {-hx, 0}, {-hx, -hz}};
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
