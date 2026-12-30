package fr.colonie.construction;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.HallMenu;
import fr.colonie.colony.Economy;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.population.PopulationService;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le bâtisseur au travail : il prend l'ordre suivant, choisit l'emplacement, puis avance le chantier bloc par
 * bloc. Il va chercher les matériaux dans son coffre ou à l'hôtel de ville ; s'il en manque, il le signale
 * (et essaie de les fabriquer ou de les acheter, voir {@link fr.colonie.ai.Candidates}).
 */
public class BuildAction extends Action {
    private static final int LOOKAHEAD = 40;

    private int cooldown;
    @Nullable
    private Map<Item, Integer> toFetch;
    private int workTicks;

    public BuildAction(ColonistEntity npc) {
        super(npc);
    }

    private ServerLevel level() {
        return (ServerLevel) npc.level();
    }

    @Override
    public double score() {
        ColonyData.Colony c = npc.colony();
        if (c == null) return 0;
        Project p = c.project;
        // Guilde des bâtisseurs : les commandes payées passent avant les ordres classiques, dans toutes les villes
        boolean guild = p != null ? p.guildId >= 0 : Guild.next(c) != null;
        if (guild) return guildScore(c, p);
        if (c.npcOwned) return 0;
        if (p == null) return ConstructionService.current(level(), c) == null ? 0 : 0.5;
        if (p.missing != null && npc.count(ConstructionService.accepts(p.missing)) == 0 && storesCount(c, p.missing) == 0) return 0.05;
        return 0.55;
    }

    @Override
    public String key() {
        return "build";
    }

    @Override
    public Component detail() {
        ColonyData.Colony c = npc.colony();
        if (c == null || c.project == null) return null;
        return c.project.type.displayName(c.project.job);
    }

    private int storesCount(ColonyData.Colony c, Item item) {
        int n = 0;
        var ok = ConstructionService.accepts(item);
        Container hall = WorkSite.container(npc.level(), c.hall);
        if (hall != null) n += Economy.count(hall, ok);
        Container own = WorkSite.ownChest(npc);
        if (own != null) n += Economy.count(own, ok);
        return n;
    }

