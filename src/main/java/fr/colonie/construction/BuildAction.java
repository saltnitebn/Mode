package fr.colonie.construction;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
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
        if (c == null || c.npcOwned) return 0;
        Project p = c.project;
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
            BuildOrder o = ConstructionService.current(level, c);
            if (o == null) return Status.SUCCESS;
            Project p = ConstructionService.plan(level, c, o);
            if (p == null) {
                o.blockedUntil = fr.colonie.npc.NpcInteractions.today(level) + 1;
                ColonyData.get(level).markDirty();
                PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.build_no_room",
                        o.type.displayName(o.job), o.placement.displayName()).withStyle(ChatFormatting.YELLOW));
                return Status.FAILURE;
            }
            c.project = p;
            ColonyData.get(level).markDirty();
            PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.build_start",
                    p.type.displayName(p.job), p.origin.toShortString()).withStyle(ChatFormatting.AQUA));
        }
        Project p = c.project;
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
            ConstructionService.finish(level, c, p, ConstructionService.current(level, c));
            return Status.SUCCESS;
        }
        if (skipped >= 400) return Status.RUNNING;
        ConstructionService.Step s = steps.get(p.step);
        Item item = s.state() == null ? null : ConstructionService.itemFor(s.state());
        if (item != null && npc.count(ConstructionService.accepts(item)) == 0) {
            boolean optional = !s.foundation() && ConstructionService.optional(s.state());
            if (storesCount(c, item) > 0) {
                toFetch = needs(level, c, p, steps);
                if (!toFetch.isEmpty()) return Status.RUNNING;
                toFetch = null;
            }
            if (optional) {
                p.step++;
                return Status.RUNNING;
            }
            warnMissing(level, c, p, item);
            p.missing = item;
            int need = 0;
            for (int k = p.step; k < steps.size() && k < p.step + 400; k++) {
                var t = steps.get(k);
                if (t.state() != null && ConstructionService.itemFor(t.state()) == item && !ConstructionService.satisfied(level, t)) need++;
            }
            p.missingCount = Math.max(1, Math.min(64, need));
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
        perform(level, c, s, item);
        if (advance) p.step++;
        if (p.step % 20 == 0) ColonyData.get(level).markDirty();
        double speed = Math.max(0.3, npc.workEfficiency());
        cooldown = Math.max(2, (int) Math.round(ColonieConfig.BUILD_TICKS_PER_BLOCK.get() / speed));
        return Status.RUNNING;
    }

    @Nullable
    private BlockPos stand, standFor;

    /** Dernier avertissement par colonie et par matériau (pas plus d'un toutes les 2 minutes). */
    private static final Map<String, Long> WARNED = new java.util.HashMap<>();

    private static void warnMissing(ServerLevel level, ColonyData.Colony c, Project p, Item item) {
        String key = c.hall.asLong() + ":" + item;
        long now = level.getGameTime();
        Long last = WARNED.get(key);
        if (last != null && now - last < 2400) return;
        WARNED.put(key, now);
        PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.build_missing",
                p.type.displayName(p.job), item.getDescription()).withStyle(ChatFormatting.GOLD));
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
            for (Map.Entry<Item, Integer> e : toFetch.entrySet()) {
                var ok = ConstructionService.accepts(e.getKey());
                int have = npc.count(ok);
                int want = e.getValue() - have;
                // les lits ne s'empilent pas : un emplacement par lit
                for (int guard = 0; want > 0 && npc.emptySlots() > 2 && guard < 16; guard++) {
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

    private void perform(ServerLevel level, ColonyData.Colony c, ConstructionService.Step s, @Nullable Item item) {
        BlockPos pos = s.pos();
        BlockState cur = level.getBlockState(pos);
        npc.swing(InteractionHand.MAIN_HAND);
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
        npc.record().skills().addXp(Skill.CONSTRUCTION, 3);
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
            warnMissing(level, c, p, k.item());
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
        PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.hut_upgraded",
                p.job == null ? Component.empty() : p.job.displayName(), to).withStyle(ChatFormatting.GREEN));
        // l'ordre reste actif tant qu'il reste des ateliers de ce métier à améliorer
        c.project = null;
        ColonyData.get(level).markDirty();
        return Status.SUCCESS;
    }
}
