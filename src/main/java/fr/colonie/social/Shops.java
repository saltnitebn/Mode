package fr.colonie.social;

import fr.colonie.ai.WorkSite;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.TownLife;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TradeCounterBlock;
import fr.colonie.colony.block.WorkTableBlockEntity;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import javax.annotation.Nullable;

/**
 * Les vraies échoppes. Il n'y en a qu'un modèle (voir {@code Buildings.counter}) : un comptoir fait d'un coffre (ou de
 * la table de métier d'un artisan) entre deux tonneaux, la balance du marchand sur l'un d'eux, et devant, un auvent
 * rouge et blanc de cinq blocs. Sans ce comptoir, ou à deux pas d'une autre échoppe, on ne tient pas échoppe : un
 * coffre posé quelque part n'est qu'un rangement (voir {@link #check}).
 * <p>
 * Un marchand qui obtient une échoppe y déménage son ancien stock, objet par objet : rien n'est créé, rien n'est perdu.
 */
public final class Shops {
    private Shops() {}

    /** Distance au bloc de métier en deçà de laquelle un coffre est celui du comptoir. */
    private static final int COUNTER = 3;
    /** Distance minimale entre les comptoirs de deux échoppes. */
    public static final int SPACING = 7;
    /** Hauteurs de l'auvent au-dessus du comptoir (3 dans les plans du mod). */
    private static final int AWNING_MIN = 2, AWNING_MAX = 4;

    // ================================================================ le modèle

    /** Ce qui manque à ce coffre (ou cette table de métier) pour être le comptoir d'une vraie échoppe ; null : rien. */
    @Nullable
    public static Component check(ServerLevel sl, BlockPos stall) {
        BlockState st = sl.getBlockState(stall);
        boolean chest = st.is(Blocks.CHEST);
        if (!chest && !(st.getBlock() instanceof HutBlock)) return missing("chest");
        if (chest && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE) return missing("single");
        Direction front = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Direction side = front.getClockWise();
        if (!sl.getBlockState(stall.relative(side)).is(Blocks.BARREL)
                || !sl.getBlockState(stall.relative(side, -1)).is(Blocks.BARREL)) return missing("barrels");
        if (scale(sl, stall) == null) return missing("scale");
        if (awning(sl, stall, front, true) == 0) return missing("awning");
        if (blocked(sl, stall.relative(front))) return missing("front");
        if (blocked(sl, stall.relative(front, -1))) return missing("behind");
        return null;
    }

    private static Component missing(String what) {
        return Component.translatable("msg.colonie.shop.missing." + what);
    }

