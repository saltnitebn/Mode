package fr.colonie.construction;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.core.ColonieConfig;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.population.PopulationService;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import fr.colonie.social.Trades;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Le bâtisseur répare la ville : un creeper a sauté, une porte a été enfoncée… Il remet chaque bloc perdu tel
 * qu'il était (voir {@link Repairs}), en commençant par le bas. Rien ne se crée : il ramasse d'abord les débris
 * tombés autour, puis prend ce qu'il faut dans son coffre ou au grenier de l'hôtel de ville, et sinon l'achète
 * à l'échoppe avec l'argent du trésor. Chaque bloc remis lui est payé une pièce par le maire, le seigneur ou le
 * roi (sur le trésor de la ville). La réparation passe avant les chantiers neufs.
 */
public class RepairAction extends Action {
    /** Ce que le trésor paie au bâtisseur pour chaque bloc remis. */
    public static final int WAGE = 1;
    private static final String SKIP = "repair.skip";
    private static final String CHECK = "repair.check";

    private enum Phase { PICK, DEBRIS, FETCH, BUY, BUILD }

    private Phase phase = Phase.PICK;
    @Nullable
    private Repairs.Damage target;
    @Nullable
    private ItemEntity debris;
    @Nullable
    private BlockPos source;
    private int phaseTicks, cooldown;
    @Nullable
    private BlockPos stand, standFor;

    public RepairAction(ColonistEntity npc) {
        super(npc);
    }

    private ServerLevel level() {
        return (ServerLevel) npc.level();
    }

    @Override
    public double score() {
        if (!(npc.level() instanceof ServerLevel level)) return 0;
        ColonyData.Colony c = npc.colony();
        if (c == null || Repairs.get(level).count(c.hall) == 0) return 0;
        // le calcul (matériaux disponibles ?) est gardé une demi-minute
        Object memo = npc.brain().memory().get(CHECK);
        long now = level.getGameTime();
        if (memo instanceof long[] m && now - m[0] < 600) return m[1] == 1 ? 0.62 : 0;
        boolean doable = next(level, c) != null || findDebris(level, c) != null;
        npc.brain().memory().put(CHECK, new long[]{now, doable ? 1 : 0});
        return doable ? 0.62 : 0;
    }

    @Override
    public String key() {
        return "repair";
    }

    @Override
    public Component detail() {
        if (target == null) return null;
        return Component.translatable("work.colonie.repair", Repairs.placed(target.state()).getBlock().getName());
    }

    @Override
    protected Status tick() {
        ServerLevel level = level();
        ColonyData.Colony c = npc.colony();
        if (c == null) return Status.FAILURE;
        phaseTicks++;
        return switch (phase) {
            case PICK -> pick(level, c);
            case DEBRIS -> debris();
            case FETCH -> fetch(level, c);
            case BUY -> buy(level, c);
            case BUILD -> build(level, c);
        };
    }

    private void go(Phase p) {
        phase = p;
        phaseTicks = 0;
    }

    // ------------------------------------------------------------------ choix du prochain bloc

    private Status pick(ServerLevel level, ColonyData.Colony c) {
        Repairs rep = Repairs.get(level);
        if (rep.count(c.hall) == 0) {
            finish(level, c);
            return Status.SUCCESS;
        }
        // d'abord les débris : ce que l'explosion a fait tomber resservira
        if (npc.emptySlots() > 2) {
            debris = findDebris(level, c);
            if (debris != null) {
                go(Phase.DEBRIS);
                return Status.RUNNING;
            }
        }
        target = next(level, c);
        if (rep.count(c.hall) == 0) {
            finish(level, c); // les derniers blocs étaient déjà remis
            return Status.SUCCESS;
        }
        if (target == null) {
            npc.brain().memory().put(CHECK, new long[]{level.getGameTime(), 0});
            return Status.SUCCESS; // rien de faisable pour l'instant (matériau introuvable, ou hors d'atteinte)
        }
        Item m = Repairs.material(target.state());
        if (m == null || npc.count(ConstructionService.accepts(m)) > 0) {
            go(Phase.BUILD);
            return Status.RUNNING;
        }
        Predicate<ItemStack> ok = ConstructionService.accepts(m);
        source = store(level, c, ok);
        if (source != null) {
            go(Phase.FETCH);
            return Status.RUNNING;
        }
        source = stall(level, c, ok);
        if (source != null) {
            go(Phase.BUY);
            return Status.RUNNING;
        }
        // plus rien de ce matériau nulle part : on passe à un autre bloc
        skip(level, target.pos(), 2400);
        warnMissing(level, c, m);
        target = null;
        return Status.RUNNING;
    }

