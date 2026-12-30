package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.block.TownHallBlockEntity;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import fr.colonie.npc.NpcRole;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Le plan d'une ville bâtie d'après une schématique : on y repère les bâtiments (les pièces couvertes),
 * on installe l'hôtel de ville dans le plus grand bâtiment qui n'est pas une église, on envoie les prêtres
 * à l'église, et les maîtres des guildes dans les deux bâtiments suivants. Des panneaux le disent à l'entrée.
 */
public final class TownLayout {
    private TownLayout() {}

    /** Une pièce couverte : ses cases (x, y, z du sol libre), sa porte et la hauteur moyenne de son plafond. */
    public static final class Room {
        final List<BlockPos> cells = new ArrayList<>();
        double ceiling;
        int tall;
        @Nullable
        BlockPos door;
        @Nullable
        Direction out;
        BlockPos centre;
        BlockPos spot;

        /** Vitraux, cloches et cierges trouvés dans la pièce. */
        int glass, bells, candles;

        /** Peut-être une église : une cloche, ou une grande salle dont la nef monte haut (les vitraux ne suffisent pas : bien des maisons en ont). */
        boolean nave() {
            return bells > 0 || ceiling >= 9 && tall >= cells.size() / 2 && cells.size() >= 100;
        }

        boolean contains(BlockPos p) {
            for (BlockPos c : cells) if (c.getX() == p.getX() && c.getZ() == p.getZ() && Math.abs(c.getY() - p.getY()) <= 1) return true;
            return false;
        }
    }

    /** À faire une fois par ville, quand tout le lieu est chargé (voir TownLife). */
    public static void ensure(ServerLevel level, ColonyData.Colony c) {
        if (c.laidOut || !c.npcOwned) return;
        Site site = WorldPlan.get(level).byId(c.siteId);
        if (site == null || site.template == null || site.kind == SiteKind.ABBAYE || site.kind == SiteKind.CHATEAU) {
            c.laidOut = true;
            return;
        }
        Templates.Piece piece = Templates.piece(site.template);
        int half = piece == null ? site.radius() : Math.max(piece.width(), piece.length()) / 2 + 2;
        BlockPos centre = site.center;
        for (int dx = -half; dx <= half; dx += 16) {
            for (int dz = -half; dz <= half; dz += 16) {
                if (!level.isLoaded(centre.offset(dx, 0, dz))) return; // on attend que tout le lieu soit chargé
            }
        }
        long t0 = System.currentTimeMillis();
        List<Room> rooms = rooms(level, new BlockPos(centre.getX(), c.hall.getY(), centre.getZ()), half);
        // les maisons des guildes et la banque ne servent ni d'hôtel de ville ni d'église
        BlockPos[] guilds = {c.merchantGuild, c.adventurerGuild};
        for (BlockPos g : new BlockPos[]{c.merchantGuild, c.adventurerGuild, c.bankDesk}) if (g != null) rooms.removeIf(r -> r.contains(g));
        c.laidOut = true;
        ColonyData data = ColonyData.get(level);
        data.markDirty();
        if (rooms.isEmpty()) return;
        // l'église : la plus haute et la plus grande des nefs (une seule par ville)
        Room nave = church(rooms);
        List<Room> halls = new ArrayList<>(), churches = new ArrayList<>();
        for (Room r : rooms) {
            if (r == nave) churches.add(r);
            else if (!c.inCathedral(r.spot)) halls.add(r); // ses chapelles restent aux prêtres
        }
        // le plus grand bâtiment, de préférence vers le centre
        halls.sort(Comparator.comparingDouble((Room r) -> -r.cells.size() * (1 - Math.min(0.5, Math.sqrt(r.centre.distSqr(centre)) / (2.0 * half)))));
        if (halls.isEmpty()) return;
        Room town = halls.get(0);
        BlockPos hall = c.hall;
        if (!town.contains(hall)) {
            ColonyData.Colony moved = move(level, data, c, town.spot);
            if (moved != null) {
                c = moved;
                hall = moved.hall;
            }
        }
        sign(level, town, "sign.colonie.town_hall");
        // les maîtres des guildes, chacun dans un des bâtiments suivants
        int next = 1;
        for (NpcRole role : new NpcRole[]{NpcRole.MERCHANT_MASTER, NpcRole.ADVENTURER_MASTER}) {
            List<NpcRecord> masters = people(level, hall, role);
            if (masters.isEmpty()) continue;
            BlockPos own = guilds[role == NpcRole.MERCHANT_MASTER ? 0 : 1];
            if (own != null) {
                for (NpcRecord m : masters) send(level, m, own);
                continue;
            }
            if (next >= halls.size()) break;
            Room guild = halls.get(next++);
            for (NpcRecord m : masters) send(level, m, guild.spot);
            sign(level, guild, role == NpcRole.MERCHANT_MASTER ? "sign.colonie.guild_merchants" : "sign.colonie.guild_adventurers");
        }
        if (c.bankDesk != null) for (NpcRecord b : people(level, hall, NpcRole.BANKER)) send(level, b, c.bankDesk);
        // le maire travaille à l'hôtel de ville
        for (NpcRecord m : people(level, hall, NpcRole.CHEF)) send(level, m, hall);
        // les prêtres (et le pape) à l'église la plus grande
        if (!churches.isEmpty()) {
            Room church = churches.stream().max(Comparator.comparingInt(r -> r.cells.size())).get();
            List<NpcRecord> clergy = new ArrayList<>(people(level, hall, NpcRole.PRIEST));
            clergy.addAll(people(level, hall, NpcRole.POPE));
            if (clergy.isEmpty()) { // une église sans personne pour la servir : la ville a son prêtre
                ColonistEntity pr = Populator.spawn(level, hall, church.spot, false, null, NpcRole.PRIEST, null);
                if (pr != null) {
                    Populator.arm(pr, fr.colonie.player.PlayerClass.PRIEST);
                    clergy.add(pr.record());
                }
            }
            for (int i = 0; i < clergy.size(); i++) {
                send(level, clergy.get(i), church.cells.get((int) ((long) i * 7919 % church.cells.size())));
            }
            sign(level, church, site.kind == SiteKind.VILLE && church.cells.size() > 400 ? "sign.colonie.cathedral" : "sign.colonie.church");
        }
        ColonieMod.LOGGER.info("Plan de {} : {} pièces, hôtel de ville en {} ({} cases), {} église(s), en {} ms", c.name, rooms.size(),
                hall.toShortString(), town.cells.size(), churches.size(), System.currentTimeMillis() - t0);
    }

