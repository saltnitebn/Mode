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
import fr.colonie.player.PlayerClass;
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
        NpcNames.speak(site.country);
        try {
            return populate(level);
        } finally {
            NpcNames.speak(null);
        }
    }

    /** Première étape faite : les habitants sont là, il reste à leur donner un passé (fait d'un coup, le jeu gelait). */
    private List<ColonistEntity> born;
    private int arrived;

    private boolean populate(ServerLevel level) {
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
        if (born != null) return settle(level, hall, data, c);
        int people = 0, adventurers = 0;
        // tous ceux qui naissent ici pendant ce peuplement : certains tombent dans des chunks dont les entités ne sont
        // pas encore accessibles, et une recherche dans le monde ne les verrait pas (ils resteraient sans passé)
        SPAWNED = new ArrayList<>();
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
                                arm(npc, pick(PlayerClass.SWORDSMAN, PlayerClass.SWORDSMAN, PlayerClass.ARCHER, PlayerClass.MAGE));
                                lordAt = at;
                            } else if (role == NpcRole.ADVENTURER) {
                                PlayerClass[] party = {PlayerClass.SWORDSMAN, PlayerClass.ARCHER, PlayerClass.MAGE, PlayerClass.PRIEST};
                                arm(npc, party[adventurers++ % party.length]);
                                npc.record().skills().addXp(fr.colonie.skills.Skill.COMBAT, 8_000);
                            } else if (role == NpcRole.PRIEST) {
                                arm(npc, PlayerClass.PRIEST);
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
                    case SIGN -> {
                    }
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
                            marry(a, b);
                            people += 2;
                        }
                    } else if (spawn(level, hall, at, null, family, NpcRole.NONE, null) != null) people++;
                }
                case FARMSTEAD -> {
                    // une famille de paysans : le mari et la femme aux champs
                    if (beds.size() < 2) break;
                    String family = NpcNames.familyName(random);
                    ColonistEntity a = spawn(level, hall, p.world(beds.get(0).pos()), false, family, NpcRole.NONE, JobType.FARMER);
                    ColonistEntity b = spawn(level, hall, p.world(beds.get(1).pos()), true, family, NpcRole.NONE, JobType.FARMER);
                    if (a == null || b == null) break;
                    marry(a, b);
                    people += 2;
                    fr.colonie.colony.Farm farm = ColonyData.farmAt(hall, a.blockPosition(), 0);
                    if (farm != null) farm.owner = a.getUUID();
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
        // constructions importées (schématiques) : un foyer par maison, personne sans logement
        for (fr.colonie.build.SchematicPlacer pl : job.schematicHomes) {
            if (site.kind == SiteKind.ABBAYE) {
                // église : des prêtres, dedans
                List<BlockPos> inside = insideSpots(level, pl, 3);
                for (int i = 0; i < inside.size(); i++) {
                    ColonistEntity pr = spawn(level, hall, inside.get(i), false, null, NpcRole.PRIEST, null);
                    if (pr != null) {
                        arm(pr, PlayerClass.PRIEST);
                        people++;
                    }
                }
                continue;
            }
            people += households(level, hall, pl);
        }
        if (site.template != null && site.kind != SiteKind.ABBAYE) {
            // ville : prévôt et maîtres des deux guildes autour de l'hôtel de ville ; village : le prévôt seul
            NpcRole[] roles = site.kind == SiteKind.VILLE
                    ? new NpcRole[]{NpcRole.CHEF, NpcRole.MERCHANT_MASTER, NpcRole.ADVENTURER_MASTER} : new NpcRole[]{NpcRole.CHEF};
            for (int i = 0; i < roles.length; i++) {
                String id = roles[i].id;
                if (job.placed.stream().anyMatch(p -> p.blueprint().markers.stream().anyMatch(m -> m.data().equals(id)))) continue; // déjà dans sa guilde
                if (spawn(level, hall, near(level, hall, 2, i), null, null, roles[i], null) != null) people++;
            }
        }
        if (site.kind == SiteKind.VILLE && site.template != null) {
            int rank = Templates.cityRank(site.template);
            String family = NpcNames.familyName(random);
            if (Templates.royal(site)) {
                // la plus grande ville : le roi, la reine et la garde royale
                ColonistEntity king = spawn(level, hall, near(level, hall, 4, 0), false, family, NpcRole.KING, null);
                if (king != null) {
                    arm(king, PlayerClass.SWORDSMAN);
                    people++;
                }
                ColonistEntity queen = spawn(level, hall, near(level, hall, 4, 1), true, family, NpcRole.KING, null);
                if (queen != null) {
                    arm(queen, pick(PlayerClass.MAGE, PlayerClass.PRIEST));
                    if (king != null) {
                        king.record().addAffinity(queen.getUUID(), 100);
                        queen.record().addAffinity(king.getUUID(), 100);
                    }
                    people++;
                }
                for (int i = 0; i < 4; i++) {
                    ColonistEntity k = spawn(level, hall, near(level, hall, 6, i), false, null, NpcRole.KNIGHT, null);
                    if (k != null) {
                        arm(k, i == 3 ? PlayerClass.ARCHER : PlayerClass.SWORDSMAN);
                        people++;
                    }
                }
            } else if (rank == 1) {
                // la deuxième ville : le pape et ses prêtres (dans la cathédrale s'il y en a une), deux chevaliers
                List<BlockPos> nave = new ArrayList<>();
                for (fr.colonie.build.SchematicPlacer pl : job.schematicHomes) {
                    int[] cp = pl.schematic().centrePiece;
                    if (cp != null) nave = insideSpots(level, pl, cp[0], cp[1], cp[2], cp[3], 4);
                }
                ColonistEntity pope = spawn(level, hall, nave.size() > 0 ? nave.get(0) : near(level, hall, 4, 0), false, null, NpcRole.POPE, null);
                if (pope != null) {
                    arm(pope, PlayerClass.PRIEST);
                    people++;
                }
                for (int i = 0; i < 3; i++) {
                    ColonistEntity pr = spawn(level, hall, nave.size() > i + 1 ? nave.get(i + 1) : near(level, hall, 5, i + 1), false, null, NpcRole.PRIEST, null);
                    if (pr != null) {
                        arm(pr, PlayerClass.PRIEST);
                        people++;
                    }
                }
                for (int i = 0; i < 2; i++) {
                    ColonistEntity k = spawn(level, hall, near(level, hall, 7, i * 2), false, null, NpcRole.KNIGHT, null);
                    if (k != null) {
                        arm(k, PlayerClass.SWORDSMAN);
                        people++;
                    }
                }
            }
        }
        if (site.kind == SiteKind.CHATEAU) {
            // les vassaux du seigneur : deux barons, et des chevaliers
            BlockPos base = lordAt != null ? lordAt : hall;
            for (int i = 0; i < 2; i++) {
                ColonistEntity b = spawn(level, hall, near(level, base, 3, i), random.nextInt(4) == 0, null, NpcRole.BARON, null);
                if (b != null) {
                    arm(b, pick(PlayerClass.SWORDSMAN, PlayerClass.ARCHER, PlayerClass.MAGE, PlayerClass.THIEF));
                    people++;
                }
            }
            int knights = 2 + random.nextInt(2);
            for (int i = 0; i < knights; i++) {
                ColonistEntity k = spawn(level, hall, near(level, base, 5, i + 2), random.nextInt(6) == 0, null, NpcRole.KNIGHT, null);
                if (k != null) {
                    arm(k, random.nextInt(4) == 0 ? PlayerClass.ARCHER : PlayerClass.SWORDSMAN);
                    people++;
                }
            }
        }
        born = SPAWNED;
        SPAWNED = null;
        arrived = people;
        return false;
    }

    private boolean settle(ServerLevel level, BlockPos hall, ColonyData data, ColonyData.Colony c) {
        int people = arrived;
        // une vie avant : métier, atelier, outils usés, stocks, bourse, garde-manger, voisins (voir Backstory)
        // et l'histoire de la ville : mariages, enfants, morts et tombes, familles, rancunes (voir Chronicle)
        people += fr.colonie.population.Backstory.settle(level, hall, site.kind, random, job.placed, born);
        ColonyData.Colony settled = ColonyData.get(level).colony(hall);
        if (settled != null) settled.settlers = people;
        // le grenier commun : les réserves d'une ville qui vit là depuis longtemps, à la mesure de ses habitants
        // (environ une semaine de pain par tête, des semences pour ses champs, le fer et le charbon de l'hiver)
        if (level.getBlockEntity(hall) instanceof TownHallBlockEntity be) {
            int mouths = Math.max(2, people);
            int farmers = 0;
            for (fr.colonie.npc.NpcRecord r : fr.colonie.ai.WorkSite.members(level, hall)) if (r.job() == JobType.FARMER) farmers++;
            be.insert(new ItemStack(Items.BREAD, Math.min(256, mouths * 3 + random.nextInt(mouths + 1))));
            be.insert(new ItemStack(Items.WHEAT_SEEDS, Math.min(128, 8 + farmers * 8)));
            be.insert(new ItemStack(Items.COAL, Math.min(64, 4 + mouths / 2 + random.nextInt(8))));
            be.insert(new ItemStack(Items.IRON_INGOT, Math.min(32, 1 + mouths / 6 + random.nextInt(4))));
            be.insert(new ItemStack(Items.COOKED_BEEF, Math.min(128, mouths + random.nextInt(mouths + 1))));
        }
        c.treasury = (site.kind == SiteKind.VILLE ? 600 : site.kind == SiteKind.CHATEAU ? 900 : 150) + random.nextInt(250);
        data.markDirty();
        ColonieMod.LOGGER.info("{} ({}) peuplé : {} habitants", site.name, site.kind.id, people);
        finish(level, hall);
        return true;
    }

    /** Habitants d'une ville ou d'un village importé (au-delà, les maisons restent libres pour les familles à venir). */
    private static final int CITY_PEOPLE = 60, VILLAGE_PEOPLE = 40;
    /** Maisons laissées libres au départ : le maire, les maîtres, la garde et le clergé s'y logent aussitôt. */
    private static final int CITY_SPARE = 14, VILLAGE_SPARE = 3;

    /**
     * Une famille par maison, à la mesure de ses lits : un couple (et bientôt ses enfants, voir Chronicle), ou une
     * personne seule. D'abord près de l'hôtel de ville. Les coffres en trop sont retirés, et les pièces vides meublées
     * s'il n'y a pas assez de maisons (voir {@link Lodgings}).
     */
    private int households(ServerLevel level, BlockPos hall, fr.colonie.build.SchematicPlacer pl) {
        boolean city = site.kind == SiteKind.VILLE;
        // ceux qui tiennent les échoppes (voir TownStalls) et les aventuriers de la guilde sont déjà là : autant de maisons à leur garder
        int keepers = 0;
        for (Placer.Placed p : job.placed) {
            Blueprint.Use use = p.blueprint().use;
            if (use != Blueprint.Use.MARKET && use != Blueprint.Use.GUILD_MERCHANT && use != Blueprint.Use.GUILD_ADVENTURER && use != Blueprint.Use.BANK) continue;
            for (Blueprint.Marker m : p.blueprint().markers) if (m.kind() == Blueprint.MarkerKind.WORKER || m.data().equals("adventurer") || m.data().equals("banker")) keepers++;
        }
        int cap = (city ? CITY_PEOPLE : VILLAGE_PEOPLE) - keepers, spare = (city ? CITY_SPARE : VILLAGE_SPARE) + keepers;
        List<List<BlockPos>> homes = Lodgings.prepare(level, pl, hall, cap / 2 + spare);
        homes.sort(java.util.Comparator.comparingDouble(h -> h.get(0).distSqr(hall)));
        // les paysans vivent dehors, dans leurs fermes ; en ville, seulement s'il n'y a pas eu de place pour elles
        int farms = ColonyData.farms(hall).size();
        cap -= 2 * farms;
        JobType[] jobs = {farms > 0 ? null : JobType.FARMER, JobType.COOK, JobType.SMITH, JobType.LUMBERJACK, JobType.GUARD, JobType.MINER, null};
        int n = 0;
        int families = Math.max(1, homes.size() - spare);
        for (int i = 0; i < Math.min(families, homes.size()) && n < cap; i++) {
            List<BlockPos> beds = homes.get(i);
            String family = NpcNames.familyName(random);
            if (beds.size() >= fr.colonie.population.Households.REFUGE_BEDS) {
                // une grande chambrée : des gens sans famille
                for (BlockPos b : beds.subList(0, Math.min(8, beds.size()))) {
                    if (spawn(level, hall, b, null, null, NpcRole.NONE, jobs[random.nextInt(jobs.length)]) != null) n++;
                }
                continue;
            }
            boolean couple = beds.size() >= 2;
            ColonistEntity a = spawn(level, hall, beds.get(0), couple ? Boolean.FALSE : null, family, NpcRole.NONE, jobs[random.nextInt(jobs.length)]);
            if (a != null) n++;
            if (!couple || a == null) continue;
            ColonistEntity b = spawn(level, hall, beds.get(1), true, family, NpcRole.NONE, jobs[random.nextInt(jobs.length)]);
            if (b == null) continue;
            n++;
            marry(a, b);
        }
        return n;
    }

    /** Un couple marié : une maison = une famille. */
    private static void marry(ColonistEntity a, ColonistEntity b) {
        a.record().addAffinity(b.getUUID(), 100);
        b.record().addAffinity(a.getUUID(), 100);
        a.record().setPartner(b.getUUID());
        b.record().setPartner(a.getUUID());
    }

    @Nullable
    private BlockPos lordAt;

    @SafeVarargs
    private <T> T pick(T... options) {
        return options[random.nextInt(options.length)];
    }

    /** Donne une classe à un PNJ et l'arme qui va avec (il la garde en main). */
    static void arm(ColonistEntity npc, PlayerClass cls) {
        npc.record().setFightClass(cls);
        ItemStack weapon = switch (cls) {
            case SWORDSMAN -> new ItemStack(Items.IRON_SWORD);
            case ARCHER -> new ItemStack(Items.BOW);
            case MAGE -> new ItemStack(Items.BLAZE_ROD);
            case PRIEST -> new ItemStack(Items.BOOK);
            case THIEF -> new ItemStack(Items.IRON_SWORD);
            default -> ItemStack.EMPTY;
        };
        if (npc.record().role() == NpcRole.KING && cls == PlayerClass.SWORDSMAN) weapon = new ItemStack(Items.GOLDEN_SWORD);
        if (!weapon.isEmpty()) {
            npc.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, weapon);
            npc.setDropChance(net.minecraft.world.entity.EquipmentSlot.MAINHAND, 0f);
        }
    }

    /** Une place libre à environ {@code r} blocs de {@code c}, dans la direction n° {@code i} (tour d'horizon). */
    private BlockPos near(ServerLevel level, BlockPos c, int r, int i) {
        for (int k = 0; k < 16; k++) {
            double a = (i * 2.4 + k * 0.7);
            int rr = r + k / 4;
            int x = c.getX() + (int) Math.round(Math.cos(a) * rr), z = c.getZ() + (int) Math.round(Math.sin(a) * rr);
            for (int dy = 4; dy >= -6; dy--) {
                BlockPos p = new BlockPos(x, c.getY() + dy, z);
                if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                        && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)) return p;
            }
        }
        return c.above();
    }

    /** Des places à l'intérieur d'une construction (sol solide, toit au-dessus). */
    private List<BlockPos> insideSpots(ServerLevel level, fr.colonie.build.SchematicPlacer pl, int n) {
        return insideSpots(level, pl, pl.x0(), pl.z0(), pl.x1(), pl.z1(), n);
    }

    /** Des places à l'intérieur, dans la partie x0..x1, z0..z1 (coordonnées de la schématique). */
    private List<BlockPos> insideSpots(ServerLevel level, fr.colonie.build.SchematicPlacer pl, int x0, int z0, int x1, int z1, int n) {
        List<BlockPos> out = new ArrayList<>();
        int top = pl.schematic().h;
        int ground = pl.schematic().groundLevel(0, 0, pl.schematic().w, pl.schematic().l); // pas dans les caves
        for (int tries = 0; out.size() < n && tries < 600; tries++) {
            int x = x0 + 2 + random.nextInt(Math.max(1, x1 - x0 - 4));
            int z = z0 + 2 + random.nextInt(Math.max(1, z1 - z0 - 4));
            for (int y = Math.max(1, ground); y < Math.min(top, ground + 40); y++) {
                BlockPos p = pl.world(x, y, z);
                if (!level.getBlockState(p).isAir() || !level.getBlockState(p.above()).isAir()) continue;
                if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)) continue;
                boolean roof = false;
                for (int k = 2; k < 30 && !roof; k++) roof = !level.getBlockState(p.above(k)).isAir();
                if (roof) {
                    out.add(p);
                    break;
                }
            }
        }
        return out;
    }

    private String lordFamily() {
        return TownNames.de(TownNames.stripCastle(site.name));
    }

    /** Les habitants créés pendant le peuplement en cours (null hors peuplement). Fil du serveur seulement. */
    @Nullable
    private static List<ColonistEntity> SPAWNED;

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
        if (SPAWNED != null) SPAWNED.add(npc);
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
