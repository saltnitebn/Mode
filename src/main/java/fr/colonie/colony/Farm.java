package fr.colonie.colony;

import fr.colonie.build.Blueprint;
import fr.colonie.npc.NpcRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Une ferme hors de la ville : un terrain (celui du plan {@link fr.colonie.build.FarmHouse}), sa chaumière, et un champ
 * de quatre parcelles, chacune avec sa culture. Elle fait partie de la ville ({@link ColonyData#inColony}) même
 * si elle est loin de ses murs. Dans les bourgs et les villes, le terrain s'achète au maire (voir {@link Farms}).
 */
public final class Farm {
    /** Emprise du plan, façade (z = 0) tournée vers la ville ; l'allée du champ et la rigole. */
    public static final int W = 15, D = 20, PATH_X = 7;
    private static final int FIELD_Z = 10, DITCH_Z = 14;

    /** Ce qu'on cultive : la plante et ce qu'il faut semer. */
    private static final Block[] CROPS = {Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS};
    private static final Item[] SEEDS = {Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.BEETROOT_SEEDS};

    public final BlockPos origin;
    public final Rotation rotation;
    /** Culture de chaque parcelle (indices dans {@link #CROPS}). */
    private final int[] plots;
    /** Le fermier à qui elle est, ou null (à vendre). */
    @Nullable
    public UUID owner;
    /** Commande de la Guilde qui la bâtit, ou 0 si elle est debout. */
    public int order;
    /** Prix payé au maire pour le terrain (rendu si le chantier est annulé). */
    public long paid;
    private List<BlockPos> cells;

    public Farm(BlockPos origin, Rotation rotation, int[] plots) {
        this.origin = origin.immutable();
        this.rotation = rotation;
        this.plots = plots;
    }

    /** Deux parcelles de blé (le pain de la ville) et deux légumes différents, dans le désordre. */
    public static int[] mix(RandomSource random) {
        int out = 1 + random.nextInt(3); // le légume qu'il ne cultive pas
        int[] p = new int[4];
        int n = 2;
        for (int k = 1; k <= 3; k++) if (k != out) p[n++] = k;
        for (int i = 3; i > 0; i--) {
            int j = random.nextInt(i + 1), t = p[i];
            p[i] = p[j];
            p[j] = t;
        }
        return p;
    }

    public static List<Block> crops(int[] plots) {
        List<Block> out = new ArrayList<>();
        for (int i : plots) out.add(CROPS[i]);
        return out;
    }

    /** La parcelle d'une case du plan (0 à 3). */
    public static int plot(int x, int z) {
        return (x < PATH_X ? 0 : 1) + (z < DITCH_Z ? 0 : 2);
    }

    public BlockPos world(int x, int y, int z) {
        return origin.offset(Blueprint.rotate(new BlockPos(x, y, z), rotation));
    }

    private BlockPos local(BlockPos p) {
        Rotation back = switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
        return Blueprint.rotate(p.subtract(origin), back);
    }

    /** Cet endroit est-il sur le terrain (à {@code margin} blocs près) ? */
    public boolean contains(BlockPos p, int margin) {
        BlockPos l = local(p);
        return l.getX() >= -margin && l.getX() < W + margin && l.getZ() >= -margin && l.getZ() < D + margin && Math.abs(l.getY()) < 24;
    }

    /** Au milieu du champ, sur la passerelle : son poste. */
    public BlockPos post() {
        return world(PATH_X, 1, DITCH_Z);
    }

    /** Les cases à cultiver (là où pousse la plante, au-dessus de la terre labourée). */
    public List<BlockPos> cells() {
        if (cells == null) {
            List<BlockPos> out = new ArrayList<>();
            for (int z = FIELD_Z; z < D - 1; z++) {
                if (z == DITCH_Z) continue;
                for (int x = 1; x < W - 1; x++) if (x != PATH_X) out.add(world(x, 1, z));
            }
            cells = List.copyOf(out);
        }
        return cells;
    }

    /** Ce qu'on sème à cet endroit du champ. */
    public Item seed(BlockPos cell) {
        BlockPos l = local(cell);
        return SEEDS[plots[plot(l.getX(), l.getZ())]];
    }

    /** Les semences dont cette ferme a besoin. */
    public List<Item> seeds() {
        List<Item> out = new ArrayList<>();
        for (int i : plots) if (!out.contains(SEEDS[i])) out.add(SEEDS[i]);
        return out;
    }

    /** Emprise au sol (x0, z0, x1, z1). */
    public int[] footprint(int margin) {
        BlockPos a = world(0, 0, 0), b = world(W - 1, 0, D - 1);
        return new int[]{Math.min(a.getX(), b.getX()) - margin, Math.min(a.getZ(), b.getZ()) - margin,
                Math.max(a.getX(), b.getX()) + margin, Math.max(a.getZ(), b.getZ()) + margin};
    }

    /** La ferme debout où vit ou travaille cet habitant, ou null. */
    @Nullable
    public static Farm of(@Nullable NpcRecord r) {
        if (r == null || r.hall() == null) return null;
        for (Farm f : ColonyData.farms(r.hall())) {
            if (f.order != 0) continue;
            if (r.id().equals(f.owner) || r.house() != null && f.contains(r.house(), 0) || r.hut() != null && f.contains(r.hut(), 0)) return f;
        }
        return null;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putLong("origin", origin.asLong());
        t.putString("rot", rotation.name());
        t.putIntArray("plots", plots);
        if (owner != null) t.putUUID("owner", owner);
        t.putInt("order", order);
        t.putLong("paid", paid);
        return t;
    }

    static Farm load(CompoundTag t) {
        int[] plots = t.getIntArray("plots");
        Farm f = new Farm(BlockPos.of(t.getLong("origin")), Rotation.valueOf(t.getString("rot")), plots.length == 4 ? plots : new int[]{0, 1, 2, 0});
        if (t.hasUUID("owner")) f.owner = t.getUUID("owner");
        f.order = t.getInt("order");
        f.paid = t.getLong("paid");
        return f;
    }
}
