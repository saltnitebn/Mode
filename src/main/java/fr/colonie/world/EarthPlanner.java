package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.dungeon.DungeonDef;
import fr.colonie.dungeon.DungeonLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Place les lieux de « La Terre » : chaque lieu au plus près de ses vraies coordonnées, dans son pays. */
final class EarthPlanner {
    private EarthPlanner() {}

    static boolean isEarth(ServerLevel level) {
        return level.getChunkSource().getGenerator().getBiomeSource() instanceof EarthBiomes;
    }

    static List<Site> plan(ServerLevel level, long seed) {
        long t0 = System.currentTimeMillis();
        EarthMap map = EarthMap.get();
        Terrain t = new Terrain(level);
        Random random = new Random(seed ^ 0x5EED_C010L);
        List<Site> sites = new ArrayList<>();
        // le bourg de départ d'abord (il garde le numéro 1), puis toutes les capitales : elles ont les meilleures places
        for (EarthMap.Country c : map.countries) {
            if (c.start() == null) continue;
            String name = fr.colonie.colony.TownNames.generate(random, new java.util.HashSet<>(), SiteKind.BOURG.naming);
            around(t, sites, c, SiteKind.BOURG, name, null, map.x(c.start().lon()), map.z(c.start().lat()), 220, random);
        }
        for (EarthMap.Country c : map.countries) {
            around(t, sites, c, SiteKind.VILLE, c.capital().name(), c.capitalPiece(), map.x(c.capital().lon()), map.z(c.capital().lat()), 260, random);
        }
        for (EarthMap.Country c : map.countries) {
            int first = sites.size();
            for (Map.Entry<SiteKind, List<EarthMap.Spot>> o : c.places().entrySet()) {
                for (EarthMap.Spot p : o.getValue()) {
                    String name = p.name();
                    if (o.getKey() == SiteKind.DONJON) {
                        List<DungeonDef> defs = new ArrayList<>(DungeonLoader.all());
                        name = defs.isEmpty() ? "Donjon" : defs.get(random.nextInt(defs.size())).name();
                    }
                    around(t, sites, c, o.getKey(), name, p.piece(), map.x(p.lon()), map.z(p.lat()), o.getKey() == SiteKind.PORT ? 420 : 280, random);
                }
            }
            // le château du pays tient ses villages, son port et sa mine
            Site castle = null;
            for (Site s : sites.subList(first, sites.size())) if (s.kind == SiteKind.CHATEAU) castle = s;
            for (Site s : sites.subList(first, sites.size())) {
                boolean held = s.kind == SiteKind.VILLAGE || s.kind == SiteKind.PORT || s.kind == SiteKind.MINE;
                if (castle != null && held && random.nextInt(4) != 0) s.suzerain = castle.id;
            }
        }
        ColonieMod.LOGGER.info("La Terre : {} lieux dans {} pays, en {} ms", sites.size(), map.countries.size(), System.currentTimeMillis() - t0);
        return sites;
    }

    /** Le meilleur emplacement du pays à moins de {@code far} blocs du point donné (plus loin si rien ne convient). */
    private static void around(Terrain t, List<Site> sites, EarthMap.Country c, SiteKind kind, String name, @Nullable String pieceId,
                               int cx, int cz, int far, Random random) {
        EarthMap map = EarthMap.get();
        Templates.Piece piece = Templates.piece(pieceId);
        int radius = piece != null ? piece.radius() : kind.radius;
        int hx = piece != null ? piece.width() / 2 : radius, hz = piece != null ? piece.length() / 2 : radius;
        boolean area = piece != null || kind == SiteKind.BOURG;
        SitePlanner.Candidate best = null;
        double bestScore = 1e9;
        // beaucoup d'emplacements jugés sur une estimation du relief (rapide), puis les meilleurs sondés pour de bon
        for (int pass = 0; pass < 3 && best == null; pass++) {
            record Spot(int x, int z, double guess, double off) {}
            List<Spot> spots = new ArrayList<>();
            int tries = area ? 220 : 160;
            for (int n = 0; n < tries; n++) {
                double r = far * (1 + 0.7 * pass) * (n + random.nextDouble()) / tries, a = random.nextDouble() * Math.PI * 2;
                int x = cx + (int) (Math.cos(a) * r), z = cz + (int) (Math.sin(a) * r);
                if (map.at(x, z) != c) continue;
                double shore = map.shore(x, z);
                if (kind == SiteKind.PORT ? shore < 20 || shore > 130 : shore < radius * (pass == 0 ? 0.8 : 0.5)) continue;
                if (!SitePlanner.farEnough(sites, radius, kind.populated, x, z)) continue;
                spots.add(new Spot(x, z, guess(t, x, z, hx, hz) + r / 20, r / 20));
            }
            spots.sort(java.util.Comparator.comparingDouble(Spot::guess));
            double relax = pass == 0 ? 1 : 1.8;
            int batch = area ? 8 : 16;
            for (int k = 0; k < Math.min(spots.size(), 4 * batch) && best == null; k += batch) {
                List<Spot> some = spots.subList(k, Math.min(spots.size(), k + batch));
                List<SitePlanner.Candidate> found = some.parallelStream().map(p -> area ? SitePlanner.probeArea(t, p.x, p.z, hx, hz, 20, 1e9, false, false)
                        : SitePlanner.probe(t, kind, radius, p.x, p.z, relax, false)).toList();
                for (int n = 0; n < found.size(); n++) {
                    SitePlanner.Candidate s = found.get(n);
                    if (s == null || s.score() + some.get(n).off >= bestScore) continue; // le plus près possible de sa vraie place
                    best = s;
                    bestScore = s.score() + some.get(n).off;
                }
            }
        }
        if (best == null) {
            ColonieMod.LOGGER.warn("La Terre : pas de place pour {} ({})", name, c.name());
            return;
        }
        Site site = new Site(sites.size() + 1, kind, name, new BlockPos(best.x(), best.y(), best.z()), random.nextLong(), best.sea());
        if (piece != null) site.template = piece.id();
        site.country = c.id();
        sites.add(site);
        ColonieMod.LOGGER.info("{} : {} en {} (écart {})", c.name(), name, site.center.toShortString(), (int) bestScore);
    }

    /** Dénivelé et eau d'une emprise, d'après l'estimation du relief (mêmes poids que SitePlanner). */
    private static double guess(Terrain t, int x, int z, int hx, int hz) {
        double min = 1e9, max = -1e9;
        int wet = 0, n = 0;
        for (int i = -3; i <= 3; i++) {
            for (int j = -3; j <= 3; j++) {
                double h = t.estimate(x + i * (hx + 20) / 3, z + j * (hz + 20) / 3);
                n++;
                if (h < t.seaLevel()) wet++;
                else {
                    min = Math.min(min, h);
                    max = Math.max(max, h);
                }
            }
        }
        return (max < 0 ? 200 : max - min) + 60.0 * wet / n;
    }
}