    /**
     * Le prochain bloc à remettre : le plus bas, dont le support est déjà là et dont on a (ou peut avoir) le
     * matériau. Les blocs déjà remis par quelqu'un d'autre, ou remplacés par autre chose, sont rayés de la liste.
     */
    @Nullable
    private Repairs.Damage next(ServerLevel level, ColonyData.Colony c) {
        Repairs rep = Repairs.get(level);
        Map<Item, Boolean> can = new HashMap<>();
        Map<BlockPos, Long> skip = skips();
        long now = level.getGameTime();
        Repairs.Damage best = null;
        double bestScore = Double.MAX_VALUE;
        int lowest = Integer.MAX_VALUE;
        java.util.LinkedHashSet<Item> lacking = new java.util.LinkedHashSet<>();
        for (Repairs.Damage d : rep.pending(c.hall)) {
            if (best != null && d.pos().getY() > lowest + 1) break; // on reconstruit couche par couche
            if (!level.isLoaded(d.pos())) continue;
            Long until = skip.get(d.pos());
            if (until != null && until > now) continue;
            BlockState cur = level.getBlockState(d.pos());
            if (!cur.isAir() && !cur.canBeReplaced()) {
                rep.done(c.hall, d.pos()); // déjà remis, ou le joueur y a mis autre chose
                continue;
            }
            if (Repairs.secondHalf(d.state())) {
                BlockPos other = Repairs.partner(d.pos(), d.state());
                if (other != null && rep.at(c.hall, other) != null) continue; // posé avec l'autre moitié
            }
            BlockState place = Repairs.placed(d.state());
            if (!(place.getBlock() instanceof BedBlock) && !place.canSurvive(level, d.pos())) continue; // le support d'abord
            Item m = Repairs.material(d.state());
            if (m != null && !can.computeIfAbsent(m, it -> obtainable(level, c, it))) {
                lacking.add(m);
                continue;
            }
            double score = d.pos().distSqr(npc.blockPosition());
            if (best == null || score < bestScore) {
                best = d;
                bestScore = score;
                lowest = Math.min(lowest, d.pos().getY());
            }
        }
        lacking(level, c, lacking, best == null);
        return best;
    }

    /**
     * Un matériau introuvable : le bâtisseur ira l'acheter à un habitant (pavés au mineur…) ou le fabriquer
     * (planches, vitres, escaliers…), comme pour un chantier (voir {@link fr.colonie.ai.Candidates}) ; s'il reste
     * bloqué, le seigneur est prévenu.
     */
    private void lacking(ServerLevel level, ColonyData.Colony c, java.util.LinkedHashSet<Item> lacking, boolean stuck) {
        Repairs.Town t = Repairs.get(level).town(c.hall);
        if (t == null) return;
        if (lacking.isEmpty()) {
            t.missing = null;
            return;
        }
        long now = level.getGameTime();
        // on cherche un matériau à la fois ; si personne n'en a (ex. terre), on passe au suivant après un moment
        Item m = t.missing;
        if (m == null || !lacking.contains(m) || now - t.missingSince > 1800) {
            java.util.List<Item> all = new java.util.ArrayList<>(lacking);
            int i = m == null ? -1 : all.indexOf(m);
            Item pick = all.get((i + 1) % all.size());
            if (pick != m) t.missingSince = now;
            else if (now - t.missingSince > 1800) t.missingSince = now;
            m = pick;
        }
        t.missing = m;
        t.missingCount = demand(level, c, m);
        if (stuck) warnMissing(level, c, m);
    }

    /** Ce matériau est-il sur lui, en réserve, ou à vendre à l'échoppe (et le trésor peut-il le payer) ? */
    private boolean obtainable(ServerLevel level, ColonyData.Colony c, Item m) {
        Predicate<ItemStack> ok = ConstructionService.accepts(m);
        return npc.count(ok) > 0 || store(level, c, ok) != null || stall(level, c, ok) != null;
    }

    @SuppressWarnings("unchecked")
    private Map<BlockPos, Long> skips() {
        return (Map<BlockPos, Long>) npc.brain().memory().computeIfAbsent(SKIP, k -> new HashMap<BlockPos, Long>());
    }

