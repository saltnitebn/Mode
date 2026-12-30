package fr.colonie.build;

import fr.colonie.core.Reg;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;

import net.minecraftforge.registries.RegistryObject;

import java.util.Map;

/**
 * Les deux grandes guildes de la ville : même charpente (rez-de-chaussée de pierre en retrait sous un porche, étage à
 * colombages en avancée, grand toit à deux pans, blason sur le pignon), deux vies dedans.
 * <ul>
 *   <li><b>Aventuriers</b> : grande salle ouverte jusqu'au toit, galeries sur trois côtés, tableau des contrats,
 *       comptoir d'accueil du maître, tables, cheminée et armes, dortoir à l'étage ; une équipe d'aventuriers y vit.</li>
 *   <li><b>Marchands</b> : une halle haute, des tables de négociants entre deux murs de marchandises, le bureau de change du maître au fond, les
 *       réserves derrière lui et son logis au-dessus.</li>
 * </ul>
 * Façade au nord (z = 0), portes en x = 9 et 10. Le plan est symétrique : la colonne x a pour miroir 19 - x.
 */
public final class GuildHalls {
    private GuildHalls() {}

    public static final int W = 20, D = 22;
    /** Dernier rang du rez-de-chaussée (sol de l'étage), et base du toit. */
    private static final int FLOOR2 = 5, ROOF = 10;
    /** Mur de façade du rez-de-chaussée : en retrait, l'étage fait porche. */
    private static final int FRONT = 2;

    private record Style(BlockState log, BlockState beam, Block plaster, Block stone, Block floor, Block floorAlt, Block planks,
                         Block stairs, Block slab, Block fence, Block roofStairs, Block roofSlab, Block door, Block banner,
                         String[] arms, Map<Character, Block> colors) {}

    private static final Style ADVENTURERS = new Style(Blocks.DARK_OAK_LOG.defaultBlockState(), Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState(),
            Blocks.WHITE_TERRACOTTA, Blocks.STONE_BRICKS, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS,
            Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE, Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB,
            Blocks.DARK_OAK_DOOR, Blocks.RED_WALL_BANNER,
            new String[]{"KKKKKK", "KRWWRK", "KWWWWK", "KRWWRK", ".KWWK.", "..KK.."},
            Map.of('K', Blocks.POLISHED_BLACKSTONE, 'R', Blocks.RED_CONCRETE, 'W', Blocks.WHITE_CONCRETE));

    private static final Style MERCHANTS = new Style(Blocks.OAK_LOG.defaultBlockState(), Blocks.STRIPPED_OAK_LOG.defaultBlockState(),
            Blocks.SMOOTH_SANDSTONE, Blocks.STONE_BRICKS, Blocks.POLISHED_ANDESITE, Blocks.POLISHED_DIORITE, Blocks.OAK_PLANKS,
            Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.BRICK_STAIRS, Blocks.BRICK_SLAB,
            Blocks.OAK_DOOR, Blocks.YELLOW_WALL_BANNER,
            new String[]{"KKKKKK", "KBYYBK", "KYYYYK", "KYYYYK", ".KYYK.", "..KK.."},
            Map.of('K', Blocks.DARK_OAK_PLANKS, 'B', Blocks.BLUE_CONCRETE, 'Y', Blocks.YELLOW_CONCRETE));

    // ================= petites pièces =================

