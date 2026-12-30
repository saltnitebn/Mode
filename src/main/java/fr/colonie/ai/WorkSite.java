package fr.colonie.ai;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.WorkTableBlockEntity;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import fr.colonie.social.Trades;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Le lieu de travail d'un colon et ce qui l'entoure : choix du métier, coffre, établi et fourneau
 * personnels, accès au stock et au marché de la colonie.
 */
public final class WorkSite {
    private WorkSite() {}

    // ---------- métier et lieu de travail ----------

    /** Un atelier libre impose son métier ; sinon le métier où le colon est le meilleur, en évitant les doublons. */
    @Nullable
    public static JobType chooseJob(ColonistEntity npc, ServerLevel level, ColonyData data) {
        BlockPos hall = npc.getTownHall();
        if (hall == null) return null;
        BlockPos free = data.findFreeHut(level, hall, npc.blockPosition(), null);
        if (free != null) {
            JobType j = data.jobOf(free);
            if (j != null && j.autoAssignable()) return j;
        }
        Map<JobType, Integer> counts = new EnumMap<>(JobType.class);
        for (NpcRecord r : members(level, hall)) {
            if (r.job() != null) counts.merge(r.job(), 1, Integer::sum);
        }
        NpcRecord me = npc.record();
        JobType best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (JobType j : JobType.values()) {
            if (!j.autoAssignable() || j == JobType.MERCHANT) continue; // marchand : seulement avec une échoppe libre
            double s = me.level(j.skill()) - 6.0 * counts.getOrDefault(j, 0);
            if (s > bestScore) {
                bestScore = s;
                best = j;
            }
        }
        return best;
    }

