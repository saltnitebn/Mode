package fr.colonie.world;

import fr.colonie.ColonieMod;
import fr.colonie.colony.TownNames;
import fr.colonie.dungeon.DungeonDef;
import fr.colonie.dungeon.DungeonLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Répartit les lieux sur la carte : villes, châteaux, villages, abbayes, ports, mines, ruines, donjons.
 * Le relief est sondé sans générer les chunks ; les lieux habités évitent l'eau et les pentes fortes.
 */
public final class SitePlanner {
    private SitePlanner() {}

    private static final SiteKind[] ORDER = {
            SiteKind.VILLE, SiteKind.CHATEAU, SiteKind.ABBAYE, SiteKind.PORT, SiteKind.MINE,
            SiteKind.VILLAGE, SiteKind.RUINE, SiteKind.DONJON
    };

    public static List<Site> plan(ServerLevel level, BlockPos origin, int size, long seed) {
        return plan(level, origin, size, seed, false);
    }

    /** {@code startTown} : place d'abord le bourg de départ, près de l'origine (là où l'on apparaît). */
    public static List<Site> plan(ServerLevel level, BlockPos origin, int size, long seed, boolean startTown) {
        long start = System.currentTimeMillis();
        Random random = new Random(seed ^ 0x5EED_C010L);
        Terrain terrain = new Terrain(level);
        int half = size / 2 - 40;
        double scale = Math.pow(size / 2048.0, 2);
        List<Site> sites = new ArrayList<>();
        Set<String> names = new HashSet<>();
        int id = 1;
        boolean firstVillage = !startTown;
        if (startTown) {
            Candidate best = null;
            for (int pass = 0; pass < 3 && best == null; pass++) {
                double relax = 1.0 + pass * 0.8;
                int range = 60 + pass * 80;
                for (int attempt = 0; attempt < 50; attempt++) {
                    int x = origin.getX() + (attempt == 0 ? 0 : random.nextInt(2 * range + 1) - range);
                    int z = origin.getZ() + (attempt == 0 ? 0 : random.nextInt(2 * range + 1) - range);
                    Candidate c = probe(terrain, SiteKind.BOURG, x, z, relax);
                    if (c == null) continue;
                    double score = c.score + Math.sqrt((double) (x - origin.getX()) * (x - origin.getX()) + (double) (z - origin.getZ()) * (z - origin.getZ())) / 20;
                    if (best == null || score < best.score) best = new Candidate(c.x, c.y, c.z, score, null);
                }
            }
            if (best == null) best = new Candidate(origin.getX(), terrain.surface(origin.getX(), origin.getZ()), origin.getZ(), 0, null);
            String name = name(SiteKind.BOURG, random, names, seed + id);
            names.add(name);
            sites.add(new Site(id++, SiteKind.BOURG, name, new BlockPos(best.x, best.y, best.z), random.nextLong(), null));
        }
        for (SiteKind kind : ORDER) {
            int count = Math.max(kind == SiteKind.VILLE || kind == SiteKind.VILLAGE ? 1 : 0,
                    (int) Math.round(kind.countFor2048 * scale));
            // les villes sont des constructions faites à la main : une de chaque
            if (kind == SiteKind.VILLE) count = Templates.CITIES.size();
            for (int n = 0; n < count; n++) {
                Templates.Piece piece = kind == SiteKind.VILLE ? Templates.CITIES.get(n) : null;
                int radius = piece != null ? piece.radius() : kind.radius;
                int minDist = piece != null ? piece.minSpawnDistance() : 0;
                Candidate best = null;
                boolean nearSpawn = firstVillage && kind == SiteKind.VILLAGE;
                int range = nearSpawn ? Math.min(half, 300) : half - radius;
                for (int pass = 0; pass < 2 && best == null; pass++) {
                    double relax = pass == 0 ? 1.0 : 1.8;
                    int attempts = pass == 0 ? (kind == SiteKind.PORT ? 60 : 45) : 45;
                    if (pass == 1 && nearSpawn) range = half - radius;
                    for (int attempt = 0; attempt < attempts; attempt++) {
                        int x = origin.getX() + random.nextInt(2 * range + 1) - range;
                        int z = origin.getZ() + random.nextInt(2 * range + 1) - range;
                        if (minDist > 0) {
                            double dx = x - origin.getX(), dz = z - origin.getZ();
                            if (dx * dx + dz * dz < (double) minDist * minDist * (pass == 0 ? 1 : 0.6)) continue;
                        }
                        if (!farEnough(sites, radius, kind.populated, x, z)) continue;
                        Candidate c = probe(terrain, kind, radius, x, z, relax);
                        if (c == null) continue;
                        if (best == null || c.score < best.score) best = c;
                        if (c.score < 7) break;
                    }
                }
                if (kind == SiteKind.VILLAGE) firstVillage = false;
                if (best == null) continue;
                String name = name(kind, random, names, seed + id);
                names.add(name);
                Site s = new Site(id++, kind, name, new BlockPos(best.x, best.y, best.z), random.nextLong(), best.sea);
                if (piece != null) s.template = piece.id();
                sites.add(s);
            }
        }
        // les châteaux tiennent les villages, ports et mines alentour (quelques villages restent libres)
        for (Site s : sites) {
            if (s.kind != SiteKind.VILLAGE && s.kind != SiteKind.PORT && s.kind != SiteKind.MINE) continue;
            if (random.nextInt(4) == 0) continue;
            Site lord = null;
            double bestD = 650 * 650;
            for (Site c : sites) {
                if (c.kind != SiteKind.CHATEAU) continue;
                double d = c.center.distSqr(s.center);
                if (d < bestD) {
                    bestD = d;
                    lord = c;
                }
            }
            if (lord != null) s.suzerain = lord.id;
        }
        ColonieMod.LOGGER.info("Plan du monde : {} lieux en {} ms", sites.size(), System.currentTimeMillis() - start);
        return sites;
    }