    private static BlockState facing(Block b, Direction d) {
        return b.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d);
    }

    /** Marche ou dossier : le côté haut vers {@code high}. */
    private static BlockState stair(Block b, Direction high, boolean top) {
        return Blueprint.stairs(b.defaultBlockState(), high, top);
    }

    private static BlockState axis(BlockState log, Direction.Axis a) {
        return log.setValue(BlockStateProperties.AXIS, a);
    }

    private static BlockState barrel(Direction d) {
        return Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, d);
    }

    private static BlockState hanging() {
        return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
    }

    private static BlockState candles(int n) {
        return Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.CANDLES, n).setValue(CandleBlock.LIT, true);
    }

    /** Le même bloc des deux côtés de l'allée. */
    private static void both(Blueprint b, int x, int y, int z, BlockState s) {
        b.set(x, y, z, s);
        b.set(W - 1 - x, y, z, s);
    }

    /** Un meuble de guilde, tourné vers {@code front}. */
    private static BlockState decor(RegistryObject<? extends Block> b, Direction front) {
        return facing(b.get(), front);
    }

    /** Un panneau mural et son texte (clés {@code key.1}, {@code key.2}). */
    private static void sign(Blueprint b, int x, int y, int z, Direction out, String key) {
        b.set(x, y, z, facing(Blocks.SPRUCE_WALL_SIGN, out));
        b.marker(Blueprint.MarkerKind.SIGN, x, y, z, key);
    }

    // ================= la charpente commune =================

    private static Blueprint shell(Style s, boolean merchant) {
        Blueprint b = new Blueprint(merchant ? "guilde_marchande" : "guilde_aventuriers",
                merchant ? Blueprint.Use.GUILD_MERCHANT : Blueprint.Use.GUILD_ADVENTURER, W, 21, D);
        int e = W - 1, back = D - 1;
        b.doorX = 9;
        b.foundationBlock = Blocks.STONE_BRICKS.defaultBlockState();
        for (int x = 0; x < W; x++) {
            for (int z = 0; z < D; z++) {
                b.set(x, 0, z, z <= FRONT || x == 0 || x == e || z == back ? Blocks.STONE_BRICKS : (x + z) % 2 == 0 ? s.floor : s.floorAlt);
            }
        }
        b.air(1, 1, 0, e - 1, ROOF - 1, back - 1);
        // rez-de-chaussée : pierre et poteaux
        b.walls(0, FRONT, e, back, 1, FLOOR2 - 1, s.stone.defaultBlockState());
        // étage : colombages, en avancée jusqu'à z = 0
        b.walls(0, 0, e, back, FLOOR2, FLOOR2, s.beam);
        b.walls(0, 0, e, back, FLOOR2 + 1, ROOF - 2, s.plaster.defaultBlockState());
        b.walls(0, 0, e, back, ROOF - 1, ROOF - 1, s.beam);
        for (int y : new int[]{FLOOR2, ROOF - 1}) {
            for (int x = 0; x < W; x++) {
                b.set(x, y, 0, axis(s.beam, Direction.Axis.X));
                b.set(x, y, back, axis(s.beam, Direction.Axis.X));
            }
            for (int z = 1; z < back; z++) both(b, 0, y, z, axis(s.beam, Direction.Axis.Z));
        }
        for (int z : new int[]{0, FRONT, 6, 11, 16, back}) {
            b.fill(0, z == 0 || z >= FRONT ? 1 : FLOOR2, z, 0, ROOF - 1, z, s.log);
            b.fill(e, 1, z, e, ROOF - 1, z, s.log);
        }
        for (int x : new int[]{5, 14}) {
            b.fill(x, 1, 0, x, ROOF - 1, 0, s.log);
            b.fill(x, 1, FRONT, x, FLOOR2 - 1, FRONT, s.log);
            b.fill(x, 1, back, x, ROOF - 1, back, s.log);
        }
        // fenêtres
        BlockState pane = Blocks.GLASS_PANE.defaultBlockState();
        for (int z : new int[]{8, 9, 13, 14, 18, 19}) {
            for (int y : new int[]{2, 3, 7, 8}) both(b, 0, y, z, pane);
        }
        for (int z : new int[]{3, 4}) for (int y : new int[]{7, 8}) both(b, 0, y, z, pane);
        for (int y : new int[]{2, 3}) {
            both(b, 2, y, FRONT, pane);
            both(b, 3, y, FRONT, pane);
        }
        for (int y = 6; y <= 8; y++) {
            for (int x = 7; x <= 12; x++) b.set(x, y, 0, x == 7 || x == 12 || y != 6 ? pane : s.plaster.defaultBlockState());
        }
        for (int y : new int[]{7, 8}) {
            for (int x : new int[]{2, 3}) both(b, x, y, 0, pane);
            for (int x : new int[]{2, 3, 8}) both(b, x, y, back, pane);
        }
        // porche : plafond, consoles, lanternes, portes
        b.fill(1, FLOOR2, 1, e - 1, FLOOR2, FRONT, s.planks);
        for (int x : new int[]{1, 4, 6}) {
            both(b, x, FLOOR2 - 1, 0, Blueprint.slab(s.slab.defaultBlockState(), true));
        }
        both(b, 7, FLOOR2 - 1, 1, hanging());
        both(b, 2, FLOOR2 - 1, 1, hanging());
        for (int x = 8; x <= 11; x++) for (int y = 1; y <= 4; y++) b.set(x, y, FRONT, y == 4 ? axis(s.beam, Direction.Axis.X) : s.log);
        b.door(9, 1, FRONT, s.door, Direction.NORTH);
        b.door(10, 1, FRONT, s.door, Direction.NORTH);
        for (int y = 1; y <= 2; y++) b.set(10, y, FRONT, b.get(10, y, FRONT).setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT));
        b.set(9, 3, FRONT, pane);
        b.set(10, 3, FRONT, pane);
        sign(b, 8, 3, 1, Direction.NORTH, merchant ? "sign.colonie.guild_merchants" : "sign.colonie.guild_adventurers");
        for (int x : new int[]{9, 10}) b.set(x, 0, -1, stair(Blocks.STONE_BRICK_STAIRS, Direction.SOUTH, false));
        both(b, 5, 8, -1, facing(s.banner, Direction.NORTH));
        both(b, 6, 3, 1, facing(s.banner, Direction.NORTH));
        // les enseignes en potence, sur les poteaux du porche
        both(b, 5, 4, -1, decor(merchant ? Reg.GUILD_SIGN_MERCHANTS : Reg.GUILD_SIGN_ADVENTURERS, Direction.NORTH));
        // le toit, ses fermes, et le blason sur le pignon
        b.gableRoofZ(0, 0, e, back, ROOF, s.roofStairs.defaultBlockState(), s.roofSlab.defaultBlockState(), s.plaster.defaultBlockState());
        for (int z : new int[]{0, back}) {
            for (int k = 1; k <= 6; k++) both(b, 5, ROOF + Math.min(k - 1, 4), z, s.log);
            for (int x = 6; x < 14; x++) b.set(x, ROOF + 4, z, axis(s.beam, Direction.Axis.X));
        }
        for (int row = 0; row < s.arms.length; row++) {
            for (int i = 0; i < 6; i++) {
                Block c = s.colors.get(s.arms[row].charAt(i));
                if (c != null) b.set(7 + i, 16 - row, -1, c);
            }
        }
        for (int z : new int[]{4, 10, 16}) {
            for (int x = 1; x < e; x++) b.set(x, ROOF, z, axis(s.beam, Direction.Axis.X));
            for (int y = ROOF + 1; y <= ROOF + 8; y++) both(b, 9, y, z, s.beam);
        }
        for (int z : new int[]{7, 13}) chandelier(b, z);
        return b;
    }

    /** Deux grandes roues de bougies, de part et d'autre de l'allée. */
    private static void chandelier(Blueprint b, int z) {
        for (int k = ROOF; k <= ROOF + 7; k++) both(b, 7, k, z, Blocks.CHAIN.defaultBlockState());
        both(b, 7, ROOF - 1, z, decor(Reg.GUILD_CHANDELIER, Direction.NORTH));
    }

    // ================= la guilde des aventuriers =================

    public static Blueprint adventurers() {
        Style s = ADVENTURERS;
        Blueprint b = shell(s, false);
        BlockState rail = s.fence.defaultBlockState();
        // les galeries de l'étage : devant, au fond, et le long des murs
        b.fill(1, FLOOR2, 3, 18, FLOOR2, 4, s.planks);
        b.fill(1, FLOOR2, 16, 18, FLOOR2, 20, s.planks);
        b.fill(1, FLOOR2, 5, 4, FLOOR2, 15, s.planks);
        b.fill(15, FLOOR2, 5, 18, FLOOR2, 15, s.planks);
        for (int x = 5; x <= 14; x++) {
            b.set(x, FLOOR2 + 1, 4, rail);
            b.set(x, FLOOR2 + 1, 16, rail);
        }
        for (int z = 5; z <= 15; z++) both(b, 4, FLOOR2 + 1, z, rail);
        for (int z : new int[]{4, 10, 16}) both4(b, s, z);
        // l'escalier, à droite, vers la galerie du fond
        b.air(17, FLOOR2, 12, 18, FLOOR2, 15);
        for (int i = 0; i < 5; i++) {
            for (int x = 17; x <= 18; x++) {
                b.set(x, 1 + i, 11 + i, stair(s.stairs, Direction.SOUTH, false));
                for (int y = 1; y <= i; y++) b.set(x, y, 11 + i, s.planks);
            }
        }
        for (int z = 11; z <= 15; z++) b.set(16, FLOOR2 + 1, z, rail);
        b.set(17, FLOOR2 + 1, 11, rail);
        b.set(18, FLOOR2 + 1, 11, rail);
        // le tapis rouge, de la porte au comptoir
        b.fill(9, 1, 3, 10, 1, 15, Blocks.RED_CARPET);
        // le comptoir d'accueil et, derrière, le maître et ses registres
        for (int x = 5; x <= 14; x++) b.set(x, 1, 17, stair(s.stairs, Direction.SOUTH, true));
        both(b, 5, 2, 17, candles(3));
        b.set(7, 2, 17, Blocks.POTTED_RED_TULIP);
        b.set(10, 2, 17, decor(Reg.RECEPTION_BELL, Direction.NORTH));
        b.set(8, 2, 17, decor(Reg.TANKARDS, Direction.NORTH));
        b.set(12, 2, 17, facing(Blocks.LECTERN, Direction.SOUTH));
        b.marker(Blueprint.MarkerKind.ROLE, 9, 1, 18, "adventurer_master");
        for (int x = 5; x <= 14; x++) {
            for (int y = 1; y <= 3; y++) b.set(x, y, 20, x == 9 || x == 10 ? s.planks : Blocks.BOOKSHELF);
        }
        b.fill(5, 4, 20, 14, 4, 20, axis(s.beam, Direction.Axis.X));
        b.set(9, 2, 20, decor(Reg.COIN_PILES, Direction.NORTH));
        b.set(10, 2, 20, decor(Reg.TANKARDS, Direction.NORTH));
        both(b, 9, 3, 19, decor(Reg.WEAPON_RACK, Direction.NORTH));
        both(b, 7, 4, 18, hanging());
        // le tableau des contrats : un grand panneau de bois couvert d'avis
        for (int z = 6; z <= 10; z++) {
            for (int y = 1; y <= 4; y++) {
                boolean edge = z == 6 || z == 10 || y == 1 || y == 4;
                b.set(19, y, z, edge ? s.beam : Blocks.STRIPPED_SPRUCE_WOOD.defaultBlockState());
            }
        }
        for (int z = 6; z <= 10; z++) for (int y = 2; y <= 3; y++) b.set(18, y, z, decor(Reg.CONTRACT_BOARD, Direction.WEST));
        sign(b, 18, 4, 8, Direction.WEST, "sign.colonie.contract_board");
        b.set(18, 4, 6, hanging());
        b.set(18, 4, 10, hanging());
        // la cheminée, et les trophées au-dessus
        for (int z = 7; z <= 10; z++) for (int y = 1; y <= 4; y++) b.set(0, y, z, Blocks.BRICKS);
        for (int y = 1; y <= 3; y++) {
            b.set(1, y, 7, Blocks.STONE_BRICKS);
            b.set(1, y, 10, Blocks.STONE_BRICKS);
        }
        for (int z = 8; z <= 9; z++) {
            b.set(1, 0, z, Blocks.BRICKS);
            b.set(1, 1, z, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
            b.set(1, 3, z, stair(Blocks.STONE_BRICK_STAIRS, Direction.WEST, true));
        }
        b.fill(1, 4, 7, 1, 4, 10, Blocks.CHISELED_STONE_BRICKS);
        b.set(2, 4, 8, decor(Reg.TROPHY, Direction.EAST));
        b.set(2, 4, 9, decor(Reg.TROPHY, Direction.EAST));
        // les tables de la salle : plateau, bougies, chopes et bancs
        for (int z0 : new int[]{6, 11}) {
            for (int z = z0; z <= z0 + 2; z++) {
                both(b, 6, 1, z, Blueprint.slab(s.slab.defaultBlockState(), true));
                b.set(5, 1, z, stair(Blocks.SPRUCE_STAIRS, Direction.WEST, false));
                b.set(7, 1, z, stair(Blocks.SPRUCE_STAIRS, Direction.EAST, false));
                b.set(12, 1, z, stair(Blocks.SPRUCE_STAIRS, Direction.WEST, false));
                b.set(14, 1, z, stair(Blocks.SPRUCE_STAIRS, Direction.EAST, false));
            }
            both(b, 6, 2, z0 + 1, candles(3));
            both(b, 6, 2, z0, decor(Reg.TANKARDS, Direction.NORTH));
            both(b, 6, 2, z0 + 2, decor(Reg.TANKARDS, Direction.SOUTH));
        }
        // le coin des armes, à gauche ; le coin à boire, plus loin
        b.set(1, 1, 3, Blocks.SMITHING_TABLE);
        b.set(2, 1, 3, facing(Blocks.GRINDSTONE, Direction.NORTH));
        b.set(3, 1, 3, Blocks.FLETCHING_TABLE);
        b.set(1, 1, 5, facing(Blocks.ANVIL, Direction.NORTH));
        b.set(1, 2, 5, decor(Reg.WEAPON_RACK, Direction.EAST));
        b.set(1, 3, 4, decor(Reg.WEAPON_RACK, Direction.EAST));
        b.set(1, 3, 5, decor(Reg.WEAPON_RACK, Direction.EAST));
        for (int z = 12; z <= 14; z++) {
            b.set(1, 1, z, barrel(Direction.EAST));
            b.set(1, 2, z, barrel(Direction.EAST));
        }
        b.set(1, 1, 15, Blocks.WATER_CAULDRON.defaultBlockState().setValue(BlockStateProperties.LEVEL_CAULDRON, 3));
        b.set(2, 4, 13, hanging());
        b.set(18, 1, 3, Blocks.HAY_BLOCK);
        b.set(18, 2, 3, Blocks.TARGET);
        b.set(17, 1, 3, barrel(Direction.UP));
        b.set(2, 3, 13, Blocks.AIR);
        b.set(1, 3, 13, decor(Reg.TANKARDS, Direction.EAST));
        both(b, 2, 4, 5, hanging());
        // en haut : le dortoir de l'équipe au fond, le salon des cartes devant
        for (int x : new int[]{2, 5, 14}) b.bed(x, FLOOR2 + 1, 20, Direction.NORTH, Blocks.RED_BED);
        b.bed(17, FLOOR2 + 1, 20, Direction.NORTH, Blocks.RED_BED);
        b.bed(9, FLOOR2 + 1, 20, Direction.NORTH, Blocks.BLACK_BED); // le maître
        both(b, 3, FLOOR2 + 1, 20, barrel(Direction.UP));
        both(b, 3, FLOOR2 + 2, 20, Blocks.LANTERN.defaultBlockState());
        both(b, 7, FLOOR2 + 1, 20, Blocks.BOOKSHELF.defaultBlockState());
        both(b, 7, FLOOR2 + 2, 20, Blocks.BOOKSHELF.defaultBlockState());
        both(b, 7, FLOOR2 + 3, 20, Blocks.LANTERN.defaultBlockState());
        both(b, 8, FLOOR2 + 1, 2, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
        b.set(9, FLOOR2 + 1, 2, Blueprint.slab(s.slab.defaultBlockState(), true));
        b.set(10, FLOOR2 + 1, 2, Blueprint.slab(s.slab.defaultBlockState(), true));
        b.set(9, FLOOR2 + 2, 2, candles(3));
        both(b, 1, FLOOR2 + 1, 1, Blocks.BOOKSHELF.defaultBlockState());
        both(b, 1, FLOOR2 + 2, 1, Blocks.BOOKSHELF.defaultBlockState());
        both(b, 1, FLOOR2 + 3, 1, Blocks.LANTERN.defaultBlockState());
        // l'équipe qui vit là : épéiste, archer, mage, prêtre (voir Populator)
        b.marker(Blueprint.MarkerKind.ROLE, 8, 1, 8, "adventurer");
        b.marker(Blueprint.MarkerKind.ROLE, 11, 1, 8, "adventurer");
        b.marker(Blueprint.MarkerKind.ROLE, 8, 1, 13, "adventurer");
        b.marker(Blueprint.MarkerKind.ROLE, 11, 1, 13, "adventurer");
        return b;
    }

    /** Les poteaux qui portent les galeries et les fermes du toit. */
    private static void both4(Blueprint b, Style s, int z) {
        for (int y = 1; y < ROOF; y++) both(b, 4, y, z, s.log);
    }

    // ================= la guilde des marchands =================

    public static Blueprint merchants() {
        Style s = MERCHANTS;
        Blueprint b = shell(s, true);
        b.fill(9, 1, 3, 10, 1, 15, Blocks.YELLOW_CARPET);
        // le long des murs, l'entrepôt : des rayonnages de caisses et de tonneaux entre les fenêtres (les échoppes, elles,
        // sont au marché : ici on négocie, on stocke et on change)
        for (int z = 5; z <= 14; z++) {
            boolean post = z == 5 || z == 8 || z == 11 || z == 14;
            for (int y = 1; y <= 3; y++) {
                both(b, 1, y, z, post ? s.log : y == 2 ? Blueprint.slab(s.slab.defaultBlockState(), true) : Blocks.AIR.defaultBlockState());
            }
            both(b, 1, 4, z, axis(s.beam, Direction.Axis.Z));
            if (!post) {
                b.set(1, 1, z, z % 2 == 0 ? barrel(Direction.EAST) : decor(Reg.GOODS_CRATE, Direction.EAST));
                b.set(W - 2, 1, z, z % 2 == 1 ? barrel(Direction.WEST) : decor(Reg.GOODS_CRATE, Direction.WEST));
                b.set(1, 3, z, decor(Reg.GOODS_CRATE, Direction.EAST));
                b.set(W - 2, 3, z, decor(Reg.GOODS_CRATE, Direction.WEST));
            }
        }
        // quatre tables de négociants : pièces, cartes et bougies, un banc de chaque côté
        for (int z0 : new int[]{6, 11}) {
            for (int z = z0; z <= z0 + 2; z++) {
                both(b, 5, 1, z, Blueprint.slab(s.slab.defaultBlockState(), true));
                b.set(4, 1, z, stair(s.stairs, Direction.WEST, false));
                b.set(6, 1, z, stair(s.stairs, Direction.EAST, false));
                b.set(13, 1, z, stair(s.stairs, Direction.WEST, false));
                b.set(15, 1, z, stair(s.stairs, Direction.EAST, false));
            }
            both(b, 5, 2, z0, decor(Reg.COIN_PILES, Direction.NORTH));
            both(b, 5, 2, z0 + 1, candles(3));
            both(b, 5, 2, z0 + 2, decor(Reg.TANKARDS, Direction.SOUTH));
        }
        // l'étage du fond, sur ses poteaux
        b.fill(1, FLOOR2, 17, 18, FLOOR2, 20, s.planks);
        for (int x = 1; x <= 18; x++) {
            b.set(x, FLOOR2, 16, axis(s.beam, Direction.Axis.X));
            b.set(x, FLOOR2 + 1, 16, s.fence);
        }
        for (int y = 1; y < ROOF; y++) both(b, 5, y, 16, s.log);
        // le bureau de change : comptoir, balance de comptable, registres
        for (int x = 6; x <= 13; x++) b.set(x, 1, 17, stair(s.stairs, Direction.SOUTH, true));
        b.set(6, 2, 17, candles(3));
        b.set(8, 2, 17, facing(Blocks.LECTERN, Direction.SOUTH));
        b.set(12, 2, 17, Blocks.POTTED_DANDELION);
        b.marker(Blueprint.MarkerKind.ROLE, 9, 1, 18, "merchant_master");
        both(b, 7, 4, 18, hanging());
        both(b, 5, 4, 15, facing(s.banner, Direction.NORTH));
        // la réserve, derrière une grille, et l'escalier vers le logis
        for (int x = 1; x <= 4; x++) for (int y = 1; y <= 2; y++) b.set(x, y, 20, barrel(Direction.NORTH));
        for (int y = 1; y <= 3; y++) b.set(5, y, 20, Blocks.IRON_BARS);
        b.set(1, 1, 19, barrel(Direction.UP));
        b.set(1, 3, 20, Blocks.LANTERN);
        for (int x = 6; x <= 12; x++) b.set(x, 1, 20, x % 2 == 0 ? Blocks.BOOKSHELF.defaultBlockState() : barrel(Direction.NORTH));
        for (int x = 6; x <= 12; x++) b.set(x, 2, 20, x % 2 == 0 ? barrel(Direction.NORTH) : Blocks.BOOKSHELF.defaultBlockState());
        for (int x = 6; x <= 12; x += 2) b.set(x, 3, 20, decor(x % 4 == 0 ? Reg.COIN_PILES : Reg.GOODS_CRATE, Direction.NORTH));
        b.set(10, 2, 17, decor(Reg.RECEPTION_BELL, Direction.NORTH));
        b.set(9, 2, 17, decor(Reg.COIN_PILES, Direction.NORTH));
        b.set(13, 2, 17, candles(3));
        b.set(7, 2, 17, decor(Reg.COIN_PILES, Direction.NORTH));
        b.air(15, FLOOR2, 20, 17, FLOOR2, 20);
        for (int i = 0; i < 5; i++) {
            b.set(14 + i, 1 + i, 20, stair(s.stairs, Direction.EAST, false));
            for (int y = 1; y <= i; y++) b.set(14 + i, y, 20, s.planks);
        }
        for (int x = 14; x <= 17; x++) b.set(x, FLOOR2 + 1, 19, s.fence);
        b.set(14, FLOOR2 + 1, 20, s.fence);
        // des bacs de fleurs et des tonneaux près de la porte
        both(b, 6, 1, 3, Blocks.FLOWERING_AZALEA.defaultBlockState());
        both(b, 5, 1, 3, barrel(Direction.UP));
        both(b, 5, 2, 3, Blocks.LANTERN.defaultBlockState());
        // marchandises en attente : étoffes et tonneaux, en bas de chaque côté et sur le balcon de façade
        Block[] cloth = {Blocks.BLUE_WOOL, Blocks.RED_WOOL, Blocks.YELLOW_WOOL, Blocks.GREEN_WOOL};
        both(b, 1, 1, 3, barrel(Direction.UP));
        both(b, 2, 1, 3, decor(Reg.GOODS_CRATE, Direction.NORTH));
        both(b, 1, 2, 3, decor(Reg.GOODS_CRATE, Direction.NORTH));
        for (int x = 1; x <= 6; x++) {
            both(b, x, FLOOR2 + 1, 1, x % 3 == 0 ? decor(Reg.GOODS_CRATE, Direction.SOUTH) : cloth[x % 4].defaultBlockState());
            if (x % 2 == 1) both(b, x, FLOOR2 + 2, 1, x == 3 ? Blocks.AIR.defaultBlockState() : cloth[(x + 2) % 4].defaultBlockState());
        }
        for (int x = 1; x <= 18; x++) b.set(x, FLOOR2 + 1, 2, s.fence);
        // le logis du maître
        b.bed(3, FLOOR2 + 1, 20, Direction.NORTH, Blocks.YELLOW_BED);
        b.bed(5, FLOOR2 + 1, 20, Direction.NORTH, Blocks.BLUE_BED);
        b.set(4, FLOOR2 + 1, 20, Blocks.CARTOGRAPHY_TABLE);
        b.set(4, FLOOR2 + 2, 20, Blocks.LANTERN);
        for (int x = 7; x <= 12; x++) {
            b.set(x, FLOOR2 + 1, 20, Blocks.BOOKSHELF);
            if (x != 8 && x != 11) b.set(x, FLOOR2 + 2, 20, Blocks.BOOKSHELF);
        }
        b.set(8, FLOOR2 + 2, 20, Blocks.LANTERN);
        b.set(18, FLOOR2 + 1, 17, Blocks.LOOM);
        b.set(17, FLOOR2 + 1, 17, Blocks.LANTERN);
        return b;
    }
}
