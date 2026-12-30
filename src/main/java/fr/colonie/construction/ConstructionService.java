package fr.colonie.construction;

import fr.colonie.ai.WorkSite;
import fr.colonie.build.Blueprint;
import fr.colonie.build.Palette;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.npc.NpcRecord;
import fr.colonie.population.PopulationService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Le métier de bâtisseur : ordres par défaut, choix de l'emplacement selon le mode de placement,
 * découpage d'un plan en étapes (dégager, fondations, blocs), matériaux nécessaires.
 */
public final class ConstructionService {
    private ConstructionService() {}

    /** Une étape : dégager une case (state == null) ou y poser un bloc. */
    public record Step(BlockPos pos, @Nullable BlockState state, boolean foundation) {}

    private static final Map<Project, List<Step>> STEPS = new WeakHashMap<>();
    private static final Map<Project, Blueprint> BLUEPRINTS = new WeakHashMap<>();

    /** Décorations facultatives : posées si le bâtisseur en a, sautées sinon. */
    private static final Set<Block> OPTIONAL = Set.of(Blocks.BELL, Blocks.LIGHTNING_ROD, Blocks.CANDLE, Blocks.LECTERN,
            Blocks.ANVIL, Blocks.SMITHING_TABLE, Blocks.BLAST_FURNACE, Blocks.SMOKER, Blocks.CARTOGRAPHY_TABLE, Blocks.LOOM,
            Blocks.FLETCHING_TABLE, Blocks.GRINDSTONE, Blocks.STONECUTTER, Blocks.TARGET, Blocks.COMPOSTER, Blocks.CAULDRON,
            Blocks.BARREL, Blocks.POPPY, Blocks.DANDELION, Blocks.ROSE_BUSH, Blocks.PEONY, Blocks.LILAC, Blocks.RED_CARPET,
            Blocks.BOOKSHELF, Blocks.HAY_BLOCK, Blocks.RAIL, Blocks.CHISELED_STONE_BRICKS, Blocks.GLASS_PANE, Blocks.LANTERN);

    /** Matériaux rares remplacés par des équivalents courants pour les chantiers des joueurs. */
    private static final Map<Block, Block> SUBSTITUTES = Map.of(
            Blocks.DEEPSLATE_TILE_STAIRS, Blocks.STONE_BRICK_STAIRS,
            Blocks.DEEPSLATE_TILE_SLAB, Blocks.STONE_BRICK_SLAB,
            Blocks.POLISHED_ANDESITE, Blocks.STONE_BRICKS);

    // ================= ordres =================

    /** Ordres de départ, après la fondation : la cabane du bâtisseur, des maisons pour tous, les ateliers des fondateurs. */
    public static void defaultOrders(ServerLevel level, ColonyData.Colony c) {
        if (!c.orders.isEmpty()) return;
        c.orders.add(new BuildOrder(BuildingType.WORKSHOP, JobType.BUILDER, 1, Placement.GRID));
        c.orders.add(new BuildOrder(BuildingType.HOUSE, null, -1, Placement.GRID));
        EnumSet<JobType> jobs = EnumSet.noneOf(JobType.class);
        for (NpcRecord r : WorkSite.members(level, c.hall)) if (r.job() != null && r.job() != JobType.BUILDER) jobs.add(r.job());
        for (JobType j : jobs) c.orders.add(new BuildOrder(BuildingType.WORKSHOP, j, 1, Placement.GRID));
        c.orders.add(new BuildOrder(BuildingType.REFUGE, null, 1, Placement.GRID)); // pour les nouveaux venus sans maison
        ColonyData.get(level).markDirty();
    }

    /** Lits libres dans la colonie (hors maisons du seigneur). */
    public static int freeBeds(ServerLevel level, ColonyData.Colony c) {
        long beds = level.getPoiManager().getCountInRange(h -> h.is(net.minecraft.world.entity.ai.village.poi.PoiTypes.HOME), c.hall,
                ColonyData.radius(c.hall), net.minecraft.world.entity.ai.village.poi.PoiManager.Occupancy.ANY);
        long housed = WorkSite.members(level, c.hall).stream().filter(r -> r.home() != null).count();
        return (int) Math.max(0, beds - housed - c.manors.size());
    }

