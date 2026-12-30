package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkDay;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.social.Peddlers;
import fr.colonie.social.Trades;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Écouler ce qui n'est pas de sa spécialité : le forgeron payé en bûches, l'épicier à qui il reste une hache, le mineur
 * qui a gardé du pain dans son coffre portent ces choses à l'échoppe de la ville dont c'est le commerce, qui les leur
 * achète au cours. Si elle n'a plus de quoi payer, ou si un marchand croule sous sa propre marchandise, le surplus est
 * vendu au grenier de l'hôtel de ville : le trésor le paie, les bâtisseurs s'en servent et les caravanes l'emportent vers
 * d'autres villes. Rien n'est jeté ni créé : les objets passent du coffre au sac, puis au coffre de l'autre échoppe ; les
 * pièces, d'une bourse à l'autre (voir {@link Trades}).
 */
public class ResellAction extends Action {
    private static final String TARGET = "resell.target", SCAN = "resell.scan";
    /** En dessous de cette valeur (en pièces), on ne se déplace pas : l'échoppier d'abord, puis les autres métiers. */
    private static final int WORTH_SHOP = 4, WORTH_WORKER = 24;
    /** Ce qu'un marchand garde de chaque chose de son commerce avant d'en vendre au grenier (moins s'il n'a plus le sou). */
    private static final int STOCK = 128, STOCK_BROKE = 8, BROKE = 16;
    /** Au plus cette part du trésor pour un surplus : la ville garde de quoi vivre. */
    private static final int TREASURY_SHARE = 4;
    /** Places du sac laissées libres. */
    private static final int SPARE_SLOTS = 2;

    /** L'échoppe où il va vendre ; l'identifiant de {@link #GRANARY} : le grenier de l'hôtel de ville. */
    @Nullable
    private UUID shop;
    private static final UUID GRANARY = new UUID(0, 0);
    private boolean loaded;
    /** Ce qu'il a pris dans son coffre pour cette échoppe, et qu'il n'a pas encore vendu. */
    private final Map<Item, Integer> carried = new HashMap<>();

