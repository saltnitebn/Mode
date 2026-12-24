package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkDay;
import fr.colonie.ai.WorkSite;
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
import java.util.Map;
import java.util.UUID;

/**
 * Écouler ce qui n'est pas de sa spécialité : le forgeron payé en bûches, l'épicier à qui il reste une hache, le mineur
 * qui a gardé du pain dans son coffre portent ces choses à l'échoppe de la ville dont c'est le commerce, qui les leur
 * achète au cours. Rien n'est jeté ni créé : les objets passent du coffre au sac, puis au coffre de l'autre échoppe ; les
 * pièces, d'une bourse à l'autre (voir {@link Trades}).
 */
public class ResellAction extends Action {
    private static final String TARGET = "resell.target", SCAN = "resell.scan";
    /** En dessous de cette valeur (en pièces), on ne se déplace pas : l'échoppier d'abord, puis les autres métiers. */
    private static final int WORTH_SHOP = 4, WORTH_WORKER = 24;
    /** Places du sac laissées libres. */
    private static final int SPARE_SLOTS = 2;

    @Nullable
    private UUID shop;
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
        return target(sl) != null ? 0.2 : 0;
    }

    /** L'échoppe à qui il a le plus à vendre ; cherchée toutes les 20 secondes au plus. */
    @Nullable
    private NpcRecord target(ServerLevel sl) {
        Map<String, Object> mem = npc.brain().memory();
        long now = sl.getGameTime();
        if (mem.get(SCAN) instanceof Long t && t > now) {
            return mem.get(TARGET) instanceof UUID u ? NpcRegistry.get(sl.getServer()).find(u) : null;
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
        if (spare.isEmpty()) return null;
        NpcRecord best = null;
        long bestV = (Trades.shopkeeper(me) ? WORTH_SHOP : WORTH_WORKER) - 1;
        for (NpcRecord s : Trades.shops(sl, hall)) {
            if (s == me || s.chest().equals(me.chest())) continue;
            Container c = WorkSite.container(sl, s.chest());
            if (c == null) continue;
            long v = 0;
            for (Map.Entry<Item, Integer> e : spare.entrySet()) {
                ItemStack like = new ItemStack(e.getKey());
                if (Trades.deals(sl, s, like) && WorkSite.room(c, like)) v += (long) Economy.price(like) * e.getValue();
            }
            v = Math.min(v, s.coins());
            if (v > bestV) {
                bestV = v;
                best = s;
            }
        }
        if (best != null) mem.put(TARGET, best.id());
        return best;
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
            NpcRecord t = target(sl);
            if (t != null) shop = t.id();
        }
        npc.brain().memory().remove(TARGET); // ce voyage fait, on cherchera de nouveau
    }

    @Override
    public Component detail() {
        if (shop == null || !(npc.level() instanceof ServerLevel sl)) return null;
        NpcRecord s = NpcRegistry.get(sl.getServer()).find(shop);
        return s == null ? null : Component.literal(s.firstName());
    }

    @Override
    protected Status tick() {
        if (shop == null || !(npc.level() instanceof ServerLevel sl)) return Status.FAILURE;
        NpcRecord me = npc.record();
        NpcRecord to = NpcRegistry.get(sl.getServer()).find(shop);
        if (to == null || to.status() != NpcRecord.Status.VIVANT || !Trades.shopkeeper(to) || me.chest() == null) return Status.FAILURE;
        BlockPos goal = loaded ? to.chest() : me.chest();
        if (!moveNear(goal, 2.5)) return ticks > travelLimit(goal) ? Status.FAILURE : Status.RUNNING;
        Container c = WorkSite.container(sl, goal);
        if (c == null) return Status.FAILURE;
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (!loaded) {
            load(sl, c, to);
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
            earned += Trades.sell(sl, me, to, c, s, left);
            carried.put(it, left - (before - s.getCount()));
        }
        if (me.job() != JobType.MERCHANT) Trades.tax(sl, me, earned);
        npc.playSound(SoundEvents.VILLAGER_TRADE, 0.6f, 1.0f);
        return earned > 0 ? Status.SUCCESS : Status.FAILURE; // ce qui n'est pas vendu retournera dans son coffre
    }

    /** Il prend dans son coffre ce que l'autre échoppe achète, tant qu'elle peut payer et que le sac a de la place. */
    private void load(ServerLevel sl, Container own, NpcRecord to) {
        long budget = to.coins();
        for (Map.Entry<Item, Integer> e : spare(sl, own).entrySet()) {
            Item it = e.getKey();
            ItemStack like = new ItemStack(it);
            if (!Trades.deals(sl, to, like)) continue;
            int unit = Math.max(1, Economy.price(like));
            int left = (int) Math.min(e.getValue(), budget / unit);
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