    @Nullable
    private static Room church(List<Room> rooms) {
        return rooms.stream().filter(Room::nave).max(Comparator.comparingDouble(r -> r.ceiling * r.cells.size() + r.bells * 10000)).orElse(null);
    }

    /** Pour les tests : les plus grandes pièces de la ville la plus proche. */
    public static List<String> describe(ServerLevel level, BlockPos at) {
        List<String> out = new ArrayList<>();
        ColonyData data = ColonyData.get(level);
        BlockPos h = data.nearestTownHall(at, 400);
        ColonyData.Colony c = data.colony(h);
        Site site = c == null ? null : WorldPlan.get(level).byId(c.siteId);
        if (site == null) return List.of("aucun lieu");
        Templates.Piece piece = Templates.piece(site.template);
        int half = piece == null ? site.radius() : Math.max(piece.width(), piece.length()) / 2 + 2;
        List<Room> rooms = rooms(level, new BlockPos(site.center.getX(), c.hall.getY(), site.center.getZ()), half);
        out.add(c.name + " : hôtel de ville " + c.hall.toShortString() + ", " + rooms.size() + " pièces");
        Room nave = church(rooms);
        for (int i = 0; i < Math.min(14, rooms.size()); i++) {
            Room r = rooms.get(i);
            out.add(r.cells.size() + " cases, plafond " + Math.round(r.ceiling * 10) / 10.0 + ", hauts " + r.tall
                    + " vitraux " + r.glass + " cloches " + r.bells + " cierges " + r.candles + (r == nave ? " ÉGLISE" : "") + (r.contains(c.hall) ? " HÔTEL DE VILLE" : "") + " centre " + r.centre.toShortString() + " porte " + (r.door == null ? "-" : r.door.toShortString()));
        }
        return out;
    }