    @Override
    protected Status tick() {
        ServerLevel level = level();
        ColonyData.Colony c = npc.colony();
        if (c == null) return Status.FAILURE;
        if (c.project == null) {
            ProjectOrder g = Guild.next(c);
            if (g != null) {
                if (!foreman(level, c) || !buildingHours(level)) return Status.SUCCESS;
                Project gp = Guild.start(level, c, g);
                c.project = gp;
                ColonyData.get(level).markDirty();
                Guild.announce(level, c, Component.translatable("guild.colonie.started", g.displayName(),
                        npc.record().fullName(), gp.origin.toShortString()).withStyle(ChatFormatting.AQUA));
                SiteLife.setUp(level, c, gp, g, npc);
            } else if (c.npcOwned) {
                return Status.SUCCESS;
            }
        }
        if (c.project == null) {
            BuildOrder o = ConstructionService.current(level, c);
            if (o == null) return Status.SUCCESS;
            Project p = ConstructionService.plan(level, c, o);
            if (p == null) {
                o.blockedUntil = fr.colonie.npc.NpcInteractions.today(level) + 1;
                ColonyData.get(level).markDirty();
                HallMenu.ping(level, c);
                return Status.FAILURE;
            }
            c.project = p;
            ColonyData.get(level).markDirty();
            PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.build_start",
                    p.type.displayName(p.job), p.origin.toShortString()).withStyle(ChatFormatting.AQUA));
        }
        Project p = c.project;
        ProjectOrder order = p.guildId >= 0 ? Guild.byId(c, p.guildId) : null;
        if (p.guildId >= 0) {
            if (order == null) { // commande annulée entre-temps
                SiteLife.packUp(level, c, p, npc);
                c.project = null;
                ColonyData.get(level).markDirty();
                return Status.SUCCESS;
            }
            if (!foreman(level, c)) return help(level, c, p);
            // de jour (7 h – 18 h) et pas sous l'orage : sinon le chantier attend
            if (!buildingHours(level)) return Status.SUCCESS;
        }
        if (p.type == BuildingType.UPGRADE) return upgrade(level, c, p);

        // ravitaillement en cours
        if (toFetch != null) return fetch(c);

        List<ConstructionService.Step> steps = ConstructionService.steps(level, c, p);
        // sauter ce qui est déjà fait
        int skipped = 0;
        while (p.step < steps.size() && skipped < 400 && ConstructionService.satisfied(level, steps.get(p.step))) {
            p.step++;
            skipped++;
        }
        if (p.step >= steps.size()) {
            if (order != null) {
                finishGuild(level, c, p, order);
                return Status.SUCCESS;
            }
            ConstructionService.finish(level, c, p, ConstructionService.current(level, c));
            return Status.SUCCESS;
        }
        if (skipped >= 400) return Status.RUNNING;
        ConstructionService.Step s = steps.get(p.step);
        Item item = s.state() == null ? null : ConstructionService.itemFor(s.state());
        if (item != null && s.state().is(Blocks.GLASS_PANE) && p.level < 3 && npc.count(ConstructionService.accepts(item)) == 0 && storesCount(c, item) == 0) {
            // pas de verre : une claire-voie en bois (un trou dans le mur, et la maison ne serait plus fermée : personne n'y logerait)
            s = new ConstructionService.Step(s.pos(), Blocks.OAK_FENCE.defaultBlockState(), false);
            item = ConstructionService.itemFor(s.state());
            if (npc.count(ConstructionService.accepts(item)) == 0 && storesCount(c, item) > 0) {
                toFetch = new LinkedHashMap<>(Map.of(item, 4));
                return Status.RUNNING;
            }
        }
        if (item != null && npc.count(ConstructionService.accepts(item)) == 0) {
            // au niveau 3, les décorations ne sont plus facultatives (finitions complètes)
            boolean optional = !s.foundation() && ConstructionService.optional(s.state()) && p.level < 3;
            if (storesCount(c, item) > 0) {
                toFetch = needs(level, c, p, steps);
                if (!toFetch.isEmpty()) return Status.RUNNING;
                toFetch = null;
            }
            if (order != null && !optional) return guildMaterial(level, c, p, order, steps, item);
            if (optional) {
                p.step++;
                return Status.RUNNING;
            }
            int need = 0;
            for (int k = p.step; k < steps.size() && k < p.step + 400; k++) {
                var t = steps.get(k);
                if (t.state() != null && ConstructionService.itemFor(t.state()) == item && !ConstructionService.satisfied(level, t)) need++;
            }
            p.lacks(item, Math.max(1, Math.min(64, need)), level.getGameTime());
            // en attendant, il avance ce qu'il peut plus loin dans le chantier
            int j = deferred(level, c, steps, p.step + 1);
            if (j < 0) return Status.FAILURE;
            s = steps.get(j);
            item = s.state() == null ? null : ConstructionService.itemFor(s.state());
            if (item != null && npc.count(ConstructionService.accepts(item)) == 0) {
                toFetch = needs(level, c, steps, j);
                if (toFetch.isEmpty()) return Status.FAILURE;
                return Status.RUNNING;
            }
            return work(level, c, p, s, item, false);
        }
        p.missing = null;
        if (order != null && order.paused) resume(level, c, p, order);
        return work(level, c, p, s, item, true);
    }

    /** Une étape plus loin qu'on peut faire maintenant (matériau sur soi ou en réserve), ou -1. */
    private int deferred(ServerLevel level, ColonyData.Colony c, List<ConstructionService.Step> steps, int from) {
        for (int j = from; j < steps.size() && j < from + 600; j++) {
            ConstructionService.Step t = steps.get(j);
            if (ConstructionService.satisfied(level, t)) continue;
            Item it = t.state() == null ? null : ConstructionService.itemFor(t.state());
            if (it == null || npc.count(ConstructionService.accepts(it)) > 0 || storesCount(c, it) > 0) return j;
        }
        return -1;
    }

    private Status work(ServerLevel level, ColonyData.Colony c, Project p, ConstructionService.Step s, @Nullable Item item, boolean advance) {
        if (!inReach(s.pos())) {
            if (standFor == null || !standFor.equals(s.pos())) {
                standFor = s.pos();
                stand = findStand(level, s.pos());
            }
            BlockPos goal = stand != null ? stand : s.pos();
            if (!moveNear(goal, 1.5)) return moveTicks() > 900 ? Status.FAILURE : Status.RUNNING;
        }
        npc.getLookControl().setLookAt(s.pos().getX() + 0.5, s.pos().getY() + 0.5, s.pos().getZ() + 0.5);
        if (--cooldown > 0) return Status.RUNNING;
        perform(level, c, s, item, p.guildId >= 0);
        if (advance) p.step++;
        if (p.step % 20 == 0) ColonyData.get(level).markDirty();
        if (p.guildId >= 0) {
            ProjectOrder order = Guild.byId(c, p.guildId);
            // environ un bloc par seconde, +50 % par bâtisseur de plus dans la ville
            cooldown = Math.max(2, (int) Math.round(20 / Guild.speed(Guild.builders(level, c))));
            if (order != null) guildProgress(level, c, p, order, s);
            return Status.RUNNING;
        }
        double speed = Math.max(0.3, npc.workEfficiency());
        cooldown = Math.max(2, (int) Math.round(ColonieConfig.BUILD_TICKS_PER_BLOCK.get() / speed));
        return Status.RUNNING;
    }

    @Nullable
    private BlockPos stand, standFor;

    /** Dernier rappel par colonie et par matériau (pas plus d'un toutes les 10 minutes) ; le détail est au menu de l'hôtel de ville. */
    private static final Map<String, Long> WARNED = new java.util.HashMap<>();

    private static void warnMissing(ServerLevel level, ColonyData.Colony c, Item item) {
        String key = c.hall.asLong() + ":" + item;
        long now = level.getGameTime();
        Long last = WARNED.get(key);
        if (last != null && now - last < 12000) return;
        WARNED.put(key, now);
        HallMenu.ping(level, c);
    }

    private boolean inReach(BlockPos pos) {
        return npc.getEyePosition().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) <= 8 * 8;
    }

    /** Une case où se tenir pour atteindre {@code target} : au sol, la plus proche possible. */
    @Nullable
    private static BlockPos findStand(ServerLevel level, BlockPos target) {
        for (int r = 1; r <= 6; r++) {
            for (int dy = -12; dy <= 1; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        BlockPos p = target.offset(dx, dy, dz);
                        if (WorkSite.standable(level, p) && p.distSqr(target) <= 12 * 12) return p;
                    }
                }
            }
        }
        return null;
    }

    /** Ce qu'il faut pour les prochaines étapes (et que l'on peut emporter). */
    private Map<Item, Integer> needs(ServerLevel level, ColonyData.Colony c, Project p, List<ConstructionService.Step> steps) {
        return needs(level, c, steps, p.step);
    }

    private Map<Item, Integer> needs(ServerLevel level, ColonyData.Colony c, List<ConstructionService.Step> steps, int from) {
        Map<Item, Integer> m = new LinkedHashMap<>();
        for (int i = from; i < steps.size() && m.size() < 8 && i < from + LOOKAHEAD * 3; i++) {
            ConstructionService.Step s = steps.get(i);
            if (s.state() == null || ConstructionService.satisfied(level, s)) continue;
            Item it = ConstructionService.itemFor(s.state());
            if (it == null || storesCount(c, it) == 0) continue; // on ne va chercher que ce qui existe
            m.merge(it, 1, Integer::sum);
            if (m.values().stream().mapToInt(Integer::intValue).sum() >= LOOKAHEAD) break;
        }
        return m;
    }

    /** Va chercher les matériaux : son coffre d'abord, puis l'hôtel de ville. */
    private Status fetch(ColonyData.Colony c) {
        BlockPos own = WorkSite.utility(npc, WorkSite.Utility.CHEST);
        Container ownC = WorkSite.ownChest(npc);
        boolean ownHas = ownC != null && toFetch.keySet().stream().anyMatch(it -> Economy.count(ownC, ConstructionService.accepts(it)) > 0);
        BlockPos target = ownHas ? own : c.hall;
        if (!moveNear(target, 3.0)) return moveTicks() > 900 ? Status.FAILURE : Status.RUNNING;
        Container from = ownHas ? ownC : WorkSite.container(npc.level(), c.hall);
        if (from != null) {
            makeRoom(from);
            for (Map.Entry<Item, Integer> e : toFetch.entrySet()) {
                var ok = ConstructionService.accepts(e.getKey());
                int have = npc.count(ok);
                int want = e.getValue() - have;
                // les lits ne s'empilent pas : un emplacement par lit
                for (int guard = 0; want > 0 && npc.emptySlots() > 0 && guard < 16; guard++) {
                    ItemStack got = Economy.take(from, ok, want);
                    if (got.isEmpty()) break;
                    want -= got.getCount();
                    npc.storeItem(got);
                }
            }
        }
        if (ownHas) {
            // on repassera par l'hôtel de ville si besoin
            toFetch.entrySet().removeIf(e -> npc.count(ConstructionService.accepts(e.getKey())) >= e.getValue());
            if (!toFetch.isEmpty()) return Status.RUNNING;
        }
        toFetch = null;
        return Status.RUNNING;
    }

    /**
     * Le sac plein de terre et de pierres des chantiers d'avant, il ne pouvait plus rien prendre : il allait et venait sans
     * poser un bloc. Il laisse donc ce qui ne sert pas à ce ravitaillement là où il se sert.
     */
    private void makeRoom(Container at) {
        if (npc.emptySlots() > 4) return;
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (!(s.getItem() instanceof net.minecraft.world.item.BlockItem)) continue;
            if (toFetch.keySet().stream().anyMatch(it -> ConstructionService.accepts(it).test(s))) continue;
            npc.getInventory().setItem(i, Economy.insert(at, s));
        }
    }

    private void perform(ServerLevel level, ColonyData.Colony c, ConstructionService.Step s, @Nullable Item item, boolean guild) {
        BlockPos pos = s.pos();
        BlockState cur = level.getBlockState(pos);
        npc.swing(InteractionHand.MAIN_HAND);
        if (guild && !cur.isAir() && cur.getFluidState().isEmpty() && !cur.is(BlockTags.LEAVES) && !cur.canBeReplaced()) {
            // Guilde : ce qu'on démonte (ancien bâtiment amélioré, souche, rocher) va au grenier, rien ne se perd
            Item drop = cur.is(Blocks.STONE) ? Items.COBBLESTONE : cur.is(Blocks.GRASS_BLOCK) ? Items.DIRT : cur.getBlock().asItem();
            level.destroyBlock(pos, false, npc);
            if (drop != Items.AIR) {
                Container hall = WorkSite.container(level, c.hall);
                ItemStack rest = new ItemStack(drop);
                if (hall != null) rest = Economy.insert(hall, rest);
                if (!rest.isEmpty()) npc.storeItem(rest);
            }
            cur = level.getBlockState(pos);
            if (s.state() == null) {
                npc.practice(1);
                return;
            }
        }
        if (s.state() == null) {
            // dégager : bûches et pierre vont au grenier, le reste disparaît
            Item drop = cur.getBlock().asItem();
            level.destroyBlock(pos, false, npc);
            if (cur.is(BlockTags.LOGS) || cur.is(Blocks.COBBLESTONE) || cur.is(Blocks.STONE) || cur.is(Blocks.DIRT) || cur.is(Blocks.GRASS_BLOCK)) {
                ItemStack st = new ItemStack(cur.is(Blocks.STONE) ? Items.COBBLESTONE : cur.is(Blocks.GRASS_BLOCK) ? Items.DIRT : drop);
                Container hall = WorkSite.container(level, c.hall);
                if (hall != null) Economy.insert(hall, st);
            }
            npc.practice(1);
            return;
        }
        BlockState state = s.state();
        if (item != null) {
            var ok = ConstructionService.accepts(item);
            Item used = item;
            for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
                ItemStack st = npc.getInventory().getItem(i);
                if (ok.test(st)) {
                    used = st.getItem();
                    break;
                }
            }
            final Item u = used;
            npc.remove(st -> st.is(u), 1);
            state = ConstructionService.withItem(state, used);
        }
        if (!cur.isAir() && !cur.canBeReplaced()) level.destroyBlock(pos, false, npc);
        Block b = state.getBlock();
        if (b instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
            // les deux moitiés d'un coup, sans recalcul de forme (sinon la tête seule se casse)
            BlockPos foot = pos.relative(state.getValue(BedBlock.FACING).getOpposite());
            level.setBlock(foot, state.setValue(BedBlock.PART, BedPart.FOOT), 2 | 16);
            level.setBlock(pos, state, 2 | 16);
        } else if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) {
            level.setBlock(pos.above(), state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), 2 | 16);
            level.setBlock(pos, state, 2 | 16);
        } else {
            BlockState placed = Block.updateFromNeighbourShapes(state, level, pos);
            level.setBlock(pos, placed.isAir() ? state : placed, 3);
        }
        var sound = state.getSoundType();
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1f) / 2f, sound.getPitch() * 0.8f);
        if (guild) SiteLife.hammer(level, pos, state);
        npc.record().skills().addXp(Skill.CONSTRUCTION, 3);
    }

    // ---------------- Guilde des bâtisseurs ----------------

    /** De jour (7 h – 18 h) et pas sous l'orage (la pluie forte) : les heures du chantier. */
    private static boolean buildingHours(ServerLevel level) {
        return fr.colonie.ai.WorkDay.workTime(level) && !level.isThundering();
    }

    /**
     * Le chef de chantier : un seul bâtisseur pose les blocs (le premier de la ville) ; les autres l'aident, ce qui
     * accélère le chantier de 50 % chacun.
     */
    private boolean foreman(ServerLevel level, ColonyData.Colony c) {
        java.util.UUID first = null;
        for (fr.colonie.npc.NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.job() != fr.colonie.colony.JobType.BUILDER || r.status() != fr.colonie.npc.NpcRecord.Status.VIVANT) continue;
            if (!(level.getEntity(r.id()) instanceof ColonistEntity)) continue;
            if (first == null || r.id().compareTo(first) < 0) first = r.id();
        }
        return first == null || first.equals(npc.getUUID());
    }

    private double guildScore(ColonyData.Colony c, @Nullable Project p) {
        ServerLevel level = level();
        if (!buildingHours(level)) return 0;
        if (!foreman(level, c)) return p == null ? 0 : 0.5; // les aides vont au chantier
        if (p != null && p.missing != null && npc.count(ConstructionService.accepts(p.missing)) == 0 && storesCount(c, p.missing) == 0) {
            // chantier en pause : il essaie de fabriquer ou d'acheter (voir Candidates), et revient voir toutes les 30 s
            return level.getGameTime() % 600 < 20 ? 0.55 : 0.05;
        }
        return 0.55;
    }

    /** Un aide : il se tient près du chantier et donne des coups de marteau (le chef de chantier en va plus vite). */
    private Status help(ServerLevel level, ColonyData.Colony c, Project p) {
        if (!buildingHours(level)) return Status.SUCCESS;
        BlockPos at = p.type == BuildingType.UPGRADE ? p.origin : p.origin.offset(2, 0, 2);
        if (!moveNear(at, 5.0)) return moveTicks() > 900 ? Status.FAILURE : Status.RUNNING;
        npc.getLookControl().setLookAt(at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
        if (++workTicks % 15 == 0) {
            npc.swing(InteractionHand.MAIN_HAND);
            level.playSound(null, npc.blockPosition(), net.minecraft.sounds.SoundEvents.ANVIL_STEP, SoundSource.BLOCKS, 0.25f, 1.7f);
        }
        return workTicks > 1200 ? Status.SUCCESS : Status.RUNNING;
    }

    /**
     * Un matériau manque sur un chantier de la Guilde : exactement la chaîne des réparations. Son coffre et le
     * grenier ont déjà été vus ; puis les débris autour du chantier, puis l'achat à l'échoppe sur le trésor ; sinon
     * il le fabrique ou l'achète à un habitant (voir {@link fr.colonie.ai.Candidates}), et le chantier se met en
     * pause avec une bulle au-dessus de sa tête : « Il me manque 12 pierres ».
     */
    private Status guildMaterial(ServerLevel level, ColonyData.Colony c, Project p, ProjectOrder order,
                                 List<ConstructionService.Step> steps, Item item) {
        var ok = ConstructionService.accepts(item);
        int need = 0;
        for (int k = p.step; k < steps.size() && k < p.step + 400; k++) {
            var t = steps.get(k);
            if (t.state() != null && ConstructionService.itemFor(t.state()) == item && !ConstructionService.satisfied(level, t)) need++;
        }
        need = Math.max(1, Math.min(64, need));
        // 1) les débris tombés autour du chantier
        net.minecraft.world.entity.item.ItemEntity debris = RepairAction.debrisNear(level, npc, c,
                new net.minecraft.world.phys.AABB(p.origin).inflate(16, 8, 16), ok);
        if (debris != null) {
            if (moveNear(debris.blockPosition(), 1.5) || npc.distanceToSqr(debris) < 2.5) {
                ItemStack st = debris.getItem().copy();
                debris.discard();
                npc.storeItem(st);
            } else if (moveTicks() > 400) {
                return Status.FAILURE;
            }
            return Status.RUNNING;
        }
        // 2) l'échoppe de la ville, payée sur le trésor
        BlockPos stall = RepairAction.stallFor(npc, level, c, ok);
        if (stall != null) {
            if (!moveNear(stall, 2.5)) return moveTicks() > 900 ? Status.FAILURE : Status.RUNNING;
            RepairAction.buyAt(npc, level, c, stall, ok, Math.min(16, need));
            return Status.RUNNING;
        }
        // 3) le fabriquer ou l'acheter à un habitant (Candidates) : le chantier attend
        p.lacks(item, need, level.getGameTime());
        return Status.SUCCESS;
    }

    /** Il a cherché partout sans trouver : le seigneur est prévenu et le chantier de la Guilde affiche ce qui manque. */
    public static void warnIfStuck(ColonistEntity npc, ColonyData.Colony c) {
        Project p = c.project;
        if (p == null || !(npc.level() instanceof ServerLevel level) || !p.stuck(level.getGameTime())) return;
        Item item = p.missing;
        int need = p.missingCount;
        warnMissing(level, c, item);
        ProjectOrder order = p.guildId >= 0 ? Guild.byId(c, p.guildId) : null;
        if (order != null && (!order.paused || !order.missing.startsWith(need + " "))) {
            order.paused = true;
            order.missing = need + " × " + item.getDescription().getString();
            ColonyData.get(level).markDirty();
            SiteLife.updateSign(level, p, order);
            // la bulle au-dessus de sa tête (son nom affiché commence toujours par son nom complet)
            npc.setCustomName(Component.literal(npc.record().fullName() + " – ").append(
                    Component.translatable("guild.colonie.bubble", need, item.getDescription()).withStyle(ChatFormatting.GOLD)));
            npc.setCustomNameVisible(true);
        }
    }

    /** Le matériau est arrivé : le chantier reprend, la bulle disparaît. */
    private void resume(ServerLevel level, ColonyData.Colony c, Project p, ProjectOrder order) {
        order.paused = false;
        order.missing = "";
        npc.refreshName();
        SiteLife.updateSign(level, p, order);
        ColonyData.get(level).markDirty();
        Guild.announce(level, c, Component.translatable("guild.colonie.resumed", order.displayName()).withStyle(ChatFormatting.AQUA));
    }

    /** Après chaque bloc : le %, le salaire gagné, le panneau, les échafaudages, les passants. */
    private void guildProgress(ServerLevel level, ColonyData.Colony c, Project p, ProjectOrder order, ConstructionService.Step s) {
        List<ConstructionService.Step> steps = ConstructionService.steps(level, c, p);
        int pct = steps.isEmpty() ? 100 : Math.min(99, p.step * 100 / steps.size());
        if (pct != order.progress) {
            Guild.progress(level, c, order, pct, npc);
            SiteLife.updateSign(level, p, order);
        }
        if (p.step % 8 == 0) SiteLife.scaffold(level, c, p, npc, s.pos().getY() - p.origin.getY());
        if (p.step % 3 == 0) SiteLife.onlookers(level, s.pos(), 10);
    }

    /** Le dernier bloc est posé : fin du chantier, solde, inauguration, la palissade et le panneau disparaissent. */
    private void finishGuild(ServerLevel level, ColonyData.Colony c, Project p, ProjectOrder order) {
        SiteLife.packUp(level, c, p, npc);
        npc.refreshName();
        ConstructionService.finish(level, c, p, null); // chemin vers l'hôtel de ville, emprise du manoir
        Guild.complete(level, c, order, npc);
        SiteLife.inaugurate(level, c, p, order);
        c.project = null;
        ColonyData.get(level).markDirty();
    }

    // ---------------- amélioration d'atelier ----------------

    private Status upgrade(ServerLevel level, ColonyData.Colony c, Project p) {
        ColonyData.Hut hut = p.hut == null ? null : ColonyData.get(level).hut(p.hut);
        if (hut == null) {
            ConstructionService.finish(level, c, p, null);
            return Status.FAILURE;
        }
        int to = hut.level + 1;
        List<ConstructionService.Cost> cost = ConstructionService.upgradeCost(to);
        for (ConstructionService.Cost k : cost) {
            int have = npc.count(s -> s.is(k.item()));
            if (have >= k.count()) continue;
            if (storesCount(c, k.item()) >= k.count() - have) {
                if (toFetch == null) toFetch = new LinkedHashMap<>();
                toFetch.put(k.item(), k.count());
                continue;
            }
            warnMissing(level, c, k.item());
            p.missing = k.item();
            p.missingCount = k.count() - have;
            return Status.FAILURE;
        }
        if (toFetch != null) return fetch(c);
        p.missing = null;
        if (!moveNear(p.hut, 3.0)) return moveTicks() > 900 ? Status.FAILURE : Status.RUNNING;
        if (++workTicks % 10 == 0) npc.swing(InteractionHand.MAIN_HAND);
        if (workTicks < 200 / Math.max(0.3, npc.workEfficiency())) return Status.RUNNING;
        for (ConstructionService.Cost k : cost) npc.remove(s -> s.is(k.item()), k.count());
        hut.level = to;
        level.playSound(null, p.hut, net.minecraft.sounds.SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 1f, 1f);
        ProjectOrder order = p.guildId >= 0 ? Guild.byId(c, p.guildId) : null;
        if (order != null) {
            Guild.complete(level, c, order, npc);
            SiteLife.inaugurate(level, c, p, order);
            c.project = null;
            ColonyData.get(level).markDirty();
            return Status.SUCCESS;
        }
        PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.hut_upgraded",
                p.job == null ? Component.empty() : p.job.displayName(), to).withStyle(ChatFormatting.GREEN));
        // l'ordre reste actif tant qu'il reste des ateliers de ce métier à améliorer
        c.project = null;
        ColonyData.get(level).markDirty();
        return Status.SUCCESS;
    }
}
