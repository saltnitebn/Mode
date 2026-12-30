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

/** Place les lieux de « La Terre » : chaque capitale à sa vraie place, puis les lieux de son pays autour d'elle. */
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
            around(t, sites, c, SiteKind.BOURG, name, null, map.x(c.start().lon()), map.z(c.start().lat()), 0, 260, random);
        }
        for (EarthMap.Country c : map.countries) {
            around(t, sites, c, SiteKind.VILLE, c.capital().name(), c.capitalPiece(), map.x(c.capital().lon()), map.z(c.capital().lat()), 0, 320, random);
        }
        for (EarthMap.Country c : map.countries) {
            int x = map.x(c.capital().lon()), z = map.z(c.capital().lat());
            int first = sites.size();
            for (Map.Entry<String, String> a : c.abbeys().entrySet()) around(t, sites, c, SiteKind.ABBAYE, a.getKey(), a.getValue(), x, z, 200, 800, random);
            for (int i = 0; i < c.villagePieces().size(); i++) {
                String piece = c.villagePieces().get(i);
                around(t, sites, c, SiteKind.VILLAGE, c.villages().get(i), piece.isEmpty() ? null : piece, x, z, 200, 800, random);
            }
            for (Map.Entry<SiteKind, List<String>> o : c.others().entrySet()) {
                for (String name : o.getValue()) {
                    if (o.getKey() == SiteKind.DONJON) {
                        List<DungeonDef> defs = new ArrayList<>(DungeonLoader.all());
                        name = defs.isEmpty() ? "Donjon" : defs.get(random.nextInt(defs.size())).name();
                    }
                    around(t, sites, c, o.getKey(), name, null, x, z, 200, o.getKey() == SiteKind.PORT ? 1500 : 900, random);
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

    /** Le meilleur emplacement du pays entre {@code near} et {@code far} blocs du point donné ; les plus proches d'abord. */
    private static void around(Terrain t, List<Site> sites, EarthMap.Country c, SiteKind kind, String name, @Nullable String pieceId,
                               int cx, int cz, int near, int far, Random random) {
        EarthMap map = EarthMap.get();
        Templates.Piece piece = Templates.piece(pieceId);
        int radius = piece != null ? piece.radius() : kind.radius;
        int hx = piece != null ? piece.width() / 2 : radius, hz = piece != null ? piece.length() / 2 : radius;
        boolean area = piece != null || kind == SiteKind.BOURG;
        SitePlanner.Candidate best = null;
        double bestScore = 1e9;
        int tries = area ? 90 : 160;
        for (int pass = 0; pass < 3 && best == null; pass++) {
            for (int k = 0; k < tries; k++) {
                double r = near + (far * (1 + 0.5 * pass) - near) * (k + random.nextDouble()) / tries, a = random.nextDouble() * Math.PI * 2;
                int x = cx + (int) (Math.cos(a) * r), z = cz + (int) (Math.sin(a) * r);
                if (map.at(x, z) != c) continue;
                double shore = map.shore(x, z);
                if (kind == SiteKind.PORT ? shore < 20 || shore > 130 : shore < radius * (pass == 0 ? 1.0 : 0.6)) continue;
                if (!SitePlanner.farEnough(sites, radius, kind.populated, x, z)) continue;
                SitePlanner.Candidate s = area ? SitePlanner.probeArea(t, x, z, hx, hz, 20, 1e9, false)
                        : SitePlanner.probe(t, kind, radius, x, z, pass == 0 ? 1 : 1.8, false);
                if (s == null) continue;
                double score = s.score() + (near == 0 ? r / 25 : 0); // une capitale reste près de sa vraie place
                if (score >= bestScore) continue;
                best = s;
                bestScore = score;
                if (score < (area ? 5 : 7)) break;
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
        ColonieMod.LOGGER.debug("{} : {} en {} (écart {})", c.name(), name, site.center.toShortString(), (int) bestScore);
    }
}
