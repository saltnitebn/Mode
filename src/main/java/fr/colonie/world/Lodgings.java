package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.build.Schematic;
import fr.colonie.build.SchematicPlacer;
import fr.colonie.population.Households;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Les logements d'une ville importée (schématique) : on repère ses maisons, on enlève les coffres de décor (il n'en
 * reste qu'un par maison, le garde-manger), et on meuble des pièces vides quand il n'y a pas assez de maisons.
 */
final class Lodgings {
    private Lodgings() {}

    /** Une pièce à meubler : plus petite, on n'y tient pas ; plus grande, c'est une halle ou une église. */
    private static final int ROOM_MIN = 20, ROOM_MAX = 160;

    /** Les logements (les lits de chacun) ; au moins {@code want} si la ville a assez de pièces à meubler. */
    static List<List<BlockPos>> prepare(ServerLevel level, SchematicPlacer pl, BlockPos hall, int want) {
        List<List<BlockPos>> homes = new ArrayList<>();
        Set<BlockPos> pantries = new HashSet<>();
        int loose = 0;
        fr.colonie.colony.ColonyData.Colony town = fr.colonie.colony.ColonyData.get(level).colony(hall);
        for (BlockPos bed : SettlementJob.beds(pl, Integer.MAX_VALUE)) {
            BlockState st = level.getBlockState(bed);
            if (!(st.getBlock() instanceof BedBlock) || st.getValue(BedBlock.PART) != BedPart.HEAD) continue;
            if (town != null && town.inCathedral(bed)) continue; // la cathédrale est au clergé
            Households.House h = Households.houseAt(level, bed);
            if (h == null) {
                homes.add(List.of(bed)); // un lit dans une pièce sans coffre ou mal fermée : la chambre d'une personne
                loose++;
            } else if (pantries.add(h.chest())) homes.add(h.beds());
        }
        int removed = clearChests(level, pl, pantries), found = homes.size();
        if (homes.size() < want) furnish(level, pl, hall, want, homes);
        ColonieMod.LOGGER.info("Logements de {} : {} trouvés (dont {} chambres), {} pièces meublées, {} coffres de décor retirés",
                pl.schematic().name, found, loose, homes.size() - found, removed);
        return homes;
    }

    /** Enlève tous les coffres sauf les garde-manger, de haut en bas (ce qui porte quelque chose devient un tonneau). */
    private static int clearChests(ServerLevel level, SchematicPlacer pl, Set<BlockPos> keep) {
        Schematic s = pl.schematic();
        int n = 0;
        for (int y = s.h - 1; y >= 0; y--) {
            for (int z = pl.z0(); z < pl.z1(); z++) {
                for (int x = pl.x0(); x < pl.x1(); x++) {
                    if (!(s.get(x, y, z).getBlock() instanceof ChestBlock)) continue;
                    BlockPos p = pl.world(x, y, z);
                    if (keep.contains(p) || !(level.getBlockState(p).getBlock() instanceof ChestBlock)) continue;
                    level.removeBlockEntity(p); // un coffre de décor : rien n'en tombe
                    level.setBlock(p, (level.getBlockState(p.above()).isAir() ? Blocks.AIR : Blocks.BARREL).defaultBlockState(), 2);
                    n++;
                }
            }
        }
        return n;
    }

    /** Meuble des pièces fermées sans lit : un à quatre lits selon la taille, un coffre, une lanterne. */
    private static void furnish(ServerLevel level, SchematicPlacer pl, BlockPos hall, int want, List<List<BlockPos>> homes) {
        Set<BlockPos> bedsKnown = new HashSet<>();
        for (List<BlockPos> h : homes) bedsKnown.addAll(h);
        BlockPos a = pl.world(pl.x0(), 0, pl.z0()), b = pl.world(pl.x1() - 1, 0, pl.z1() - 1);
        BlockPos centre = new BlockPos((a.getX() + b.getX()) / 2, hall.getY(), (a.getZ() + b.getZ()) / 2);
        int half = Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getZ() - b.getZ())) / 2 + 1;
        List<TownLayout.Room> rooms = TownLayout.rooms(level, centre, half);
        fr.colonie.colony.ColonyData.Colony town = fr.colonie.colony.ColonyData.get(level).colony(hall);
        if (town != null) rooms.removeIf(r -> town.inCathedral(r.spot)); // ses chapelles ne sont pas des logements
        rooms.sort(java.util.Comparator.comparingDouble(r -> r.centre.distSqr(hall)));
        for (TownLayout.Room room : rooms) {
            if (homes.size() >= want) return;
            int size = room.cells.size();
            if (size < ROOM_MIN || size > ROOM_MAX || room.nave() || room.door == null) continue;
            if (bedsKnown.stream().anyMatch(room::contains)) continue;
            Set<BlockPos> cells = new HashSet<>(room.cells);
            List<BlockPos> beds = new ArrayList<>();
            int max = size >= 90 ? 4 : size >= 55 ? 3 : size >= 28 ? 2 : 1;
            for (BlockPos p : room.cells) {
                if (beds.size() >= max) break;
                for (Direction d : Direction.Plane.HORIZONTAL) { // d : du pied vers la tête, contre le mur
                    BlockPos foot = p.relative(d.getOpposite());
                    if (!cells.contains(foot) || !free(level, p) || !free(level, foot) || !wall(level, p.relative(d))) continue;
                    if (nearDoor(level, p) || nearDoor(level, foot)) continue;
                    BlockState bed = Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING, d);
                    level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), 2 | 16);
                    level.setBlock(p, bed.setValue(BedBlock.PART, BedPart.HEAD), 2 | 16);
                    beds.add(p.immutable());
                    break;
                }
            }
            if (beds.isEmpty()) continue;
            BlockPos chest = corner(level, room, Blocks.CHEST);
            Households.House h = Households.houseAt(level, beds.get(0));
            if (h == null && chest != null) level.setBlock(chest, Blocks.AIR.defaultBlockState(), 2); // pièce ouverte : le coffre n'y sert à rien
            corner(level, room, Blocks.LANTERN);
            homes.add(beds);
        }
    }

    /** Pose un meuble contre un mur de la pièce, sans gêner les lits ni la porte. */
    @javax.annotation.Nullable
    private static BlockPos corner(ServerLevel level, TownLayout.Room room, Block block) {
        for (BlockPos p : room.cells) {
            if (!free(level, p) || nearDoor(level, p)) continue;
            Direction back = null;
            boolean bed = false;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockState n = level.getBlockState(p.relative(d));
                if (n.is(BlockTags.BEDS)) bed = true;
                else if (wall(level, p.relative(d))) back = d;
            }
            if (bed || back == null) continue;
            BlockState s = block.defaultBlockState();
            if (block instanceof ChestBlock) s = s.setValue(ChestBlock.FACING, back.getOpposite());
            level.setBlock(p, s, 3);
            return p.immutable();
        }
        return null;
    }

    private static boolean free(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP);
    }

    private static boolean wall(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isSolidRender(level, p);
    }

    private static boolean nearDoor(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) if (level.getBlockState(p.relative(d)).is(BlockTags.DOORS)) return true;
        return false;
    }
}