    private void skip(ServerLevel level, BlockPos pos, int ticks) {
        Map<BlockPos, Long> s = skips();
        s.values().removeIf(t -> t < level.getGameTime());
        s.put(pos, level.getGameTime() + ticks);
    }

    // ------------------------------------------------------------------ matériaux

    /** Les débris utiles qui traînent autour des dégâts. */
    @Nullable
    private ItemEntity findDebris(ServerLevel level, ColonyData.Colony c) {
        List<Repairs.Damage> pending = Repairs.get(level).pending(c.hall);
        if (pending.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        Map<Item, Predicate<ItemStack>> wanted = new LinkedHashMap<>();
        for (Repairs.Damage d : pending) {
            BlockPos p = d.pos();
            minX = Math.min(minX, p.getX()); minY = Math.min(minY, p.getY()); minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX()); maxY = Math.max(maxY, p.getY()); maxZ = Math.max(maxZ, p.getZ());
            Item m = Repairs.material(d.state());
            if (m != null) wanted.computeIfAbsent(m, ConstructionService::accepts);
        }
        if (wanted.isEmpty()) return null;
        AABB box = new AABB(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1).inflate(6, 4, 6);
        ItemEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, box, e -> e.isAlive() && !e.hasPickUpDelay())) {
            boolean useful = false;
            for (Predicate<ItemStack> ok : wanted.values()) {
                if (ok.test(e.getItem())) {
                    useful = true;
                    break;
                }
            }
            if (!useful || !ColonyData.inColony(c.hall, e.blockPosition())) continue;
            double d = e.distanceToSqr(npc);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    private Status debris() {
        if (debris == null || !debris.isAlive() || phaseTicks > 400) {
            go(Phase.PICK);
            return Status.RUNNING;
        }
        if (npc.distanceToSqr(debris) < 2.0) {
            // il le ramasse (même si le ramassage automatique ne l'a pas fait)
            ItemStack st = debris.getItem().copy();
            debris.discard();
            npc.storeItem(st);
            debris = null;
            go(Phase.PICK);
            return Status.RUNNING;
        }
        if (moveNear(debris.blockPosition(), 1.0)) {
            npc.storeItem(debris.getItem().copy());
            debris.discard();
            debris = null;
            go(Phase.PICK);
        } else if (moveTicks() > 400) {
            debris = null;
            go(Phase.PICK);
        }
        return Status.RUNNING;
    }

    /** Son coffre, ou le grenier de l'hôtel de ville, s'il y a ce matériau. */
    @Nullable
    private BlockPos store(ServerLevel level, ColonyData.Colony c, Predicate<ItemStack> ok) {
        BlockPos own = WorkSite.utility(npc, WorkSite.Utility.CHEST);
        Container ownC = WorkSite.container(level, own);
        if (ownC != null && Economy.count(ownC, ok) > 0) return own;
        Container hall = WorkSite.container(level, c.hall);
        if (hall != null && Economy.count(hall, ok) > 0) return c.hall;
        return null;
    }

    /** Une échoppe de la ville qui vend ce matériau, à un prix que le trésor peut payer. */
    @Nullable
    private BlockPos stall(ServerLevel level, ColonyData.Colony c, Predicate<ItemStack> ok) {
        return stallFor(npc, level, c, ok);
    }

    /**
     * Qui vend ce matériau en ville, à un prix que le trésor peut payer : une échoppe, sinon un autre habitant (le bois
     * du bûcheron, la pierre du mineur) au-delà de la réserve de son métier. Partagé avec les chantiers de la Guilde des bâtisseurs ({@link BuildAction}) : même chaîne de matériaux que les réparations.
     */
    @Nullable
    static BlockPos stallFor(ColonistEntity npc, ServerLevel level, ColonyData.Colony c, Predicate<ItemStack> ok) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean fromShop = false;
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.chest() == null || r.id().equals(npc.getUUID())) continue;
            Container box = WorkSite.container(level, r.chest());
            if (box == null) continue;
            boolean shop = Trades.shopkeeper(r);
            if (!shop && fromShop) continue; // l'échoppe d'abord, puis le bûcheron, le mineur…
            Trades.Offer offer = WorkSite.offer(level, r, box, ok);
            ItemStack sample = offer == null ? ItemStack.EMPTY : sample(box, r.job(), offer.goods());
            if (sample.isEmpty()) continue;
            int price = WorkSite.askingPrice(level, new WorkSite.Seller(r.chest(), box, r.id()), sample);
            if (c.treasury < price) continue;
            double d = r.chest().distSqr(npc.blockPosition());
            if (d < bestD || shop && !fromShop) {
                bestD = d;
                best = r.chest();
                fromShop = shop;
            }
        }
        return best;
    }

    /** Un objet de ce coffre qui convient et que son propriétaire vend (hors réserve de son métier). */
    private static ItemStack sample(Container box, @Nullable JobType job, Predicate<ItemStack> ok) {
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack s = box.getItem(i);
            if (!s.isEmpty() && ok.test(s) && WorkSite.forSale(box, job, o -> o.is(s.getItem())) > 0) return s;
        }
        return ItemStack.EMPTY;
    }

    /** Combien de blocs en attente demandent ce matériau (pour en emporter assez d'un coup). */
    private int demand(ServerLevel level, ColonyData.Colony c, Item m) {
        int n = 0;
        for (Repairs.Damage d : Repairs.get(level).pending(c.hall)) if (Repairs.material(d.state()) == m) n++;
        return Math.max(1, Math.min(64, n));
    }

    private Status fetch(ServerLevel level, ColonyData.Colony c) {
        if (target == null || source == null) {
            go(Phase.PICK);
            return Status.RUNNING;
        }
        if (!moveNear(source, 3.0)) {
            if (moveTicks() > 900) {
                skip(level, target.pos(), 1200);
                go(Phase.PICK);
            }
            return Status.RUNNING;
        }
        Item m = Repairs.material(target.state());
        Container from = WorkSite.container(level, source);
        if (m != null && from != null) {
            Predicate<ItemStack> ok = ConstructionService.accepts(m);
            int want = demand(level, c, m) - npc.count(ok);
            for (int guard = 0; want > 0 && npc.emptySlots() > 1 && guard < 16; guard++) {
                ItemStack got = Economy.take(from, ok, want);
                if (got.isEmpty()) break;
                want -= got.getCount();
                npc.storeItem(got);
            }
        }
        go(m != null && npc.count(ConstructionService.accepts(m)) > 0 ? Phase.BUILD : Phase.PICK);
        return Status.RUNNING;
    }

    /** À l'échoppe : il achète le matériau avec l'argent du trésor (le marchand est payé, rien ne se crée). */
    private Status buy(ServerLevel level, ColonyData.Colony c) {
        if (target == null || source == null) {
            go(Phase.PICK);
            return Status.RUNNING;
        }
        if (!moveNear(source, 2.5)) {
            if (moveTicks() > 900) {
                skip(level, target.pos(), 1200);
                go(Phase.PICK);
            }
            return Status.RUNNING;
        }
        Item m = Repairs.material(target.state());
        if (m != null) buyAt(npc, level, c, source, ConstructionService.accepts(m), Math.min(demand(level, c, m), 16));
        go(m != null && npc.count(ConstructionService.accepts(m)) > 0 ? Phase.BUILD : Phase.PICK);
        return Status.RUNNING;
    }

    /**
     * Achète jusqu'à {@code want} objets à cette échoppe, payés sur le trésor de la ville (le marchand est payé, rien
     * ne se crée). Retourne le nombre acheté. Partagé avec les chantiers de la Guilde des bâtisseurs.
     */
    public static int buyAt(ColonistEntity npc, ServerLevel level, ColonyData.Colony c, BlockPos source, Predicate<ItemStack> ok, int want) {
        Container box = WorkSite.container(level, source);
        NpcRecord owner = null;
        for (NpcRecord r : WorkSite.members(level, c.hall)) if (source.equals(r.chest())) owner = r;
        if (box == null || owner == null || want <= 0) return 0;
        Trades.Offer offer = WorkSite.offer(level, owner, box, ok);
        ItemStack sample = offer == null ? ItemStack.EMPTY : sample(box, owner.job(), offer.goods());
        if (sample.isEmpty()) return 0;
        int price = Math.max(1, WorkSite.askingPrice(level, new WorkSite.Seller(source, box, owner.id()), sample));
        Item kind = sample.getItem();
        // chez un habitant qui n'est pas marchand, la réserve de son métier n'est pas à vendre
        int n = (int) Math.min(Math.min(want, c.treasury / price), WorkSite.forSale(box, owner.job(), s -> s.is(kind)));
        ItemStack got = n > 0 ? Economy.take(box, s -> s.is(kind), n) : ItemStack.EMPTY;
        if (got.isEmpty()) return 0;
        long cost = (long) price * got.getCount();
        c.treasury -= cost;
        Trades.cash(level, owner, cost);
        ColonyData.get(level).markDirty();
        int bought = got.getCount();
        npc.storeItem(got);
        return bought;
    }

    /** Des débris utiles (objets tombés à terre) dans cette zone de la ville, le plus proche d'abord. */
    @Nullable
    static ItemEntity debrisNear(ServerLevel level, ColonistEntity npc, ColonyData.Colony c, AABB box, Predicate<ItemStack> ok) {
        ItemEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, box, e -> e.isAlive() && !e.hasPickUpDelay() && ok.test(e.getItem()))) {
            if (!ColonyData.inColony(c.hall, e.blockPosition())) continue;
            double d = e.distanceToSqr(npc);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    /** Dernier rappel par ville et par matériau (pas plus d'un toutes les 10 minutes) ; le détail est au menu de l'hôtel de ville. */
    private static final Map<String, Long> WARNED = new HashMap<>();

    private static void warnMissing(ServerLevel level, ColonyData.Colony c, Item m) {
        if (c.npcOwned) return;
        String key = c.hall.asLong() + ":" + m;
        long now = level.getGameTime();
        Long last = WARNED.get(key);
        if (last != null && now - last < 12000) return;
        WARNED.put(key, now);
        fr.colonie.colony.HallMenu.ping(level, c);
    }

    // ------------------------------------------------------------------ la pose

    private Status build(ServerLevel level, ColonyData.Colony c) {
        Repairs rep = Repairs.get(level);
        if (target == null || rep.at(c.hall, target.pos()) == null) {
            go(Phase.PICK);
            return Status.RUNNING;
        }
        BlockPos pos = target.pos();
        if (npc.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > 7 * 7) {
            if (standFor == null || !standFor.equals(pos)) {
                standFor = pos;
                stand = findStand(level, pos);
            }
            if (!moveNear(stand != null ? stand : pos, 1.5)) {
                if (moveTicks() > 900) {
                    skip(level, pos, 2400); // inaccessible pour l'instant : un autre d'abord
                    target = null;
                    go(Phase.PICK);
                }
                return Status.RUNNING;
            }
        }
        npc.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (phaseTicks % 6 == 0) npc.swing(InteractionHand.MAIN_HAND);
        if (!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new AABB(pos), e -> e.isAlive()).isEmpty()) {
            // quelqu'un se tient là (lui-même, peut-être) : un autre bloc d'abord
            skip(level, pos, 100);
            target = null;
            go(Phase.PICK);
            return Status.RUNNING;
        }
        if (cooldown == 0) cooldown = Math.max(4, (int) Math.round(ColonieConfig.BUILD_TICKS_PER_BLOCK.get() * 1.5 / Math.max(0.3, npc.workEfficiency())));
        if (--cooldown > 0) return Status.RUNNING;
        place(level, c, target);
        target = null;
        go(Phase.PICK);
        return Status.RUNNING;
    }

    /** Remet le bloc (et l'autre moitié d'un lit ou d'une porte), avec le matériau, et paie le bâtisseur. */
    private void place(ServerLevel level, ColonyData.Colony c, Repairs.Damage d) {
        Repairs rep = Repairs.get(level);
        BlockPos pos = d.pos();
        BlockState cur = level.getBlockState(pos);
        if (!cur.isAir() && !cur.canBeReplaced()) {
            rep.done(c.hall, pos);
            return;
        }
        BlockState state = Repairs.placed(d.state());
        Item m = Repairs.material(d.state());
        if (m != null) {
            Predicate<ItemStack> ok = ConstructionService.accepts(m);
            Item used = null;
            for (int i = 0; i < npc.getInventory().getContainerSize() && used == null; i++) {
                ItemStack st = npc.getInventory().getItem(i);
                if (ok.test(st)) used = st.getItem();
            }
            if (used == null) {
                if (!ok.test(npc.getMainHandItem())) return; // le matériau a disparu : on recommencera
                used = npc.getMainHandItem().getItem();
                npc.getMainHandItem().shrink(1);
            } else {
                final Item u = used;
                npc.remove(st -> st.is(u), 1);
            }
            state = ConstructionService.withItem(state, used);
        }
        BlockPos other = Repairs.partner(pos, d.state());
        Repairs.Damage od = other == null ? null : rep.at(c.hall, other);
        if (other != null && od != null) {
            // les deux moitiés d'un coup, sans recalcul de forme (sinon une moitié seule se casse)
            BlockState os = Repairs.placed(od.state());
            if (m != null) os = ConstructionService.withItem(os, state.getBlock().asItem());
            BlockState oc = level.getBlockState(other);
            if (oc.isAir() || oc.canBeReplaced()) level.setBlock(other, os, 2 | 16);
            level.setBlock(pos, state, 2 | 16);
            level.blockUpdated(pos, state.getBlock());
            level.blockUpdated(other, os.getBlock());
            rep.done(c.hall, other);
        } else {
            BlockState shaped = Block.updateFromNeighbourShapes(state, level, pos);
            level.setBlock(pos, shaped.isAir() ? state : shaped, 3);
        }
        restore(level, pos, d);
        rep.done(c.hall, pos);
        var sound = state.getSoundType();
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1f) / 2f, sound.getPitch() * 0.8f);
        npc.record().skills().addXp(Skill.CONSTRUCTION, 3);
        npc.practice(1);
        // le salaire : une pièce par bloc, payée sur le trésor de la ville
        Repairs.Town t = rep.town(c.hall);
        if (t != null) {
            t.fixed++;
            if (c.treasury >= WAGE) {
                c.treasury -= WAGE;
                npc.record().addCoins(WAGE);
                t.paid += WAGE;
                ColonyData.get(level).markDirty();
            }
            rep.setDirty();
        }
        if (rep.count(c.hall) == 0) finish(level, c);
    }

    /** Le texte du panneau, les motifs de la bannière. */
    private static void restore(ServerLevel level, BlockPos pos, Repairs.Damage d) {
        if (d.data() == null) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return;
        try {
            be.loadWithComponents(d.data(), level.registryAccess());
            be.setChanged();
            level.sendBlockUpdated(pos, be.getBlockState(), be.getBlockState(), 3);
        } catch (RuntimeException ignored) {
            // inscription illisible : le bloc reste nu
        }
    }

    /** La ville est réparée : on le fait savoir, avec ce qu'a payé le maire, le seigneur ou le roi. */
    private void finish(ServerLevel level, ColonyData.Colony c) {
        Repairs rep = Repairs.get(level);
        Repairs.Town t = rep.town(c.hall);
        if (t == null) return;
        if (t.fixed > 0) {
            String key = t.paid >= (long) t.fixed * WAGE ? "msg.colonie.repair.done" : "msg.colonie.repair.done_unpaid";
            Component msg = Component.translatable(key, ColonyData.displayName(c), npc.record().fullName(), t.fixed,
                    payer(level, c), t.paid).withStyle(ChatFormatting.GREEN);
            if (!c.npcOwned) PopulationService.tellLord(level.getServer(), c, msg);
            else {
                for (ServerPlayer p : level.players()) {
                    if (ColonyData.inColony(c.hall, p.blockPosition())) p.sendSystemMessage(msg);
                }
            }
        }
        rep.closeJob(c.hall);
    }

    /** Qui paie : le roi, le seigneur ou le maire de la ville ; le seigneur (le joueur) dans sa colonie. */
    static Component payer(ServerLevel level, ColonyData.Colony c) {
        if (!c.npcOwned) {
            ServerPlayer lord = c.owner == null ? null : level.getServer().getPlayerList().getPlayer(c.owner);
            return lord != null ? Component.translatable("repair.colonie.payer.lord", lord.getName())
                    : Component.translatable("repair.colonie.payer.town");
        }
        NpcRecord king = null, lord = null, mayor = null;
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.role() == NpcRole.KING) king = r;
            else if (r.role() == NpcRole.LORD) lord = r;
            else if (r.role() == NpcRole.CHEF) mayor = r;
        }
        if (king == null && lord == null && c.lordNpc != null) lord = NpcRegistry.get(level.getServer()).find(c.lordNpc);
        if (king != null) return Component.translatable("repair.colonie.payer.king", king.fullName());
        if (lord != null) return Component.translatable("repair.colonie.payer.lord", lord.fullName());
        if (mayor != null) return Component.translatable("repair.colonie.payer.mayor", mayor.fullName());
        return Component.translatable("repair.colonie.payer.town");
    }

    /** Une case où se tenir pour atteindre {@code target} : au sol, la plus proche possible. */
    @Nullable
    private static BlockPos findStand(ServerLevel level, BlockPos target) {
        for (int r = 1; r <= 5; r++) {
            for (int dy = -4; dy <= 2; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        BlockPos p = target.offset(dx, dy, dz);
                        if (WorkSite.standable(level, p)) return p;
                    }
                }
            }
        }
        return null;
    }
}
