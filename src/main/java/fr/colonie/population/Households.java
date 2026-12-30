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
 * <p>
 * <b>Pas plus d'habitants que de logements</b> : chacun a son lit chez lui. Un couple n'attend un enfant que s'il
 * reste un lit pour lui à la maison ({@link #roomForChild}) ; un enfant devenu grand part dans la première maison
 * libre, ce qui rend son lit ; un voyageur ne s'installe que s'il y a un logement vide ({@link #vacancy}).
 * <p>
 * Le foyer est désigné par la position de son coffre ({@link NpcRecord#house()}).
 */
public final class Households {
    private Households() {}

    /** Lits dans une même maison à partir desquels elle devient un refuge. */
    public static final int REFUGE_BEDS = 5;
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
        if (!around(level, inside)) return c == null || c.house == NONE ? null : c.house;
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

    /** Tout ce que {@link #scan} peut parcourir est-il chargé ? Sinon une maison au bord passerait pour détruite. */
    private static boolean around(ServerLevel level, BlockPos p) {
        return level.hasChunksAt(p.offset(-MAX_XZ - 1, 0, -MAX_XZ - 1), p.offset(MAX_XZ + 1, 0, MAX_XZ + 1));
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
        if (h == null && around(level, r.house())) {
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
                if (!livesWithParents(level, hall, current, r)) { // chez soi, ensemble
                    bedOrBiggerHouse(level, hall, r, current);
                    return;
                }
                if (r.home() == null) takeBedIn(level, r, current);
                // ensemble mais chez les parents : on regarde plus bas s'il y a une maison libre pour le couple
            } else if (onlyFamily(level, hall, withPartner.chest, r)) {
                if (freeBed(poi, withPartner) || !ownHome && r.home() == null) {
                    moveIn(level, r, withPartner);
                    return;
                }
                // pas de lit pour lui là-bas : une maison pour deux s'il y en a une, sinon chacun garde son lit en attendant
                if (moveFamily(level, hall, withPartner, occupants(level, hall, withPartner.chest).size() + 1)) return;
            }
        }

        // un enfant devenu grand, ou un jeune couple encore chez les parents, cherche une maison à lui (et reste chez eux
        // tant qu'il n'y en a pas) : son lit revient au prochain enfant de la famille
        boolean grown = r.stage(fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks()) != NpcRecord.LifeStage.ENFANT;
        boolean wantsOwn = ownHome && grown && livesWithParents(level, hall, current, r);

        // 2. déjà dans sa propre maison de famille
        if (ownHome && !wantsOwn) {
            bedOrBiggerHouse(level, hall, r, current);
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
        // celle où il se trouve d'abord (les familles d'une ville neuve naissent chez elles), sinon à la mesure de la famille
        House here = r.home() == null && current == null ? houseAt(level, npc.blockPosition()) : null;
        boolean mine = here != null && !here.refuge() && everyBedFree(poi, here) && occupants(level, hall, here.chest).isEmpty()
                && !PopulationService.inManor(level, hall, here.chest);
        House empty = mine ? here : emptyHouse(level, hall, from, familySize(level, hall, r, partner), r);
        if (empty != null) {
            moveIn(level, r, empty);
            return;
        }

        if (ownHome) { // pas de maison libre : il reste chez les parents
            if (r.home() == null) takeBedIn(level, r, current);
            return;
        }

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
                    from, ColonyData.reach(hall) + 16).ifPresent(p -> r.setHome(p.immutable()));
        }
    }

    /** Les lits qu'il faut à sa famille : lui, son conjoint, et leurs enfants encore petits. */
    private static int familySize(ServerLevel level, BlockPos hall, NpcRecord r, @Nullable NpcRecord partner) {
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        int n = partner != null ? 2 : 1;
        for (NpcRecord o : WorkSite.members(level, hall)) {
            if (o.stage(now) != NpcRecord.LifeStage.ENFANT) continue;
            if (r.id().equals(o.mother()) || r.id().equals(o.father())
                    || partner != null && (partner.id().equals(o.mother()) || partner.id().equals(o.father()))) n++;
        }
        return n;
    }

    /**
     * Une maison où personne n'habite (sauf {@code who} lui-même), ou null. À la mesure de la famille : la plus petite
     * qui a {@code need} lits, sinon la plus grande des autres ; à égalité, la plus proche.
     */
    @Nullable
    private static House emptyHouse(ServerLevel level, BlockPos hall, BlockPos from, int need, @Nullable NpcRecord who) {
        PoiManager poi = level.getPoiManager();
        Set<BlockPos> lived = new HashSet<>();
        for (NpcRecord o : WorkSite.members(level, hall)) if (o.house() != null && (who == null || !o.id().equals(who.id()))) lived.add(o.house());
        House best = null;
        double bd = Double.MAX_VALUE;
        Set<BlockPos> looked = new HashSet<>();
        for (PoiRecord pr : poi.getInRange(t -> t.is(PoiTypes.HOME), hall, ColonyData.reach(hall) + 16,
                PoiManager.Occupancy.HAS_SPACE).toList()) {
            BlockPos bed = pr.getPos();
            if (!ColonyData.inColony(hall, bed) || PopulationService.inManor(level, hall, bed)) continue;
            House h = houseAt(level, bed);
            if (h == null || h.refuge() || !looked.add(h.chest) || lived.contains(h.chest) || !everyBedFree(poi, h)) continue;
            if (npcFarm(level, hall, h)) continue; // une ferme va avec sa terre : elle s'achète au maire
            int spare = h.beds.size() - need;
            double d = Math.sqrt(h.chest.distSqr(from)) + (spare < 0 ? 100_000 - 10_000 * h.beds.size() : 1000 * spare);
            if (d < bd) {
                bd = d;
                best = h;
            }
        }
        return best;
    }

    private static boolean npcFarm(ServerLevel level, BlockPos hall, House h) {
        if (ColonyData.farmAt(hall, h.chest, 0) == null) return false;
        ColonyData.Colony c = ColonyData.get(level).colony(hall);
        return c != null && c.npcOwned;
    }

    /** Le nouveau fermier et les siens (conjoint, enfants) emménagent dans la maison où se trouve {@code bed}. Faux si elle n'est pas prête. */
    public static boolean moveTo(ServerLevel level, BlockPos hall, NpcRecord r, BlockPos bed) {
        forget(bed);
        House h = houseAt(level, bed);
        if (h == null || !everyBedFree(level.getPoiManager(), h)) return false;
        long now = fr.colonie.time.ColonieCalendar.get(level.getServer()).totalTicks();
        List<NpcRecord> family = new ArrayList<>();
        family.add(r);
        for (NpcRecord o : WorkSite.members(level, hall)) {
            boolean child = o.stage(now) == NpcRecord.LifeStage.ENFANT && (r.id().equals(o.mother()) || r.id().equals(o.father())
                    || r.partner() != null && (r.partner().equals(o.mother()) || r.partner().equals(o.father())));
            if (o.id().equals(r.partner()) || child) family.add(o);
        }
        House old = r.house() == null ? null : houseAt(level, r.house());
        for (NpcRecord o : family) moveIn(level, o, h);
        // le garde-manger suit s'il ne reste personne dans l'ancienne maison
        if (old != null && !old.refuge() && !old.chest.equals(h.chest) && occupants(level, hall, old.chest).isEmpty()) moveFood(level, old, h);
        return true;
    }

    private static void moveFood(ServerLevel level, House a, House b) {
        Container from = WorkSite.container(level, a.chest), to = WorkSite.container(level, b.chest);
        if (from == null || to == null) return;
        for (int i = 0; i < from.getContainerSize(); i++) {
            if (!from.getItem(i).isEmpty() && JobRules.isFood(from.getItem(i))) from.setItem(i, Economy.insert(to, from.getItem(i)));
        }
        from.setChanged();
    }

    // ================= pas plus d'habitants que de logements =================

    /** Un lit chez soi ; s'ils n'en ont pas tous un, toute la famille part dans une maison vide assez grande, s'il y en a une. */
    private static void bedOrBiggerHouse(ServerLevel level, BlockPos hall, NpcRecord r, House current) {
        if (r.home() != null) return;
        takeBedIn(level, r, current);
        if (r.home() == null) moveFamily(level, hall, current, occupants(level, hall, current.chest).size());
    }

    /** Toute la maisonnée déménage dans une maison vide d'au moins {@code need} lits. Faux s'il n'y en a pas. */
    private static boolean moveFamily(ServerLevel level, BlockPos hall, House current, int need) {
        House bigger = emptyHouse(level, hall, current.chest, need, null);
        if (bigger == null || bigger.beds.size() < need || !level.isLoaded(bigger.chest) || !level.isLoaded(current.chest)) return false;
        List<NpcRecord> family = occupants(level, hall, current.chest);
        // le garde-manger suit : rien ne se perd (ce qui ne tient pas reste dans l'ancienne maison)
        moveFood(level, current, bigger);
        for (NpcRecord o : family) moveIn(level, o, bigger);
        return true;
    }

    /**
     * Un lit pour l'enfant à venir ? Il en faut un de libre dans la maison de la famille, une fois comptés tous ceux qui
     * y vivent et les bébés attendus ; sinon la famille déménage dans une maison vide plus grande, s'il y en a une.
     */
    public static boolean roomForChild(ServerLevel level, BlockPos hall, NpcRecord mother) {
        House h = houseOf(level, mother);
        if (h == null) return false;
        if (h.refuge()) return false; // un enfant naît dans une vraie maison : settle en donne une au couple dès qu'il y en a
        int need = 1;
        for (NpcRecord o : WorkSite.members(level, hall)) {
            if (h.chest.equals(o.house()) || o.home() != null && h.beds.contains(o.home())) need += o.pregnant() ? 2 : 1;
        }
        return h.beds.size() >= need || moveFamily(level, hall, h, need);
    }

    /** Un logement libre pour un nouveau venu : une maison vide, ou un lit au refuge. */
    public static boolean vacancy(ServerLevel level, BlockPos hall) {
        if (emptyHouse(level, hall, hall, 1, null) != null) return true;
        House refuge = refuge(level, hall, hall);
        return refuge != null && freeBed(level.getPoiManager(), refuge);
    }

    /** Un adulte encore chez ses parents avec son conjoint, ou logé loin de lui, faute de maison libre (il en demande une), ou null. */
    @Nullable
    public static NpcRecord waitingForHouse(ServerLevel level, BlockPos hall) {
        for (NpcRecord r : WorkSite.members(level, hall)) {
            if (r.partner() == null || r.house() == null || r.caravan() != 0) continue;
            House h = houseOf(level, r);
            if (h == null || h.refuge()) continue;
            if (livesWithParents(level, hall, h, r)) return r;
            NpcRecord p = NpcRegistry.get(level.getServer()).find(r.partner());
            if (p != null && p.status() == NpcRecord.Status.VIVANT && hall.equals(p.hall()) && p.home() != null && !r.house().equals(p.house())) return r;
        }
        return null;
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
        for (PoiRecord pr : poi.getInRange(t -> t.is(PoiTypes.HOME), hall, ColonyData.reach(hall) + 16,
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
        if (r.chest() != null && r.chest().equals(r.house()) && !h.chest.equals(r.house())) r.setChest(null); // l'ancien garde-manger n'est plus le sien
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