    private static List<NpcRecord> people(ServerLevel level, BlockPos hall, NpcRole role) {
        List<NpcRecord> out = new ArrayList<>();
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && r.role() == role && hall.equals(r.hall())) out.add(r);
        }
        return out;
    }

    /** Son nouveau lieu de travail ; s'il est là, il y va. */
    private static void send(ServerLevel level, NpcRecord r, BlockPos to) {
        r.setWorkplace(to.immutable());
        if (level.getEntity(r.id()) instanceof ColonistEntity e) {
            e.getNavigation().moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0.8);
        }
    }

    /** Déplace l'hôtel de ville (son bloc, son grenier, sa colonie) ; chacun suit. */
    @Nullable
    private static ColonyData.Colony move(ServerLevel level, ColonyData data, ColonyData.Colony c, BlockPos to) {
        BlockPos from = c.hall;
        List<ItemStack> stock = new ArrayList<>();
        BlockState facing = level.getBlockState(from);
        if (level.getBlockEntity(from) instanceof TownHallBlockEntity be) {
            for (int i = 0; i < be.getContainerSize(); i++) {
                if (!be.getItem(i).isEmpty()) stock.add(be.getItem(i).copy());
                be.setItem(i, ItemStack.EMPTY);
            }
        }
        ColonyData.Colony moved = data.moveHall(from, to);
        if (moved == null) return null;
        level.setBlock(from, Blocks.AIR.defaultBlockState(), 3);
        BlockState st = Reg.TOWN_HALL.get().defaultBlockState();
        if (facing.hasProperty(fr.colonie.colony.block.TownHallBlock.FACING)) {
            st = st.setValue(fr.colonie.colony.block.TownHallBlock.FACING, facing.getValue(fr.colonie.colony.block.TownHallBlock.FACING));
        }
        level.setBlock(to, st, 3);
        if (level.getBlockEntity(to) instanceof TownHallBlockEntity be) {
            for (ItemStack s : stock) be.insert(s);
        }
        for (NpcRecord r : NpcRegistry.get(level.getServer()).all()) {
            if (!from.equals(r.hall())) continue;
            r.setHall(moved.hall);
            if (from.equals(r.workplace())) r.setWorkplace(moved.hall);
            if (level.getEntity(r.id()) instanceof ColonistEntity e) e.setTownHall(moved.hall);
        }
        Site site = WorldPlan.get(level).byId(moved.siteId);
        if (site != null) {
            site.hall = moved.hall;
            WorldPlan.get(level).markDirty();
        }
        ColonieMod.LOGGER.info("Hôtel de ville de {} déplacé de {} à {}", moved.name, from.toShortString(), to.toShortString());
        return moved;
    }

    // ---------- repérage des pièces ----------

    static List<Room> rooms(ServerLevel level, BlockPos centre, int half) {
        int n = 2 * half + 1;
        int[] floor = new int[n * n];
        int[] ceil = new int[n * n];
        java.util.Arrays.fill(floor, Integer.MIN_VALUE);
        int y0 = centre.getY() - 3, y1 = centre.getY() + 24; // pas les caves ni les grottes sous la ville
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int ix = 0; ix < n; ix++) {
            for (int iz = 0; iz < n; iz++) {
                int x = centre.getX() - half + ix, z = centre.getZ() - half + iz;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                for (int y = y0; y < Math.min(top - 2, y1); y++) {
                    if (!level.getBlockState(m.set(x, y, z)).isAir() || !level.getBlockState(m.set(x, y + 1, z)).isAir()) continue;
                    BlockState below = level.getBlockState(m.set(x, y - 1, z));
                    if (below.isAir() || !level.getFluidState(m).isEmpty() || below.is(BlockTags.LEAVES)) continue;
                    int h = 0;
                    for (int k = 2; k <= 16; k++) {
                        BlockState above = level.getBlockState(m.set(x, y + k, z));
                        if (!above.isAir()) {
                            if (!above.is(BlockTags.LEAVES)) h = k;
                            break;
                        }
                    }
                    if (h == 0) continue;
                    floor[ix * n + iz] = y;
                    ceil[ix * n + iz] = h;
                    break;
                }
            }
        }
        boolean[] seen = new boolean[n * n];
        List<Room> rooms = new ArrayList<>();
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int start = 0; start < n * n; start++) {
            if (seen[start] || floor[start] == Integer.MIN_VALUE) continue;
            Room room = new Room();
            ArrayDeque<Integer> q = new ArrayDeque<>();
            q.add(start);
            seen[start] = true;
            long sx = 0, sz = 0, sc = 0;
            while (!q.isEmpty()) {
                int i = q.poll();
                int ix = i / n, iz = i % n;
                BlockPos p = new BlockPos(centre.getX() - half + ix, floor[i], centre.getZ() - half + iz);
                room.cells.add(p);
                sx += p.getX();
                sz += p.getZ();
                sc += ceil[i];
                if (ceil[i] >= 10) room.tall++;
                for (int[] d : dirs) {
                    int jx = ix + d[0], jz = iz + d[1];
                    if (jx < 0 || jz < 0 || jx >= n || jz >= n) continue;
                    int j = jx * n + jz;
                    if (floor[j] == Integer.MIN_VALUE) {
                        // une porte vers dehors ?
                        if (room.door == null) {
                            BlockPos dp = p.offset(d[0], 0, d[1]);
                            if (level.getBlockState(dp).is(BlockTags.DOORS)) {
                                room.door = dp;
                                room.out = Direction.getNearest(d[0], 0, d[1]);
                            }
                        }
                        continue;
                    }
                    if (seen[j] || Math.abs(floor[j] - floor[i]) > 1) continue;
                    seen[j] = true;
                    q.add(j);
                }
            }
            if (room.cells.size() < 20) continue;
            room.ceiling = sc / (double) room.cells.size();
            room.centre = new BlockPos((int) (sx / room.cells.size()), room.cells.get(0).getY(), (int) (sz / room.cells.size()));
            room.spot = spot(level, room);
            markers(level, room);
            rooms.add(room);
        }
        rooms.sort(Comparator.comparingInt((Room r) -> -r.cells.size()));
        return rooms;
    }

    /** Compte les signes d'une église au-dessus des cases de la pièce et dans ses murs. */
    private static void markers(ServerLevel level, Room room) {
        java.util.Set<Long> done = new java.util.HashSet<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (BlockPos c : room.cells) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (!done.add(BlockPos.asLong(c.getX() + dx, 0, c.getZ() + dz))) continue;
                    for (int dy = 0; dy <= 16; dy++) {
                        BlockState st = level.getBlockState(m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz));
                        if (st.isAir()) continue;
                        String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
                        if (path.contains("stained_glass")) room.glass++;
                        else if (st.is(Blocks.BELL)) room.bells++;
                        else if (path.endsWith("candle")) room.candles++;
                    }
                }
            }
        }
    }

    /** Une case dégagée (rien autour) près du milieu de la pièce : là où l'on pose l'hôtel de ville. */
    private static BlockPos spot(ServerLevel level, Room room) {
        BlockPos best = room.cells.get(0);
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : room.cells) {
            double d = p.distSqr(room.centre);
            if (d >= bestD) continue;
            boolean clear = true;
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos q = p.relative(dir);
                if (!level.getBlockState(q).isAir() || !level.getBlockState(q.below()).isFaceSturdy(level, q.below(), Direction.UP)) {
                    clear = false;
                    break;
                }
            }
            if (!clear) continue;
            bestD = d;
            best = p;
        }
        return best;
    }

    // ---------- panneaux ----------

    /** Un panneau au-dessus (ou à côté) de la porte, côté rue. */
    private static void sign(ServerLevel level, Room room, String key) {
        if (room.door == null || room.out == null) return;
        BlockPos door = room.door;
        // bas de la porte
        if (level.getBlockState(door.below()).is(BlockTags.DOORS)) door = door.below();
        Direction out = room.out;
        BlockPos[] walls = {door.above(2), door.relative(out.getClockWise()).above(), door.relative(out.getCounterClockWise()).above()};
        for (BlockPos wall : walls) {
            BlockPos at = wall.relative(out);
            if (!level.getBlockState(wall).isFaceSturdy(level, wall, out) || !level.getBlockState(at).isAir()) continue;
            level.setBlock(at, Blocks.SPRUCE_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, out), 3);
            if (level.getBlockEntity(at) instanceof SignBlockEntity be) {
                SignText text = new SignText()
                        .setMessage(1, Component.translatable(key + ".1"))
                        .setMessage(2, Component.translatable(key + ".2"))
                        .setHasGlowingText(true);
                be.setText(text, true);
                be.setWaxed(true);
                be.setChanged();
                level.sendBlockUpdated(at, be.getBlockState(), be.getBlockState(), 3);
            }
            return;
        }
    }
}