    /** La balance posée sur l'un des deux tonneaux du comptoir, ou null. */
    @Nullable
    public static BlockPos scale(ServerLevel sl, BlockPos stall) {
        BlockState st = sl.getBlockState(stall);
        if (!st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return null;
        Direction side = st.getValue(BlockStateProperties.HORIZONTAL_FACING).getClockWise();
        for (int i = -1; i <= 1; i += 2) {
            BlockPos at = stall.relative(side, i).above();
            if (sl.getBlockState(at).getBlock() instanceof TradeCounterBlock) return at;
        }
        return null;
    }

    /** Le coffre (ou la table de métier) du comptoir où est posée cette balance, ou null. */
    @Nullable
    public static BlockPos stallOf(ServerLevel sl, BlockPos scale) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos at = scale.below().relative(d);
            if (TownLife.isStall(sl, at) && scale.equals(scale(sl, at))) return at;
        }
        return null;
    }

    /** La hauteur de l'auvent au-dessus du comptoir (0 : pas d'auvent). {@code strict} : rouge et blanc, sinon toute laine. */
    private static int awning(ServerLevel sl, BlockPos stall, Direction front, boolean strict) {
        for (int h = AWNING_MIN; h <= AWNING_MAX; h++) {
            boolean ok = true;
            for (int i = -2; i <= 2 && ok; i++) {
                BlockState s = sl.getBlockState(stall.relative(front).relative(front.getClockWise(), i).above(h));
                ok = strict ? s.is((i & 1) == 0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL) : s.is(BlockTags.WOOL);
            }
            if (ok) return h;
        }
        return 0;
    }

    /** Pas la place de s'y tenir debout (client devant, marchand derrière). */
    private static boolean blocked(ServerLevel sl, BlockPos p) {
        return !sl.getBlockState(p).getCollisionShape(sl, p).isEmpty()
                || !sl.getBlockState(p.above()).getCollisionShape(sl, p.above()).isEmpty();
    }

    /** Une autre échoppe ouverte est-elle à deux pas ? */
    private static boolean crowded(ServerLevel sl, NpcRecord self, BlockPos stall) {
        for (NpcRecord o : NpcRegistry.get(sl.getServer()).all()) {
            if (o != self && o.status() == NpcRecord.Status.VIVANT && o.shopOpen() && o.chest() != null
                    && o.chest().distSqr(stall) < SPACING * SPACING) return true;
        }
        return false;
    }

    // ================================================================ ouvrir, fermer

    /**
     * Celui qui tient échoppe : son comptoir est-il encore en règle ? Appelé régulièrement ; ouvre ou ferme l'échoppe
     * (panneau et étalage suivent, voir {@link TownLife#stallSign}).
     */
    public static void tend(ColonistEntity npc, ServerLevel sl, boolean npcTown) {
        moveIn(npc, sl, npcTown);
        refresh(sl, npc.record(), npcTown);
    }

    /** Remet à jour l'état « échoppe ouverte » de cet habitant (sans effet si son coffre est loin des joueurs). */
    public static void refresh(ServerLevel sl, NpcRecord r, boolean npcTown) {
        BlockPos stall = r.chest();
        if (stall != null && !sl.isLoaded(stall)) return;
        if (r.hut() == null || !Trades.shopkeeper(r.job()) || !atCounter(r.hut(), stall)) {
            r.setShopOpen(false);
            return;
        }
        if (npcTown && check(sl, stall) != null) refit(sl, stall);
        r.setShopOpen(check(sl, stall) == null && !crowded(sl, r, stall));
    }

    /**
     * Une échoppe bâtie par la ville avant ce modèle (auvent d'une autre couleur, pas de balance) : elle est remise en
     * état sur place. Il faut que tout le reste y soit déjà.
     */
    private static void refit(ServerLevel sl, BlockPos stall) {
        BlockState st = sl.getBlockState(stall);
        if (!st.is(Blocks.CHEST)) return;
        Direction front = st.getValue(BlockStateProperties.HORIZONTAL_FACING), side = front.getClockWise();
        if (!sl.getBlockState(stall.relative(side)).is(Blocks.BARREL)
                || !sl.getBlockState(stall.relative(side, -1)).is(Blocks.BARREL)) return;
        int h = awning(sl, stall, front, false);
        if (h == 0) return;
        for (int i = -2; i <= 2; i++) {
            Block wool = (i & 1) == 0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL;
            BlockPos at = stall.relative(front).relative(side, i).above(h);
            if (!sl.getBlockState(at).is(wool)) sl.setBlock(at, wool.defaultBlockState(), 3);
        }
        if (scale(sl, stall) != null) return;
        for (int i = 1; i >= -1; i -= 2) {
            BlockPos at = stall.relative(side, i).above();
            if (!sl.getBlockState(at).isAir()) continue;
            sl.setBlock(at, Reg.TRADE_COUNTER.get().defaultBlockState().setValue(TradeCounterBlock.FACING, front), 3);
            return;
        }
    }

    /** Pour le joueur, au clic sur sa hutte de marchand : ce qui empêche l'échoppe d'ouvrir ; null : elle est ouverte. */
    @Nullable
    public static Component problem(ServerLevel sl, BlockPos hut, NpcRecord r) {
        if (r.shopOpen()) return null;
        BlockPos stall = r.chest();
        if (!atCounter(hut, stall)) {
            // pas encore à lui : ce qui manque au coffre le plus proche
            BlockPos near = null;
            for (BlockPos q : around(hut)) {
                if (sl.getBlockState(q).is(Blocks.CHEST) && (near == null || q.distSqr(hut) < near.distSqr(hut))) near = q.immutable();
            }
            if (near == null) return missing("chest");
            Component why = check(sl, near);
            return why != null ? why : !offered(sl, near) ? missing("empty") : missing("wait");
        }
        Component why = check(sl, stall);
        return why != null ? why : crowded(sl, r, stall) ? Component.translatable("msg.colonie.shop.missing.crowded", SPACING) : missing("wait");
    }

    // ================================================================ s'installer au comptoir

    private static Iterable<BlockPos> around(BlockPos hut) {
        return BlockPos.betweenClosed(hut.offset(-COUNTER, -1, -COUNTER), hut.offset(COUNTER, 1, COUNTER));
    }

    /**
     * Le marchand qui a une échoppe (bloc de métier) prend le coffre de son comptoir et y porte son ancien stock. Dans la
     * colonie d'un joueur ({@code npcTown} faux), seulement un coffre vide, voir {@link #offered}.
     */
    private static void moveIn(ColonistEntity npc, ServerLevel sl, boolean npcTown) {
        NpcRecord r = npc.record();
        BlockPos hut = r.hut();
        if (r.job() != JobType.MERCHANT || hut == null || !sl.isLoaded(hut)) return;
        BlockPos old = r.chest();
        if (atCounter(hut, old) && WorkSite.container(sl, old) != null) return; // déjà à son comptoir
        BlockPos counter = counter(sl, hut, r, npcTown);
        if (counter == null) return;
        Container to = WorkSite.container(sl, counter);
        if (to == null) return;
        if (old != null && !sl.isLoaded(old)) return; // son stock est loin : on ne déménage pas sans lui
        Container from = old != null ? WorkSite.container(sl, old) : null;
        if (from != null) {
            boolean left = false;
            for (int i = 0; i < from.getContainerSize(); i++) {
                ItemStack s = from.getItem(i);
                if (s.isEmpty()) continue;
                ItemStack rest = Economy.insert(to, s.copy());
                from.setItem(i, rest);
                if (!rest.isEmpty()) left = true;
            }
            from.setChanged();
            to.setChanged();
            // le comptoir est plein : il garde son ancien coffre pour le reste, et réessaiera plus tard
            if (left) return;
            // l'ancien étal ferme : son panneau (posé par la ville, sans objet) et ses images s'en vont
            StallDisplay.clear(sl, old);
            if (TownLife.isStallSign(sl, old.above())) sl.removeBlock(old.above(), false);
        }
        r.setChest(counter);
    }

    /** Le coffre du comptoir : le plus proche du bloc de métier, que personne d'autre ne tient. */
    @Nullable
    private static BlockPos counter(ServerLevel sl, BlockPos hut, NpcRecord self, boolean npcTown) {
        BlockPos best = null;
        for (BlockPos q : around(hut)) {
            if (!sl.getBlockState(q).is(Blocks.CHEST)) continue;
            if (best != null && q.distSqr(hut) >= best.distSqr(hut)) continue;
            if (held(sl, q.immutable(), self)) continue;
            if (!npcTown && (check(sl, q) != null || !offered(sl, q))) continue;
            best = q.immutable();
        }
        return best;
    }

    /** Ce coffre est-il celui du comptoir de cette échoppe ? (l'artisan : sa table de métier, qui est la hutte même) */
    public static boolean atCounter(BlockPos hut, @Nullable BlockPos chest) {
        return chest != null && chest.distSqr(hut) <= 2 * COUNTER * COUNTER;
    }

    /**
     * Chez un joueur, un coffre voisin peut être le sien : le marchand ne met pas en vente les affaires du joueur.
     * Il ne prend qu'un coffre vide (ou laissé par un marchand d'avant : son panneau est encore dessus), qui n'est pas
     * la boutique du joueur.
     */
    private static boolean offered(ServerLevel sl, BlockPos chest) {
        if (PlayerShops.get(sl).at(chest) != null) return false;
        Container c = WorkSite.container(sl, chest);
        return c != null && (c.isEmpty() || TownLife.isStallSign(sl, chest.above()));
    }

    private static boolean held(ServerLevel sl, BlockPos chest, NpcRecord self) {
        for (NpcRecord o : NpcRegistry.get(sl.getServer()).all()) {
            if (o != self && o.status() == NpcRecord.Status.VIVANT && chest.equals(o.chest())) return true;
        }
        return false;
    }

    /** Celui qui tient l'échoppe ouverte à ce comptoir, ou null. */
    @Nullable
    public static NpcRecord keeper(ServerLevel sl, BlockPos stall) {
        for (NpcRecord r : NpcRegistry.get(sl.getServer()).all()) {
            if (r.status() == NpcRecord.Status.VIVANT && stall.equals(r.chest()) && Trades.shopkeeper(r)) return r;
        }
        return null;
    }

    /** Combien d'échoppes de marchand compte la ville : pas plus de marchands que d'échoppes. */
    public static int places(ServerLevel sl, BlockPos hall) {
        ColonyData data = ColonyData.get(sl);
        int n = 0;
        for (BlockPos h : data.hutsOf(hall)) if (data.jobOf(h) == JobType.MERCHANT) n++;
        return n;
    }
}
