package fr.colonie.population;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.core.ColonieConfig;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.time.ColonieCalendar;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Population d'une colonie : logements (lits), couples par affinité, grossesses et naissances,
 * enterrements, et arrivées spontanées (rares, selon l'attrait de la colonie).
 */
public final class PopulationService {
    private PopulationService() {}

    private static final int MINUTES_PER_DAY = 20;

    // ================= logement =================

    /**
     * Le lit du colon s'il existe encore (null : il n'en a pas). L'attribution des logements, une famille par
     * maison et le refuge pour les autres, est faite par {@link Households#settle} chaque minute ; ici on vérifie
     * seulement que le lit est toujours là, et on case tout de suite un colon qui n'a encore rien.
     */
    @Nullable
    public static BlockPos ensureHome(ColonistEntity npc) {
        if (!(npc.level() instanceof ServerLevel sl) || npc.getTownHall() == null) return null;
        NpcRecord r = npc.record();
        BlockPos home = r.home();
        if (home != null) {
            if (!sl.isLoaded(home)) return home;
            BlockState st = sl.getBlockState(home);
            if (st.getBlock() instanceof BedBlock && st.getValue(BedBlock.PART) == BedPart.HEAD) return home;
            freeBed(sl, home);
            Households.forget(home);
            r.setHome(null);
        }
        if (r.house() == null && (npc.tickCount + npc.getId()) % 200 == 0) Households.settle(sl, npc.getTownHall(), npc);
        return r.home();
    }

    static boolean inManor(ServerLevel level, BlockPos hall, BlockPos p) {
        ColonyData.Colony c = ColonyData.get(level).colony(hall);
        if (c == null) return false;
        for (var b : c.manors) if (b.isInside(p)) return true;
        return false;
    }

    /** Rend un lit libre. Un lit cassé n'est plus enregistré, et le jeu s'arrêtait net (« POI never registered »). */
    static void freeBed(ServerLevel level, BlockPos bed) {
        if (level.getPoiManager().exists(bed, t -> true)) level.getPoiManager().release(bed);
    }

    /** Libère le lit d'un colon qui meurt ou s'en va. */
    public static void releaseHome(ServerLevel level, NpcRecord r) {
        if (r.home() != null) {
            freeBed(level, r.home());
            r.setHome(null);
        }
        r.setHouse(null);
    }

    // ================= mort et enterrement =================

    /**
     * Le colon est mort : il est enterré au cimetière de sa colonie (une tombe en rangées autour de la croix),
     * son lit est libéré, son conjoint devient veuf, le seigneur est prévenu.
     */
    public static void onDeath(ServerLevel level, NpcRecord r, String causeKey) {
        MinecraftServer server = level.getServer();
        long now = ColonieCalendar.get(server).totalTicks();
        r.setStatus(NpcRecord.Status.MORT, now);
        r.setCauseOfDeath(causeKey);
        Inheritance.settle(level, r); // avant d'effacer le conjoint : la bourse et les affaires vont aux héritiers
        Apprenticeship.onDeath(level, r); // l'atelier, son coffre et son stock vont au compagnon ou à un enfant
        releaseHome(level, r);
        if (r.partner() != null) {
            NpcRecord p = NpcRegistry.get(server).find(r.partner());
            if (p != null) p.setPartner(null);
            r.setPartner(null);
        }
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = data.colony(r.hall());
        if (c == null) return;
        BlockPos grave = c.cemetery != null && level.isLoaded(c.cemetery) ? graveSpot(level, c.cemetery) : null;
        // la pierre tombale est taillée dans une vraie pierre : chez l'artisan d'abord, sinon au grenier
        String carver = grave == null ? null : takeStone(level, c);
        if (carver == null) grave = null;
        if (grave != null) {
            Direction facing = Direction.NORTH;
            level.setBlockAndUpdate(grave, Reg.GRAVE.get().defaultBlockState().setValue(GraveBlock.FACING, facing));
            if (level.getBlockEntity(grave) instanceof GraveBlockEntity g) {
                g.engrave(r.fullName(), r.years(now), r.job() == null ? "" : "job.colonie." + r.job().id(), causeKey,
                        now / ColonieCalendar.TICKS_PER_DAY, r.female());
            }
            r.setBuried(true);
        } else {
            c.unburied++;
            data.markDirty();
        }
        Component msg = Component.translatable(grave != null ? "msg.colonie.death_buried" : "msg.colonie.death_unburied",
                r.fullName(), r.years(now), Component.translatable(causeKey(causeKey, r.female()))).withStyle(ChatFormatting.GRAY);
        tellLord(server, c, msg);
        if (grave == null && c.cemetery != null) {
            tellLord(server, c, Component.translatable("msg.colonie.grave_no_stone").withStyle(ChatFormatting.GRAY));
        } else if (grave != null && !carver.isEmpty()) {
            tellLord(server, c, Component.translatable("msg.colonie.grave_carved", carver).withStyle(ChatFormatting.GRAY));
        }
    }

    /**
     * La cause de la mort accordée au défunt : « morte de la fièvre » pour une femme (clé suivie de « .f »).
     * La clé enregistrée reste la même ; on n'accorde qu'à l'affichage.
     */
    public static String causeKey(String key, boolean female) {
        if (!female || key == null || !key.startsWith("death.colonie.") || key.equals("death.colonie.unknown")) return key;
        return key.endsWith(".f") ? key : key + ".f";
    }

    /** Clé de texte accordée au genre : la version « .f » pour une femme. */
    public static String gendered(String key, boolean female) {
        return female ? key + ".f" : key;
    }

    /** Ce dans quoi on taille une pierre tombale. */
    private static boolean tombStone(net.minecraft.world.item.ItemStack s) {
        return s.is(net.minecraft.world.item.Items.STONE) || s.is(net.minecraft.world.item.Items.COBBLESTONE)
                || s.is(net.minecraft.world.item.Items.STONE_BRICKS) || s.is(net.minecraft.world.item.Items.SMOOTH_STONE)
                || s.is(net.minecraft.world.item.Items.ANDESITE) || s.is(net.minecraft.world.item.Items.DIORITE)
                || s.is(net.minecraft.world.item.Items.GRANITE) || s.is(net.minecraft.world.item.Items.DEEPSLATE)
                || s.is(net.minecraft.world.item.Items.COBBLED_DEEPSLATE) || s.is(net.minecraft.world.item.Items.TUFF)
                || s.is(net.minecraft.world.item.Items.CALCITE) || s.is(net.minecraft.world.item.Items.MOSSY_COBBLESTONE);
    }

    /**
     * Prend un bloc de pierre pour la tombe : dans le coffre d'un artisan de la colonie (il la taille), sinon au
     * grenier de l'hôtel de ville. Retourne le prénom de l'artisan, "" si la pierre vient du grenier, ou null s'il
     * n'y a de pierre nulle part (le mort attend alors une sépulture).
     */
    @Nullable
    private static String takeStone(ServerLevel level, ColonyData.Colony c) {
        for (NpcRecord a : NpcRegistry.get(level.getServer()).all()) {
            if (a.status() != NpcRecord.Status.VIVANT || a.job() != fr.colonie.colony.JobType.ARTISAN
                    || !c.hall.equals(a.hall()) || a.chest() == null) continue;
            if (takeOne(level, a.chest())) return a.firstName();
        }
        return takeOne(level, c.hall) ? "" : null;
    }

    private static boolean takeOne(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof Container box)) return false;
        for (int i = 0; i < box.getContainerSize(); i++) {
            if (tombStone(box.getItem(i))) {
                box.removeItem(i, 1);
                box.setChanged();
                return true;
            }
        }
        return false;
    }

    /** Une place libre en rangées devant la croix du cimetière (2 blocs d'écart). */
    @Nullable
    static BlockPos graveSpot(ServerLevel level, BlockPos cross) {
        // d'abord dans l'enclos (le cimetière posé par le mod fait 11 × 11, la croix au milieu) : sur l'herbe,
        // jamais sur l'allée ni sur le muret ; en rangées depuis la croix
        for (int ring = 2; ring <= 4; ring += 2) {
            for (int dz = -ring; dz <= ring; dz += 2) {
                for (int dx = -ring; dx <= ring; dx += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    int x = cross.getX() + dx, z = cross.getZ() + dz;
                    BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                    if (p.getY() != cross.getY() || !level.getBlockState(p.below()).is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)) continue;
                    if (level.getBlockState(p).canBeReplaced() && level.getFluidState(p).isEmpty()) return p;
                }
            }
        }
        for (int row = 1; row <= 6; row++) {
            for (int col = 0; col <= 8; col++) {
                int dx = (col % 2 == 0 ? 1 : -1) * ((col + 1) / 2) * 2;
                int x = cross.getX() + dx;
                int z = cross.getZ() + row * 2;
                BlockPos p = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (Math.abs(p.getY() - cross.getY()) > 3) continue;
                var under = level.getBlockState(p.below());
                if (under.is(net.minecraft.world.level.block.Blocks.DIRT_PATH) || under.is(net.minecraft.world.level.block.Blocks.GRAVEL)) continue; // pas sur une rue
                if (level.getBlockState(p).canBeReplaced() && level.getFluidState(p).isEmpty()
                        && under.isFaceSturdy(level, p.below(), Direction.UP)) {
                    return p;
                }
            }
        }
        return null;
    }

    public static void tellLord(MinecraftServer server, ColonyData.Colony c, Component msg) {
        if (c.owner == null) return;
        ServerPlayer lord = server.getPlayerList().getPlayer(c.owner);
        if (lord != null) lord.sendSystemMessage(msg);
    }

    // ================= couples et naissances =================

    /** Appelé chaque minute de jeu. */
    public static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        ColonyData data = ColonyData.get(level);
        long now = ColonieCalendar.get(server).totalTicks();
        long day = now / ColonieCalendar.TICKS_PER_DAY;
        for (BlockPos hall : data.townHalls()) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !level.isLoaded(hall)) continue;
            int r = Math.max(ColonyData.radius(hall) + 32, ColonyData.reach(hall));
            List<ColonistEntity> people = level.getEntitiesOfClass(ColonistEntity.class, new AABB(hall).inflate(r, 96, r),
                    n -> hall.equals(n.getTownHall()) && n.isAlive());
            for (ColonistEntity n : people) Households.settle(level, hall, n); // une maison par famille, le refuge pour les autres
            socialize(level, people, now);
            if (c.founded) conceive(level, people, now);
            births(level, hall, people, now);
            if (c.lastArrivalDay != day) {
                c.lastArrivalDay = day;
                data.markDirty();
                arrival(level, c, people.size());
                fr.colonie.colony.Nobility.daily(level, c, people.size());
                List<NpcRecord> records = new java.util.ArrayList<>();
                for (ColonistEntity n : people) records.add(n.record());
                fr.colonie.social.Debts.daily(level, records); // on rembourse un peu chaque jour
            }
        }
        // la vie sociale : rumeurs, fêtes du mois, mariages entre villes (une fois par jour)
        fr.colonie.social.SocialLife.tick(server);
    }

    /** Les adultes qui passent du temps ensemble s'apprécient, selon leur compatibilité ; un couple peut se former. */
    private static void socialize(ServerLevel level, List<ColonistEntity> people, long now) {
        int threshold = ColonieConfig.COUPLE_AFFINITY.get();
        for (int i = 0; i < people.size(); i++) {
            ColonistEntity a = people.get(i);
            NpcRecord ra = a.record();
            if (ra.stage(now) == NpcRecord.LifeStage.ENFANT) continue;
            for (int j = i + 1; j < people.size(); j++) {
                ColonistEntity b = people.get(j);
                NpcRecord rb = b.record();
                if (rb.stage(now) == NpcRecord.LifeStage.ENFANT || a.distanceToSqr(b) > 10 * 10) continue;
                if (ra.feudWith(rb) != null) continue; // familles brouillées : on ne se fréquente pas
                if (ra.isRivalOf(rb)) continue; // des rivaux ne se rapprochent pas
                double compat = ra.personality().compatibility(rb.personality());
                int gain = (int) Math.round(compat * 3 + level.random.nextDouble());
                ra.addAffinity(rb.id(), gain);
                rb.addAffinity(ra.id(), gain);
                if (ra.partner() == null && rb.partner() == null && ra.female() != rb.female() && !ra.isFamilyOf(rb)
                        && ra.affinity(rb.id()) >= threshold && rb.affinity(ra.id()) >= threshold) {
                    ra.setPartner(rb.id());
                    rb.setPartner(ra.id());
                    ColonyData.Colony c = ColonyData.get(level).colony(a.getTownHall());
                    if (c != null) {
                        tellLord(level.getServer(), c, Component.translatable("msg.colonie.couple", ra.fullName(), rb.fullName())
                                .withStyle(ChatFormatting.LIGHT_PURPLE));
                        fr.colonie.social.Marriages.localWedding(level, c.hall, ra, rb); // la noce, ce soir
                    }
                }
            }
        }
    }

    /** Un couple dont la femme est logée et nourrie, et qui a un lit pour l'enfant, peut attendre un enfant (chance quotidienne, config). */
    private static void conceive(ServerLevel level, List<ColonistEntity> people, long now) {
        double perDay = ColonieConfig.BIRTH_CHANCE_PER_DAY.get();
        double perMinute = 1 - Math.pow(1 - perDay, 1.0 / MINUTES_PER_DAY);
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        for (ColonistEntity n : people) {
            NpcRecord r = n.record();
            if (!r.female() || r.pregnant() || r.partner() == null || r.home() == null || r.food() < 6) continue;
            if (r.stage(now) != NpcRecord.LifeStage.ADULTE) continue;
            NpcRecord p = reg.find(r.partner());
            if (p == null || p.status() != NpcRecord.Status.VIVANT) continue;
            if (level.random.nextDouble() < perMinute) {
                ColonyData.Colony c = ColonyData.get(level).colony(n.getTownHall());
                // pas plus d'habitants que de logements : un lit pour l'enfant d'abord (la famille en demande un au seigneur)
                if (people.size() >= ColonieConfig.MAX_COLONISTS.get()) continue;
                if (!Households.roomForChild(level, n.getTownHall(), r)) {
                    if (c != null) fr.colonie.construction.Guild.onCrowded(level, c, r);
                    continue;
                }
                r.setPregnant(now, p.id());
                if (c != null) {
                    tellLord(level.getServer(), c, Component.translatable("msg.colonie.pregnant", r.fullName())
                            .withStyle(ChatFormatting.LIGHT_PURPLE));
                }
            }
        }
    }

    /** Les grossesses arrivées à terme donnent naissance à un enfant, à côté de sa mère. */
    private static void births(ServerLevel level, BlockPos hall, List<ColonistEntity> people, long now) {
        long term = ColonieConfig.minutesToTicks(ColonieConfig.PREGNANCY_MINUTES.get());
        for (ColonistEntity mother : people) {
            NpcRecord r = mother.record();
            if (!r.pregnant() || now - r.pregnantSince() < term) continue;
            giveBirth(level, mother, now);
        }
    }

    public static void giveBirth(ServerLevel level, ColonistEntity mother, long now) {
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        NpcRecord r = mother.record();
        NpcRecord father = r.babyFather() == null ? null : reg.find(r.babyFather());
        r.clearPregnancy();
        ColonistEntity baby = Reg.COLONIST.get().create(level);
        if (baby == null) return;
        NpcRecord child = NpcRecord.child(baby.getUUID(), level.random, now, r, father);
        reg.register(child);
        baby.moveTo(mother.getX(), mother.getY(), mother.getZ(), level.random.nextFloat() * 360f, 0f);
        baby.setTownHall(mother.getTownHall());
        level.addFreshEntity(baby);
        baby.initName();
        ColonyData.Colony c = ColonyData.get(level).colony(mother.getTownHall());
        if (c != null) {
            tellLord(level.getServer(), c, Component.translatable("msg.colonie.birth", child.firstName(), r.fullName(),
                    father == null ? "?" : father.fullName()).withStyle(ChatFormatting.GREEN));
        }
    }

    // ================= arrivées =================

    /**
     * Attrait de la colonie (0 à ~1,5) : nourriture en réserve, gardes, lits libres ; moins attirante
     * avec des sans-abri, des morts non enterrés et des impôts lourds.
     */
    public static double attractiveness(ServerLevel level, ColonyData.Colony c, int population) {
        double a = 0.2;
        Container hall = WorkSite.container(level, c.hall);
        if (hall != null) {
            int food = fr.colonie.colony.Economy.count(hall, fr.colonie.ai.JobRules::isFood);
            a += Math.min(0.5, food / 64.0);
        }
        int guards = 0;
        int homeless = 0;
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.job() == fr.colonie.colony.JobType.GUARD) guards++;
            if (r.home() == null) homeless++;
        }
        a += Math.min(0.3, guards * 0.15);
        long beds = level.getPoiManager().getCountInRange(h -> h.is(PoiTypes.HOME), c.hall, ColonyData.radius(c.hall),
                net.minecraft.world.entity.ai.village.poi.PoiManager.Occupancy.HAS_SPACE);
        a += Math.min(0.4, beds * 0.2);
        a -= homeless * 0.1;
        a -= c.unburied * 0.3;
        // les bâtiments améliorés par la Guilde des bâtisseurs rendent la ville plus belle
        int above = 0;
        for (fr.colonie.construction.Guild.Built b : c.built) above += Math.max(0, b.level - 1);
        a += Math.min(0.3, above * 0.05);
        a -= Math.max(0, c.taxRate - 0.1) * 2;
        return Math.max(0, a);
    }

    /** Une fois par jour : un voyageur peut décider de s'installer (rare). */
    private static void arrival(ServerLevel level, ColonyData.Colony c, int population) {
        if (population >= ColonieConfig.MAX_COLONISTS.get()) return;
        double p = ColonieConfig.ARRIVAL_CHANCE_PER_DAY.get() * attractiveness(level, c, population);
        // un voyageur ne s'arrête que s'il y a un logement libre (dans une colonie de joueur, un lit libre suffit)
        if (level.random.nextDouble() < p && (Households.vacancy(level, c.hall)
                || !c.npcOwned && fr.colonie.construction.ConstructionService.freeBeds(level, c) > 0)) spawnArrival(level, c);
    }

    /** Fait arriver un voyageur adulte à l'hôtel de ville. */
    @Nullable
    public static ColonistEntity spawnArrival(ServerLevel level, ColonyData.Colony c) {
        ColonistEntity npc = spawnNewcomer(level, c);
        if (npc != null) tellLord(level.getServer(), c, Component.translatable("msg.colonie.arrival", npc.record().fullName())
                .withStyle(ChatFormatting.GREEN));
        return npc;
    }

    /** Fait apparaître un nouvel adulte près de l'hôtel de ville, sans annonce. */
    @Nullable
    public static ColonistEntity spawnNewcomer(ServerLevel level, ColonyData.Colony c) {
        ColonistEntity npc = Reg.COLONIST.get().create(level);
        if (npc == null) return null;
        BlockPos spawn = c.hall;
        for (int i = 0; i < 16; i++) {
            BlockPos q = c.hall.offset(level.random.nextInt(9) - 4, 0, level.random.nextInt(9) - 4);
            q = new BlockPos(q.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, q.getX(), q.getZ()), q.getZ());
            if (WorkSite.standable(level, q)) {
                spawn = q;
                break;
            }
        }
        npc.moveTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, level.random.nextFloat() * 360f, 0f);
        npc.setTownHall(c.hall);
        level.addFreshEntity(npc);
        npc.initName();
        return npc;
    }

    /** Pour le débogage : nombre de membres sans logement. */
    public static List<UUID> homeless(ServerLevel level, BlockPos hall) {
        List<UUID> out = new ArrayList<>();
        for (NpcRecord r : WorkSite.members(level, hall)) if (r.home() == null) out.add(r.id());
        return out;
    }
}
