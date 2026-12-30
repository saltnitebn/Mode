package fr.colonie.world;

import fr.colonie.build.Schematic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Les poteaux indicateurs : sur la place de chaque lieu, à la sortie, aux embranchements et le long des routes. Chaque
 * face donne, d'une flèche, la direction de la capitale, des autres villes et des lieux voisins, avec la distance.
 * Le poteau est un plan de l'outil de construction ({@code tools/plans/pancarte.yaml}) ; seul le texte est écrit ici.
 */
final class SignPosts {
    private SignPosts() {}

    private static final String FILE = "pancarte.schem";
    /** Lieux annoncés par un poteau : deux panneaux de deux lieux par face. */
    private static final int LINES = 4;
    private static final int EVERY = 250;
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    // ---------------------------------------------------------------- où

    /** Poteaux d'une route qu'on vient de poser, entre deux points de son axe. */
    static void alongRoad(ServerLevel level, RoadJob road, int first, int last) {
        WorldPlan plan = WorldPlan.get(level);
        int n = road.length();
        int fork = fork(plan, road);
        if (fork >= first && fork <= last) tryBeside(level, plan, road, fork, first, last, 24);
        for (int s : new int[]{16, n - 17}) if (s >= first && s <= last && s > 0) tryBeside(level, plan, road, s, first, last, 40);
        for (int s = EVERY; s < n - EVERY / 2; s += EVERY) if (s >= first && s <= last) tryBeside(level, plan, road, s, first, last, EVERY / 2);
    }

    /** Le point où une route quitte celle qu'elle suivait en partant (ou celle qu'elle rejoint), ou -1. */
    private static int fork(WorldPlan plan, RoadJob road) {
        boolean along = false;
        for (int s = 0; s < road.length(); s += 3) {
            BlockPos at = road.axisAt(s);
            double d = Double.MAX_VALUE;
            for (String id : plan.roadPathIds()) {
                if (id.equals(road.id)) continue;
                List<BlockPos> p = plan.roadPath(id);
                for (int i = 1; i < p.size(); i++) d = Math.min(d, segment(at, p.get(i - 1), p.get(i)));
            }
            if (d <= 5) along = true;
            else if (along && d >= 9 && s > 30) return s;
        }
        return -1;
    }

