package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Blueprint;
import fr.colonie.build.Placer;
import fr.colonie.build.BuildTask;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.colony.Nobility;
import fr.colonie.colony.TownNames;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcNames;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRole;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Peuple un lieu tout juste construit : rôles (prévôt, seigneur, abbé, maîtres de guilde), artisans dans
 * leurs ateliers, familles dans les maisons, gardes, moines. Puis remplit le grenier et enregistre la colonie.
 */
final class Populator implements BuildTask {
    private final SettlementJob job;
    private final Site site;
    private final RandomSource random;

    Populator(SettlementJob job, Site site) {
        this.job = job;
        this.site = site;
        this.random = RandomSource.create(site.seed ^ 0xF00DL);
    }

    @Override
    public boolean step(ServerLevel level) {
        BlockPos hall = job.hall;
        if (hall == null) {
            ColonieMod.LOGGER.warn("Lieu {} sans hôtel de ville : pas d'habitants", site.name);
            finish(level, null);
            return true;
        }
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = data.colony(hall);
        if (c == null) {
            finish(level, null);
            return true;
        }
        int people = 0;
        for (Placer.Placed p : job.placed) {
            Blueprint bp = p.blueprint();
            List<Blueprint.Marker> beds = new ArrayList<>();
            int workers = 0;
            for (Blueprint.Marker m : bp.markers) {
                BlockPos at = p.world(m.pos());
                switch (m.kind()) {
                    case ROLE -> {
                        NpcRole role = NpcRole.byId(m.data());
                        ColonistEntity npc = spawn(level, hall, at, role == NpcRole.LORD ? random.nextInt(5) > 0 : null,
                                role == NpcRole.LORD ? lordFamily() : null, role, null);
                        if (npc != null) {
                            people++;
                            if (role == NpcRole.LORD) {
                                c.lordNpc = npc.getUUID();
                                c.lordTitle = Nobility.Title.BARON.ordinal() + random.nextInt(3);
                            }
                        }
                    }
                    case WORKER -> {
                        workers++;
                        JobType j = JobType.byName(m.data());
                        ColonistEntity w = spawn(level, hall, at, null, null, NpcRole.NONE, j);
                        if (w != null) {
                            people++;
                            if (site.kind == SiteKind.ABBAYE) w.record().setAttire(fr.colonie.npc.Appearance.ATTIRE_MONK);
                        }
                    }
                    case RESIDENT -> beds.add(m);
                }
            }
            switch (bp.use) {
                case HOUSE -> {
                    if (beds.isEmpty()) break;
                    BlockPos at = p.world(beds.get(0).pos());
                    String family = NpcNames.familyName(random);
                    if (beds.size() >= 2) {
                        ColonistEntity a = spawn(level, hall, at, false, family, NpcRole.NONE, null);
                        ColonistEntity b = spawn(level, hall, at, true, family, NpcRole.NONE, null);
                        if (a != null && b != null) {
                            a.record().addAffinity(b.getUUID(), 100);
                            b.record().addAffinity(a.getUUID(), 100);
                            people += 2;
                        }
                    } else if (spawn(level, hall, at, null, family, NpcRole.NONE, null) != null) people++;
                }
                case DORMITORY, BARRACKS -> {
                    JobType j = bp.use == Blueprint.Use.BARRACKS ? JobType.GUARD : (random.nextBoolean() ? JobType.FARMER : null);
                    for (int i = workers; i < beds.size(); i++) {
                        BlockPos at = p.world(beds.get(i).pos());
                        ColonistEntity w = spawn(level, hall, at, bp.use == Blueprint.Use.DORMITORY ? Boolean.FALSE : null, null, NpcRole.NONE, j);
                        if (w != null) {
                            people++;
                            if (bp.use == Blueprint.Use.DORMITORY) w.record().setAttire(fr.colonie.npc.Appearance.ATTIRE_MONK);
                        }
                    }
                }
                case CASTLE -> {
                    // l'épouse du seigneur et un garde de plus
                    if (!beds.isEmpty()) {
                        BlockPos at = p.world(beds.get(0).pos());
                        ColonistEntity spouse = spawn(level, hall, at, null, lordFamily(), NpcRole.NONE, null);
                        if (spouse != null) {
                            people++;
                            spouse.record().setAttire(fr.colonie.npc.Appearance.ATTIRE_NOBLE);
                        }
                    }
                    if (beds.size() > 3) {
                        BlockPos at = p.world(beds.get(3).pos());
                        if (spawn(level, hall, at, null, null, NpcRole.NONE, JobType.GUARD) != null) people++;
                    }
                }
                default -> {
                }
            }
        }
        // constructions importées (schématiques) : un foyer par paire de lits ; à défaut de lits, dans les rues
        for (fr.colonie.build.SchematicPlacer pl : job.schematicHomes) {
            boolean city = site.template != null;
            List<BlockPos> beds = new java.util.ArrayList<>(SettlementJob.beds(pl, city ? 48 : 4));
            int want = city ? 24 : 2;
            for (int tries = 0; beds.size() < want && tries < 400; tries++) {
                int x = pl.x0() + random.nextInt(Math.max(1, pl.x1() - pl.x0()));
                int z = pl.z0() + random.nextInt(Math.max(1, pl.z1() - pl.z0()));
                BlockPos col = pl.world(x, 0, z);
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, col.getX(), col.getZ());
                BlockPos at = new BlockPos(col.getX(), y, col.getZ());
                if (level.getFluidState(at.below()).isEmpty() && level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir()
                        && Math.abs(y - hall.getY()) < 20) beds.add(at);
            }
            JobType[] jobs = {JobType.FARMER, JobType.COOK, JobType.SMITH, JobType.LUMBERJACK, JobType.GUARD, JobType.MINER, null};
            String family = null;
            for (int i = 0; i < beds.size(); i++) {
                if (i % 2 == 0) family = NpcNames.familyName(random);
                JobType j = jobs[random.nextInt(jobs.length)];
                if (spawn(level, hall, beds.get(i), i % 2 == 1, family, NpcRole.NONE, j) != null) people++;
            }
        }
        if (site.template != null) {
            // grande ville : prévôt et maîtres des deux guildes autour de l'hôtel de ville
            NpcRole[] roles = {NpcRole.CHEF, NpcRole.MERCHANT_MASTER, NpcRole.ADVENTURER_MASTER};
            for (int i = 0; i < roles.length; i++) {
                BlockPos at = hall.relative(net.minecraft.core.Direction.from2DDataValue(i), 2);
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
                if (spawn(level, hall, new BlockPos(at.getX(), y, at.getZ()), null, null, roles[i], null) != null) people++;
            }
        }
        // provisions et trésor
        if (level.getBlockEntity(hall) instanceof TownHallBlockEntity be) {
            be.insert(new ItemStack(Items.BREAD, 32 + random.nextInt(32)));
            be.insert(new ItemStack(Items.WHEAT_SEEDS, 16));
            be.insert(new ItemStack(Items.COAL, 8 + random.nextInt(16)));
            be.insert(new ItemStack(Items.IRON_INGOT, 2 + random.nextInt(6)));
            be.insert(new ItemStack(Items.COOKED_BEEF, 16));
        }
        c.treasury = (site.kind == SiteKind.VILLE ? 600 : site.kind == SiteKind.CHATEAU ? 900 : 150) + random.nextInt(250);
        data.markDirty();
        ColonieMod.LOGGER.info("{} ({}) peuplé : {} habitants", site.name, site.kind.id, people);
        finish(level, hall);
        return true;
    }

    private String lordFamily() {
        return TownNames.de(TownNames.stripCastle(site.name));
    }

    @Nullable
    static ColonistEntity spawn(ServerLevel level, BlockPos hall, BlockPos at, @Nullable Boolean female, @Nullable String family,
                                NpcRole role, @Nullable JobType job) {
        ColonistEntity npc = Reg.COLONIST.get().create(level);
        if (npc == null) return null;
        npc.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
        npc.setTownHall(hall);
        level.addFreshEntity(npc);
        NpcRecord r = npc.record();
        if (female != null) r.setFemale(female, level.random);
        if (family != null) r.setFamilyName(family);
        r.setHall(hall);
        r.setRole(role);
        if (role != NpcRole.NONE) {
            r.setWorkplace(at.immutable());
            npc.addTag("colonie." + role.id);
        }
        if (job != null) npc.assignJob(job);
        npc.refreshName();
        return npc;
    }

    private void finish(ServerLevel level, @Nullable BlockPos hall) {
        WorldPlan plan = WorldPlan.get(level);
        site.built = true;
        site.hall = hall;
        ColonyData data = ColonyData.get(level);
        if (hall != null) {
            ColonyData.Colony c = data.colony(hall);
            Site lord = plan.byId(site.suzerain);
            if (c != null && lord != null && lord.hall != null) c.suzerain = lord.hall;
            if (site.kind == SiteKind.CHATEAU) {
                for (Site s : plan.sites()) {
                    if (s.suzerain != site.id || s.hall == null) continue;
                    ColonyData.Colony v = data.colony(s.hall);
                    if (v != null) v.suzerain = hall;
                }
            }
            data.markDirty();
        }
        plan.markDirty();
    }
}
