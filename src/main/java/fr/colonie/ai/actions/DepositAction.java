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
import fr.colonie.social.Trades;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Écouler sa production : au poste hors de la ville (bois, champs, mine), il la range dans le coffre de son poste
 * quand un marchand de la ville fait la tournée avec son âne (il viendra la lui acheter, voir {@link
 * fr.colonie.social.Peddlers}) ; sinon, dans une ville à échoppes, il la vend à l'échoppe dont c'est la spécialité
 * (l'impôt est payé en pièces), et l'artisan qui tient échoppe met en vente chez lui ce qu'il fabrique ;
 * sinon il la range dans son coffre (la part des taxes part au grenier de l'hôtel de ville) pour la vendre
 * aux autres, ou, sans coffre, la vend à l'hôtel de ville.
 */
public class DepositAction extends Action {
    /** Carottes (et pommes de terre) que le paysan garde pour replanter ses champs. */
    private static final int REPLANT = 24;

    public DepositAction(ColonistEntity npc) {
        super(npc);
    }

    /** Nombre d'objets qui seraient rangés. */
    public static int products(ColonistEntity npc) {
        return products(npc, false);
    }

    /** @param granary seulement ce que le grenier de la ville accepte */
    private static int products(ColonistEntity npc, boolean granary) {
        int[] spare = spare(npc);
        int n = 0;
        for (int i = 0; i < spare.length; i++) {
            if (spare[i] > 0 && (!granary || JobRules.granaryAccepts(npc.getInventory().getItem(i)))) n += spare[i];
        }
        return n;
    }

    /**
     * Pour chaque place du sac, ce qu'il peut céder : tout, sauf ce que son métier garde et les quelques bouchées qu'il
     * mangera. (Le cuisinier gardait autrefois toute une pile de pain sur lui pendant que la ville avait faim.)
     */
    private static int[] spare(ColonistEntity npc) {
        JobType job = npc.record().job();
        int[] out = new int[npc.getInventory().getContainerSize()];
        int food = JobRules.keepFood(job);
        Map<Item, Integer> planted = new HashMap<>();
        for (int i = 0; i < out.length; i++) {
            ItemStack s = npc.getInventory().getItem(i);
            boolean crop = job == JobType.FARMER && (s.is(Items.CARROT) || s.is(Items.POTATO));
            if (s.isEmpty() || JobRules.keeps(job, s) && !crop) continue;
            out[i] = s.getCount();
            if (crop) {
                // le paysan garde de quoi replanter, le reste nourrit la ville
                int kept = Math.min(out[i], REPLANT - planted.getOrDefault(s.getItem(), 0));
                planted.merge(s.getItem(), kept, Integer::sum);
                out[i] -= kept;
            } else if (JobRules.isFood(s)) {
                int kept = Math.min(food, out[i]);
                food -= kept;
                out[i] -= kept;
            }
        }
        return out;
    }

    /** Ce qu'il a sur lui à vendre à une échoppe : ni ce qu'il garde, ni ce qu'il vend lui-même à la sienne. */
    private static List<ItemStack> goods(ColonistEntity npc) {
        List<ItemStack> out = new ArrayList<>();
        int[] spare = spare(npc);
        for (int i = 0; i < spare.length; i++) {
            if (spare[i] > 0 && forOthers(npc, npc.getInventory().getItem(i))) out.add(npc.getInventory().getItem(i));
        }
        return out;
    }

    /** Une chose à vendre à l'échoppe d'un autre : honnêtement acquise, et hors de son propre commerce. */
    private static boolean forOthers(ColonistEntity npc, ItemStack s) {
        NpcRecord r = npc.record();
        return r.job() != JobType.MERCHANT && npc.level() instanceof ServerLevel sl
                && !fr.colonie.player.Justice.isStolen(s) && !Trades.deals(sl, r, s);
    }

    /** L'artisan qui tient échoppe a-t-il sur lui de quoi garnir son étal ? */
    private static boolean ownWares(ColonistEntity npc) {
        NpcRecord r = npc.record();
        if (!(npc.level() instanceof ServerLevel sl) || !Trades.shopkeeper(r)) return false;
        int[] spare = spare(npc);
        for (int i = 0; i < spare.length; i++) {
            if (spare[i] > 0 && Trades.deals(sl, r, npc.getInventory().getItem(i))) return true;
        }
        return false;
    }

    @Override
    public double score() {
        int products = products(npc);
        if (npc.record().job() == JobType.MINER && products > 0) {
            // le mineur reste au fond toute la journée (sauf sac plein) et remonte tout le soir, avant la taverne
            boolean day = WorkDay.workTime(npc.level());
            if (day && npc.emptySlots() > 2 && npc.count(fr.colonie.colony.ToolKind.PICKAXE::matches) > 0 && !MineAction.exhausted(npc)) return 0;
            if (!day && !WorkDay.night(npc.level())
                    && (WorkSite.utility(npc, WorkSite.Utility.CHEST) != null || WorkSite.stall(npc, goods(npc)) != null)) return 0.88;
        }
        // poste hors de la ville, et un marchand qui fait la tournée avec son âne : la production reste au poste
        if (fr.colonie.social.Peddlers.keepsAtPost(npc)) {
            if (products == 0) return 0;
            if (npc.emptySlots() <= 2) return 0.85;
            if (products >= 16) return 0.5;
            return products >= 4 ? 0.3 : 0.1;
        }
        // une échoppe en ville : on y vend sa production
        if (npc.record().job() != JobType.MERCHANT && products > 0 && WorkSite.stall(npc, goods(npc)) != null) {
            if (npc.emptySlots() <= 2) return 0.85;
            if (products >= 16) return 0.5;
            return products >= 4 ? 0.3 : 0.1;
        }
        if (WorkSite.utility(npc, WorkSite.Utility.CHEST) == null) {
            // pas de coffre : il vend sa production à l'hôtel de ville (seulement là où il n'y a pas d'échoppe)
            if (npc.colony() == null || stallTown()) return 0;
            products = products(npc, true);
            if (products < 8) return 0;
            return npc.emptySlots() <= 2 ? 0.8 : 0.4;
        }
        if (!npc.record().pending().isEmpty()) return 0.6;
        if (products == 0) return 0;
        // ville à échoppes, marchand sans le sou : il garde sa production pour la lui vendre plus tard
        // (l'artisan, lui, met la sienne à son propre étal)
        if (npc.record().job() != JobType.MERCHANT && npc.emptySlots() > 2 && stallTown() && !ownWares(npc)) return 0;
        if (npc.emptySlots() <= 2) return 0.85;
        if (products >= 24) return 0.5;
        return products >= 8 ? 0.3 : 0.1;
    }

    @Override
    public String key() {
        return "deposit";
    }

    /** Une ville à échoppes : tout s'y vend au marchand, rien ne va au grenier de l'hôtel de ville. */
    private boolean stallTown() {
        return npc.level() instanceof net.minecraft.server.level.ServerLevel sl && npc.getTownHall() != null
                && WorkSite.hasStalls(sl, npc.getTownHall());
    }

    @Nullable
    private WorkSite.Seller stall;

    @Override
    protected Status tick() {
        if (ticks == 1 && npc.record().job() != JobType.MERCHANT && products(npc) > 0
                && !fr.colonie.social.Peddlers.keepsAtPost(npc)) stall = WorkSite.stall(npc, goods(npc));
        if (stall != null) return sellToStall(stall);
        BlockPos chestPos = WorkSite.utility(npc, WorkSite.Utility.CHEST);
        if (chestPos == null) return sellToHall();
        if (!moveNear(chestPos, 2.5)) return ticks > travelLimit(chestPos) ? Status.FAILURE : Status.RUNNING;
        Container chest = WorkSite.container(npc.level(), chestPos);
        if (chest == null) return Status.FAILURE;
        ColonyData.Colony colony = npc.colony();
        // dans une ville à échoppes, l'impôt se paie en pièces à la vente, pas en marchandises au grenier
        double rate = colony == null || !colony.founded || stallTown() ? 0 : colony.taxRate;
        Container hall = colony == null ? null : WorkSite.container(npc.level(), colony.hall);
        NpcRecord r = npc.record();

        // production faite hors chargement
        for (Iterator<ItemStack> it = r.pending().iterator(); it.hasNext(); ) {
            ItemStack rest = depositTaxed(it.next(), chest, hall, rate);
            if (rest.isEmpty()) it.remove();
        }
        // le sac
        int[] spare = spare(npc);
        for (int i = 0; i < spare.length; i++) {
            if (spare[i] <= 0) continue;
            ItemStack s = npc.getInventory().getItem(i);
            s.shrink(spare[i] - depositTaxed(s.copyWithCount(spare[i]), chest, hall, rate).getCount());
        }
        npc.getInventory().setChanged();
        npc.playSound(SoundEvents.BARREL_CLOSE, 0.6f, 1.0f);
        return Status.SUCCESS;
    }

    /**
     * Sans coffre : il porte sa production à l'hôtel de ville. La part des taxes est due ;
     * le reste est acheté par la colonie (payé sur le trésor, tant qu'il y a de quoi).
     */
    private Status sellToHall() {
        ColonyData.Colony colony = npc.colony();
        if (colony == null) return Status.FAILURE;
        if (!moveNear(colony.hall, 2.5)) return ticks > travelLimit(colony.hall) ? Status.FAILURE : Status.RUNNING;
        Container hall = WorkSite.container(npc.level(), colony.hall);
        if (hall == null) return Status.FAILURE;
        NpcRecord r = npc.record();
        long earned = 0;
        int[] spare = spare(npc);
        for (int i = 0; i < spare.length; i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (spare[i] <= 0 || !JobRules.granaryAccepts(s)) continue; // une hache en bois n'intéresse pas la ville
            int tax = Economy.taxShare(spare[i], colony.founded ? colony.taxRate : 0, npc.getRandom());
            int sold = spare[i] - tax;
            long price = (long) Economy.price(s) * sold;
            if (price > colony.treasury) continue; // le trésor ne peut pas payer : il garde
            ItemStack rest = Economy.insert(hall, s.copyWithCount(spare[i]));
            if (!rest.isEmpty()) continue;
            colony.treasury -= price;
            r.addCoins(price);
            earned += price;
            s.shrink(spare[i]);
        }
        if (earned > 0 && npc.level() instanceof net.minecraft.server.level.ServerLevel sl) ColonyData.get(sl).markDirty();
        npc.playSound(SoundEvents.VILLAGER_TRADE, 0.6f, 1.0f);
        return Status.SUCCESS;
    }

    /**
     * Vendre à une échoppe : elle paie chaque objet de son commerce au cours (tant qu'elle a de quoi) et le range, pour
     * le revendre plus cher. La part des taxes va à l'hôtel de ville. Le reste ira à une autre échoppe, au voyage suivant.
     */
    private Status sellToStall(WorkSite.Seller st) {
        if (!moveNear(st.pos(), 2.5)) return ticks > travelLimit(st.pos()) ? Status.FAILURE : Status.RUNNING;
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel sl)) return Status.FAILURE;
        NpcRecord merchant = fr.colonie.npc.NpcRegistry.get(sl.getServer()).find(st.owner());
        if (merchant == null) return Status.FAILURE;
        NpcRecord r = npc.record();
        JobType job = r.job();
        long earned = 0;
        int[] spare = spare(npc);
        for (int i = 0; i < spare.length; i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (spare[i] > 0 && forOthers(npc, s)) earned += Trades.sell(sl, r, merchant, st.container(), s, spare[i]);
        }
        // l'impôt de la ville, en pièces, sur ce qu'il a gagné
        if (earned > 0) Trades.tax(sl, r, earned);
        npc.playSound(SoundEvents.VILLAGER_TRADE, 0.6f, 1.0f);
        // le mineur : ce que le marchand n'a pas pu payer va dans son coffre, il ne le redescend pas au fond
        if (job == JobType.MINER && products(npc) > 0 && WorkSite.utility(npc, WorkSite.Utility.CHEST) != null) {
            stall = null;
            return Status.RUNNING;
        }
        return earned > 0 ? Status.SUCCESS : Status.FAILURE;
    }

    /** Range une pile : la part des taxes à l'hôtel de ville, le reste dans le coffre. Retourne ce qui reste. */
    private ItemStack depositTaxed(ItemStack stack, Container chest, Container hall, double rate) {
        ItemStack s = stack.copy();
        if (hall != null && rate > 0 && JobRules.granaryAccepts(s)) {
            int tax = Economy.taxShare(s.getCount(), rate, npc.getRandom());
            if (tax > 0) {
                ItemStack notTaken = Economy.insert(hall, s.copyWithCount(tax));
                s.shrink(tax - notTaken.getCount());
            }
        }
        return Economy.insert(chest, s);
    }
}