    /** L'ordre à traiter maintenant, ou null. Met à jour les ordres terminés. */
    @Nullable
    public static BuildOrder current(ServerLevel level, ColonyData.Colony c) {
        long day = fr.colonie.npc.NpcInteractions.today(level);
        for (BuildOrder o : c.orders) {
            if (done(level, c, o)) continue;
            if (o.blockedUntil > day) continue;
            return o;
        }
        return null;
    }

    public static boolean done(ServerLevel level, ColonyData.Colony c, BuildOrder o) {
        if (o.type == BuildingType.UPGRADE) return upgradeTarget(level, c, o) == null;
        if (o.type == BuildingType.HOUSE && o.count < 0) {
            long homeless = WorkSite.members(level, c.hall).stream().filter(r -> r.home() == null).count();
            return homeless == 0 && freeBeds(level, c) >= 1 || o.built >= 12;
        }
        return o.built >= o.count;
    }

    @Nullable
    static BlockPos upgradeTarget(ServerLevel level, ColonyData.Colony c, BuildOrder o) {
        ColonyData data = ColonyData.get(level);
        for (BlockPos h : data.hutsOf(c.hall)) {
            ColonyData.Hut hut = data.hut(h);
            if (hut != null && hut.job == o.job && hut.level < Math.min(3, Math.max(2, o.count))) return h;
        }
        return null;
    }

    // ================= emplacement =================

    /** Prépare le chantier de l'ordre (emplacement, variante), ou null s'il n'y a pas de place. */
    @Nullable
    public static Project plan(ServerLevel level, ColonyData.Colony c, BuildOrder o) {
        RandomSource rnd = level.random;
        if (o.type == BuildingType.UPGRADE) {
            BlockPos h = upgradeTarget(level, c, o);
            return h == null ? null : new Project(o.type, o.job, 0, h, Rotation.NONE, h);
        }
        Palette pal = Palette.forBiome(level.getBiome(c.hall), false);
        long seed = rnd.nextLong();
        Blueprint bp = o.type.blueprint(pal, seed, o.job);
        if (bp == null) return null;
        List<Candidate> cands = switch (o.placement) {
            case GRID -> grid(c, bp);
            case RANDOM -> random(level, c, bp, rnd);
            case ROAD -> {
                List<Candidate> r = road(level, c, bp);
                yield r.isEmpty() ? grid(c, bp) : r;
            }
        };
        int tested = 0;
        for (Candidate cand : cands) {
            if (++tested > 120) break;
            Integer floor = validate(level, c, bp, cand.origin, cand.rot);
            if (floor != null) {
                Project p = new Project(o.type, o.job, seed, cand.origin.atY(floor), cand.rot, null);
                BLUEPRINTS.put(p, bp);
                return p;
            }
        }
        return null;
    }

    private record Candidate(BlockPos origin, Rotation rot, double dist) {}

    private static Direction towardHall(BlockPos from, BlockPos hall) {
        int dx = hall.getX() - from.getX(), dz = hall.getZ() - from.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) return dx >= 0 ? Direction.EAST : Direction.WEST;
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static Candidate centered(BlockPos center, Blueprint bp, BlockPos hall) {
        Direction facing = towardHall(center, hall);
        Rotation rot = Blueprint.rotationFor(facing);
        BlockPos origin = center.subtract(Blueprint.rotate(new BlockPos(bp.w / 2, 0, bp.d / 2), rot));
        return new Candidate(origin, rot, Math.sqrt(center.distSqr(hall)));
    }

    private static List<Candidate> grid(ColonyData.Colony c, Blueprint bp) {
        int step = 15, r = ColonyData.radius(c.hall);
        int n = r / step;
        List<Candidate> out = new ArrayList<>();
        for (int i = -n; i <= n; i++) {
            for (int j = -n; j <= n; j++) {
                if (i == 0 && j == 0) continue;
                BlockPos center = c.hall.offset(i * step, 0, j * step);
                out.add(centered(center, bp, c.hall));
            }
        }
        out.sort(Comparator.comparingDouble(Candidate::dist));
        return out;
    }