    public ResellAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "resell";
    }

    @Override
    public double score() {
        NpcRecord r = npc.record();
        if (r.job() == null || r.chest() == null || !(npc.level() instanceof ServerLevel sl) || !WorkDay.workTime(sl)) return 0;
        if (npc.emptySlots() <= SPARE_SLOTS) return 0;
        return target(sl) == null ? 0 : 0.2;
    }

    /** L'échoppe à qui il a le plus à vendre, sinon le grenier ; cherchée toutes les 20 secondes au plus. */
    @Nullable
    private UUID target(ServerLevel sl) {
        Map<String, Object> mem = npc.brain().memory();
        long now = sl.getGameTime();
        if (mem.get(SCAN) instanceof Long t && t > now) {
            return mem.get(TARGET) instanceof UUID u ? u : null;
        }
        mem.put(SCAN, now + 400);
        mem.remove(TARGET);
        BlockPos hall = npc.getTownHall();
        if (hall == null || !Trades.market(sl, hall)) return null;
        if (Peddlers.keepsAtPost(npc)) return null; // le marchand passera avec son âne
        NpcRecord me = npc.record();
        Container own = WorkSite.container(sl, me.chest());
        if (own == null) return null;
        Map<Item, Integer> spare = spare(sl, own);
        UUID best = null;
        int worth = Trades.shopkeeper(me) ? WORTH_SHOP : WORTH_WORKER;
        long bestV = worth - 1;
        for (NpcRecord s : Trades.shops(sl, hall)) {
            if (s == me || s.chest().equals(me.chest())) continue;
            Container c = WorkSite.container(sl, s.chest());
            if (c == null) continue;
            long v = 0;
            for (Map.Entry<Item, Integer> e : spare.entrySet()) {
                ItemStack like = new ItemStack(e.getKey());
                if (Trades.deals(sl, s, like) && WorkSite.room(c, like)) v += (long) Economy.price(like) * Math.min(e.getValue(), Trades.wants(s, c, like));
            }
            v = Math.min(v, s.coins());
            if (v > bestV) {
                bestV = v;
                best = s.id();
            }
        }
        if (best == null && granaryValue(sl, own) >= worth) best = GRANARY;
        if (best != null) mem.put(TARGET, best);
        return best;
    }

    /** Ce que le grenier lui achèterait, en pièces. */
    private long granaryValue(ServerLevel sl, Container own) {
        ColonyData.Colony c = npc.colony();
        Container hall = c == null ? null : WorkSite.container(sl, c.hall);
        if (hall == null) return 0;
        long v = 0;
        for (Map.Entry<Item, Integer> e : surplus(sl, own).entrySet()) {
            ItemStack like = new ItemStack(e.getKey());
            if (WorkSite.room(hall, like)) v += (long) Economy.price(like) * e.getValue();
        }
        return Math.min(v, c.treasury / TREASURY_SHARE);
    }

    /**
     * Ce qui irait au grenier : ce qu'il a hors de sa spécialité et que nulle échoppe ne peut payer, et ce qu'un marchand
     * a de trop dans son propre commerce.
     */
    private Map<Item, Integer> surplus(ServerLevel sl, Container own) {
        NpcRecord me = npc.record();
        Map<Item, Integer> out = spare(sl, own);
        out.keySet().removeIf(it -> WorkSite.stall(npc, List.of(new ItemStack(it))) != null);
        if (me.job() == JobType.MERCHANT) {
            int keep = me.coins() < BROKE ? STOCK_BROKE : STOCK;
            for (Trades.Ware w : Trades.wares(sl, me, own)) {
                int most = Math.min(keep, Trades.stock(w.sample())); // la terre achetée autrefois par centaines s'en va aussi
                if (keep == STOCK && most < keep && w.count() <= most + 16) continue; // pas de voyage pour quelques blocs
                if (w.count() > most) out.put(w.sample().getItem(), w.count() - most);
            }
        }
        out.keySet().removeIf(it -> !JobRules.granaryAccepts(new ItemStack(it)));
        return out;
    }

    /** Ce que son coffre contient hors de sa spécialité, au-delà de ce qu'il garde pour travailler et manger. */
    private Map<Item, Integer> spare(ServerLevel sl, Container own) {
        NpcRecord me = npc.record();
        Map<Item, Integer> out = new LinkedHashMap<>();
        Map<Item, Integer> keep = new HashMap<>();
        for (int i = 0; i < own.getContainerSize(); i++) {
            ItemStack s = own.getItem(i);
            if (s.isEmpty() || Trades.deals(sl, me, s) || fr.colonie.player.Justice.isStolen(s)) continue;
            out.merge(s.getItem(), s.getCount(), Integer::sum);
            keep.merge(s.getItem(), Trades.kept(me.job(), s), Math::max);
        }
        out.replaceAll((it, n) -> n - Math.min(n, keep.get(it)));
        out.values().removeIf(n -> n <= 0);
        return out;
    }

    @Override
    public void start() {
        shop = null;
        loaded = false;
        carried.clear();
        if (npc.level() instanceof ServerLevel sl) {
            shop = target(sl);
        }
        npc.brain().memory().remove(TARGET); // ce voyage fait, on cherchera de nouveau
    }

    @Override
    public Component detail() {
        if (shop == null || !(npc.level() instanceof ServerLevel sl)) return null;
        if (shop.equals(GRANARY)) return Component.translatable("work.colonie.granary");
        NpcRecord s = NpcRegistry.get(sl.getServer()).find(shop);
        return s == null ? null : Component.literal(s.firstName());
    }

    @Override
    protected Status tick() {
        if (shop == null || !(npc.level() instanceof ServerLevel sl)) return Status.FAILURE;
        NpcRecord me = npc.record();
        boolean granary = shop.equals(GRANARY);
        ColonyData.Colony colony = npc.colony();
        NpcRecord to = granary ? null : NpcRegistry.get(sl.getServer()).find(shop);
        if (me.chest() == null || colony == null) return Status.FAILURE;
        if (!granary && (to == null || to.status() != NpcRecord.Status.VIVANT || !Trades.shopkeeper(to))) return Status.FAILURE;
        BlockPos goal = !loaded ? me.chest() : granary ? colony.hall : to.chest();
        if (!moveNear(goal, 2.5)) return ticks > travelLimit(goal) ? Status.FAILURE : Status.RUNNING;
        Container c = WorkSite.container(sl, goal);
        if (c == null) return Status.FAILURE;
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (!loaded) {
            load(sl, c, to, colony);
            loaded = true;
            return carried.isEmpty() ? Status.FAILURE : Status.RUNNING;
        }
        long earned = 0;
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            int left = s.isEmpty() ? 0 : carried.getOrDefault(s.getItem(), 0);
            if (left <= 0) continue;
            Item it = s.getItem();
            int before = s.getCount();
            earned += granary ? sellToHall(sl, me, colony, c, s, left) : Trades.sell(sl, me, to, c, s, left);
            carried.put(it, left - (before - s.getCount()));
        }
        if (me.job() != JobType.MERCHANT) Trades.tax(sl, me, earned);
        npc.playSound(SoundEvents.VILLAGER_TRADE, 0.6f, 1.0f);
        return earned > 0 ? Status.SUCCESS : Status.FAILURE; // ce qui n'est pas vendu retournera dans son coffre
    }

    /** Le trésor achète au cours, et la marchandise entre au grenier. Retourne la somme payée. */
    private static long sellToHall(ServerLevel sl, NpcRecord me, ColonyData.Colony colony, Container hall, ItemStack s, int max) {
        int unit = Math.max(1, Economy.price(s));
        int n = (int) Math.min(Math.min(max, s.getCount()), colony.treasury / unit);
        if (n <= 0) return 0;
        n -= Economy.insert(hall, s.copyWithCount(n)).getCount();
        if (n <= 0) return 0;
        s.shrink(n);
        long paid = (long) n * unit;
        colony.treasury -= paid;
        me.addCoins(paid);
        ColonyData.get(sl).markDirty();
        return paid;
    }

    /** Il prend dans son coffre ce que l'acheteur ({@code to} null : le grenier) peut payer, tant que le sac a de la place. */
    private void load(ServerLevel sl, Container own, @Nullable NpcRecord to, ColonyData.Colony colony) {
        long budget = to != null ? to.coins() : colony.treasury / TREASURY_SHARE;
        for (Map.Entry<Item, Integer> e : (to != null ? spare(sl, own) : surplus(sl, own)).entrySet()) {
            Item it = e.getKey();
            ItemStack like = new ItemStack(it);
            if (to != null && !Trades.deals(sl, to, like)) continue;
            int unit = Math.max(1, Economy.price(like));
            int left = (int) Math.min(e.getValue(), budget / unit);
            Container shelf = to == null ? null : WorkSite.container(sl, to.chest());
            if (shelf != null) left = Math.min(left, Trades.wants(to, shelf, like));
            while (left > 0 && npc.emptySlots() > SPARE_SLOTS) {
                ItemStack got = Economy.take(own, s -> s.is(it) && !fr.colonie.player.Justice.isStolen(s), Math.min(left, like.getMaxStackSize()));
                if (got.isEmpty()) break;
                int n = got.getCount();
                left -= n;
                budget -= (long) n * unit;
                carried.merge(it, n, Integer::sum);
                npc.storeItem(got);
            }
        }
    }
}