    /** Les colons vivants rattachés à cet hôtel de ville. */
    public static List<NpcRecord> members(ServerLevel level, BlockPos hall) {
        List<NpcRecord> out = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && hall.equals(r.hall())) out.add(r);
        }
        return out;
    }

    /** Un coin de travail près de l'hôtel de ville (sans atelier). */
    public static BlockPos pickWorkplace(ColonistEntity npc, ServerLevel level) {
        BlockPos hall = npc.getTownHall() != null ? npc.getTownHall() : npc.blockPosition();
        Predicate<BlockPos> allowed = openGround(npc);
        // mairie sur la place du marché : on se répartit tout autour, dans les rues, au lieu de s'entasser au bord le plus proche
        ColonyData.Colony c = npc.colony();
        boolean square = c != null && c.onMarket(hall);
        BlockPos mid = square ? c.market.getCenter() : hall;
        for (int i = 0; i < 80; i++) {
            double a = npc.getRandom().nextDouble() * Math.PI * 2;
            int r = square ? 28 + npc.getRandom().nextInt(35) : 7 + npc.getRandom().nextInt(8 + i / 2);
            int x = mid.getX() + (int) Math.round(Math.cos(a) * r);
            int z = mid.getZ() + (int) Math.round(Math.sin(a) * r);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos p = new BlockPos(x, y, z);
            if (standable(level, p) && Math.abs(y - hall.getY()) <= 6 && allowed.test(p)) return p;
        }
        return hall;
    }

    /**
     * La place du marché n'est ni un débarras ni une carrière, et la cathédrale est au clergé. Seul celui dont l'atelier
     * ou l'échoppe s'y trouve peut s'y installer.
     */
    public static Predicate<BlockPos> openGround(ColonistEntity npc) {
        ColonyData.Colony c = npc.colony();
        BlockPos hut = npc.record().hut();
        if (c == null || c.market == null && c.cathedral == null || hut != null && c.onMarket(hut)) return p -> true;
        boolean clergy = npc.record().role() == NpcRole.PRIEST || npc.record().role() == NpcRole.POPE;
        return p -> !c.onMarket(p) && (clergy || !c.inCathedral(p));
    }

    public static boolean standable(Level level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)
                && level.getFluidState(p).isEmpty();
    }

    // ---------- blocs utilitaires (coffre, établi, fourneau) ----------

    public enum Utility {
        CHEST(Blocks.CHEST), TABLE(Blocks.CRAFTING_TABLE), FURNACE(Blocks.FURNACE);

        public final Block block;

        Utility(Block block) {
            this.block = block;
        }

        public Item item() {
            return block.asItem();
        }

        /** Ce bloc convient-il ? La table de métier sert de coffre et d'établi. */
        boolean fits(Level level, BlockPos p) {
            BlockState s = level.getBlockState(p);
            if (s.is(block)) return true;
            return switch (this) {
                case CHEST -> level.getBlockEntity(p) instanceof WorkTableBlockEntity;
                case TABLE -> s.getBlock() instanceof HutBlock;
                case FURNACE -> false;
            };
        }

        @Nullable
        BlockPos get(NpcRecord r) {
            return switch (this) {
                case CHEST -> r.chest();
                case TABLE -> r.table();
                case FURNACE -> r.furnace();
            };
        }

        void set(NpcRecord r, @Nullable BlockPos p) {
            switch (this) {
                case CHEST -> r.setChest(p);
                case TABLE -> r.setTable(p);
                case FURNACE -> r.setFurnace(p);
            }
        }
    }

    /**
     * Le bloc utilitaire du colon s'il existe encore. S'il a disparu, on en cherche un du même type
     * libre autour du lieu de travail (que personne d'autre n'utilise) ; sinon null. Celui qui a un atelier fait
     * tout à sa table de métier : c'est son coffre et son établi.
     */
    @Nullable
    public static BlockPos utility(ColonistEntity npc, Utility u) {
        NpcRecord r = npc.record();
        Level level = npc.level();
        if (u != Utility.FURNACE && r.hut() != null && !r.hut().equals(u.get(r))) WorkTable.settle(npc);
        BlockPos p = u.get(r);
        if (p != null && !level.isLoaded(p)) return p;
        // une table de métier n'est à lui que s'il tient encore l'atelier
        boolean left = p != null && level.getBlockState(p).getBlock() instanceof HutBlock && !p.equals(r.hut());
        if (p != null && !left && u.fits(level, p)) return p;
        u.set(r, null);
        // en ville, un seul coffre de travail par foyer : on range avec son conjoint, son parent...
        if (u == Utility.CHEST && storesAtHome(npc) && level instanceof ServerLevel sl) {
            for (NpcRecord o : members(sl, r.hall())) {
                if (o == r || !r.house().equals(o.house()) || o.hut() != null || o.job() == JobType.MERCHANT || o.chest() == null
                        || o.chest().distSqr(r.house()) > 200 || container(level, o.chest()) == null) continue;
                var at = fr.colonie.population.Households.houseAt(sl, o.chest());
                if (at == null || !at.chest().equals(r.house())) continue;
                r.setChest(o.chest());
                return r.chest();
            }
        }
        // les établis peuvent être partagés : on réutilise celui qu'on trouve à côté
        if (u == Utility.TABLE && r.workplace() != null) {
            for (BlockPos q : BlockPos.betweenClosed(r.workplace().offset(-4, -2, -4), r.workplace().offset(4, 2, 4))) {
                if (level.getBlockState(q).is(Blocks.CRAFTING_TABLE)) {
                    u.set(r, q.immutable());
                    return q.immutable();
                }
            }
        }
        return null;
    }

    /** Pose le bloc utilitaire (l'objet doit être dans le sac) près du lieu de travail. */
    @Nullable
    public static BlockPos place(ColonistEntity npc, Utility u, @Nullable BlockPos around) {
        NpcRecord r = npc.record();
        BlockPos base = around != null ? around : r.workplace() != null ? r.workplace() : npc.blockPosition();
        Level level = npc.level();
        // un coffre n'a rien à faire dans la rue : en ville, celui qui n'a pas d'atelier range chez lui ; s'il n'y a plus de
        // place, il se sert du garde-manger (où il laisse le coffre qu'il avait en main)
        BlockPos spot = null;
        if (u == Utility.CHEST && storesAtHome(npc)) {
            spot = homeSpot(npc);
            if (spot == null) {
                Container pantry = container(level, r.house());
                if (pantry == null) return null;
                if (npc.remove(s -> s.is(u.item()), 1) > 0) {
                    ItemStack rest = Economy.insert(pantry, new ItemStack(u.item()));
                    if (!rest.isEmpty()) npc.storeItem(rest);
                }
                u.set(r, r.house());
                return r.house();
            }
        }
        if (spot == null) spot = findSpot(level, base, openGround(npc));
        if (spot == null && around == null) spot = findSpot(level, npc.blockPosition(), openGround(npc)); // ex. lieu de travail au bord de l'eau
        if (spot == null) return null;
        if (npc.remove(s -> s.is(u.item()), 1) < 1) return null;
        level.setBlockAndUpdate(spot, u.block.defaultBlockState());
        u.set(r, spot.immutable());
        if (u == Utility.TABLE) WorkTable.rememberSpareTable(npc, spot);
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        return spot;
    }

    /** Ville de PNJ, un foyer, et ni atelier ni échoppe : sa production se range à la maison. */
    private static boolean storesAtHome(ColonistEntity npc) {
        NpcRecord r = npc.record();
        ColonyData.Colony c = npc.colony();
        return c != null && c.npcOwned && r.hall() != null && r.house() != null && r.hut() == null && r.job() != JobType.MERCHANT;
    }

    /**
     * Ville de PNJ : une place pour son coffre à l'intérieur de sa maison, ou null (plus de place). Le
     * garde-manger est le coffre de plus petite position (voir {@link fr.colonie.population.Households}) : on ne pose
     * jamais avant lui, la maison changerait d'identité.
     */
    @Nullable
    private static BlockPos homeSpot(ColonistEntity npc) {
        NpcRecord r = npc.record();
        if (!(npc.level() instanceof ServerLevel level)) return null;
        var house = fr.colonie.population.Households.houseOf(level, r);
        if (house == null) return null;
        return findSpot(level, house.chest(), q -> {
            if (q.compareTo(house.chest()) <= 0) return false;
            // ni devant la porte, ni au pied d'un lit
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockState s = level.getBlockState(q.relative(d));
                if (s.is(net.minecraft.tags.BlockTags.DOORS) || s.is(net.minecraft.tags.BlockTags.BEDS)) return false;
            }
            var at = fr.colonie.population.Households.houseAt(level, q);
            return at != null && at.chest().equals(house.chest());
        });
    }

    /** Une case libre, au sol ferme, au sec, dans un rayon de 6 blocs. */
    @Nullable
    static BlockPos findSpot(Level level, BlockPos base, Predicate<BlockPos> allowed) {
        BlockPos spot = null;
        for (int radius = 1; radius <= 6 && spot == null; radius++) {
            for (int dx = -radius; dx <= radius && spot == null; dx++) {
                for (int dz = -radius; dz <= radius && spot == null; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = 2; dy >= -2; dy--) {
                        BlockPos q = base.offset(dx, dy, dz);
                        if (level.getBlockState(q).canBeReplaced() && level.getFluidState(q).isEmpty()
                                && level.getBlockState(q.below()).isFaceSturdy(level, q.below(), net.minecraft.core.Direction.UP)
                                && level.getBlockState(q.above()).isAir() && allowed.test(q)) {
                            spot = q;
                            break;
                        }
                    }
                }
            }
        }
        return spot;
    }

    // ---------- stock et marché ----------

    @Nullable
    public static Container container(Level level, @Nullable BlockPos pos) {
        if (pos == null || !level.isLoaded(pos)) return null;
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof Container c ? c : null;
    }

    @Nullable
    public static Container ownChest(ColonistEntity npc) {
        return container(npc.level(), utility(npc, Utility.CHEST));
    }

    /** Nombre d'objets donnés gratuitement par l'hôtel de ville à un colon qui ne peut pas payer. */
    public static final int PUBLIC_AID = 4;

    /** Un vendeur : le coffre d'un autre colon (propriétaire) ou l'hôtel de ville (owner == null). */
    public record Seller(BlockPos pos, Container container, @Nullable UUID owner) {}

    /**
     * Le vendeur le plus proche qui a l'objet voulu (hors le colon lui-même). Dans une ville qui a des échoppes,
     * tout passe par elles : on achète à celle dont c'est la spécialité (voir {@link fr.colonie.social.Trades}), ni
     * chez le voisin, ni à l'hôtel de ville (le maire y travaille, ce n'est pas un magasin). Si elle n'en a plus, un
     * autre échoppier qui en a dans son arrière-boutique en cède : personne ne reste sans outil ni pain. Sans
     * échoppe (une colonie qui n'a pas encore de marchand), on achète au coffre d'un autre habitant ou au grenier de
     * l'hôtel de ville, comme avant.
     */
    @Nullable
    public static Seller findSeller(ColonistEntity npc, Predicate<ItemStack> wanted) {
        if (!(npc.level() instanceof ServerLevel level) || npc.getTownHall() == null) return null;
        BlockPos hall = npc.getTownHall();
        boolean stalls = hasStalls(level, hall);
        Seller best = null, rivalSeller = null, backroom = null;
        double bestD = Double.MAX_VALUE, backD = Double.MAX_VALUE;
        for (NpcRecord r : stalls ? Trades.shops(level, hall) : members(level, hall)) {
            if (r.id().equals(npc.getUUID()) || r.chest() == null) continue;
            Container c = container(level, r.chest());
            if (c == null) continue;
            Trades.Offer offer = offer(level, r, c, wanted);
            if (offer == null) continue;
            // trop cher pour lui : sans échoppe il ira au grenier ; à l'échoppe, le marchand fait crédit pour manger
            if (!canAfford(npc, c, offer.goods(), Trades.marksUp(level, r)) && !(stalls && wantsFood(c, offer.goods()))) continue;

            double d = r.chest().distSqr(npc.blockPosition());
            if (r.isRivalOf(npc.record())) {
                // on n'achète chez son rival qu'en dernier recours (s'il est le seul à l'avoir)
                if (rivalSeller == null) rivalSeller = new Seller(r.chest(), c, r.id());
                continue;
            }
            if (!offer.trade()) {
                // ce n'est pas sa spécialité : seulement si l'échoppe dont c'est le commerce n'en a pas
                if (d < backD) {
                    backD = d;
                    backroom = new Seller(r.chest(), c, r.id());
                }
                continue;
            }
            if (d < bestD) {
                bestD = d;
                best = new Seller(r.chest(), c, r.id());
            }
        }
        if (best == null) best = backroom;
        if (best == null) best = rivalSeller;
        if (best == null && !stalls) {
            Container c = container(level, hall);
            if (c != null && Economy.count(c, wanted) > 0) best = new Seller(hall, c, null);
        }
        return best;
    }

    /**
     * Ce que cet habitant vend, de ce qui est cherché ; null : rien. Dans une ville sans marchand, chacun vend à ses
     * voisins ce qu'il a dans son coffre, comme avant.
     */
    @Nullable
    public static Trades.Offer offer(ServerLevel level, NpcRecord r, Container c, Predicate<ItemStack> wanted) {
        if (Trades.shopkeeper(r)) return Trades.offer(level, r, c, wanted);
        return forSale(c, r.job(), wanted) > 0 ? new Trades.Offer(wanted, true) : null;
    }

    /**
     * En dernier recours, pour travailler (son outil, sa table, un chantier) : ce que l'échoppe n'a pas, chez un autre
     * habitant au-delà de la réserve de son métier, sinon au grenier de l'hôtel de ville. Sans cela, dans une ville à
     * échoppes, le bois du bûcheron et du grenier dormait pendant que le bâtisseur réclamait des planches.
     *
     * @param townPays le trésor de la ville paie (chantier) : peu importe ce qu'il a en bourse
     */
    @Nullable
    public static Seller lastResort(ColonistEntity npc, Predicate<ItemStack> wanted, boolean townPays) {
        if (!(npc.level() instanceof ServerLevel level) || npc.getTownHall() == null) return null;
        Seller best = null;
        double bestD = Double.MAX_VALUE;
        for (NpcRecord r : members(level, npc.getTownHall())) {
            if (r.id().equals(npc.getUUID()) || r.chest() == null) continue;
            Container c = container(level, r.chest());
            if (c == null || forSale(c, r.job(), wanted) == 0) continue;
            if (!townPays && !canAfford(npc, c, wanted, Trades.marksUp(level, r))) continue;
            double d = r.chest().distSqr(npc.blockPosition());
            if (d < bestD) {
                bestD = d;
                best = new Seller(r.chest(), c, r.id());
            }
        }
        if (best != null) return best;
        Container hall = container(level, npc.getTownHall());
        return hall != null && Economy.count(hall, wanted) > 0 ? new Seller(npc.getTownHall(), hall, null) : null;
    }

    /** La ville a-t-elle au moins une échoppe tenue (un marchand avec son coffre) ? */
    public static boolean hasStalls(ServerLevel level, BlockPos hall) {
        for (NpcRecord r : members(level, hall)) {
            if (r.job() == JobType.MERCHANT && r.shopOpen() && container(level, r.chest()) != null) return true;
        }
        return false;
    }

    private static boolean wantsFood(Container c, Predicate<ItemStack> wanted) {
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (wanted.test(s)) return JobRules.isFood(s);
        }
        return false;
    }

    private static boolean canAfford(ColonistEntity npc, Container c, Predicate<ItemStack> wanted, boolean merchant) {
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!wanted.test(s)) continue;
            int price = Economy.price(s);
            if (merchant) price += Math.max(1, price / 4);
            return npc.record().coins() >= price || goods(npc, wanted) >= price;
        }
        return false;
    }

    /**
     * L'échoppe la plus proche de la ville qui fait commerce d'une de ces marchandises et a de quoi en acheter ; null
     * sinon (ou si la ville n'a pas de marché, c'est-à-dire pas de marchand).
     */
    @Nullable
    public static Seller stall(ColonistEntity npc, List<ItemStack> goods) {
        if (!(npc.level() instanceof ServerLevel level) || npc.getTownHall() == null || goods.isEmpty()) return null;
        if (!Trades.market(level, npc.getTownHall())) return null;
        Seller best = null;
        double bestD = 128 * 128;
        for (NpcRecord r : Trades.shops(level, npc.getTownHall())) {
            if (r.coins() <= 0 || r.id().equals(npc.getUUID())) continue;
            Container c = container(level, r.chest());
            double d = r.chest().distSqr(npc.blockPosition());
            if (c == null || d >= bestD) continue;
            boolean buys = false;
            for (ItemStack s : goods) {
                if (Trades.deals(level, r, s) && Trades.wants(r, c, s) > 0 && room(c, s)) {
                    buys = true;
                    break;
                }
            }
            if (!buys) continue;
            bestD = d;
            best = new Seller(r.chest(), c, r.id());
        }
        return best;
    }

    /** Y a-t-il de la place pour au moins un de ces objets dans ce coffre ? */
    public static boolean room(Container c, ItemStack s) {
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack in = c.getItem(i);
            if (in.isEmpty() || in.getCount() < in.getMaxStackSize() && ItemStack.isSameItemSameComponents(in, s)) return true;
        }
        return false;
    }

    /**
     * Ce que l'habitant garde dans son coffre pour son métier et ne vend pas : l'artisan son bois, ses bâtons et son
     * fer (de quoi honorer les commandes), le guérisseur ses herbes (ce sont les remèdes de la ville). Sans cette
     * réserve, au premier jour, tous ceux qui cherchaient un coffre, un établi ou un manche d'outil, et tous ceux qui
     * avaient faim (les baies du guérisseur), vidaient ces deux coffres en une minute. Le forgeron garde quelques
     * lingots pour forger. Le marchand, lui, vend tout.
     */
    public static int reserve(@Nullable JobType job, ItemStack s) {
        if (job == null || s.isEmpty()) return 0;
        return switch (job) {
            case ARTISAN -> s.is(net.minecraft.tags.ItemTags.PLANKS) ? 16 : s.is(net.minecraft.world.item.Items.STICK) ? 8
                    : s.is(net.minecraft.world.item.Items.IRON_INGOT) || s.is(net.minecraft.world.item.Items.IRON_NUGGET)
                    || s.is(net.minecraft.world.item.Items.STRING) ? 4 : 0;
            case HEALER -> fr.colonie.health.Disease.anyHerb(s) ? Integer.MAX_VALUE : 0;
            case SMITH -> s.is(net.minecraft.world.item.Items.IRON_INGOT) ? 8 : 0;
            default -> 0;
        };
    }

    /** Combien d'objets voulus le coffre d'un habitant de ce métier peut vendre (au-delà de sa réserve). */
    public static int forSale(Container c, @Nullable JobType job, Predicate<ItemStack> wanted) {
        Map<Item, Integer> per = new java.util.HashMap<>();
        Map<Item, ItemStack> sample = new java.util.HashMap<>();
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty() || !wanted.test(s)) continue;
            per.merge(s.getItem(), s.getCount(), Integer::sum);
            sample.putIfAbsent(s.getItem(), s);
        }
        int n = 0;
        for (Map.Entry<Item, Integer> e : per.entrySet()) {
            int keep = job == JobType.MERCHANT ? 0 : reserve(job, sample.get(e.getKey()));
            n += Math.max(0, e.getValue() - keep);
        }
        return n;
    }

    /** Prix demandé : l'échoppe vend un quart au-dessus du cours (le marchand gagne sa vie en revendant). */
    public static int askingPrice(ServerLevel level, Seller seller, ItemStack sample) {
        // la nourriture suit la saison : son prix dépend des stocks de la ville et de ce qu'il faut pour l'hiver
        int price = Math.max(1, (int) Math.round(Economy.price(sample) * fr.colonie.colony.Seasons.factorAt(level, seller.pos(), sample)));
        if (seller.owner() == null) return price;
        NpcRecord owner = NpcRegistry.get(level.getServer()).find(seller.owner());
        return Trades.marksUp(level, owner) ? price + Math.max(1, price / 4) : price;
    }

    /** Valeur de ce que le colon peut troquer (ni outils, ni nourriture). */
    private static int goods(ColonistEntity npc, Predicate<ItemStack> wanted) {
        int value = 0;
        for (int i = 0; i < npc.getInventory().getContainerSize(); i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (s.isEmpty() || JobRules.keeps(npc.record().job(), s) || JobRules.isFood(s) || wanted.test(s)) continue;
            value += Economy.price(s) * s.getCount();
        }
        return value;
    }

    /**
     * Troc : le colon laisse dans le coffre du vendeur des marchandises (ni ses outils, ni sa nourriture)
     * qui valent au moins le prix d'un objet, et prend l'objet. Retourne 1, ou 0 s'il n'a rien d'assez précieux.
     */
    private static int barter(ColonistEntity npc, Seller seller, Predicate<ItemStack> wanted, int price) {
        JobType job = npc.record().job();
        List<Integer> slots = new ArrayList<>();
        int value = 0;
        for (int i = 0; i < npc.getInventory().getContainerSize() && value < price; i++) {
            ItemStack s = npc.getInventory().getItem(i);
            if (s.isEmpty() || JobRules.keeps(job, s) || JobRules.isFood(s) || wanted.test(s)) continue;
            slots.add(i);
            value += Economy.price(s) * s.getCount();
        }
        if (value < price) return 0;
        ItemStack got = Economy.take(seller.container(), wanted, 1);
        if (got.isEmpty()) return 0;
        int owed = price;
        for (int i : slots) {
            ItemStack s = npc.getInventory().getItem(i);
            int each = Math.max(1, Economy.price(s));
            int n = Math.min(s.getCount(), (owed + each - 1) / each);
            ItemStack rest = Economy.insert(seller.container(), s.split(n));
            if (!rest.isEmpty()) npc.storeItem(rest);
            owed -= n * each;
            if (owed <= 0) break;
        }
        npc.storeItem(got);
        return 1;
    }

    /**
     * Achète jusqu'à {@code max} objets au vendeur : le colon paie le propriétaire du coffre
     * (ou le trésor de la colonie). Retourne le nombre acheté.
     */
    public static int buy(ColonistEntity npc, Seller seller, Predicate<ItemStack> wanted, int max) {
        if (!(npc.level() instanceof ServerLevel level)) return 0;
        NpcRecord me = npc.record();
        if (seller.owner() != null) {
            // chez un habitant : d'abord sa spécialité, et seulement ce qui dépasse la réserve de son métier
            NpcRecord owner = NpcRegistry.get(level.getServer()).find(seller.owner());
            if (owner != null) {
                Trades.Offer offer = offer(level, owner, seller.container(), wanted);
                if (offer == null) return 0;
                wanted = offer.goods();
            }
            JobType job = owner == null ? null : owner.job();
            Item kind = null;
            Predicate<ItemStack> sold = wanted;
            for (int i = 0; i < seller.container().getContainerSize() && kind == null; i++) {
                ItemStack s = seller.container().getItem(i);
                if (sold.test(s) && forSale(seller.container(), job, st -> st.is(s.getItem())) > 0) kind = s.getItem();
            }
            if (kind == null) return 0;
            Item k = kind;
            wanted = st -> sold.test(st) && st.is(k);
            max = Math.min(max, forSale(seller.container(), job, wanted));
        }
        // combien peut-on payer ?
        ItemStack sample = ItemStack.EMPTY;
        for (int i = 0; i < seller.container().getContainerSize(); i++) {
            ItemStack s = seller.container().getItem(i);
            if (wanted.test(s)) {
                sample = s;
                break;
            }
        }
        if (sample.isEmpty()) return 0;
        int price = askingPrice(level, seller, sample);
        int affordable = price <= 0 ? max : (int) Math.min(max, me.coins() / price);
        if (affordable <= 0) {
            // chez un habitant : pas d'argent, on paie en marchandises (troc)
            if (seller.owner() != null) {
                int b = barter(npc, seller, wanted, price);
                if (b > 0 || !JobRules.isFood(sample)) return b;
                return charity(level, npc, seller, wanted, Math.min(max, PUBLIC_AID), price);
            }
            // grenier du seigneur : qui ne peut pas payer reçoit un peu d'aide (gratuitement)
            ItemStack aid = Economy.take(seller.container(), wanted, Math.min(max, PUBLIC_AID));
            if (aid.isEmpty()) return 0;
            int n = aid.getCount();
            npc.storeItem(aid);
            return n;
        }
        ItemStack got = Economy.take(seller.container(), wanted, affordable);
        if (got.isEmpty()) return 0;
        long cost = (long) price * got.getCount();
        me.addCoins(-cost);
        if (seller.owner() != null) {
            Trades.cash(level, NpcRegistry.get(level.getServer()).find(seller.owner()), cost);
        } else {
            ColonyData.Colony c = npc.colony();
            if (c != null) {
                c.treasury += cost;
                ColonyData.get(level).markDirty();
            }
        }
        int n = got.getCount();
        npc.storeItem(got);
        return n;
    }

    /**
     * Un pauvre qui a faim, à l'échoppe : le maire paie le marchand sur le trésor de la ville (l'aide aux
     * pauvres) ; si le trésor est vide, le marchand lui fait crédit. Personne ne meurt de faim devant une échoppe.
     */
    private static int charity(ServerLevel level, ColonistEntity npc, Seller seller, Predicate<ItemStack> wanted, int n, int price) {
        ItemStack aid = Economy.take(seller.container(), wanted, n);
        if (aid.isEmpty()) return 0;
        ColonyData.Colony c = npc.colony();
        long cost = (long) price * aid.getCount();
        if (c != null && c.treasury >= cost) {
            c.treasury -= cost;
            Trades.cash(level, NpcRegistry.get(level.getServer()).find(seller.owner()), cost);
            ColonyData.get(level).markDirty();
        }
        int got = aid.getCount();
        npc.storeItem(aid);
        return got;
    }
}
