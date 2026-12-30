package fr.colonie.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Le réseau des routes : les grandes routes entre le bourg et les villes ({@link ColonieWorld#roadLinks}), puis un
 * embranchement vers chaque village, port, mine, château et abbaye. Sert aussi à dire, d'un point du réseau, par où
 * aller vers un lieu et à quelle distance (pancartes).
 */
final class RoadNetwork {
    private RoadNetwork() {}

    static String id(Site[] link) {
        return link[0].id + "-" + link[1].id;
    }

    /** Toutes les routes : les grandes d'abord, puis chaque lieu habité relié au plus proche déjà relié. */
    static List<Site[]> links(WorldPlan plan) {
        List<Site[]> out = new ArrayList<>(ColonieWorld.roadLinks(plan));
        List<Site> linked = new ArrayList<>(), rest = new ArrayList<>();
        for (Site s : plan.sites()) {
            if (s.kind == SiteKind.BOURG || s.kind == SiteKind.VILLE) linked.add(s);
            else if (s.kind.populated) rest.add(s);
        }
        if (linked.isEmpty()) return out;
        while (!rest.isEmpty()) {
            Site from = null, to = null;
            double best = Double.MAX_VALUE;
            for (Site r : rest) {
                for (Site l : linked) {
                    if (!ColonieWorld.sameLand(r, l)) continue;
                    double d = r.center.distSqr(l.center);
                    if (d < best) {
                        best = d;
                        from = l;
                        to = r;
                    }
                }
            }
            if (to == null) break; // des lieux d'une île sans ville
            rest.remove(to);
            linked.add(to);
            out.add(new Site[]{from, to});
        }
        return out;
    }

    // ---------------------------------------------------------------- entrées des lieux

    /** Le côté par lequel la route de {@code other} entre dans {@code site} : là où il y a une porte ou une rue. */
    static Direction entrance(WorldPlan plan, Site site, Site other) {
        Set<Direction> open;
        if (site.kind == SiteKind.BOURG) open = ColonieWorld.bourgGates(plan, site);
        else if (site.template != null || site.kind == SiteKind.CHATEAU) open = EnumSet.allOf(Direction.class);
        else open = streets(site);
        double dx = other.center.getX() - site.center.getX(), dz = other.center.getZ() - site.center.getZ();
        Direction best = Direction.SOUTH;
        double score = -Double.MAX_VALUE;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!open.contains(d)) continue;
            double s = d.getStepX() * dx + d.getStepZ() * dz;
            if (s > score) {
                score = s;
                best = d;
            }
        }
        return best;
    }

    /** Ordre des grandes rues d'un lieu bâti par le mod (le côté de la mer en premier). */
    static List<Direction> streetOrder(Site site) {
        List<Direction> dirs = new ArrayList<>(List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST));
        java.util.Collections.shuffle(dirs, new java.util.Random(site.seed));
        if (site.sea != null) {
            dirs.remove(site.sea);
            dirs.add(0, site.sea);
        }
        return dirs;
    }

    /** Les rues qui existent à coup sûr (un village en a deux à quatre), sans celle du quai. */
    private static Set<Direction> streets(Site site) {
        Set<Direction> out = EnumSet.noneOf(Direction.class);
        out.addAll(streetOrder(site).subList(0, site.kind == SiteKind.PORT ? 3 : 2));
        out.remove(site.sea);
        return out;
    }

    /** Le côté de la porte d'un château : celui de sa route. */
    @Nullable
    static Direction castleFront(WorldPlan plan, Site castle) {
        for (Site[] l : links(plan)) if (l[1] == castle) return entrance(plan, castle, l[0]);
        return null;
    }

    /** Où la route touche un lieu : devant la porte du bourg, au bord d'une ville, au bout de la rue d'un village. */
    static BlockPos end(WorldPlan plan, Site site, Site other) {
        Direction d = entrance(plan, site, other);
        if (site.kind == SiteKind.BOURG) return site.center.relative(d, site.radius() + 4 + 14);
        Templates.Piece piece = Templates.piece(site.template);
        if (piece == null) return site.center.relative(d, site.radius() + 6);
        return site.center.relative(d, (d.getAxis() == Direction.Axis.X ? piece.width() : piece.length()) / 2 + 2);
    }

    /** Pour un lieu bâti par le mod, la route se prolonge tout droit dans la rue (elle peut être plus courte que prévu). */
    @Nullable
    static BlockPos inner(WorldPlan plan, Site site, Site other) {
        // le bourg est parfois sur une butte : la route part de la porte même, et descend en pente douce
        if (site.kind == SiteKind.BOURG) return site.center.relative(entrance(plan, site, other), site.radius() + 4 + 4);
        if (site.template != null) return null;
        // devant un château : la porte est à une vingtaine de blocs du centre
        return site.center.relative(entrance(plan, site, other), site.kind == SiteKind.CHATEAU ? 24 : 12);
    }

    /** Emprise d'un lieu (x0, z0, x1, z1), que les routes contournent. */
    static int[] footprint(Site s) {
        Templates.Piece piece = Templates.piece(s.template);
        int margin = s.kind == SiteKind.BOURG ? 14 : s.kind == SiteKind.CHATEAU ? 12 : 4;
        int hx = piece == null ? s.radius() + margin : piece.width() / 2 + 8, hz = piece == null ? s.radius() + margin : piece.length() / 2 + 8;
        return new int[]{s.center.getX() - hx, s.center.getZ() - hz, s.center.getX() + hx, s.center.getZ() + hz};
    }

    // ---------------------------------------------------------------- par où aller

    /** Un lieu vu d'un point du réseau : distance par la route et direction à prendre. */
    record Way(Site to, double distance, double dirX, double dirZ) {}

    /** Longueur d'une route, ou une estimation si elle n'est pas encore tracée. */
    private static double length(WorldPlan plan, Site[] l) {
        List<BlockPos> path = plan.roadPath(id(l));
        if (path == null) return Math.sqrt(l[0].center.distSqr(l[1].center)) * 1.2;
        double d = 0;
        for (int i = 1; i < path.size(); i++) d += flat(path.get(i - 1), path.get(i));
        // du bout de la route au cœur du lieu
        return d + flat(path.get(0), l[0].center) + flat(path.get(path.size() - 1), l[1].center);
    }

    private static double flat(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private static List<Site[]> open(WorldPlan plan) {
        List<Site[]> out = new ArrayList<>();
        for (Site[] l : links(plan)) {
            // tracé cherché sans succès (lieu sur une île lointaine) : cette route n'existe pas
            if (plan.roadBuilt(id(l)) && plan.roadPath(id(l)) == null) continue;
            out.add(l);
        }
        return out;
    }

    /** Distances par la route depuis un lieu, sans repasser par {@code without}. */
    private static Map<Site, Double> distances(WorldPlan plan, List<Site[]> links, Site from, @Nullable Site[] without) {
        Map<Site, Double> dist = new HashMap<>();
        record Step(Site s, double d) {}
        PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingDouble(Step::d));
        open.add(new Step(from, 0));
        while (!open.isEmpty()) {
            Step n = open.poll();
            if (dist.putIfAbsent(n.s, n.d) != null) continue;
            for (Site[] l : links) {
                if (l == without) continue;
                Site next = l[0] == n.s ? l[1] : l[1] == n.s ? l[0] : null;
                if (next != null && !dist.containsKey(next)) open.add(new Step(next, n.d + length(plan, l)));
            }
        }
        return dist;
    }

    /** Vu de la place d'un lieu : chaque autre lieu, par la route qui y mène. */
    static List<Way> fromSite(WorldPlan plan, Site here) {
        List<Site[]> links = open(plan);
        List<Way> out = new ArrayList<>();
        for (Site[] l : links) {
            if (l[0] != here && l[1] != here) continue;
            Site next = l[0] == here ? l[1] : l[0];
            Direction d = entrance(plan, here, next);
            double first = length(plan, l);
            distances(plan, links, next, l).forEach((s, dist) -> out.add(new Way(s, first + dist, d.getStepX(), d.getStepZ())));
        }
        out.sort(Comparator.comparingDouble(Way::distance));
        return out;
    }

    /** Vu du bord d'une route : chaque lieu, par le chemin le plus court parmi les routes qui passent là. */
    static List<Way> fromRoad(WorldPlan plan, BlockPos at) {
        List<Site[]> links = open(plan);
        Map<Site, Way> best = new HashMap<>();
        for (Site[] l : links) {
            List<BlockPos> path = plan.roadPath(id(l));
            if (path == null || path.size() < 2) continue;
            int near = 0;
            for (int i = 1; i < path.size(); i++) if (flat(path.get(i), at) < flat(path.get(near), at)) near = i;
            if (flat(path.get(near), at) > 12) continue;
            for (int side = 0; side < 2; side++) {
                int step = side == 0 ? -1 : 1, last = side == 0 ? 0 : path.size() - 1;
                double along = flat(path.get(last), l[side].center);
                for (int i = near; i != last; i += step) along += flat(path.get(i), path.get(i + step));
                BlockPos ahead = path.get(Math.max(0, Math.min(path.size() - 1, near + 3 * step)));
                double dx = ahead.getX() - at.getX(), dz = ahead.getZ() - at.getZ();
                if (Math.hypot(dx, dz) < 12) { // tout au bout de la route : vers le lieu lui-même
                    dx = l[side].center.getX() - at.getX();
                    dz = l[side].center.getZ() - at.getZ();
                }
                double a = along, fx = dx, fz = dz;
                distances(plan, links, l[side], l).forEach((s, dist) ->
                        best.merge(s, new Way(s, a + dist, fx, fz), (x, y) -> x.distance <= y.distance ? x : y));
            }
        }
        List<Way> out = new ArrayList<>(best.values());
        out.sort(Comparator.comparingDouble(Way::distance));
        return out;
    }
}