    private static boolean farEnough(List<Site> sites, int radius, boolean populated, int x, int z) {
        for (Site s : sites) {
            double min = s.radius() + radius + (populated && s.kind.populated ? 90 : 40);
            double dx = s.center.getX() - x, dz = s.center.getZ() - z;
            if (dx * dx + dz * dz < min * min) return false;
        }
        return true;
    }

    private record Candidate(int x, int y, int z, double score, @Nullable Direction sea) {}

    /** Évalue un emplacement : null s'il est impossible, sinon un score (plus petit = meilleur). */
    @Nullable
    private static Candidate probe(Terrain t, SiteKind kind, int x, int z, double relax) {
        return probe(t, kind, kind.radius, x, z, relax);
    }

    @Nullable
    private static Candidate probe(Terrain t, SiteKind kind, int radius, int x, int z, double relax) {
        int r = (int) (radius * 0.65);
        boolean strict = kind != SiteKind.RUINE && kind != SiteKind.DONJON;
        // 1) biomes (peu coûteux) : pas d'océan ni de rivière sur la zone
        if (Terrain.isWetBiome(t.biome(x, 64, z))) return null;
        if (strict) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (Terrain.isWetBiome(t.biome(x + d.getStepX() * r, 64, z + d.getStepZ() * r))) return null;
                Direction e = d.getClockWise();
                int dx = (d.getStepX() + e.getStepX()) * r * 7 / 10, dz = (d.getStepZ() + e.getStepZ()) * r * 7 / 10;
                if (Terrain.isWetBiome(t.biome(x + dx, 64, z + dz))) return null;
                if (kind != SiteKind.PORT && Terrain.isWetBiome(t.biome(x + d.getStepX() * r / 2, 64, z + d.getStepZ() * r / 2))) return null;
            }
            if (kind != SiteKind.PORT) {
                int r3 = Math.max(6, r / 3);
                for (Direction d : Direction.Plane.HORIZONTAL) if (t.water(x + d.getStepX() * r3, z + d.getStepZ() * r3)) return null;
            }
        }
        // 2) relief : centre et quatre points
        int[] hs = new int[5];
        hs[0] = t.surface(x, z);
        int i = 1;
        for (Direction d : Direction.Plane.HORIZONTAL) hs[i++] = t.surface(x + d.getStepX() * r, z + d.getStepZ() * r);
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int h : hs) {
            min = Math.min(min, h);
            max = Math.max(max, h);
        }
        int limit = switch (kind) {
            case VILLE, BOURG -> 12;
            case VILLAGE, ABBAYE, PORT -> 14;
            case CHATEAU -> 20;
            default -> 40;
        };
        if (max - min > limit * relax) return null;
        if (t.water(x, z)) return null;
        double score = max - min;
        Direction sea = null;
        switch (kind) {
            case MINE -> score -= Math.min(20, (hs[0] - 70) / 2.0); // les mines préfèrent les hauteurs
            case PORT -> {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int px = x + d.getStepX() * (kind.radius + 22), pz = z + d.getStepZ() * (kind.radius + 22);
                    if (Terrain.isWetBiome(t.biome(px, 62, pz)) || t.water(px, pz)) {
                        sea = d;
                        break;
                    }
                }
                if (sea == null) return null;
            }
            case RUINE, DONJON -> score = score / 4;
            default -> {
            }
        }
        return new Candidate(x, hs[0], z, score, sea);
    }

    private static String name(SiteKind kind, Random random, Set<String> taken, long seed) {
        Random r = random;
        return switch (kind) {
            case RUINE -> "Ruines " + TownNames.de(base(r, taken));
            case DONJON -> {
                List<DungeonDef> defs = new ArrayList<>(DungeonLoader.all());
                yield defs.isEmpty() ? "Donjon" : defs.get(r.nextInt(defs.size())).name();
            }
            case MINE -> "Mine " + TownNames.de(base(r, taken));
            case PORT -> "Port-" + base(r, taken);
            default -> base(r, taken, kind.naming);
        };
    }

    /** Un nom de base jamais utilisé, retenu pour que « Malgarde » et « Port-Malgarde » ne coexistent pas. */
    private static String base(Random r, Set<String> taken) {
        return base(r, taken, TownNames.Kind.VILLAGE);
    }

    private static String base(Random r, Set<String> taken, TownNames.Kind kind) {
        String n = TownNames.generate(r, taken, kind);
        taken.add(n);
        taken.add(TownNames.stripCastle(n));
        return n;
    }
}
