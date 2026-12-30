package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.ToolKind;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BedItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * À chacun sa spécialité : le forgeron vend outils, armes et métaux, le cuisinier le pain et les plats, l'artisan les
 * objets fabriqués, et les marchands se partagent le reste (vivres et produits de la ferme, bois, pierre et charbon)
 * selon leur nombre. Ce qu'une ville n'a personne pour vendre revient au marchand le plus proche de ce commerce : il y
 * a toujours une échoppe, et une seule sorte d'échoppe, pour chaque chose.
 * <p>
 * Ce qu'un habitant possède hors de sa spécialité ne se perd pas : il le porte à l'échoppe dont c'est le commerce, qui
 * le lui achète (voir {@link fr.colonie.ai.actions.ResellAction}). Les objets et les pièces changent seulement de main.
 */
public final class Trades {
    private Trades() {}

    /** Les rayons du marché : chaque objet est dans un seul rayon. */
    public enum Goods {
        /** Outils, armes, armures, métaux et objets de fer. */
        METAL,
        /** Le pain et ce qui est cuisiné. */
        MEAL,
        /** Les objets fabriqués : charrettes, meubles, coffres, torches… */
        CRAFT,
        /** Les produits de la ferme : grain, semences, légumes, viande crue, laine, cuir… */
        FARM,
        /** Bûches, planches, pousses, clôtures. */
        WOOD,
        /** Pierre, charbon, minerais, et tout ce qui n'est pas ailleurs. */
        STONE
    }

    /** La spécialité d'un marchand. */
    public enum Line {
        /** Le seul marchand de la ville : les matières et les vivres que nul artisan ne vend. */
        GENERAL("general", EnumSet.of(Goods.FARM, Goods.WOOD, Goods.STONE)),
        GROCER("grocer", EnumSet.of(Goods.FARM)),
        MATERIALS("materials", EnumSet.of(Goods.WOOD, Goods.STONE)),
        TIMBER("timber", EnumSet.of(Goods.WOOD)),
        MINERALS("minerals", EnumSet.of(Goods.STONE));

        public final String id;
        private final Set<Goods> goods;

        Line(String id, Set<Goods> goods) {
            this.id = id;
            this.goods = goods;
        }

        @Nullable
        public static Line byId(String id) {
            for (Line l : values()) if (l.id.equals(id)) return l;
            return null;
        }
    }

    // ================================================================ les rayons

    private static final Map<Item, Goods> GOODS = new IdentityHashMap<>();

    /** Le rayon où cet objet se vend. */
    public static Goods of(ItemStack s) {
        return GOODS.computeIfAbsent(s.getItem(), it -> sort(it, new ItemStack(it)));
    }