    private static List<Candidate> random(ServerLevel level, ColonyData.Colony c, Blueprint bp, RandomSource rnd) {
        int r = ColonyData.radius(c.hall) - 8;
        List<Candidate> out = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            int dist = 10 + rnd.nextInt(Math.max(1, r - 10));
            BlockPos center = c.hall.offset((int) (Math.cos(a) * dist), 0, (int) (Math.sin(a) * dist));
            out.add(centered(center, bp, c.hall));
        }
        return out;
    }

    static boolean isPath(BlockState s) {
        return s.is(Blocks.DIRT_PATH) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.GRAVEL) || s.is(Blocks.STONE_BRICKS)
                || s.is(Blocks.SMOOTH_SANDSTONE);
    }

    private static List<Candidate> road(ServerLevel level, ColonyData.Colony c, Blueprint bp) {
        int r = ColonyData.radius(c.hall) - 4;
        List<Candidate> out = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                int x = c.hall.getX() + dx, z = c.hall.getZ() + dz;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockPos p = new BlockPos(x, y, z);
                if (!isPath(level.getBlockState(p)) || !level.getBlockState(p.above()).isAir()) continue;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos door = p.relative(d);
                    int yd = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, door.getX(), door.getZ()) - 1;
                    if (isPath(level.getBlockState(door.atY(yd)))) continue;
                    Rotation rot = Blueprint.rotationFor(d.getOpposite());
                    BlockPos origin = door.subtract(Blueprint.rotate(new BlockPos(bp.doorX, 0, -1), rot));
                    out.add(new Candidate(origin, rot, Math.sqrt(door.distSqr(c.hall))));
                }
            }
        }
        out.sort(Comparator.comparingDouble(Candidate::dist));
        // une parcelle sur trois, pour varier sans tout tester
        List<Candidate> thin = new ArrayList<>();
        for (int i = 0; i < out.size(); i += 3) thin.add(out.get(i));
        return thin;
    }

    /** Sol naturel (pas une construction du joueur). */
    public static boolean natural(BlockState s) {
        return s.isAir() || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.GRAVEL)
                || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.GRASS_BLOCK)
                || s.is(Blocks.PODZOL) || s.is(Blocks.CLAY) || (s.canBeReplaced() && s.getFluidState().isEmpty())
                || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.PUMPKIN)
                || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.TERRACOTTA) || s.is(BlockTags.TERRACOTTA);
    }

    public static int ground(net.minecraft.world.level.Level level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        while (p.getY() > level.getMinBuildHeight()) {
            BlockState s = level.getBlockState(p);
            if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.isAir() || (s.canBeReplaced() && s.getFluidState().isEmpty())) p.move(0, -1, 0);
            else break;
        }
        return p.getY();
    }

    /** Hauteur du plancher si l'emplacement convient, sinon null. */
    @Nullable
    private static Integer validate(ServerLevel level, ColonyData.Colony c, Blueprint bp, BlockPos origin, Rotation rot) {
        return validate(level, c, bp, origin, rot, bp.use == Blueprint.Use.DOCK);
    }

    /**
     * Guilde des bâtisseurs : l'emplacement convient-il (dans la ville, sur un terrain libre et assez plat, sans
     * chevaucher de bâtiment ni de chantier) ? Hauteur du plancher, ou null. Un port se pose sur l'eau.
     */
    @Nullable
    public static Integer validateAt(ServerLevel level, ColonyData.Colony c, Blueprint bp, BlockPos origin, Rotation rot) {
        return validate(level, c, bp, origin, rot);
    }

    /** Un emplacement choisi : origine du plan et rotation. */
    public record Placed(BlockPos origin, Rotation rotation) {}

    /**
     * Le chef d'une ville de PNJ choisit seul l'emplacement : parmi les emplacements libres (ni route ni bâtiment
     * dessous), le terrain le plus plat, et à égalité le plus proche du centre. Null s'il n'y a pas de place.
     */
    @Nullable
    public static Placed autoPlace(ServerLevel level, ColonyData.Colony c, Blueprint bp, int ignoreGuildId) {
        List<Candidate> cands = new ArrayList<>(grid(c, bp));
        cands.addAll(random(level, c, bp, level.random));
        cands.sort(Comparator.comparingDouble(Candidate::dist));
        Placed best = null;
        int bestFlat = Integer.MAX_VALUE;
        double bestDist = Double.MAX_VALUE;
        int tested = 0, found = 0;
        for (Candidate cand : cands) {
            if (++tested > 160 || found >= 12) break;
            Integer floor = validate(level, c, bp, cand.origin, cand.rot);
            if (floor == null) continue;
            BlockPos o = cand.origin.atY(floor);
            if (Guild.overlapsPlanned(level, c, bp, o, cand.rot, ignoreGuildId)) continue;
            found++;
            int flat = unevenness(level, bp, cand.origin, cand.rot);
            if (flat < bestFlat || flat == bestFlat && cand.dist < bestDist) {
                bestFlat = flat;
                bestDist = cand.dist;
                best = new Placed(o, cand.rot);
            }
        }
        return best;
    }

    /** Écart de hauteur du sol sous l'emprise (0 = parfaitement plat). */
    private static int unevenness(ServerLevel level, Blueprint bp, BlockPos origin, Rotation rot) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int x = 0; x < bp.w; x++) {
            for (int z = 0; z < bp.d; z++) {
                BlockPos w = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
                int g = ground(level, w.getX(), w.getZ());
                min = Math.min(min, g);
                max = Math.max(max, g);
            }
        }
        return max - min;
    }

    @Nullable
    private static Integer validate(ServerLevel level, ColonyData.Colony c, Blueprint bp, BlockPos origin, Rotation rot, boolean water) {
        int r = ColonyData.radius(c.hall) - 2;
        List<Integer> hs = new ArrayList<>();
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int x = -1; x <= bp.w; x++) {
            for (int z = -1; z <= bp.d; z++) {
                BlockPos w = origin.offset(Blueprint.rotate(new BlockPos(x, 0, z), rot));
                if (!level.isLoaded(w)) return null;
                if (!ColonyData.inColony(c.hall, w.atY(c.hall.getY())) || w.atY(0).distSqr(c.hall.atY(0)) > (double) r * r) return null;
                if (Math.abs(w.getX() - c.hall.getX()) <= 3 && Math.abs(w.getZ() - c.hall.getZ()) <= 3) return null;
                int g = ground(level, w.getX(), w.getZ());
                BlockPos gp = new BlockPos(w.getX(), g, w.getZ());
                BlockState gs = level.getBlockState(gp);
                boolean inside = x >= 0 && z >= 0 && x < bp.w && z < bp.d;
                boolean wet = !gs.getFluidState().isEmpty();
                if (wet && !water) return null;
                if (inside && !wet && !natural(gs)) return null;
                if (!inside && !wet && !natural(gs) && !isPath(gs)) return null;
                // rien de construit au-dessus
                for (int y = 1; y <= Math.min(8, bp.h); y++) {
                    if (!natural(level.getBlockState(gp.above(y)))) return null;
                }
                if (inside) {
                    hs.add(g);
                    min = Math.min(min, g);
                    max = Math.max(max, g);
                }
            }
        }
        int limit = bp.use == Blueprint.Use.FARM || bp.use == Blueprint.Use.FARMSTEAD || bp.use == Blueprint.Use.CEMETERY ? 2 : 3;
        if (hs.isEmpty() || max - min > limit) return null;
        // pas sur un autre chantier
        if (c.project != null && c.project.type != BuildingType.UPGRADE && c.project.origin != null) {
            Blueprint other = blueprint(level, c, c.project);
            if (other != null && overlaps(origin, rot, bp, c.project.origin, c.project.rotation, other)) return null;
        }
        Collections.sort(hs);
        return hs.get(hs.size() / 2);
    }

    private static BoundingBox box(BlockPos origin, Rotation rot, Blueprint bp, int margin) {
        BlockPos a = origin.offset(Blueprint.rotate(new BlockPos(-margin, 0, -margin), rot));
        BlockPos b = origin.offset(Blueprint.rotate(new BlockPos(bp.w - 1 + margin, bp.h, bp.d - 1 + margin), rot));
        return BoundingBox.fromCorners(a, b);
    }

    private static boolean overlaps(BlockPos o1, Rotation r1, Blueprint b1, BlockPos o2, Rotation r2, Blueprint b2) {
        return box(o1, r1, b1, 1).intersects(box(o2, r2, b2, 1));
    }

    // ================= plan → étapes =================

    @Nullable
    public static Blueprint blueprint(ServerLevel level, ColonyData.Colony c, Project p) {
        return BLUEPRINTS.computeIfAbsent(p, k -> blueprint(level, c, p.type, p.job, p.seed, p.level));
    }

    /**
     * Le plan d'un bâtiment de la Guilde à son niveau : niveau 1, la palette du village (bois, pavés) ; à partir du
     * niveau 2, celle de la ville (soubassement en pierre taillée, chemins pavés). Même graine = même plan.
     */
    @Nullable
    public static Blueprint blueprint(ServerLevel level, ColonyData.Colony c, BuildingType type, @Nullable JobType job, long seed, int lvl) {
        Palette pal = Palette.forBiome(level.getBiome(c.hall), lvl >= 2);
        return type.blueprint(pal, seed, job);
    }

    public static List<Step> steps(ServerLevel level, ColonyData.Colony c, Project p) {
        List<Step> cached = STEPS.get(p);
        if (cached != null) return cached;
        Blueprint bp = blueprint(level, c, p);
        List<Step> out = new ArrayList<>();
        if (bp == null) return out;
        // 1) dégager (de haut en bas)
        if (bp.clearAbove) {
            for (int y = bp.h + 4; y >= 1; y--) {
                for (int x = 0; x < bp.w; x++) for (int z = 0; z < bp.d; z++) {
                    BlockState want = bp.get(x, y, z);
                    if (want != null && !want.isAir()) continue;
                    out.add(new Step(world(p, x, y, z), null, false));
                }
            }
        }
        // 2) fondations (jusqu'au sol actuel)
        if (bp.foundation) {
            for (int x = 0; x < bp.w; x++) for (int z = 0; z < bp.d; z++) {
                for (int y = -1; y >= -8; y--) {
                    BlockPos w = world(p, x, y, z);
                    BlockState s = level.getBlockState(w);
                    if (!s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced() && !s.is(BlockTags.LEAVES)) break;
                    out.add(new Step(w, bp.foundationBlock, true));
                }
            }
            for (int x = 0; x < bp.w; x++) for (int z = 0; z < bp.d; z++) {
                if (bp.get(x, 0, z) == null) out.add(new Step(world(p, x, 0, z), bp.foundationBlock, true));
            }
        }
        // 3) les blocs du plan : d'abord les blocs pleins, couche par couche, puis ce qui s'accroche
        List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(bp.blocks().entrySet());
        entries.sort(Comparator.<Map.Entry<BlockPos, BlockState>>comparingInt(e -> attachment(e.getValue()) ? 1 : 0)
                .thenComparingInt(e -> e.getKey().getY()));
        for (var e : entries) {
            BlockState s = e.getValue();
            if (s.isAir()) {
                out.add(new Step(world(p, e.getKey().getX(), e.getKey().getY(), e.getKey().getZ()), null, false));
                continue;
            }
            if (secondary(s)) continue;
            BlockPos w = world(p, e.getKey().getX(), e.getKey().getY(), e.getKey().getZ());
            Block sub = SUBSTITUTES.get(s.getBlock());
            if (sub != null) s = sub.withPropertiesOf(s);
            out.add(new Step(w, s.rotate(level, w, p.rotation), false));
        }
        STEPS.put(p, out);
        return out;
    }

    static BlockPos world(Project p, int x, int y, int z) {
        return p.origin.offset(Blueprint.rotate(new BlockPos(x, y, z), p.rotation));
    }

    /** Moitiés posées avec leur partenaire (haut de porte, pied de lit, haut de grande fleur). */
    public static boolean secondary(BlockState s) {
        if (s.getBlock() instanceof BedBlock) return s.getValue(BedBlock.PART) == BedPart.FOOT;
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) return s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
        return false;
    }

    static boolean attachment(BlockState s) {
        Block b = s.getBlock();
        return !s.isSolidRender(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO) || b instanceof DoorBlock
                || b instanceof BedBlock || b instanceof CropBlock;
    }

    /** L'objet qu'il faut pour poser ce bloc (null : gratuit). Lits et laine : n'importe quelle couleur (voir {@link #accepts}). */
    @Nullable
    public static Item itemFor(BlockState s) {
        Block b = s.getBlock();
        if (s.isAir() || b == Blocks.WATER || b == Blocks.FARMLAND) return null;
        if (b instanceof BedBlock) return Items.WHITE_BED;
        if (s.is(BlockTags.WOOL)) return Items.WHITE_WOOL;
        if (b == Blocks.GRASS_BLOCK || b == Blocks.DIRT_PATH || b == Blocks.COARSE_DIRT || b == Blocks.PODZOL) return Items.DIRT;
        Item it = b.asItem();
        return it == Items.AIR ? null : it;
    }

    /** Familles de matériaux interchangeables : n'importe quel bois, n'importe quelle couleur. */
    private record Family(net.minecraft.tags.TagKey<Item> items, net.minecraft.tags.TagKey<Block> blocks) {}

    private static final List<Family> FAMILIES = List.of(
            new Family(net.minecraft.tags.ItemTags.BEDS, BlockTags.BEDS),
            new Family(net.minecraft.tags.ItemTags.WOOL, BlockTags.WOOL),
            new Family(net.minecraft.tags.ItemTags.WOOL_CARPETS, BlockTags.WOOL_CARPETS),
            new Family(net.minecraft.tags.ItemTags.LOGS, BlockTags.LOGS),
            new Family(net.minecraft.tags.ItemTags.PLANKS, BlockTags.PLANKS),
            new Family(net.minecraft.tags.ItemTags.WOODEN_STAIRS, BlockTags.WOODEN_STAIRS),
            new Family(net.minecraft.tags.ItemTags.WOODEN_SLABS, BlockTags.WOODEN_SLABS),
            new Family(net.minecraft.tags.ItemTags.WOODEN_FENCES, BlockTags.WOODEN_FENCES),
            new Family(net.minecraft.tags.ItemTags.FENCE_GATES, BlockTags.FENCE_GATES),
            new Family(net.minecraft.tags.ItemTags.WOODEN_DOORS, BlockTags.WOODEN_DOORS),
            new Family(net.minecraft.tags.ItemTags.WOODEN_TRAPDOORS, BlockTags.WOODEN_TRAPDOORS),
            new Family(net.minecraft.tags.ItemTags.WOODEN_PRESSURE_PLATES, BlockTags.WOODEN_PRESSURE_PLATES));

    @Nullable
    private static Family family(Item item) {
        for (Family f : FAMILIES) if (item.builtInRegistryHolder().is(f.items)) return f;
        return null;
    }

    @Nullable
    private static Family family(BlockState s) {
        for (Family f : FAMILIES) if (s.is(f.blocks)) return f;
        return null;
    }

    /** Les objets qui conviennent pour ce matériau. */
    public static java.util.function.Predicate<net.minecraft.world.item.ItemStack> accepts(Item rep) {
        Family f = family(rep);
        if (f != null) return st -> st.is(f.items);
        return st -> st.is(rep);
    }

    /** L'objet voulu puis ses équivalents (pour les fabriquer ou les acheter). */
    public static List<Item> alternatives(Item rep) {
        List<Item> out = new ArrayList<>();
        out.add(rep);
        Family f = family(rep);
        if (f != null) {
            net.minecraft.core.registries.BuiltInRegistries.ITEM.getTag(f.items).ifPresent(set -> {
                for (var h : set) if (h.value() != rep && h.value() != Items.AIR) out.add(h.value());
            });
        }
        return out;
    }

    /** Le bloc à poser avec l'objet réellement utilisé (essence du bois, couleur du lit ou de la laine). */
    public static BlockState withItem(BlockState s, Item used) {
        Block b = Block.byItem(used);
        if (s.is(BlockTags.WOOL)) return s; // la toile est teinte à la couleur du plan (auvent rouge et blanc)
        Family f = family(s);
        if (f != null && b.defaultBlockState().is(f.blocks)) return b.withPropertiesOf(s);
        return s;
    }

    public static boolean optional(BlockState s) {
        Block b = s.getBlock();
        return OPTIONAL.contains(b) || b instanceof CropBlock || b instanceof DoublePlantBlock
                || s.is(BlockTags.BANNERS) || s.is(BlockTags.WOOL_CARPETS) || s.is(BlockTags.CANDLES)
                || s.is(BlockTags.SMALL_FLOWERS);
    }

    /** L'étape est-elle déjà réalisée dans le monde ? */
    public static boolean satisfied(ServerLevel level, Step s) {
        BlockState cur = level.getBlockState(s.pos);
        if (s.state == null) return cur.isAir() || (cur.canBeReplaced() && cur.getFluidState().isEmpty() && !cur.is(Blocks.WATER));
        if (s.foundation) return !cur.isAir() && cur.getFluidState().isEmpty() && !cur.canBeReplaced() && !cur.is(BlockTags.LEAVES);
        if (s.state.is(Blocks.GLASS_PANE) && cur.is(BlockTags.WOODEN_FENCES)) return true; // fenêtre à claire-voie
        Family f = family(s.state);
        if (f != null) return cur.is(f.blocks);
        return cur.getBlock() == s.state.getBlock();
    }

    // ================= fin de chantier =================

    /** Après une construction : un chemin de la porte vers l'hôtel de ville, emprise du manoir… */
    public static void finish(ServerLevel level, ColonyData.Colony c, Project p, @Nullable BuildOrder order) {
        Blueprint bp = blueprint(level, c, p);
        if (order != null) order.built++;
        if (bp != null && p.type != BuildingType.UPGRADE) {
            if (p.type == BuildingType.MANOR) c.manors.add(box(p.origin, p.rotation, bp, 0));
            BlockPos door = world(p, bp.doorX, 0, -1);
            layPath(level, door, c.hall);
        }
        if (p.guildId < 0) { // la Guilde des bâtisseurs annonce elle-même la fin (qui a bâti, qui a payé)
            PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.build_done",
                    p.type.displayName(p.job)).withStyle(ChatFormatting.GREEN));
        }
        c.project = null;
        STEPS.remove(p);
        BLUEPRINTS.remove(p);
        ColonyData.get(level).markDirty();
    }

    /** Trace un chemin de terre battue depuis {@code from} vers {@code to}, jusqu'à un chemin existant. */
    public static void layPath(ServerLevel level, BlockPos from, BlockPos to) {
        int x = from.getX(), z = from.getZ();
        for (int i = 0; i < 48; i++) {
            if (Math.abs(x - to.getX()) + Math.abs(z - to.getZ()) <= 3) return;
            int y = ground(level, x, z);
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (i > 1 && isPath(s)) return;
            if ((s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL))
                    && level.getBlockState(p.above()).canBeReplaced()) {
                if (!level.getBlockState(p.above()).isAir()) level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(p, Blocks.DIRT_PATH.defaultBlockState(), 3);
            } else if (!natural(s) && i > 1) {
                return; // une construction : on s'arrête
            }
            int dx = to.getX() - x, dz = to.getZ() - z;
            if (Math.abs(dx) >= Math.abs(dz)) x += Integer.signum(dx);
            else z += Integer.signum(dz);
        }
    }

    // ================= améliorations d'atelier =================

    public record Cost(Item item, int count) {}

    public static List<Cost> upgradeCost(int toLevel) {
        return toLevel >= 3
                ? List.of(new Cost(Items.COBBLESTONE, 48), new Cost(Items.IRON_INGOT, 16), new Cost(Items.GOLD_INGOT, 4))
                : List.of(new Cost(Items.COBBLESTONE, 24), new Cost(Items.IRON_INGOT, 6));
    }
}
