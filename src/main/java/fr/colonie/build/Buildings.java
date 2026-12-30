package fr.colonie.build;

import fr.colonie.colony.JobType;
import fr.colonie.core.Reg;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.Map;

/**
 * Générateurs de bâtiments : chaque appel produit une variante (taille, matériaux, aménagement) d'un genre
 * de bâtiment. Façade au nord (z = 0), porte en (doorX, 1, 0).
 */
public final class Buildings {
    private Buildings() {}

    private static final Block[] BEDS = {Blocks.RED_BED, Blocks.BLUE_BED, Blocks.WHITE_BED, Blocks.YELLOW_BED,
            Blocks.GREEN_BED, Blocks.BROWN_BED, Blocks.LIGHT_GRAY_BED, Blocks.ORANGE_BED};

    private static Block bed(RandomSource r) {
        return BEDS[r.nextInt(BEDS.length)];
    }

    private static BlockState lantern() {
        return Blocks.LANTERN.defaultBlockState();
    }

    private static BlockState hanging() {
        return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(id));
    }

    public static Block hut(JobType job) {
        return switch (job) {
            case LUMBERJACK -> Reg.HUT_LUMBERJACK.get();
            case MINER -> Reg.HUT_MINER.get();
            case FARMER -> Reg.HUT_FARMER.get();
            case SMITH -> Reg.HUT_SMITH.get();
            case COOK -> Reg.HUT_COOK.get();
            case GUARD -> Reg.HUT_GUARD.get();
            case BUILDER -> Reg.HUT_BUILDER.get();
            case ENGINEER -> Reg.HUT_ENGINEER.get();
            case MERCHANT -> Reg.HUT_MERCHANT.get();
            case ARTISAN -> Reg.HUT_ARTISAN.get();
            case BREEDER -> Reg.HUT_BREEDER.get();
            case HEALER -> Reg.HUT_HEALER.get();
        };
    }

    // ================= structure commune =================

    /**
     * Corps d'une maison : plancher, murs (soubassement en pierre, colombages), poteaux d'angle, fenêtres,
     * porte, étage éventuel, toit à deux pans. Renvoie la hauteur du dernier niveau habitable.
     */
    private static Blueprint shell(Blueprint b, Palette p, RandomSource r, boolean twoFloors, boolean stoneWalls) {
        int w = b.w, d = b.d;
        int top = twoFloors ? 8 : 4; // dernier rang de mur
        BlockState wall = stoneWalls ? p.stone().defaultBlockState() : p.wall();
        b.fill(0, 0, 0, w - 1, 0, d - 1, p.floor());
        b.air(1, 1, 1, w - 2, top, d - 2);
        b.walls(0, 0, w - 1, d - 1, 1, 1, p.wallLower().defaultBlockState());
        b.walls(0, 0, w - 1, d - 1, 2, top, wall);
        b.corners(0, 0, w - 1, d - 1, 1, top, p.log());
        if (!stoneWalls) {
            // poutre horizontale sous le toit
            for (int x = 0; x < w; x++) {
                b.set(x, top, 0, p.log().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
                b.set(x, top, d - 1, p.log().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            }
        }
        // fenêtres
        int[] levels = twoFloors ? new int[]{2, 6} : new int[]{2};
        for (int y : levels) {
            for (int x = 2; x < w - 2; x += 2) {
                if (x != b.doorX && x != b.doorX - 1 && x != b.doorX + 1) b.set(x, y, 0, Blocks.GLASS_PANE);
                b.set(x, y, d - 1, Blocks.GLASS_PANE);
            }
            for (int z = 2; z < d - 2; z += 2) {
                b.set(0, y, z, Blocks.GLASS_PANE);
                b.set(w - 1, y, z, Blocks.GLASS_PANE);
            }
        }
        if (twoFloors) {
            b.fill(1, 4, 1, w - 2, 4, d - 2, p.floor());
            b.air(1, 5, 1, w - 2, top, d - 2);
            // trappe et échelle dans un coin
            for (int y = 1; y <= 4; y++) {
                b.set(w - 2, y, d - 2, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
            }
        }
        b.door(b.doorX, 1, 0, p.door(), Direction.NORTH);
        // marche devant la porte
        b.set(b.doorX, 0, -1, p.stairs().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        BlockState roofSt = p.roofStairs(), roofSl = p.roofSlab();
        if (w >= d) b.gableRoofX(0, 0, w - 1, d - 1, top + 1, roofSt, roofSl, wall);
        else b.gableRoofZ(0, 0, w - 1, d - 1, top + 1, roofSt, roofSl, wall);
        b.foundationBlock = p.foundation().defaultBlockState();
        return b;
    }

    // ================= maisons =================

    /** Maison de famille : un ou deux lits, trois dans une grande, quatre dans une maison à étage (toujours moins qu'un refuge). */
    public static Blueprint house(Palette p, RandomSource r) {
        int size = r.nextInt(4);
        int w = 7 + (size >= 2 ? 2 : 0) + r.nextInt(2);
        int d = 6 + r.nextInt(3);
        boolean two = size == 3;
        Blueprint b = new Blueprint("maison", Blueprint.Use.HOUSE, w, two ? 16 : 11, d);
        b.doorX = 2 + r.nextInt(Math.max(1, w - 4));
        shell(b, p, r, two, false);
        int bedY = two ? 5 : 1;
        Block bed = bed(r);
        int beds = r.nextInt(3) == 0 ? 1 : 2;
        b.bed(1, bedY, d - 2, Direction.NORTH, bed);
        if (beds == 2 || size > 0) b.bed(2, bedY, d - 2, Direction.NORTH, bed);
        // plus la maison est grande, plus elle a de lits : une grande maison est faite pour une famille, pas pour rester vide
        if (size >= 2) b.bed(two ? 4 : w - 3, bedY, d - 2, Direction.NORTH, bed);
        if (two) b.bed(5, bedY, d - 2, Direction.NORTH, bed);
        b.set(w - 2, 1, 1, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.set(w - 2, 1, two ? d - 3 : d - 2, r.nextBoolean() ? Blocks.CRAFTING_TABLE.defaultBlockState()
                : Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.set(1, 1, 1, lantern());
        if (two) b.set(1, 5, 1, lantern());
        // table et chaise
        if (w >= 8) {
            b.set(w / 2, 1, d / 2, p.fence());
            b.set(w / 2, 2, d / 2, block(p.wood() + "_pressure_plate").defaultBlockState());
            b.set(w / 2 + 1, 1, d / 2, p.stairs().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        }
        // jardinet de fleurs devant
        if (r.nextBoolean()) {
            for (int x = 0; x < w; x++) if (Math.abs(x - b.doorX) > 1 && r.nextInt(3) > 0) {
                b.set(x, 1, -1, r.nextBoolean() ? Blocks.POPPY : Blocks.DANDELION);
                b.set(x, 0, -1, Blocks.GRASS_BLOCK);
            }
        }
        return b;
    }

    /**
     * Refuge : une grande maison commune à deux niveaux (dix lits, un garde-manger, une grande table). Y dorment
     * et y mangent ceux qui n'ont pas de maison de famille (voir {@code Households}).
     */
    public static Blueprint refuge(Palette p, RandomSource r) {
        int w = 13, d = 9;
        Blueprint b = new Blueprint("refuge", Blueprint.Use.HOUSE, w, 16, d);
        b.doorX = w / 2;
        shell(b, p, r, true, false);
        Block bed = bed(r);
        for (int x = 1; x <= 9; x += 2) {
            b.bed(x, 1, d - 2, Direction.NORTH, bed);
            b.bed(x, 5, d - 2, Direction.NORTH, bed);
        }
        b.set(w - 2, 1, 1, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.set(w - 2, 1, 3, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.set(1, 1, 1, lantern());
        b.set(1, 5, 1, lantern());
        b.set(w - 3, 5, 1, lantern());
        // grande table commune
        for (int x = 3; x <= 7; x++) {
            b.set(x, 1, 3, p.fence());
            b.set(x, 2, 3, block(p.wood() + "_pressure_plate").defaultBlockState());
        }
        return b;
    }

    /** Maison du seigneur (joueur) : grande, deux niveaux ; ses lits ne sont pas pris par les colons. */
    public static Blueprint manor(Palette p, RandomSource r) {
        int w = 11, d = 9;
        Blueprint b = new Blueprint("manoir", Blueprint.Use.HOUSE, w, 16, d);
        b.doorX = w / 2;
        shell(b, p, r, true, true);
        b.set(1, 1, 1, Blocks.CRAFTING_TABLE);
        b.set(2, 1, 1, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        b.set(1, 1, d - 2, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        b.set(1, 1, d - 3, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        for (int x = 3; x < w - 3; x++) b.set(x, 1, d - 2, Blocks.BOOKSHELF);
        b.set(w - 3, 1, 1, lantern());
        b.bed(2, 5, d - 2, Direction.NORTH, Blocks.RED_BED);
        b.set(4, 5, d - 2, Blocks.CHEST.defaultBlockState());
        b.set(w / 2, 5, 2, lantern());
        for (int x = 2; x < w - 3; x++) b.set(x, 5, d / 2, Blocks.RED_CARPET);
        BlockState banner = Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH);
        b.set(b.doorX - 2, 3, -1, banner);
        b.set(b.doorX + 2, 3, -1, banner);
        return b;
    }

    // ================= ateliers =================

    /** L'atelier d'un métier : le bloc du métier est l'établi et le rangement de l'ouvrier, sans coffre ni établi à côté. */
    public static Blueprint workshop(Palette p, RandomSource r, JobType job) {
        if (job == JobType.MERCHANT) return shop(p, r);
        int w = 7 + r.nextInt(2), d = 7;
        Blueprint b = new Blueprint("atelier_" + job.id(), Blueprint.Use.WORKSHOP, w, 11, d);
        b.job = job;
        boolean shop = fr.colonie.social.Trades.shopkeeper(job); // il vend ce qu'il fait : façade d'échoppe
        if (shop) b.doorX = 1;
        shell(b, p, r, false, job == JobType.SMITH || job == JobType.GUARD);
        BlockState hut = hut(job).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        if (shop) {
            // sa table de métier tient lieu de coffre au comptoir : c'est là qu'est rangé ce qu'il vend
            counter(b, SHOP_X, 0, hut);
            shopFront(b, p);
            b.marker(Blueprint.MarkerKind.WORKER, SHOP_X, 1, 1, job.id());
        } else {
            int hx = w / 2, hz = d - 2;
            b.set(hx, 1, hz, hut);
            b.marker(Blueprint.MarkerKind.WORKER, hx, 1, hz - 1, job.id());
        }
        b.bed(1, 1, d - 2, Direction.NORTH, bed(r));
        b.set(w - 2, 1, 1, lantern());
        switch (job) {
            case LUMBERJACK -> {
                b.set(w - 2, 1, d - 2, p.log());
                b.set(w - 2, 1, d - 3, p.log());
                b.fill(1, 1, 1, 1, 2, 2, p.log().setValue(BlockStateProperties.AXIS, Direction.Axis.Z)); // tas de bûches
            }
            case MINER -> {
                b.set(w - 2, 1, d - 2, Blocks.BARREL);
                b.set(w - 2, 1, d - 3, Blocks.COBBLESTONE);
                b.set(w - 2, 1, 2, Blocks.RAIL);
            }
            case FARMER -> {
                b.set(w - 2, 1, d - 2, Blocks.COMPOSTER);
                b.set(w - 2, 1, d - 3, Blocks.HAY_BLOCK);
                b.set(w - 2, 2, d - 2, Blocks.HAY_BLOCK);
            }
            case SMITH -> {
                b.set(w - 2, 1, d - 2, Blocks.BLAST_FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
                b.set(w - 2, 1, d - 3, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
                b.set(w - 2, 1, 2, Blocks.ANVIL);
                b.set(2, 1, 1, Blocks.SMITHING_TABLE);
            }
            case COOK -> {
                b.set(w - 2, 1, d - 2, Blocks.SMOKER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
                b.set(w - 2, 1, d - 3, Blocks.BARREL);
                b.set(w - 2, 1, 2, Blocks.CAULDRON);
            }
            case GUARD -> {
                b.bed(2, 1, d - 2, Direction.NORTH, Blocks.RED_BED);
                b.set(w - 2, 1, d - 2, Blocks.TARGET);
                b.set(w - 2, 1, d - 3, Blocks.HAY_BLOCK);
                b.set(w - 2, 1, 2, Blocks.HAY_BLOCK);
            }
            case BUILDER -> {
                b.set(w - 2, 1, d - 2, p.log());
                b.set(w - 2, 1, d - 3, Blocks.COBBLESTONE);
                b.set(w - 2, 1, 2, Blocks.STONECUTTER);
            }
            case ARTISAN -> {
                b.set(w - 2, 1, d - 2, p.log());
                b.set(w - 2, 1, d - 3, p.planks());
                b.set(w - 2, 1, 2, Blocks.FLETCHING_TABLE);
                b.set(2, 1, 1, Blocks.GRINDSTONE);
            }
            case BREEDER -> {
                b.set(w - 2, 1, d - 2, Blocks.HAY_BLOCK);
                b.set(w - 2, 1, d - 3, Blocks.HAY_BLOCK);
                b.set(w - 2, 1, 2, Blocks.HAY_BLOCK);
                b.set(w - 2, 2, 2, Blocks.HAY_BLOCK);
                b.set(2, 1, 1, Blocks.COMPOSTER);
            }
            case HEALER -> { // l'officine : l'alambic, le bac aux herbes, les simples en pot
                b.set(w - 2, 1, d - 2, Blocks.BREWING_STAND);
                b.set(w - 2, 1, d - 3, Blocks.COMPOSTER);
                b.set(w - 2, 1, 2, Blocks.CAULDRON);
                b.set(2, 1, 1, Blocks.POTTED_ALLIUM);
                b.set(3, 1, 1, Blocks.POTTED_OXEYE_DAISY);
            }
        }
        return b;
    }

    // ================= échoppes =================

    /** Milieu du comptoir dans la façade d'une boutique (la porte est en x = 1). */
    private static final int SHOP_X = 4;

    /**
     * Le comptoir, le même pour toutes les échoppes, tourné vers le nord : {@code container} (le coffre du marchand ou la
     * table de métier de l'artisan) entre deux tonneaux, la balance sur l'un d'eux, une baie ouverte au-dessus.
     * {@code Shops.check} vérifie ce modèle : les deux vont ensemble.
     */
    private static void counter(Blueprint b, int cx, int z, BlockState container) {
        BlockState barrel = Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
        b.set(cx - 1, 1, z, barrel);
        b.set(cx, 1, z, container);
        b.set(cx + 1, 1, z, barrel);
        b.air(cx - 1, 2, z, cx + 1, 3, z);
        b.set(cx + 1, 2, z, Reg.TRADE_COUNTER.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    /** L'auvent de toile rouge et blanche, cinq blocs de large, trois au-dessus du comptoir, sur deux poteaux. */
    private static void awning(Blueprint b, Palette p, int cx, int z) {
        for (int i = -2; i <= 2; i++) b.set(cx + i, 4, z, (i & 1) == 0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL);
        b.fill(cx - 2, 1, z, cx - 2, 3, z, p.fence());
        b.fill(cx + 2, 1, z, cx + 2, 3, z, p.fence());
    }

    /** L'auvent d'une boutique : devant la façade (la porte reste dégagée). */
    private static void shopFront(Blueprint b, Palette p) {
        awning(b, p, SHOP_X, -1);
    }

    private static BlockState counterChest() {
        return Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
    }

    /** Ce plan a-t-il un comptoir d'échoppe ? (deux échoppes ne se bâtissent pas côte à côte) */
    public static boolean isShop(Blueprint b) {
        return b.job != null && fr.colonie.social.Trades.shopkeeper(b.job);
    }

    /**
     * L'échoppe du marchand : une boutique sur rue. La façade est percée d'un comptoir ouvert sous un auvent de toile ;
     * sur le comptoir, le seul coffre de la boutique, celui de la marchandise (le panneau du métier se pose
     * dessus, et les quatre plus belles pièces du stock s'y voient), et la balance où l'on vient échanger. Le marchand
     * se tient derrière, son bloc de métier à portée de main, et dort au fond de la boutique. Tonneaux et caisses ne
     * sont que du décor : tout ce qui se vend est dans le coffre du comptoir, et rien d'autre.
     */
    public static Blueprint shop(Palette p, RandomSource r) {
        int w = 7, d = 7;
        Blueprint b = new Blueprint("echoppe", Blueprint.Use.WORKSHOP, w, 11, d);
        b.job = JobType.MERCHANT;
        b.doorX = 1;
        shell(b, p, r, false, false);
        counter(b, SHOP_X, 0, counterChest());
        shopFront(b, p);
        // le marchand derrière son comptoir, son bloc de métier à côté
        b.set(SHOP_X + 1, 1, 1, hut(JobType.MERCHANT).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.marker(Blueprint.MarkerKind.WORKER, SHOP_X, 1, 1, JobType.MERCHANT.id());
        // l'arrière-boutique : son lit, son livre de comptes (lutrin), des tonneaux de réserve
        b.bed(1, 1, d - 2, Direction.NORTH, bed(r));
        b.set(w - 2, 1, d - 2, Blocks.BARREL);
        b.set(w - 2, 2, d - 2, Blocks.BARREL);
        b.set(w - 2, 1, d - 3, Blocks.LECTERN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.set(w - 2, 3, d - 2, lantern());
        b.set(2, 1, d - 2, lantern());
        return b;
    }

    /**
     * La même échoppe sans la maison : l'auvent sur ses poteaux, le comptoir, le vendeur derrière, un petit toit. Pour
     * les halles, la nef de la cathédrale, une place. {@code ground} faux : posée telle quelle sur un sol déjà fait.
     */
    public static Blueprint marketStall(Palette p, JobType job, boolean ground) {
        int w = 5, d = 4, cx = 2;
        Blueprint b = new Blueprint("etal_" + job.id(), Blueprint.Use.MARKET, w, 6, d);
        b.job = job;
        b.doorX = cx;
        b.foundation = ground;
        b.clearAbove = ground;
        b.foundationBlock = p.foundation().defaultBlockState();
        if (ground) b.fill(0, 0, 0, w - 1, 0, d - 1, p.path());
        BlockState hut = hut(job).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        boolean merchant = job == JobType.MERCHANT;
        awning(b, p, cx, 0);
        counter(b, cx, 1, merchant ? counterChest() : hut);
        // les côtés fermés d'une barrière, le fond garni ; on entre par le côté droit, derrière le comptoir
        b.set(0, 1, 1, p.fence());
        b.set(w - 1, 1, 1, p.fence());
        b.set(0, 1, 2, p.fence());
        b.fill(0, 1, 3, 0, 4, 3, p.fence());
        b.fill(w - 1, 1, 3, w - 1, 4, 3, p.fence());
        b.set(1, 1, 3, Blocks.BARREL.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH));
        b.set(3, 1, 3, merchant ? hut : job == JobType.ARTISAN ? Blocks.FLETCHING_TABLE.defaultBlockState()
                : Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.fill(0, 5, 0, w - 1, 5, d - 1, Blueprint.slab(p.roofSlab(), false));
        b.set(cx, 4, 2, hanging());
        b.marker(Blueprint.MarkerKind.WORKER, cx, 1, 2, job.id());
        return b;
    }

    // ================= hôtel de ville =================

    public static Blueprint townHall(Palette p, RandomSource r, boolean city) {
        int w = city ? 13 : 11, d = city ? 11 : 9;
        Blueprint b = new Blueprint("hotel_de_ville", Blueprint.Use.HALL, w, 16, d);
        b.doorX = w / 2;
        shell(b, p, r, city, city);
        int cx = w / 2;
        b.set(cx, 1, d - 2, Reg.TOWN_HALL.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.set(cx - 1, 1, d - 2, Blocks.LECTERN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.set(cx + 1, 1, d - 2, Blocks.BARREL);
        b.marker(Blueprint.MarkerKind.ROLE, cx, 1, d - 3, "chef");
        b.bed(1, city ? 5 : 1, d - 2, Direction.NORTH, Blocks.PURPLE_BED);
        b.set(w - 2, 1, 1, lantern());
        b.set(1, 1, 1, lantern());
        // bannières de part et d'autre de la porte
        BlockState banner = Blocks.BLUE_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH);
        b.set(cx - 2, 3, -1, banner);
        b.set(cx + 2, 3, -1, banner);
        return b;
    }

    // ================= champs, puits, marché, cimetière =================

    public static Blueprint farm(Palette p, RandomSource r) {
        int w = 9 + 2 * r.nextInt(2), d = 9;
        Blueprint b = new Blueprint("champ", Blueprint.Use.FARM, w, 3, d);
        b.foundation = true;
        b.foundationBlock = Blocks.DIRT.defaultBlockState();
        CropBlock crop = (CropBlock) switch (r.nextInt(4)) {
            case 0 -> Blocks.CARROTS;
            case 1 -> Blocks.POTATOES;
            case 2 -> Blocks.BEETROOTS;
            default -> Blocks.WHEAT;
        };
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                boolean edge = x == 0 || z == 0 || x == w - 1 || z == d - 1;
                if (edge) {
                    b.set(x, 0, z, p.log().setValue(BlockStateProperties.AXIS, x == 0 || x == w - 1 ? Direction.Axis.Z : Direction.Axis.X));
                    b.set(x, 1, z, p.fence());
                } else if (z == d / 2) {
                    b.set(x, 0, z, Blocks.WATER);
                } else {
                    b.set(x, 0, z, Blocks.FARMLAND.defaultBlockState().setValue(BlockStateProperties.MOISTURE, 7));
                    b.set(x, 1, z, crop.getStateForAge(r.nextInt(crop.getMaxAge() + 1)));
                }
            }
        }
        b.set(b.doorX, 1, 0, p.fenceGate().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.set(0, 2, 0, lantern());
        b.set(w - 1, 2, d - 1, lantern());
        return b;
    }

    public static Blueprint well(Palette p) {
        Blueprint b = new Blueprint("puits", Blueprint.Use.WELL, 5, 6, 5);
        BlockState stone = p.foundation().defaultBlockState();
        b.fill(0, 0, 0, 4, 0, 4, stone);
        b.fill(1, -3, 1, 3, 0, 3, Blocks.WATER);
        b.walls(0, 0, 4, 4, 1, 1, stone);
        b.fill(1, 1, 1, 3, 1, 3, Blocks.AIR);
        for (int[] c : new int[][]{{0, 0}, {4, 0}, {0, 4}, {4, 4}}) {
            b.fill(c[0], 2, c[1], c[0], 3, c[1], p.fence());
        }
        b.fill(0, 4, 0, 4, 4, 4, Blueprint.slab(p.roofSlab(), false));
        b.set(2, 3, 2, hanging());
        b.doorX = 2;
        b.foundationBlock = stone;
        return b;
    }

    public static Blueprint cemetery(Palette p, RandomSource r) {
        Blueprint b = new Blueprint("cimetiere", Blueprint.Use.CEMETERY, 11, 4, 11);
        b.foundationBlock = Blocks.DIRT.defaultBlockState();
        for (int x = 0; x < 11; x++) {
            for (int z = 0; z < 11; z++) {
                boolean edge = x == 0 || z == 0 || x == 10 || z == 10;
                b.set(x, 0, z, edge ? p.foundation().defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState());
                if (edge) b.set(x, 1, z, Blocks.COBBLESTONE_WALL);
            }
        }
        b.set(5, 1, 0, Blocks.AIR);
        b.set(5, 0, 0, Blocks.COARSE_DIRT);
        for (int z = 1; z < 5; z++) b.set(5, 0, z, Blocks.COARSE_DIRT);
        b.set(5, 1, 5, Reg.CEMETERY.get().defaultBlockState());
        b.set(1, 2, 1, lantern());
        b.set(9, 2, 9, lantern());
        b.set(0, 2, 0, lantern());
        b.doorX = 5;
        return b;
    }

    // ================= église, abbaye =================

    public static Blueprint church(Palette p, RandomSource r, boolean abbey) {
        int w = abbey ? 11 : 9, d = abbey ? 21 : 17;
        Blueprint b = new Blueprint(abbey ? "abbatiale" : "eglise", Blueprint.Use.CHURCH, w, 20, d);
        BlockState stone = p.stone().defaultBlockState();
        int top = 7;
        b.fill(0, 0, 0, w - 1, 0, d - 1, Blocks.POLISHED_ANDESITE);
        b.air(1, 1, 1, w - 2, top, d - 2);
        b.walls(0, 0, w - 1, d - 1, 1, top, stone);
        b.corners(0, 0, w - 1, d - 1, 1, top, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        for (int z = 3; z < d - 2; z += 3) {
            b.fill(0, 2, z, 0, 5, z, Blocks.GLASS_PANE);
            b.fill(w - 1, 2, z, w - 1, 5, z, Blocks.GLASS_PANE);
        }
        b.gableRoofZ(0, 0, w - 1, d - 1, top + 1, Blocks.DEEPSLATE_TILE_STAIRS.defaultBlockState(),
                Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState(), stone);
        // clocher au-dessus de l'entrée
        int cx = w / 2;
        b.doorX = cx;
        b.walls(cx - 2, 0, cx + 2, 4, top + 1, top + 8, stone);
        b.air(cx - 1, top + 1, 1, cx + 1, top + 8, 3);
        for (int y = top + 5; y <= top + 7; y++) {
            b.set(cx, y, 0, Blocks.AIR);
            b.set(cx, y, 4, Blocks.AIR);
            b.set(cx - 2, y, 2, Blocks.AIR);
            b.set(cx + 2, y, 2, Blocks.AIR);
        }
        b.set(cx, top + 7, 2, Blocks.BELL.defaultBlockState().setValue(BlockStateProperties.BELL_ATTACHMENT, net.minecraft.world.level.block.state.properties.BellAttachType.CEILING));
        b.fill(cx - 2, top + 8, 0, cx + 2, top + 8, 4, Blocks.STONE_BRICK_SLAB);
        b.fill(cx - 1, top + 9, 1, cx + 1, top + 9, 3, Blocks.DEEPSLATE_TILE_SLAB);
        b.set(cx, top + 10, 2, Blocks.LIGHTNING_ROD);
        // portail
        b.door(cx, 1, 0, p.door(), Direction.NORTH);
        b.air(cx, 3, 0, cx, 3, 0);
        b.set(cx, 3, 0, Blocks.GLASS_PANE);
        // bancs
        for (int z = 4; z < d - 5; z += 2) {
            for (int x = 1; x < w - 1; x++) {
                if (x == cx) continue;
                b.set(x, 1, z, p.stairs().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
            }
        }
        // chœur et autel
        b.fill(1, 1, d - 4, w - 2, 1, d - 2, Blocks.STONE_BRICK_SLAB);
        b.set(cx, 2, d - 3, Blocks.CHISELED_STONE_BRICKS);
        b.set(cx - 1, 2, d - 3, Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.CANDLES, 3));
        b.set(cx + 1, 2, d - 3, Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.CANDLES, 2));
        b.set(1, 2, d - 2, lantern());
        b.set(w - 2, 2, d - 2, lantern());
        b.set(1, 1, 1, lantern());
        b.set(w - 2, 1, 1, lantern());
        if (abbey) {
            // sacristie : le cœur de l'abbaye
            b.set(w - 2, 2, d - 3, Reg.TOWN_HALL.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
            b.marker(Blueprint.MarkerKind.ROLE, cx, 2, d - 5, "abbot");
            b.bed(1, 2, d - 3, Direction.NORTH, Blocks.WHITE_BED);
        }
        else {
            b.marker(Blueprint.MarkerKind.ROLE, cx, 1, d - 5, "priest"); // le prêtre, devant le chœur
            b.bed(1, 2, d - 3, Direction.NORTH, Blocks.WHITE_BED); // et son lit, derrière l'autel : il n'a pas d'autre logement
        }
        b.foundationBlock = stone;
        return b;
    }

    /** Dortoir (abbaye, caserne) : une rangée de lits. */
    public static Blueprint dormitory(Palette p, RandomSource r, int beds, Block bed, JobType hut) {
        int w = Math.max(9, beds * 2 + 3), d = 7;
        Blueprint b = new Blueprint("dortoir", hut == JobType.GUARD ? Blueprint.Use.BARRACKS : Blueprint.Use.DORMITORY, w, 11, d);
        b.job = hut;
        shell(b, p, r, false, true);
        for (int i = 0; i < beds; i++) b.bed(1 + i * 2, 1, d - 2, Direction.NORTH, bed);
        b.set(w - 2, 1, 1, hut(hut).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.marker(Blueprint.MarkerKind.WORKER, w - 3, 1, 1, hut.id());
        b.set(1, 1, 1, lantern());
        return b;
    }

    /** Largeur et profondeur de la caserne, et rang de la cour où se tiennent les recrues devant les mannequins. */
    public static final int CASERNE_W = 19, CASERNE_D = 20, CASERNE_DRILL_Z = 6;
    /** Colonnes des mannequins d'entraînement dans la cour (z = 4). */
    public static final int[] CASERNE_DUMMIES = {3, 6, 12, 15};

    /**
     * Caserne de la garde : un long dortoir de pierre (huit lits, armurerie, coffres, bannières) et, devant,
     * une cour d'entraînement close avec ses mannequins de paille. La cour donne sur la rue (z = 0).
     */
    public static Blueprint caserne(RandomSource r) {
        int w = CASERNE_W, d = CASERNE_D, z0 = 9; // le bâtiment occupe z ∈ [9, 19]
        Blueprint b = new Blueprint("caserne", Blueprint.Use.BARRACKS, w, 13, d);
        b.job = JobType.GUARD;
        BlockState stone = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState log = Blocks.SPRUCE_LOG.defaultBlockState();
        // la cour : terre battue, palissade, mannequins
        for (int x = 0; x < w; x++) for (int z = 0; z < z0; z++) {
            b.set(x, 0, z, r.nextInt(4) == 0 ? Blocks.GRAVEL : Blocks.COARSE_DIRT);
        }
        for (int x = 0; x < w; x++) if (x < w / 2 - 1 || x > w / 2 + 1) b.set(x, 1, 0, Blocks.SPRUCE_FENCE);
        for (int z = 0; z < z0; z++) {
            b.set(0, 1, z, Blocks.SPRUCE_FENCE);
            b.set(w - 1, 1, z, Blocks.SPRUCE_FENCE);
        }
        b.set(0, 2, 0, lantern());
        b.set(w - 1, 2, 0, lantern());
        b.set(w / 2 - 2, 2, 0, lantern());
        b.set(w / 2 + 2, 2, 0, lantern());
        for (int x : CASERNE_DUMMIES) {
            b.set(x, 1, 4, Blocks.SPRUCE_FENCE);
            b.set(x, 2, 4, Blocks.HAY_BLOCK);
            b.set(x, 3, 4, Blocks.CARVED_PUMPKIN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        }
        // cible de tir et râtelier d'armes contre la palissade
        b.set(1, 1, 2, Blocks.HAY_BLOCK);
        b.set(1, 2, 2, Blocks.TARGET);
        b.set(w - 2, 1, 2, Blocks.BARREL);
        b.set(w - 2, 1, 3, Blocks.GRINDSTONE.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE,
                net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
        // le bâtiment
        int x1 = w - 1, z1 = d - 1, top = 5;
        b.fill(0, 0, z0, x1, 0, z1, Blocks.SPRUCE_PLANKS);
        b.air(1, 1, z0 + 1, x1 - 1, top, z1 - 1);
        b.walls(0, z0, x1, z1, 1, 1, Blocks.COBBLESTONE.defaultBlockState());
        b.walls(0, z0, x1, z1, 2, top, stone);
        b.corners(0, z0, x1, z1, 1, top, log);
        for (int x = 0; x < w; x++) {
            b.set(x, top, z0, log.setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            b.set(x, top, z1, log.setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        }
        for (int x = 2; x < w - 2; x += 3) {
            if (Math.abs(x - w / 2) > 1) {
                b.set(x, 2, z0, Blocks.IRON_BARS);
                b.set(x, 3, z0, Blocks.IRON_BARS);
            }
            b.set(x, 3, z1, Blocks.IRON_BARS);
        }
        for (int z = z0 + 3; z < z1 - 1; z += 3) {
            b.set(0, 3, z, Blocks.IRON_BARS);
            b.set(x1, 3, z, Blocks.IRON_BARS);
        }
        b.doorX = w / 2;
        b.door(w / 2, 1, z0, Blocks.SPRUCE_DOOR, Direction.NORTH);
        b.set(w / 2 - 1, 3, z0 - 1, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        b.set(w / 2 + 1, 3, z0 - 1, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        b.gableRoofX(0, z0, x1, z1, top + 1, Blocks.DARK_OAK_STAIRS.defaultBlockState(), Blocks.DARK_OAK_SLAB.defaultBlockState(), stone);
        // dedans : huit lits contre le mur du fond, l'armurerie et les coffres devant
        for (int i = 0; i < 8; i++) b.bed(2 + i * 2, 1, z1 - 1, Direction.NORTH, Blocks.RED_BED);
        b.set(1, 1, z0 + 1, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        b.set(1, 1, z0 + 2, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        b.set(1, 1, z0 + 4, Blocks.ANVIL.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.set(1, 1, z0 + 5, Blocks.SMITHING_TABLE);
        b.set(x1 - 1, 1, z0 + 1, Blocks.BARREL);
        b.set(x1 - 1, 2, z0 + 1, Blocks.BARREL);
        b.set(x1 - 1, 1, z0 + 2, Blocks.FLETCHING_TABLE);
        b.set(x1 - 1, 1, z0 + 4, hut(JobType.GUARD).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        b.marker(Blueprint.MarkerKind.WORKER, x1 - 2, 1, z0 + 4, JobType.GUARD.id());
        b.marker(Blueprint.MarkerKind.WORKER, x1 - 3, 1, z0 + 4, JobType.GUARD.id());
        b.set(w / 2, 1, z0 + 5, Blocks.CRAFTING_TABLE);
        // poutre en travers, lanternes pendues dessous
        for (int x = 1; x < x1; x++) b.set(x, top, z0 + 5, log.setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        for (int x = 3; x < w - 3; x += 4) b.set(x, top - 1, z0 + 5, hanging());
        b.foundationBlock = stone;
        return b;
    }

    /** Cloître : cour fermée par des arcades, puits et jardin. */
    public static Blueprint cloister(Palette p, RandomSource r) {
        int s = 13;
        Blueprint b = new Blueprint("cloitre", Blueprint.Use.DECOR, s, 6, s);
        BlockState stone = p.stone().defaultBlockState();
        b.fill(0, 0, 0, s - 1, 0, s - 1, Blocks.GRASS_BLOCK);
        for (int x = 0; x < s; x++) for (int z = 0; z < s; z++) {
            boolean ring = x <= 1 || z <= 1 || x >= s - 2 || z >= s - 2;
            if (ring) b.set(x, 0, z, Blocks.POLISHED_ANDESITE);
        }
        for (int i = 0; i < s; i += 3) {
            for (int y = 1; y <= 3; y++) {
                b.set(i, y, 0, stone);
                b.set(i, y, s - 1, stone);
                b.set(0, y, i, stone);
                b.set(s - 1, y, i, stone);
            }
        }
        for (int i = 0; i < s; i++) {
            b.set(i, 4, 0, Blocks.STONE_BRICK_SLAB);
            b.set(i, 4, s - 1, Blocks.STONE_BRICK_SLAB);
            b.set(0, 4, i, Blocks.STONE_BRICK_SLAB);
            b.set(s - 1, 4, i, Blocks.STONE_BRICK_SLAB);
        }
        b.set(s / 2, 1, s / 2, Blocks.COMPOSTER);
        for (int x = 3; x < s - 3; x++) {
            b.set(x, 1, 3, r.nextBoolean() ? Blocks.ROSE_BUSH : Blocks.PEONY);
            b.set(x, 1, s - 4, Blocks.LILAC);
        }
        b.doorX = s / 2;
        b.set(b.doorX, 1, 0, Blocks.AIR);
        b.foundationBlock = stone;
        return b;
    }

    // ================= taverne, guildes =================

    public static Blueprint tavern(Palette p, RandomSource r) {
        int w = 13, d = 9;
        Blueprint b = new Blueprint("taverne", Blueprint.Use.TAVERN, w, 16, d);
        b.doorX = 3;
        shell(b, p, r, true, false);
        // comptoir
        for (int x = 7; x < w - 1; x++) b.set(x, 1, d - 3, p.stairs().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
                .setValue(BlockStateProperties.HALF, net.minecraft.world.level.block.state.properties.Half.TOP));
        b.set(w - 2, 1, d - 2, hut(JobType.COOK).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.marker(Blueprint.MarkerKind.WORKER, w - 3, 1, d - 2, JobType.COOK.id());
        b.set(8, 1, d - 2, Blocks.BARREL);
        b.set(9, 1, d - 2, Blocks.BARREL);
        b.set(10, 1, d - 2, Blocks.SMOKER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        // tables
        for (int[] t : new int[][]{{2, 3}, {5, 3}, {2, 6}, {5, 6}}) {
            b.set(t[0], 1, t[1], p.fence());
            b.set(t[0], 2, t[1], block(p.wood() + "_pressure_plate").defaultBlockState());
            b.set(t[0] + 1, 1, t[1], p.stairs().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
            b.set(t[0] - 1, 1, t[1], p.stairs().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        }
        b.set(1, 1, 1, lantern());
        b.set(w - 2, 1, 1, lantern());
        // chambres à l'étage
        for (int i = 0; i < 3; i++) b.bed(1 + i * 3, 5, d - 2, Direction.NORTH, bed(r));
        b.bed(w - 3, 5, 1, Direction.EAST, bed(r));
        b.set(6, 5, 4, lantern());
        BlockState sign = Blocks.ORANGE_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH);
        b.set(b.doorX + 2, 3, -1, sign);
        return b;
    }

    public static Blueprint guild(Palette p, RandomSource r, boolean merchant) {
        int w = 11, d = 11;
        Blueprint b = new Blueprint(merchant ? "guilde_marchande" : "guilde_aventuriers",
                merchant ? Blueprint.Use.GUILD_MERCHANT : Blueprint.Use.GUILD_ADVENTURER, w, 16, d);
        shell(b, p, r, true, true);
        int cx = w / 2;
        b.marker(Blueprint.MarkerKind.ROLE, cx, 1, d - 4, merchant ? "merchant_master" : "adventurer_master");
        b.set(cx, 1, d - 2, Blocks.LECTERN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        Block bannerBlock = merchant ? Blocks.YELLOW_WALL_BANNER : Blocks.RED_WALL_BANNER;
        BlockState banner = bannerBlock.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH);
        b.set(cx - 2, 3, -1, banner);
        b.set(cx + 2, 3, -1, banner);
        b.set(cx - 2, 7, -1, banner);
        b.set(cx + 2, 7, -1, banner);
        if (merchant) {
            for (int z = 2; z < d - 2; z++) {
                b.set(1, 1, z, Blocks.BARREL);
                b.set(w - 2, 1, z, z % 2 == 0 ? Blocks.BOOKSHELF : Blocks.BARREL);
            }
            b.set(cx - 1, 1, d - 2, Blocks.CARTOGRAPHY_TABLE);
            b.set(cx + 1, 1, d - 2, Blocks.LOOM);
        } else {
            b.set(1, 1, 2, Blocks.ANVIL);
            b.set(1, 1, 4, Blocks.GRINDSTONE);
            b.set(1, 1, 6, Blocks.SMITHING_TABLE);
            for (int z = 2; z < d - 2; z += 2) b.set(w - 2, 1, z, Blocks.TARGET);
            b.set(cx - 1, 1, d - 2, Blocks.FLETCHING_TABLE);
            b.set(cx + 1, 1, d - 2, Blocks.CHEST.defaultBlockState());
        }
        b.set(2, 1, 1, lantern());
        b.set(w - 3, 1, 1, lantern());
        b.bed(1, 5, d - 2, Direction.NORTH, merchant ? Blocks.YELLOW_BED : Blocks.RED_BED);
        b.set(cx, 5, d - 2, Blocks.CHEST.defaultBlockState());
        b.set(cx, 5, 2, lantern());
        return b;
    }

    // ================= château =================

    public static Blueprint castle(Palette p, RandomSource r) {
        int s = 35;
        Blueprint b = new Blueprint("chateau", Blueprint.Use.CASTLE, s, 20, s);
        BlockState stone = Blocks.STONE_BRICKS.defaultBlockState();
        BlockState mossy = Blocks.MOSSY_STONE_BRICKS.defaultBlockState();
        b.foundationBlock = Blocks.COBBLESTONE.defaultBlockState();
        b.fill(0, 0, 0, s - 1, 0, s - 1, Blocks.COBBLESTONE);
        b.air(1, 1, 1, s - 2, 14, s - 2);
        for (int x = 1; x < s - 1; x++) for (int z = 1; z < s - 1; z++) if (r.nextInt(3) == 0) b.set(x, 0, z, Blocks.GRAVEL);
        // courtines
        int wallTop = 8;
        for (int y = 1; y <= wallTop; y++) {
            for (int i = 0; i < s; i++) {
                BlockState st = r.nextInt(6) == 0 ? mossy : stone;
                b.set(i, y, 0, st);
                b.set(i, y, s - 1, st);
                b.set(0, y, i, st);
                b.set(s - 1, y, i, st);
                b.set(i, y, 1, st);
                b.set(i, y, s - 2, st);
                b.set(1, y, i, st);
                b.set(s - 2, y, i, st);
            }
        }
        for (int i = 0; i < s; i += 2) {
            b.set(i, wallTop + 1, 0, stone);
            b.set(i, wallTop + 1, s - 1, stone);
            b.set(0, wallTop + 1, i, stone);
            b.set(s - 1, wallTop + 1, i, stone);
        }
        // tours d'angle
        int t = 7;
        int[][] corners = {{0, 0}, {s - t, 0}, {0, s - t}, {s - t, s - t}};
        for (int[] c : corners) {
            b.walls(c[0], c[1], c[0] + t - 1, c[1] + t - 1, 1, 13, stone);
            b.air(c[0] + 1, 1, c[1] + 1, c[0] + t - 2, 12, c[1] + t - 2);
            b.fill(c[0] + 1, wallTop, c[1] + 1, c[0] + t - 2, wallTop, c[1] + t - 2, Blocks.SPRUCE_PLANKS);
            for (int i = 0; i < t; i += 2) {
                b.set(c[0] + i, 14, c[1], stone);
                b.set(c[0] + i, 14, c[1] + t - 1, stone);
                b.set(c[0], 14, c[1] + i, stone);
                b.set(c[0] + t - 1, 14, c[1] + i, stone);
            }
            b.fill(c[0] + 1, 13, c[1] + 1, c[0] + t - 2, 13, c[1] + t - 2, Blocks.STONE_BRICK_SLAB);
            b.set(c[0] + 3, 12, c[1] + 3, hanging());
        }
        // porte fortifiée
        int cx = s / 2;
        b.doorX = cx;
        b.air(cx - 1, 1, 0, cx + 1, 4, 1);
        b.fill(cx - 2, 5, 0, cx + 2, 5, 0, Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
                .setValue(BlockStateProperties.HALF, net.minecraft.world.level.block.state.properties.Half.TOP));
        b.set(cx - 2, 4, -1, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        b.set(cx + 2, 4, -1, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        b.set(cx - 2, 3, 2, lantern());
        b.set(cx + 2, 3, 2, lantern());
        // chemin vers le donjon
        for (int z = 2; z < 20; z++) for (int x = cx - 1; x <= cx + 1; x++) b.set(x, 0, z, Blocks.STONE_BRICKS);
        // donjon (logis du seigneur)
        int kx1 = cx - 6, kx2 = cx + 6, kz1 = 20, kz2 = s - 4;
        b.walls(kx1, kz1, kx2, kz2, 1, 15, stone);
        b.air(kx1 + 1, 1, kz1 + 1, kx2 - 1, 15, kz2 - 1);
        b.fill(kx1 + 1, 5, kz1 + 1, kx2 - 1, 5, kz2 - 1, Blocks.SPRUCE_PLANKS);
        b.fill(kx1 + 1, 10, kz1 + 1, kx2 - 1, 10, kz2 - 1, Blocks.SPRUCE_PLANKS);
        for (int y = 1; y <= 10; y++) b.set(kx2 - 1, y, kz2 - 1, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        for (int i = 0; i <= kx2 - kx1; i += 2) {
            b.set(kx1 + i, 16, kz1, stone);
            b.set(kx1 + i, 16, kz2, stone);
        }
        for (int i = 0; i <= kz2 - kz1; i += 2) {
            b.set(kx1, 16, kz1 + i, stone);
            b.set(kx2, 16, kz1 + i, stone);
        }
        b.fill(kx1 + 1, 15, kz1 + 1, kx2 - 1, 15, kz2 - 1, Blocks.STONE_BRICK_SLAB);
        b.door(cx, 1, kz1, Blocks.SPRUCE_DOOR, Direction.NORTH);
        for (int y : new int[]{3, 7, 12}) {
            b.set(kx1, y, kz1 + 3, Blocks.GLASS_PANE);
            b.set(kx2, y, kz1 + 3, Blocks.GLASS_PANE);
            b.set(kx1, y, kz2 - 3, Blocks.GLASS_PANE);
            b.set(kx2, y, kz2 - 3, Blocks.GLASS_PANE);
            b.set(cx - 3, y, kz1, Blocks.GLASS_PANE);
            b.set(cx + 3, y, kz1, Blocks.GLASS_PANE);
        }
        // grande salle : trône, tapis, hôtel de ville (le cœur du domaine)
        for (int z = kz1 + 1; z < kz2 - 1; z++) b.set(cx, 1, z, Blocks.RED_CARPET);
        b.set(cx, 1, kz2 - 2, Blocks.SPRUCE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        b.set(cx - 1, 1, kz2 - 1, Reg.TOWN_HALL.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        b.set(cx + 1, 2, kz2 - 1, Blocks.RED_WALL_BANNER.defaultBlockState().setValue(WallBannerBlock.FACING, Direction.NORTH));
        b.set(cx - 1, 2, kz2 - 1 + 0, Blocks.AIR);
        b.marker(Blueprint.MarkerKind.ROLE, cx, 1, kz2 - 3, "lord");
        b.set(kx1 + 1, 1, kz1 + 1, lantern());
        b.set(kx2 - 1, 1, kz1 + 1, lantern());
        b.set(kx1 + 1, 1, kz2 - 1, lantern());
        // chambre du seigneur
        b.bed(kx1 + 2, 6, kz2 - 1, Direction.NORTH, Blocks.RED_BED);
        b.bed(kx1 + 3, 6, kz2 - 1, Direction.NORTH, Blocks.RED_BED);
        b.set(kx1 + 5, 6, kz2 - 1, Blocks.CHEST.defaultBlockState());
        b.set(cx, 6, kz1 + 2, lantern());
        b.set(cx, 11, kz1 + 2, lantern());
        // caserne (côté ouest) et forge (côté est)
        int bx1 = 3, bz1 = 9, bx2 = 11, bz2 = 17;
        b.walls(bx1, bz1, bx2, bz2, 1, 4, stone);
        b.air(bx1 + 1, 1, bz1 + 1, bx2 - 1, 4, bz2 - 1);
        b.fill(bx1, 5, bz1, bx2, 5, bz2, Blocks.STONE_BRICK_SLAB);
        b.door(bx2, 1, bz1 + 4, Blocks.SPRUCE_DOOR, Direction.EAST);
        for (int i = 0; i < 3; i++) b.bed(bx1 + 1 + i * 2, 1, bz2 - 1, Direction.NORTH, Blocks.RED_BED);
        b.set(bx1 + 1, 1, bz1 + 1, hut(JobType.GUARD).defaultBlockState());
        b.marker(Blueprint.MarkerKind.WORKER, bx1 + 2, 1, bz1 + 2, JobType.GUARD.id());
        b.marker(Blueprint.MarkerKind.WORKER, bx1 + 3, 1, bz1 + 2, JobType.GUARD.id());
        b.set(bx1 + 4, 1, bz1 + 1, lantern());
        int fx1 = s - 12, fz1 = 9, fx2 = s - 4, fz2 = 15;
        b.fill(fx1, 0, fz1, fx2, 0, fz2, Blocks.STONE_BRICKS);
        for (int[] c : new int[][]{{fx1, fz1}, {fx2, fz1}, {fx1, fz2}, {fx2, fz2}}) b.fill(c[0], 1, c[1], c[0], 3, c[1], Blocks.SPRUCE_LOG);
        b.fill(fx1, 4, fz1, fx2, 4, fz2, Blocks.SPRUCE_SLAB);
        b.set(fx1 + 2, 1, fz2 - 1, hut(JobType.SMITH).defaultBlockState());
        b.marker(Blueprint.MarkerKind.WORKER, fx1 + 3, 1, fz2 - 2, JobType.SMITH.id());
        b.set(fx1 + 4, 1, fz2 - 1, Blocks.BLAST_FURNACE);
        b.set(fx1 + 5, 1, fz2 - 1, Blocks.ANVIL);
        b.bed(fx2 - 1, 1, fz2 - 1, Direction.WEST, Blocks.BROWN_BED);
        // le dernier étage du donjon : les chambres des barons et des chevaliers (en dernier : l'ordre des lits compte
        // pour le peuplement)
        for (int i = 0; i < 4; i++) b.bed(kx1 + 2 + i * 2, 11, kz2 - 1, Direction.NORTH, Blocks.BROWN_BED);
        for (int i : new int[]{0, 1, 3, 4}) b.bed(kx1 + 2 + i * 2, 11, kz1 + 1, Direction.SOUTH, Blocks.BROWN_BED);
        // puits de la cour
        b.fill(cx + 4, 0, 10, cx + 6, 0, 12, Blocks.WATER);
        b.walls(cx + 3, 9, cx + 7, 13, 1, 1, Blocks.COBBLESTONE_WALL.defaultBlockState());
        // escaliers vers le chemin de ronde
        for (int i = 0; i < wallTop - 1; i++) {
            b.set(2, 1 + i, 9 + i, Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        }
        return b;
    }

    // ================= port, mine =================

    // ================= Guilde des bâtisseurs : ouvrages de cité =================

    /**
     * Un pan de remparts (commandé à la Guilde des bâtisseurs par le roi) : un mur de pierre plein de 15 blocs, un
     * chemin de ronde sur le dessus, des créneaux des deux côtés, et un escalier pour y monter.
     */
    public static Blueprint rampart(Palette p, RandomSource r) {
        int w = 15, d = 3, wallTop = 4;
        Blueprint b = new Blueprint("remparts", Blueprint.Use.DECOR, w, wallTop + 2, d + 2);
        BlockState stone = p.stone().defaultBlockState();
        b.fill(0, 0, 0, w - 1, wallTop, d - 1, stone);
        // créneaux : un merlon sur deux, des deux côtés du chemin de ronde
        for (int x = 0; x < w; x += 2) {
            b.set(x, wallTop + 1, 0, stone);
            b.set(x, wallTop + 1, d - 1, stone);
        }
        // l'escalier, contre la face intérieure (côté z = d), monte jusqu'au chemin de ronde
        BlockState st = p.stoneStairsBlock().defaultBlockState();
        for (int i = 0; i < wallTop; i++) {
            b.set(1 + i, i + 1, d, st.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
            if (i > 0) b.fill(1 + i, 1, d, 1 + i, i, d, stone);
        }
        b.set(w / 2, wallTop + 1, 1, lantern());
        b.doorX = 1;
        return b;
    }

    /** Tour de garde : une tour de pierre de 5×5, une échelle intérieure et une plate-forme crénelée au sommet. */
    public static Blueprint watchtower(Palette p, RandomSource r) {
        int w = 5, d = 5, top = 10;
        Blueprint b = new Blueprint("tour_de_garde", Blueprint.Use.DECOR, w, top + 3, d);
        BlockState stone = p.stone().defaultBlockState();
        b.fill(0, 0, 0, w - 1, 0, d - 1, stone);
        b.walls(0, 0, w - 1, d - 1, 1, top, stone);
        b.air(1, 1, 1, w - 2, top - 1, d - 2);
        b.corners(0, 0, w - 1, d - 1, 1, top + 1, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        // archères
        for (int y = 4; y <= top - 2; y += 3) {
            b.set(w / 2, y, d - 1, Blocks.AIR);
            b.set(0, y, d / 2, Blocks.AIR);
            b.set(w - 1, y, d / 2, Blocks.AIR);
        }
        // plancher du sommet, avec la trappe de l'échelle
        b.fill(1, top, 1, w - 2, top, d - 2, p.planks());
        for (int y = 1; y <= top; y++) {
            b.set(w / 2, y, d - 2, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        }
        // créneaux du sommet
        for (int x = 0; x < w; x += 2) {
            b.set(x, top + 1, 0, stone);
            b.set(x, top + 1, d - 1, stone);
        }
        for (int z = 0; z < d; z += 2) {
            b.set(0, top + 1, z, stone);
            b.set(w - 1, top + 1, z, stone);
        }
        b.set(1, top + 1, 1, lantern());
        b.doorX = w / 2;
        b.door(b.doorX, 1, 0, p.door(), Direction.NORTH);
        return b;
    }

    public static Blueprint dock(Palette p, RandomSource r) {
        int w = 5, d = 18;
        Blueprint b = new Blueprint("quai", Blueprint.Use.DOCK, w, 4, d);
        b.foundation = false;
        b.clearAbove = true;
        for (int z = 0; z < d; z++) {
            for (int x = 1; x < w - 1; x++) b.set(x, 0, z, p.planks());
            if (z % 4 == 0) {
                b.fill(0, -4, z, 0, 1, z, p.log());
                b.fill(w - 1, -4, z, w - 1, 1, z, p.log());
                b.set(0, 2, z, lantern());
                b.set(w - 1, 2, z, lantern());
            } else {
                b.set(0, 0, z, p.slab());
                b.set(w - 1, 0, z, p.slab());
            }
        }
        b.fill(1, 0, d - 3, w - 2, 0, d - 1, p.planks());
        b.set(1, 1, d - 2, Blocks.BARREL);
        b.set(w - 2, 1, d - 2, Blocks.BARREL);
        b.doorX = w / 2;
        return b;
    }

    public static Blueprint mineEntrance(Palette p, RandomSource r) {
        int w = 7, d = 16;
        Blueprint b = new Blueprint("entree_de_mine", Blueprint.Use.MINE, w, 7, d);
        b.clearAbove = false;
        b.foundation = false;
        // portique de rondins
        BlockState log = p.log();
        b.fill(1, 0, 0, w - 2, 0, 2, p.path());
        b.fill(1, 1, 0, 1, 4, 0, log);
        b.fill(w - 2, 1, 0, w - 2, 4, 0, log);
        b.fill(1, 5, 0, w - 2, 5, 0, log.setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        b.air(2, 1, 0, w - 3, 4, 2);
        b.set(2, 4, 1, hanging());
        // galerie qui descend
        for (int i = 0; i < 12; i++) {
            int z = 3 + i;
            int y = -i;
            b.fill(1, y - 1, z, w - 2, y - 1, z, Blocks.COBBLESTONE);
            b.air(2, y, z, w - 3, y + 3, z);
            b.set(3, y - 1, z, Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            if (i % 3 == 0) {
                b.set(1, y, z, log);
                b.set(1, y + 1, z, log);
                b.set(1, y + 2, z, log);
                b.set(w - 2, y, z, log);
                b.set(w - 2, y + 1, z, log);
                b.set(w - 2, y + 2, z, log);
                b.fill(1, y + 3, z, w - 2, y + 3, z, p.planks());
                b.set(3, y + 2, z, hanging());
            }
        }
        b.set(4, -11, 14, Blocks.RAIL);
        b.set(4, -11, 13, Blocks.RAIL);
        b.doorX = 3;
        return b;
    }

    // ================= ruines =================

    /** Transforme un plan en ruine : haut effondré, matériaux usés, toiles, plus de lits ni de portes. */
    public static Blueprint ruin(Blueprint src, RandomSource r) {
        Blueprint b = new Blueprint("ruine_" + src.name, Blueprint.Use.RUIN, src.w, src.h, src.d);
        b.doorX = src.doorX;
        b.foundationBlock = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
        int keep = 2 + r.nextInt(3);
        for (Map.Entry<net.minecraft.core.BlockPos, BlockState> e : src.blocks.entrySet()) {
            var pos = e.getKey();
            BlockState s = e.getValue();
            Block blk = s.getBlock();
            if (s.isAir()) {
                b.blocks.put(pos, s);
                continue;
            }
            if (blk instanceof net.minecraft.world.level.block.BedBlock || blk instanceof net.minecraft.world.level.block.DoorBlock
                    || blk == Reg.TOWN_HALL.get() || blk instanceof fr.colonie.colony.block.HutBlock
                    || blk == Reg.CEMETERY.get() || blk == Blocks.LANTERN || blk == Blocks.CHEST || blk == Blocks.BELL) {
                b.blocks.put(pos, Blocks.AIR.defaultBlockState());
                continue;
            }
            int y = pos.getY();
            double loss = y <= keep ? 0.08 : Math.min(0.95, 0.35 + (y - keep) * 0.18);
            if (y > 0 && r.nextDouble() < loss) {
                b.blocks.put(pos, Blocks.AIR.defaultBlockState());
                continue;
            }
            if (blk == Blocks.STONE_BRICKS) s = r.nextBoolean() ? Blocks.MOSSY_STONE_BRICKS.defaultBlockState() : Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
            else if (blk == Blocks.COBBLESTONE) s = r.nextBoolean() ? Blocks.MOSSY_COBBLESTONE.defaultBlockState() : s;
            else if (blk == Blocks.GLASS_PANE) s = Blocks.AIR.defaultBlockState();
            else if (s.is(net.minecraft.tags.BlockTags.PLANKS) && r.nextInt(3) == 0) s = Blocks.AIR.defaultBlockState();
            b.blocks.put(pos, s);
        }
        for (int i = 0; i < 6; i++) {
            int x = 1 + r.nextInt(Math.max(1, src.w - 2)), z = 1 + r.nextInt(Math.max(1, src.d - 2));
            b.set(x, 1 + r.nextInt(2), z, r.nextBoolean() ? Blocks.COBWEB : Blocks.MOSSY_COBBLESTONE);
        }
        return b;
    }
}