    private static Goods sort(Item it, ItemStack s) {
        if (it instanceof TieredItem || it instanceof ArmorItem || it instanceof ShieldItem || it instanceof ProjectileWeaponItem
                || s.is(ItemTags.ARROWS) || s.is(Tags.Items.INGOTS) || s.is(Tags.Items.NUGGETS) || s.is(ItemTags.ANVIL)
                || IRONWORK.contains(it)) return Goods.METAL;
        for (ToolKind k : ToolKind.values()) if (k.matches(s)) return Goods.METAL;
        if (ColonieMod.MODID.equals(BuiltInRegistries.ITEM.getKey(it).getNamespace())) return Goods.CRAFT;
        if (MEALS.contains(it)) return Goods.MEAL;
        if (JobRules.isFood(s) || FARM.contains(it) || s.is(Tags.Items.SEEDS) || s.is(Tags.Items.CROPS) || s.is(ItemTags.WOOL)
                || s.is(ItemTags.FLOWERS) || s.is(Tags.Items.DYES)) return Goods.FARM;
        if (it instanceof BedItem || CRAFTS.contains(it) || s.is(Tags.Items.CHESTS) || s.is(Tags.Items.BARRELS)
                || s.is(ItemTags.BOATS) || s.is(ItemTags.BANNERS) || s.is(ItemTags.WOOL_CARPETS) || s.is(ItemTags.CANDLES)) return Goods.CRAFT;
        if (s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS) || s.is(ItemTags.SAPLINGS) || s.is(ItemTags.LEAVES)
                || s.is(ItemTags.WOODEN_SLABS) || s.is(ItemTags.WOODEN_STAIRS) || s.is(ItemTags.WOODEN_FENCES)
                || s.is(ItemTags.WOODEN_DOORS) || s.is(ItemTags.WOODEN_TRAPDOORS) || s.is(ItemTags.WOODEN_BUTTONS)
                || s.is(ItemTags.WOODEN_PRESSURE_PLATES) || s.is(ItemTags.FENCE_GATES) || s.is(ItemTags.SIGNS)
                || s.is(ItemTags.HANGING_SIGNS) || s.is(Items.STICK)) return Goods.WOOD;
        return Goods.STONE;
    }

    private static final Set<Item> IRONWORK = Set.of(Items.IRON_BLOCK, Items.GOLD_BLOCK, Items.COPPER_BLOCK, Items.IRON_BARS,
            Items.IRON_DOOR, Items.IRON_TRAPDOOR, Items.CHAIN, Items.BUCKET, Items.WATER_BUCKET, Items.LAVA_BUCKET, Items.SHEARS,
            Items.FLINT_AND_STEEL, Items.CAULDRON, Items.HOPPER, Items.BELL, Items.LANTERN, Items.SOUL_LANTERN, Items.RAIL,
            Items.COMPASS, Items.CLOCK, Items.TRIDENT, Items.MACE, Items.IRON_HORSE_ARMOR, Items.GOLDEN_HORSE_ARMOR);

    private static final Set<Item> MEALS = Set.of(Items.BREAD, Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_MUTTON,
            Items.COOKED_CHICKEN, Items.COOKED_RABBIT, Items.COOKED_COD, Items.COOKED_SALMON, Items.BAKED_POTATO, Items.COOKIE,
            Items.CAKE, Items.PUMPKIN_PIE, Items.MUSHROOM_STEW, Items.RABBIT_STEW, Items.BEETROOT_SOUP, Items.SUSPICIOUS_STEW,
            Items.GOLDEN_APPLE, Items.GOLDEN_CARROT);

    private static final Set<Item> FARM = Set.of(Items.WHEAT, Items.HAY_BLOCK, Items.SUGAR_CANE, Items.SUGAR, Items.EGG,
            Items.MILK_BUCKET, Items.LEATHER, Items.FEATHER, Items.STRING, Items.RABBIT_HIDE, Items.PUMPKIN, Items.CARVED_PUMPKIN,
            Items.MELON, Items.CACTUS, Items.KELP, Items.HONEYCOMB, Items.BONE_MEAL, Items.COCOA_BEANS, Items.NETHER_WART,
            Items.BROWN_MUSHROOM, Items.RED_MUSHROOM, Items.LILY_PAD, Items.VINE, Items.BAMBOO);

    private static final Set<Item> CRAFTS = Set.of(Items.CRAFTING_TABLE, Items.FURNACE, Items.BLAST_FURNACE, Items.SMOKER,
            Items.TORCH, Items.LADDER, Items.BOWL, Items.PAPER, Items.BOOK, Items.WRITABLE_BOOK, Items.BOOKSHELF, Items.LECTERN,
            Items.LOOM, Items.COMPOSTER, Items.STONECUTTER, Items.GRINDSTONE, Items.CARTOGRAPHY_TABLE, Items.FLETCHING_TABLE,
            Items.SMITHING_TABLE, Items.CAMPFIRE, Items.PAINTING, Items.ITEM_FRAME, Items.LEAD, Items.SADDLE, Items.FISHING_ROD,
            Items.BREWING_STAND, Items.GLASS_BOTTLE, Items.FLOWER_POT, Items.JUKEBOX, Items.NOTE_BLOCK, Items.ARMOR_STAND);

    // ================================================================ qui tient échoppe, et de quoi

    /** Un métier qui tient échoppe : il vend lui-même, à son coffre. */
    public static boolean shopkeeper(@Nullable JobType job) {
        return job == JobType.MERCHANT || own(job) != null;
    }

    /** Tient-il une échoppe ouverte ? Le métier ne suffit pas : il lui faut un vrai comptoir (voir {@link Shops#check}). */
    public static boolean shopkeeper(NpcRecord r) {
        return r.chest() != null && r.shopOpen() && shopkeeper(r.job());
    }

    /** Le rayon d'un artisan qui vend ce qu'il fabrique, null pour les autres. */
    @Nullable
    private static Goods own(@Nullable JobType job) {
        if (job == null) return null;
        return switch (job) {
            case SMITH -> Goods.METAL;
            case COOK -> Goods.MEAL;
            case ARTISAN -> Goods.CRAFT;
            default -> null;
        };
    }

    /** Une ville et ses échoppes, revues toutes les 5 secondes (on ne parcourt pas tous les habitants à chaque pas). */
    private record Town(long at, List<NpcRecord> shops, Map<UUID, Set<Goods>> deals, boolean merchants) {}

    private static final Map<BlockPos, Town> TOWNS = new HashMap<>();
    @Nullable
    private static MinecraftServer server;

    private static Town town(ServerLevel level, BlockPos hall) {
        if (server != level.getServer()) { // un autre monde : rien de l'ancien ne vaut
            TOWNS.clear();
            server = level.getServer();
        }
        long now = level.getGameTime();
        Town t = TOWNS.get(hall);
        if (t != null && now - t.at < 100) return t;
        List<NpcRecord> shops = new ArrayList<>();
        for (NpcRecord r : WorkSite.members(level, hall)) if (shopkeeper(r)) shops.add(r);
        Map<UUID, Set<Goods>> deals = share(level, shops);
        boolean merchants = shops.stream().anyMatch(r -> r.job() == JobType.MERCHANT);
        t = new Town(now, shops, deals, merchants);
        if (TOWNS.size() > 512) TOWNS.clear();
        TOWNS.put(hall.immutable(), t);
        return t;
    }

    /** Les échoppes de la ville (marchands, forgerons, cuisiniers, artisans qui ont un coffre). */
    public static List<NpcRecord> shops(ServerLevel level, BlockPos hall) {
        List<NpcRecord> out = new ArrayList<>();
        for (NpcRecord r : town(level, hall).shops) {
            if (r.status() == NpcRecord.Status.VIVANT && shopkeeper(r) && hall.equals(r.hall())) out.add(r);
        }
        return out;
    }

    /**
     * Partage les rayons entre ces échoppes : chaque artisan le sien, les marchands le reste. Un rayon sans artisan
     * (pas de forgeron au village) revient au marchand dont le commerce en est le plus proche.
     */
    public static Map<UUID, Set<Goods>> share(ServerLevel level, Collection<NpcRecord> shops) {
        List<NpcRecord> merchants = new ArrayList<>();
        Set<Goods> covered = EnumSet.noneOf(Goods.class);
        Map<UUID, Set<Goods>> out = new HashMap<>();
        for (NpcRecord r : shops) {
            if (r.job() == JobType.MERCHANT) merchants.add(r);
            Goods g = own(r.job());
            if (g == null) continue;
            covered.add(g);
            out.put(r.id(), EnumSet.of(g));
        }
        assign(level, merchants);
        for (NpcRecord m : merchants) {
            Set<Goods> d = EnumSet.copyOf(m.stallLine().goods);
            if (d.contains(Goods.FARM) && !covered.contains(Goods.MEAL)) d.add(Goods.MEAL);
            if (d.contains(Goods.WOOD) && !covered.contains(Goods.CRAFT)) d.add(Goods.CRAFT);
            if (d.contains(Goods.STONE) && !covered.contains(Goods.METAL)) d.add(Goods.METAL);
            out.put(m.id(), d);
        }
        return out;
    }

    /** Les spécialités pour ce nombre de marchands. */
    private static List<Line> lines(int merchants) {
        if (merchants <= 0) return List.of();
        if (merchants == 1) return List.of(Line.GENERAL);
        if (merchants == 2) return List.of(Line.GROCER, Line.MATERIALS);
        List<Line> out = new ArrayList<>();
        Line[] turn = {Line.GROCER, Line.TIMBER, Line.MINERALS};
        for (int i = 0; i < merchants; i++) out.add(turn[i % 3]);
        return out;
    }

    /**
     * Donne sa spécialité à chaque marchand. Il la garde tant qu'elle a sa place ; une spécialité libre va à celui dont
     * l'échoppe est déjà la mieux garnie de ces marchandises.
     */
    private static void assign(ServerLevel level, List<NpcRecord> merchants) {
        List<Line> open = new ArrayList<>(lines(merchants.size()));
        List<NpcRecord> free = new ArrayList<>();
        for (NpcRecord m : merchants) if (m.stallLine() == null || !open.remove(m.stallLine())) free.add(m);
        for (Line l : open) {
            NpcRecord best = null;
            int bestV = -1;
            for (NpcRecord m : free) {
                Container c = WorkSite.container(level, m.chest());
                int v = 0;
                for (int i = 0; c != null && i < c.getContainerSize(); i++) {
                    ItemStack s = c.getItem(i);
                    if (!s.isEmpty() && l.goods.contains(of(s))) v += Economy.price(s) * s.getCount();
                }
                if (v > bestV) {
                    bestV = v;
                    best = m;
                }
            }
            best.setStallLine(l);
            free.remove(best);
        }
    }

    /** Les rayons que tient cet habitant (aucun s'il ne tient pas échoppe). */
    public static Set<Goods> deals(ServerLevel level, @Nullable NpcRecord r) {
        if (r == null || !shopkeeper(r)) return Set.of();
        Goods g = own(r.job());
        if (g != null) return EnumSet.of(g);
        if (r.hall() == null) return Line.GENERAL.goods;
        Set<Goods> d = town(level, r.hall()).deals.get(r.id());
        return d != null ? d : r.stallLine() != null ? r.stallLine().goods : Set.of(); // échoppe ouverte à l'instant
    }

    /** Cet objet est-il de sa spécialité ? */
    public static boolean deals(ServerLevel level, @Nullable NpcRecord r, ItemStack s) {
        return !s.isEmpty() && deals(level, r).contains(of(s));
    }

    /** La ville a-t-elle un marchand ? Sans lui, il n'y a pas de marché : on s'arrange entre voisins et au grenier. */
    public static boolean market(ServerLevel level, @Nullable BlockPos hall) {
        return hall != null && town(level, hall).merchants;
    }

    /** L'échoppe de la ville qui tient ce rayon (la première trouvée), ou null. */
    @Nullable
    public static NpcRecord dealer(ServerLevel level, @Nullable BlockPos hall, ItemStack s) {
        if (hall == null) return null;
        for (NpcRecord r : shops(level, hall)) if (deals(level, r, s)) return r;
        return null;
    }

    /** L'enseigne : « Forgeron », « Épicier », « Marchand de bois »… */
    public static Component title(NpcRecord r) {
        if (r.job() == null) return Component.translatable("job.colonie.none");
        if (r.job() != JobType.MERCHANT || r.stallLine() == null || r.stallLine() == Line.GENERAL) return r.job().displayName();
        return Component.translatable("trade.colonie." + r.stallLine().id);
    }

    /** Le nom de l'enseigne dans les traductions des panneaux (« sign.colonie.trade.<id>.<ligne> »). */
    public static String signId(NpcRecord r) {
        return r.job() == JobType.MERCHANT ? (r.stallLine() == null ? Line.GENERAL : r.stallLine()).id : String.valueOf(r.job().id());
    }

    // ================================================================ ce qui est à vendre, ce qui est à écouler

    /** Une marchandise à l'étal, et combien il y en a à vendre. */
    public record Ware(ItemStack sample, int count) {}

    /**
     * Ce que l'échoppe propose au joueur : sa spécialité seulement, sans les objets volés ni la réserve de l'artisan ;
     * le plus cher d'abord.
     */
    public static List<Ware> wares(ServerLevel level, NpcRecord r, Container stall) {
        Map<Item, Integer> count = new LinkedHashMap<>();
        Map<Item, ItemStack> samples = new HashMap<>();
        for (int i = 0; i < stall.getContainerSize(); i++) {
            ItemStack s = stall.getItem(i);
            if (!deals(level, r, s) || fr.colonie.player.Justice.isStolen(s)) continue;
            count.merge(s.getItem(), s.getCount(), Integer::sum);
            samples.putIfAbsent(s.getItem(), s);
        }
        List<Ware> out = new ArrayList<>();
        count.forEach((it, n) -> {
            ItemStack sample = samples.get(it);
            int left = n - WorkSite.reserve(r.job(), sample);
            if (left > 0) out.add(new Ware(sample.copyWithCount(1), left));
        });
        out.sort(java.util.Comparator.comparingInt((Ware w) -> -Economy.price(w.sample())));
        return out;
    }

    /** Ce qu'un habitant garde dans son coffre pour travailler et manger ; le reste, hors de sa spécialité, s'écoule. */
    public static int kept(@Nullable JobType job, ItemStack s) {
        int food = JobRules.isFood(s) ? 4 : 0;
        if (job == null || job == JobType.MERCHANT) return food;
        if (JobRules.keeps(job, s)) return Integer.MAX_VALUE;
        int work = WorkSite.reserve(job, s);
        // le forgeron : les manches de ses outils
        if (job == JobType.SMITH && (s.is(ItemTags.PLANKS) || s.is(Items.STICK) || s.is(ItemTags.LOGS))) work = 16;
        return Math.max(food, work);
    }

    /**
     * Une offre : parmi ce que cherche l'acheteur, ce que cette échoppe lui vend. {@code trade} faux : ce n'est pas sa
     * spécialité, il ne le cède à un habitant de la ville que si personne d'autre n'en a (jamais au joueur).
     */
    public record Offer(Predicate<ItemStack> goods, boolean trade) {}

    /** Ce que cet échoppier a à vendre à un habitant, de ce qu'il cherche ; null : rien. */
    @Nullable
    public static Offer offer(ServerLevel level, NpcRecord r, Container c, Predicate<ItemStack> wanted) {
        Set<Goods> d = deals(level, r);
        Predicate<ItemStack> trade = s -> wanted.test(s) && d.contains(of(s));
        if (WorkSite.forSale(c, r.job(), trade) > 0) return new Offer(trade, true);
        boolean merchant = r.job() == JobType.MERCHANT;
        Predicate<ItemStack> back = s -> wanted.test(s) && !d.contains(of(s))
                && (merchant || !JobRules.keeps(r.job(), s));
        return WorkSite.forSale(c, r.job(), back) > 0 ? new Offer(back, false) : null;
    }

    /** Ce qu'un marchand garde en bourse quand il achète autre chose que de quoi manger : de quoi payer le client suivant. */
    private static final int PURSE = 24;
    /** Ce qu'il accepte d'avoir en magasin de chaque chose : vivres, marchandises, terre et gravier (qui ne se vendent guère). */
    private static final int STOCK_FOOD = 192, STOCK_GOODS = 64, STOCK_SOIL = 16;

    /** Au plus combien de ces objets un marchand veut avoir en magasin. */
    public static int stock(ItemStack s) {
        if (JobRules.isFood(s) || s.is(Items.WHEAT)) return STOCK_FOOD;
        boolean soil = s.is(net.minecraft.tags.ItemTags.DIRT) || s.is(net.minecraft.tags.ItemTags.SAND) || s.is(Items.GRAVEL);
        return soil ? STOCK_SOIL : STOCK_GOODS;
    }

    /**
     * Combien de ces objets l'échoppe achèterait encore aux habitants : ce qu'elle peut payer, et, pour un marchand, pas
     * plus que ce qu'il écoulera (il se ruinait en achetant des centaines de blocs de terre). Ce qu'il refuse va au
     * grenier de la ville ou reste au producteur. Le joueur, lui, vend tant que la bourse suit.
     */
    public static int wants(NpcRecord shop, Container stall, ItemStack s) {
        long purse = shop.coins();
        long room = Integer.MAX_VALUE;
        if (shop.job() == JobType.MERCHANT) {
            int most = stock(s);
            if (most != STOCK_FOOD) purse -= PURSE;
            room = most - Economy.count(stall, in -> in.is(s.getItem()));
        }
        return (int) Math.max(0, Math.min(room, purse / Math.max(1, Economy.price(s))));
    }

    /**
     * Un habitant vend à une échoppe jusqu'à {@code max} objets de cette pile, au cours : l'échoppe paie de sa bourse et
     * range la marchandise dans son coffre. La pile diminue d'autant. Retourne la somme payée (0 : ce n'est pas son
     * commerce, plus d'argent, ou plus de place).
     */
    public static long sell(ServerLevel level, NpcRecord seller, NpcRecord shop, Container stall, ItemStack s, int max) {
        if (s.isEmpty() || !deals(level, shop, s) || fr.colonie.player.Justice.isStolen(s)) return 0;
        int unit = Math.max(1, Economy.price(s));
        int n = (int) Math.min(Math.min(max, s.getCount()), wants(shop, stall, s));
        if (n <= 0) return 0;
        ItemStack rest = Economy.insert(stall, s.copyWithCount(n));
        n -= rest.getCount();
        if (n <= 0) return 0;
        s.shrink(n);
        long paid = (long) n * unit;
        shop.addCoins(-paid);
        seller.addCoins(paid);
        return paid;
    }

    // ================================================================ l'argent

    /** Un quart de plus que le cours : la part de l'échoppe (dans une ville qui a un marché). */
    public static boolean marksUp(ServerLevel level, @Nullable NpcRecord r) {
        return r != null && (r.job() == JobType.MERCHANT || shopkeeper(r) && market(level, r.hall()));
    }

    /**
     * L'échoppe encaisse une vente. L'artisan qui vend lui-même ce qu'il fabrique paie dessus l'impôt de la ville, comme
     * tout producteur ; le marchand non : le producteur l'a déjà payé en lui vendant la marchandise.
     */
    public static void cash(ServerLevel level, @Nullable NpcRecord r, long coins) {
        if (r == null || coins <= 0) return;
        r.addCoins(coins);
        if (r.job() != JobType.MERCHANT && shopkeeper(r) && market(level, r.hall())) tax(level, r, coins);
    }

    /** L'impôt de la ville, en pièces, sur ce qu'un habitant vient de gagner (arrondi au hasard, juste sur la durée). */
    public static void tax(ServerLevel level, NpcRecord r, long earned) {
        ColonyData data = ColonyData.get(level);
        ColonyData.Colony c = r.hall() == null ? null : data.colony(r.hall());
        if (c == null || !c.founded || c.taxRate <= 0) return;
        int tax = Economy.taxShare((int) Math.min(Integer.MAX_VALUE, earned), c.taxRate, level.random);
        if (tax <= 0) return;
        r.addCoins(-tax);
        c.treasury += tax;
        data.markDirty();
    }
}
