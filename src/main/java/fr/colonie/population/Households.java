package fr.colonie.population;

import fr.colonie.ai.JobRules;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Foyers. Une maison = une famille : un couple, ses enfants (et ses parents s'ils vivent avec lui). Le coffre de
 * la maison est le garde-manger du foyer ; c'est là qu'on rentre manger, et ce qu'on achète en trop y est rangé
 * pour toute la famille.
 * <p>
 * Une grande maison ({@link #REFUGE_BEDS} lits ou plus dans la même pièce) est un refuge : y dorment et y mangent
 * ceux qui n'ont pas de maison de famille (sans-abri, nouveaux venus, célibataires quand toutes les maisons sont
 * prises). Personne n'entre dans la maison d'une autre famille.
 * <p>
 * Une « maison » se reconnaît sur place, sans rien enregistrer à la construction : depuis le lit, on parcourt
 * l'intérieur (l'air entre les murs, portes fermées comprises) ; si on reste enfermé et qu'on trouve un coffre,
 * c'est une maison. Les dortoirs d'atelier (une cabane de métier dans la pièce : caserne, abbaye) n'en sont pas.
 * Le foyer est désigné par la position de son coffre ({@link NpcRecord#house()}).
 */
public final class Households {
    private Households() {}

    /** Lits dans une même maison à partir desquels elle devient un refuge. */
    public static final int REFUGE_BEDS = 4;
    /** Au-delà, on n'est plus dans une pièce fermée mais dehors. */
    private static final int MAX_CELLS = 1500;
    private static final int MAX_XZ = 14, MAX_Y = 10;
    /** Une maison déjà reconnue n'est réexaminée qu'une fois par jour de jeu. */
    private static final long CACHE_TICKS = 24000;

    /** Une maison reconnue : son coffre (garde-manger, identité du foyer) et ses lits (têtes). */
    public record House(BlockPos chest, List<BlockPos> beds) {
        public boolean refuge() {
            return beds.size() >= REFUGE_BEDS;
        }
    }

    private record Cached(@Nullable House house, long at) {}

    private static final Map<BlockPos, Cached> CACHE = new HashMap<>();
    /** Pas de maison : marqueur pour le cache. */
    private static final House NONE = new House(BlockPos.ZERO, List.of());

    // ================= reconnaître une maison =================

    /** La maison qui contient ce lit (ou cette position intérieure), ou null : lit dehors, dortoir, pas de coffre. */
    @Nullable
    public static House houseAt(ServerLevel level, BlockPos inside) {
        long now = level.getGameTime();
        Cached c = CACHE.get(inside);
        if (c != null && now - c.at < CACHE_TICKS) return c.house == NONE ? null : c.house;
        if (!level.isLoaded(inside)) return c == null || c.house == NONE ? null : c.house;
        House h = scan(level, inside);
        if (CACHE.size() > 8192) CACHE.clear();
        CACHE.put(inside.immutable(), new Cached(h == null ? NONE : h, now));
        if (h != null) {
            // tous les lits et le coffre de la maison partagent le résultat (un seul parcours par maison)
            for (BlockPos b : h.beds) CACHE.put(b, new Cached(h, now));
            CACHE.put(h.chest, new Cached(h, now));
        }
        return h;
    }

    /** Oublie une maison (lit cassé, coffre déplacé…) : elle sera réexaminée. */
    public static void forget(BlockPos pos) {
        Cached c = CACHE.remove(pos);
        if (c != null && c.house != null && c.house != NONE) {
            for (BlockPos b : c.house.beds) CACHE.remove(b);
            CACHE.remove(c.house.chest);
        }
    }

    /** Parcours de l'intérieur depuis {@code start} : les cases qu'on peut traverser sans franchir un mur ni une porte. */
    @Nullable
    private static House scan(ServerLevel level, BlockPos start) {
        BlockPos origin = start;
        BlockState st = level.getBlockState(start);
        if (!passable(level, start, st)) {
            if (level.getBlockState(start).getBlock() instanceof ChestBlock || st.getBlock() instanceof BarrelBlock) {
                // depuis un coffre : partir d'une case libre à côté
                origin = null;
                for (Direction d : Direction.values()) {
                    BlockPos n = start.relative(d);
                    if (passable(level, n, level.getBlockState(n))) {
                        origin = n;
                        break;
                    }
                }
                if (origin == null) return null;
            } else {
                return null;
            }
        }
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        List<BlockPos> chests = new ArrayList<>();
        List<BlockPos> beds = new ArrayList<>();
        Set<BlockPos> walls = new HashSet<>();
        seen.add(origin.immutable());
        queue.add(origin.immutable());
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD) beds.add(p);
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d).immutable();
                if (seen.contains(n) || walls.contains(n)) continue;
                if (Math.abs(n.getX() - start.getX()) > MAX_XZ || Math.abs(n.getZ() - start.getZ()) > MAX_XZ
                        || Math.abs(n.getY() - start.getY()) > MAX_Y || !level.isLoaded(n)) {
                    return null; // on sort : ce n'est pas une pièce fermée
                }
                BlockState ns = level.getBlockState(n);
                if (passable(level, n, ns)) {
                    if (seen.size() >= MAX_CELLS) return null;
                    seen.add(n);
                    queue.add(n);
                } else {
                    walls.add(n);
                    if (ns.getBlock() instanceof HutBlock) return null; // dortoir d'atelier (caserne, abbaye…)
                    if (ns.getBlock() instanceof ChestBlock || ns.getBlock() instanceof BarrelBlock) chests.add(n);
                }
            }
        }
        if (chests.isEmpty()) return null;
        // coffre désigné : le même pour tous les lits de la maison (ordre fixe des positions)
        BlockPos chest = chests.get(0);
        for (BlockPos c : chests) if (c.compareTo(chest) < 0) chest = c;
        return new House(chest, List.copyOf(beds));
    }

    /** Une case qu'on traverse à l'intérieur : vide, lit, tapis, échelle. Les murs, vitres, portes et clôtures ferment. */
    private static boolean passable(ServerLevel level, BlockPos p, BlockState s) {
        if (s.getBlock() instanceof BedBlock) return true;
        if (s.is(BlockTags.CLIMBABLE) || s.is(BlockTags.WOOL_CARPETS)) return true;
        if (s.is(BlockTags.DOORS) || s.is(BlockTags.FENCES) || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.WALLS)) return false;
        return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty();
    }

    // ================= qui habite où =================

    /** La maison du foyer du colon (là où il mange), ou null. */
    @Nullable
    public static House houseOf(ServerLevel level, NpcRecord r) {
        if (r.house() == null) return null;
        House h = houseAt(level, r.house());
        if (h == null && level.isLoaded(r.house())) {
            r.setHouse(null); // maison détruite ou coffre enlevé
            return null;
        }
        return h;
    }

    /** Le garde-manger (coffre) du foyer, s'il est chargé. */
    @Nullable
    public static Container pantry(ServerLevel level, NpcRecord r) {
        if (r.house() == null || !level.isLoaded(r.house())) return null;
        return WorkSite.container(level, r.house());
    }

    /** De quoi manger au garde-manger du foyer ? */
    public static int foodAtHome(ServerLevel level, NpcRecord r) {
        Container c = pantry(level, r);
        return c == null ? 0 : Economy.count(c, JobRules::isFood);
    }

    /** Les habitants (vivants) d'une maison. */
    public static List<NpcRecord> occupants(ServerLevel level, BlockPos hall, BlockPos chest) {
        List<NpcRecord> out = new ArrayList<>();
        for (NpcRecord o : WorkSite.members(level, hall)) if (chest.equals(o.house())) out.add(o);
        return out;
    }

    /** Même famille : conjoints, parents et enfants, frères et sœurs. */
    public static boolean sameFamily(NpcRecord a, NpcRecord b) {
        if (a.id().equals(b.id())) return true;
        if (a.id().equals(b.partner()) || b.id().equals(a.partner())) return true;
        return a.isFamilyOf(b);
    }

    /** Tous les habitants de la maison sont de la famille du colon (ou elle est vide). */
    private static boolean onlyFamily(ServerLevel level, BlockPos hall, BlockPos chest, NpcRecord r) {
        for (NpcRecord o : occupants(level, hall, chest)) {
            if (o.id().equals(r.id())) continue;
            if (!sameFamily(o, r)) {
                // le conjoint d'un enfant de la maison, ou le parent d'un conjoint, compte aussi
                boolean linked = false;
                for (NpcRecord f : occupants(level, hall, chest)) {
                    if (f.id().equals(o.id()) || f.id().equals(r.id())) continue;
                    if (sameFamily(f, r) && sameFamily(f, o)) {
                        linked = true;
                        break;
                    }
                }
                if (!linked) return false;
            }
        }
        return true;
    }

    // ================= attribuer un logement =================

    /**
     * Range le colon dans un foyer et lui donne un lit si possible (appelé chaque minute de jeu). Par ordre de préférence :
     * <ol>
     * <li>la maison de son conjoint (s'il y a de la place, ou s'il n'a pas lui-même de maison) ;</li>
     * <li>la maison qu'il occupe déjà, s'il n'y vit qu'avec sa famille ;</li>
     * <li>la maison de ses parents (même sans lit libre : un enfant dort chez ses parents) ;</li>
     * <li>une maison vide, qui devient celle de sa famille ;</li>
     * <li>le refuge (une grande maison), même sans lit libre : il dort alors par terre, mais à l'abri ;</li>
     * <li>à défaut, un lit qui n'est dans aucune maison (cabane, dortoir), sans foyer.</li>
     * </ol>
     * Ne change rien si le colon est déjà bien logé. Personne n'est mis chez une autre famille.
     */
    public static void settle(ServerLevel level, BlockPos hall, ColonistEntity npc) {
        NpcRecord r = npc.record();
        NpcRegistry reg = NpcRegistry.get(level.getServer());
        PoiManager poi = level.getPoiManager();
        if (r.house() == null && r.home() != null) {
            // ancienne sauvegarde : un lit sans foyer ; le foyer est la maison de ce lit
            House h = houseAt(level, r.home());
            if (h != null) r.setHouse(h.chest);
        }
        House current = r.house() == null ? null : houseOf(level, r);
        boolean ownHome = current != null && !current.refuge() && onlyFamily(level, hall, current.chest, r);

        // 1. le conjoint : on vit ensemble (on le rejoint s'il a de la place, ou si l'on n'a pas soi-même de maison)
        NpcRecord partner = r.partner() == null ? null : reg.find(r.partner());
        House withPartner = familyHouse(level, hall, partner);
        if (withPartner != null) {
            if (current != null && current.chest.equals(withPartner.chest)) {
                if (r.home() == null) takeBedIn(level, r, current);
                if (!livesWithParents(level, hall, current, r)) return; // chez soi, ensemble
                // ensemble mais chez les parents : on regarde plus bas s'il y a une maison libre pour le couple
            } else if ((!ownHome || freeBed(poi, withPartner)) && onlyFamily(level, hall, withPartner.chest, r)) {
                moveIn(level, r, withPartner);
                return;
            }
        }

        // un jeune couple encore chez les parents cherche une maison à lui (et y reste tant qu'il n'y en a pas)
        boolean wantsOwn = ownHome && partner != null && livesWithParents(level, hall, current, r);

        // 2. déjà dans sa propre maison de famille
        if (ownHome && !wantsOwn) {
            if (r.home() == null) takeBedIn(level, r, current);
            return;
        }

        // 3. chez ses parents (enfants, jeunes gens sans maison)
        if (!ownHome) for (UUID parent : new UUID[]{r.mother(), r.father()}) {
            House h = parent == null ? null : familyHouse(level, hall, reg.find(parent));
            if (h != null && onlyFamily(level, hall, h.chest, r)) {
                moveIn(level, r, h);
                return;
            }
        }

        // un lit de dortoir ou de cabane (moines, gardes, ouvriers logés à l'atelier) : on y reste
        if (r.home() != null && current == null && houseAt(level, r.home()) == null) return;
        if (r.home() == null && current == null) {
            var near = poi.take(t -> t.is(PoiTypes.HOME), (t, p) -> ColonyData.inColony(hall, p)
                    && !PopulationService.inManor(level, hall, p) && houseAt(level, p) == null, npc.blockPosition(), 8);
            if (near.isPresent()) {
                r.setHome(near.get().immutable());
                return;
            }
        }

        // 4. une maison vide, qui devient celle de sa famille
        BlockPos from = r.home() != null ? r.home() : npc.blockPosition();
        House empty = null;
        double best = Double.MAX_VALUE;
        Set<BlockPos> looked = new HashSet<>();
        for (PoiRecord pr : poi.getInRange(t -> t.is(PoiTypes.HOME), hall, ColonyData.radius(hall) + 16,
                PoiManager.Occupancy.HAS_SPACE).toList()) {
            BlockPos bed = pr.getPos();
            if (!ColonyData.inColony(hall, bed) || PopulationService.inManor(level, hall, bed)) continue;
            House h = houseAt(level, bed);
            if (h == null || h.refuge() || !looked.add(h.chest)) continue;
            double d = h.chest.distSqr(from);
            if (d < best && everyBedFree(poi, h) && occupants(level, hall, h.chest).stream().allMatch(o -> o.id().equals(r.id()))) {
                best = d;
                empty = h;
            }
        }
        if (empty != null) {
            moveIn(level, r, empty);
            return;
        }

        if (ownHome) return; // pas de maison libre : le jeune couple reste chez les parents

        // 5. le refuge (une grande maison), même sans lit libre : on y dort par terre, mais à l'abri
        if (current != null && current.refuge()) {
            if (r.home() == null) takeBedIn(level, r, current);
            return;
        }
        House refuge = refuge(level, hall, from);
        if (refuge != null) {
            moveIn(level, r, refuge);
            return;
        }

        // 6. à défaut, un lit qui n'est dans aucune maison (cabane, dortoir), sans foyer ; ou on garde le sien
        if (r.home() == null) {
            poi.take(t -> t.is(PoiTypes.HOME), (t, p) -> ColonyData.inColony(hall, p)
                            && !PopulationService.inManor(level, hall, p) && houseAt(level, p) == null,
                    from, ColonyData.radius(hall) + 16).ifPresent(p -> r.setHome(p.immutable()));
        }
    }

    /** Vit-il chez ses parents ou chez ceux de son conjoint ? */
    private static boolean livesWithParents(ServerLevel level, BlockPos hall, House h, NpcRecord r) {
        List<NpcRecord> occ = occupants(level, hall, h.chest);
        NpcRecord partner = null;
        for (NpcRecord o : occ) if (o.id().equals(r.partner())) partner = o;
        for (NpcRecord o : occ) {
            if (o.id().equals(r.mother()) || o.id().equals(r.father())) return true;
            if (partner != null && (o.id().equals(partner.mother()) || o.id().equals(partner.father()))) return true;
        }
        return false;
    }

    /** La maison de famille (pas le refuge) d'un proche vivant de la même colonie, ou null. */
    @Nullable
    private static House familyHouse(ServerLevel level, BlockPos hall, @Nullable NpcRecord k) {
        if (k == null || k.status() != NpcRecord.Status.VIVANT || !hall.equals(k.hall()) || k.house() == null) return null;
        House h = houseAt(level, k.house());
        return h == null || h.refuge() ? null : h;
    }

    /** Le refuge de la colonie le plus proche (de préférence avec un lit libre), ou null s'il n'y en a pas. */
    @Nullable
    public static House refuge(ServerLevel level, BlockPos hall, BlockPos from) {
        PoiManager poi = level.getPoiManager();
        House best = null;
        double bd = Double.MAX_VALUE;
        Set<BlockPos> looked = new HashSet<>();
        for (PoiRecord pr : poi.getInRange(t -> t.is(PoiTypes.HOME), hall, ColonyData.radius(hall) + 16,
                PoiManager.Occupancy.ANY).toList()) {
            BlockPos bed = pr.getPos();
            if (!ColonyData.inColony(hall, bed) || PopulationService.inManor(level, hall, bed)) continue;
            House h = houseAt(level, bed);
            if (h == null || !h.refuge() || !looked.add(h.chest)) continue;
            double d = h.chest.distSqr(from) + (freeBed(poi, h) ? 0 : 1_000_000);
            if (d < bd) {
                bd = d;
                best = h;
            }
        }
        return best;
    }

    private static boolean freeBed(PoiManager poi, House h) {
        for (BlockPos b : h.beds) if (poi.getFreeTickets(b) > 0) return true;
        return false;
    }

    private static boolean everyBedFree(PoiManager poi, House h) {
        for (BlockPos b : h.beds) if (poi.getFreeTickets(b) <= 0) return false;
        return true;
    }

    /** S'installe dans la maison : quitte son ancien lit s'il est ailleurs, prend un lit libre s'il y en a. */
    private static void moveIn(ServerLevel level, NpcRecord r, House h) {
        r.setHouse(h.chest);
        if (r.home() != null && h.beds.contains(r.home())) return;
        if (r.home() != null) {
            PopulationService.freeBed(level, r.home());
            r.setHome(null);
        }
        takeBedIn(level, r, h);
    }

    private static void takeBedIn(ServerLevel level, NpcRecord r, House h) {
        if (h.beds.isEmpty()) return;
        level.getPoiManager().take(t -> t.is(PoiTypes.HOME), (t, p) -> h.beds.contains(p), h.chest, MAX_XZ + MAX_Y)
                .ifPresent(p -> r.setHome(p.immutable()));
    }
}