    private static double segment(BlockPos p, BlockPos a, BlockPos b) {
        double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), l2 = dx * dx + dz * dz;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((p.getX() - a.getX()) * dx + (p.getZ() - a.getZ()) * dz) / l2));
        return Math.hypot(p.getX() - a.getX() - t * dx, p.getZ() - a.getZ() - t * dz);
    }

    /** Au bord de la route, au plus près du point voulu ; pas de second poteau à moins de {@code gap} blocs. */
    private static void tryBeside(ServerLevel level, WorldPlan plan, RoadJob road, int station, int first, int last, int gap) {
        if (postNear(level, plan, road.axisAt(station), gap)) return;
        for (int o = 0; o <= 24; o++) {
            for (int s : new int[]{station + o, station - o}) {
                if (s < Math.max(first, 3) || s > Math.min(last, road.length() - 4)) continue;
                Integer deck = road.deckAt(s);
                if (deck == null) continue;
                for (double side : new double[]{3.4, -3.4}) {
                    BlockPos at = road.beside(s, side);
                    int y = RoadJob.surface(level, at.getX(), at.getZ());
                    if (Math.abs(y - deck) > 1 || !roomy(level, at.atY(y), false)) continue;
                    place(level, plan, at.atY(y), RoadNetwork.fromRoad(plan, at));
                    return;
                }
            }
        }
    }

    /** Un poteau encore debout tout près ; ceux qu'on a détruits sont oubliés. */
    private static boolean postNear(ServerLevel level, WorldPlan plan, BlockPos at, int gap) {
        for (BlockPos p : new ArrayList<>(plan.signPosts())) {
            if (Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) > gap) continue;
            if (!level.hasChunk(p.getX() >> 4, p.getZ() >> 4) || level.getBlockState(p.above()).is(Blocks.STRIPPED_SPRUCE_LOG)) return true;
            plan.signPosts().remove(p);
            plan.markDirty();
        }
        return false;
    }

    /** Le poteau de la place d'un lieu, à un endroit dégagé près de {@code near}. Vrai s'il est posé (ou impossible). */
    static boolean onPlaza(ServerLevel level, WorldPlan plan, Site site, BlockPos near) {
        List<RoadNetwork.Way> ways = RoadNetwork.fromSite(plan, site);
        if (ways.isEmpty()) return true;
        for (int r = 2; r <= 24; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = near.getX() + dx, z = near.getZ() + dz;
                    BlockPos at = new BlockPos(x, RoadJob.surface(level, x, z), z);
                    if (Math.abs(at.getY() - near.getY()) > 3 || !roomy(level, at, true)) continue;
                    place(level, plan, at, ways);
                    return true;
                }
            }
        }
        return true;
    }

    /** Sol ferme et rien autour : on lit les quatre faces, et on ne bouche ni porte ni passage. */
    private static boolean roomy(ServerLevel level, BlockPos ground, boolean street) {
        int m = street ? 2 : 1;
        for (int dx = -m; dx <= m; dx++) {
            for (int dz = -m; dz <= m; dz++) {
                BlockPos g = ground.offset(dx, 0, dz);
                BlockState under = level.getBlockState(g);
                if (dx == 0 && dz == 0 && !under.isFaceSturdy(level, g, Direction.UP)) return false;
                if (street && (!under.isSolid() || level.getBlockEntity(g) != null)) return false;
                for (int y = dx == 0 && dz == 0 || street ? 1 : 2; y <= 4; y++) {
                    BlockState s = level.getBlockState(g.above(y));
                    if (!s.isAir() && (!s.canBeReplaced() || !s.getFluidState().isEmpty())) return false;
                }
            }
        }
        return !street || level.canSeeSky(ground.above());
    }

    // ---------------------------------------------------------------- poteau et texte

    /** Les villes et le bourg d'abord (la capitale en est), puis les lieux les plus proches ; affichés par distance. */
    private static List<RoadNetwork.Way> choose(List<RoadNetwork.Way> ways) {
        List<RoadNetwork.Way> out = new ArrayList<>();
        for (RoadNetwork.Way w : ways) if (out.size() < LINES && main(w.to())) out.add(w);
        for (RoadNetwork.Way w : ways) if (out.size() < LINES && !main(w.to())) out.add(w);
        out.sort(Comparator.comparingDouble(RoadNetwork.Way::distance));
        return out;
    }

    private static boolean main(Site s) {
        return s.kind == SiteKind.VILLE || s.kind == SiteKind.BOURG;
    }

    private static void place(ServerLevel level, WorldPlan plan, BlockPos ground, List<RoadNetwork.Way> all) {
        List<RoadNetwork.Way> ways = choose(all);
        Schematic post = Schematic.get(FILE, level.holderLookup(Registries.BLOCK));
        if (post == null || ways.isEmpty()) return;
        for (int y = 1; y < post.h; y++) {
            for (int z = 0; z < post.l; z++) {
                for (int x = 0; x < post.w; x++) {
                    BlockState s = post.get(x, y, z);
                    BlockPos p = ground.offset(x - 1, y, z - 1);
                    if (s.isAir() || s.is(Blocks.STRUCTURE_VOID)) {
                        if (!level.getBlockState(p).isAir() && level.getBlockState(p).canBeReplaced()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                        continue;
                    }
                    level.setBlock(p, s, 3);
                }
            }
        }
        for (Direction face : Direction.Plane.HORIZONTAL) {
            for (int row = 0; row < 2; row++) {
                BlockPos p = ground.above(3 - row).relative(face);
                if (!(level.getBlockState(p).getBlock() instanceof WallSignBlock)) continue;
                if (row * 2 >= ways.size()) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                    continue;
                }
                if (!(level.getBlockEntity(p) instanceof SignBlockEntity be)) continue;
                SignText text = new SignText();
                for (int k = 0; k < 2 && row * 2 + k < ways.size(); k++) {
                    RoadNetwork.Way w = ways.get(row * 2 + k);
                    text = text.setMessage(k * 2, Component.literal(arrow(face.getOpposite(), w.dirX(), w.dirZ()) + " " + shorten(w.to().name)))
                            .setMessage(k * 2 + 1, Component.translatable(capital(w.to()) ? "sign.colonie.capital" : "sign.colonie.distance",
                                    Math.max(10, Math.round(w.distance() / 10) * 10)));
                }
                be.setText(text, true);
                be.setWaxed(true);
                be.setChanged();
                level.sendBlockUpdated(p, be.getBlockState(), be.getBlockState(), 3);
            }
        }
        plan.signPosts().add(ground.immutable());
        plan.markDirty();
    }

    /** La ville du roi. */
    private static boolean capital(Site s) {
        return s.template != null && Templates.cityRank(s.template) == 0;
    }

    /** Un panneau tient une quinzaine de lettres : « Clairferté-des-Monts » devient « Clairferté ». */
    private static String shorten(String name) {
        String n = name.replace("Château ", "Chât. ");
        if (n.length() > 14) n = n.replaceFirst("-(des?|du|la|le|les|en|sur|sous|aux?)-.*$", "");
        if (n.length() > 14) n = n.replaceFirst("^(Chât\\.|Mine) (de |d'|du |des )", "$1 ");
        return n.length() <= 16 ? n : n.substring(0, 15) + "…";
    }

    /** La flèche, pour quelqu'un qui regarde vers {@code look}. */
    static String arrow(Direction look, double dx, double dz) {
        double ahead = look.getStepX() * dx + look.getStepZ() * dz;
        Direction r = look.getClockWise();
        double right = r.getStepX() * dx + r.getStepZ() * dz;
        return ARROWS[Math.floorMod((int) Math.round(Math.atan2(right, ahead) / (Math.PI / 4)), 8)];
    }
}
