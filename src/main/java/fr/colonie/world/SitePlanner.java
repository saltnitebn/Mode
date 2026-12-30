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

    /**
     * Centre de la carte : le point (à moins de 1 024 blocs de {@code origin}) autour duquel il y a le plus de
     * terre, surtout près du centre (là où sera le bourg). Évite une carte noyée dans l'océan.
     */
    public static BlockPos landCenter(ServerLevel level, BlockPos origin, int size) {
        long t0 = System.currentTimeMillis();
        Terrain t = new Terrain(level);
        int sea = t.seaLevel();
        int step = 128, reach = 1024, half = size / 2;
        int n = (reach + half) / step;
        boolean[][] land = new boolean[2 * n + 1][2 * n + 1];
        for (int i = -n; i <= n; i++) {
            for (int j = -n; j <= n; j++) {
                int x = origin.getX() + i * step, z = origin.getZ() + j * step;
                land[i + n][j + n] = t.surface(x, z) > sea + 1;
            }
        }
        BlockPos best = origin;
        double bestScore = -1;
        int hc = half / step, inner = 3;
        for (int ci = -reach / step; ci <= reach / step; ci += 2) {
            for (int cj = -reach / step; cj <= reach / step; cj += 2) {
                int all = 0, allN = 0, in = 0, inN = 0;
                for (int i = ci - hc; i <= ci + hc; i++) {
                    for (int j = cj - hc; j <= cj + hc; j++) {
                        boolean l = land[i + n][j + n];
                        allN++;
                        if (l) all++;
                        if (Math.abs(i - ci) <= inner && Math.abs(j - cj) <= inner) {
                            inN++;
                            if (l) in++;
                        }
                    }
                }
                double score = (double) all / allN + 1.5 * in / inN - Math.hypot(ci, cj) * step / 20000.0;
                if (score > bestScore) {
                    bestScore = score;
                    best = origin.offset(ci * step, 0, cj * step);
                }
            }
        }
        ColonieMod.LOGGER.info("Centre de la carte : {} {} (score {}) en {} ms", best.getX(), best.getZ(),
                String.format("%.2f", bestScore), System.currentTimeMillis() - t0);
        return best;
    }

    /** {@code startTown} : place d'abord le bourg de départ, près de l'origine (là où l'on apparaît). */
    public static List<Site> plan(ServerLevel level, BlockPos origin, int size, long seed, boolean startTown) {
        if (EarthPlanner.isEarth(level)) return EarthPlanner.plan(level, seed);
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
            int bh = SiteKind.BOURG.radius + 4;
            for (int attempt = 0; attempt < 72 && (attempt < 36 || best == null); attempt++) {
                boolean grass = attempt < 36; // d'abord sur l'herbe ; ailleurs seulement si la carte n'a rien d'autre
                int range = 60 + attempt % 36 * 9;
                int x = origin.getX() + (attempt == 0 ? 0 : random.nextInt(2 * range + 1) - range);
                int z = origin.getZ() + (attempt == 0 ? 0 : random.nextInt(2 * range + 1) - range);
                double dist = Math.hypot(x - origin.getX(), z - origin.getZ()) / 40;
                Candidate c = probeArea(terrain, x, z, bh, bh, 40, best == null ? 1e9 : best.score - dist, grass);
                if (c == null) continue;
                double score = c.score + dist;
                if (best == null || score < best.score) best = new Candidate(c.x, c.y, c.z, score, null);
            }
            if (best == null) best = new Candidate(origin.getX(), terrain.surface(origin.getX(), origin.getZ()), origin.getZ(), 0, null);
            String name = name(SiteKind.BOURG, random, names, seed + id);
            names.add(name);
            sites.add(new Site(id++, SiteKind.BOURG, name, new BlockPos(best.x, best.y, best.z), random.nextLong(), null));
            ColonieMod.LOGGER.info("Bourg placé en {} ms", System.currentTimeMillis() - start);
        }
        for (SiteKind kind : ORDER) {
            int count = Math.max(kind == SiteKind.VILLE || kind == SiteKind.VILLAGE ? 1 : 0,
                    (int) Math.round(kind.countFor2048 * scale));
            // les villes sont des constructions faites à la main : une de chaque
            if (kind == SiteKind.VILLE) count = Templates.CITIES.size();
            if (kind == SiteKind.ABBAYE) count = Math.max(count, Templates.CHURCHES.size());
            for (int n = 0; n < count; n++) {
                Templates.Piece piece = Templates.forKind(kind, n);
                int radius = piece != null ? piece.radius() : kind.radius;
                int minDist = piece != null ? piece.minSpawnDistance() : 0;
                Candidate best = null;
                boolean nearSpawn = firstVillage && kind == SiteKind.VILLAGE;
                int range = nearSpawn ? Math.min(half, 300) : half - radius;
                // villes, villages, châteaux et ports sur l'herbe (les églises peuvent aller au désert) ;
                // une troisième passe sans cette règle seulement si la carte n'offre rien d'autre
                for (int pass = 0; pass < 3 && best == null; pass++) {
                    double relax = pass == 0 ? 1.0 : 1.8;
                    boolean grass = pass < 2 && needsGrass(kind);
                    int attempts = piece != null ? 60 : pass == 0 ? (kind == SiteKind.PORT ? 60 : 45) : 45;
                    if (pass >= 1 && nearSpawn) range = half - radius;
                    for (int attempt = 0; attempt < attempts; attempt++) {
                        int x = origin.getX() + random.nextInt(2 * range + 1) - range;
                        int z = origin.getZ() + random.nextInt(2 * range + 1) - range;
                        if (minDist > 0) {
                            double dx = x - origin.getX(), dz = z - origin.getZ();
                            if (dx * dx + dz * dz < (double) minDist * minDist * (pass == 0 ? 1 : 0.6)) continue;
                        }
                        if (!farEnough(sites, radius, kind.populated, x, z)) continue;
                        Candidate c = piece != null
                                ? probeArea(terrain, x, z, piece.width() / 2, piece.length() / 2, 20, best == null ? 1e9 : best.score, grass)
                                : probe(terrain, kind, radius, x, z, relax, grass);
                        if (c == null) continue;
                        if (best == null || c.score < best.score) best = c;
                        if (c.score < (piece != null ? 5 : 7)) break;
                    }
                }
                if (kind == SiteKind.VILLAGE) firstVillage = false;
                ColonieMod.LOGGER.debug("{} n°{} : {} ms", kind, n, System.currentTimeMillis() - start);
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

    /**
     * Emprise rectangulaire (demi-côtés hx, hz, plus une marge) : score = dénivelé + eau + biome (plus petit =
     * meilleur). Refusée si plus d'un cinquième de l'emprise est dans l'eau, ou dès qu'elle devient pire que
     * {@code bound} (le meilleur emplacement déjà trouvé). Une seule sonde du relief par point : c'est le coût.
     */
    @Nullable
    private static Candidate probeArea(Terrain t, int x, int z, int hx, int hz, int margin, double bound, boolean grass) {
        return probeArea(t, x, z, hx, hz, margin, bound, grass, true);
    }

    /** {@code mild} : préférer un climat tempéré (sauf dans « La Terre », où chaque pays a le sien). */
    @Nullable
    static Candidate probeArea(Terrain t, int x, int z, int hx, int hz, int margin, double bound, boolean grass, boolean mild) {
        if (grass && !grassy(t, x, z, hx, hz, false)) return null;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, wet = 0, n = 0;
        int step = Math.max(16, (hx + hz + 2 * margin) / 8);
        int sea = t.seaLevel();
        var center = t.biome(x, 64, z);
        double penalty = 0;
        // un bourg ou une ville médiévale : climat tempéré de préférence (ni désert, ni neige, ni jungle)
        if (!mild) penalty = 0;
        else if (center.value().getBaseTemperature() >= 1.5f || center.value().getBaseTemperature() < 0.15f
                || center.is(net.minecraft.tags.BiomeTags.IS_BADLANDS) || center.is(net.minecraft.tags.BiomeTags.IS_JUNGLE)) penalty = 30;
        else if (center.is(net.minecraft.tags.BiomeTags.IS_BEACH) || center.is(net.minecraft.tags.BiomeTags.IS_MOUNTAIN)) penalty = 10;
        for (int dx = -hx - margin; dx <= hx + margin; dx += step) {
            for (int dz = -hz - margin; dz <= hz + margin; dz += step) {
                n++;
                int h = t.surface(x + dx, z + dz);
                if (h <= sea && Terrain.isWetBiome(t.biome(x + dx, 64, z + dz)) || h < sea) {
                    wet++;
                    if (wet * 5 > n + 6) return null;
                    continue;
                }
                min = Math.min(min, h);
                max = Math.max(max, h);
                if (max - min + penalty > bound) return null;
            }
        }
        if (min == Integer.MAX_VALUE || wet * 5 > n) return null;
        double score = (max - min) + 60.0 * wet / n + penalty;
        return new Candidate(x, t.surface(x, z), z, score, null);
    }

    static boolean farEnough(List<Site> sites, int radius, boolean populated, int x, int z) {
        for (Site s : sites) {
            double min = s.radius() + radius + (populated && s.kind.populated ? 90 : 40);
            double dx = s.center.getX() - x, dz = s.center.getZ() - z;
            if (dx * dx + dz * dz < min * min) return false;
        }
        return true;
    }

    record Candidate(int x, int y, int z, double score, @Nullable Direction sea) {}

    /** Évalue un emplacement : null s'il est impossible, sinon un score (plus petit = meilleur). */
    @Nullable
    private static Candidate probe(Terrain t, SiteKind kind, int x, int z, double relax) {
        return probe(t, kind, kind.radius, x, z, relax, needsGrass(kind));
    }

    /** Les lieux habités par des gens de la campagne et des villes : sur l'herbe. Églises, mines, ruines : partout. */
    private static boolean needsGrass(SiteKind kind) {
        return kind == SiteKind.BOURG || kind == SiteKind.VILLE || kind == SiteKind.VILLAGE
                || kind == SiteKind.CHATEAU || kind == SiteKind.PORT;
    }

    /** Ni désert, ni sable, ni neige, ni champignons sur l'emprise (centre, coins et milieux des côtés). */
    private static boolean grassy(Terrain t, int x, int z, int hx, int hz, boolean beachOk) {
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                var b = t.biome(x + i * hx, 64, z + j * hz);
                if (b.is(net.minecraftforge.common.Tags.Biomes.IS_DESERT) || b.is(net.minecraftforge.common.Tags.Biomes.IS_SANDY)
                        || b.is(net.minecraft.tags.BiomeTags.IS_BADLANDS) || b.is(net.minecraftforge.common.Tags.Biomes.IS_SNOWY)
                        || b.is(net.minecraftforge.common.Tags.Biomes.IS_ICY) || b.is(net.minecraftforge.common.Tags.Biomes.IS_MUSHROOM)
                        || !beachOk && b.is(net.minecraft.tags.BiomeTags.IS_BEACH)) return false;
            }
        }
        return true;
    }

    @Nullable
    static Candidate probe(Terrain t, SiteKind kind, int radius, int x, int z, double relax, boolean grass) {
        int r = (int) (radius * 0.65);
        if (grass && !grassy(t, x, z, r, r, kind == SiteKind.PORT)) return null;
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
