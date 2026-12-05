package fr.colonie.ai.actions;

import fr.colonie.ai.Action;
import fr.colonie.ai.WorkDay;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.health.Disease;
import fr.colonie.health.Epidemics;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Le guérisseur cueille ses herbes autour de la ville : les fleurs (marguerites, pissenlits, ail, pavots, bleuets)
 * sont arrachées pour de bon, les baies cueillies sur le buisson (qui repoussent, comme pour le joueur). Ce qu'il
 * cueille va dans son coffre. Il ne cueille que ce qui lui manque : rien ne se crée, et la prairie n'est pas rasée.
 */
public class HerbAction extends Action {
    /** Ce qu'il aime avoir d'avance dans son coffre, pour chaque herbe. */
    private static final int STOCK = 6;
    /** Rayon de cueillette autour de son officine. */
    private static final int RANGE = 40;
    /** Une tournée : tant d'herbes au plus avant de rentrer. */
    private static final int BASKET = 8;

    @Nullable
    private BlockPos target;
    private int picked;
    private boolean returning;
    private List<Item> wanted = List.of();

    public HerbAction(ColonistEntity npc) {
        super(npc);
    }

    @Override
    public String key() {
        return "herbs";
    }

    /** Les herbes qui manquent au coffre (un seul représentant par part de remède : la première sorte). */
    private static List<Item> missing(@Nullable Container chest, ColonistEntity npc) {
        List<Item> out = new ArrayList<>();
        for (Disease d : Disease.values()) {
            for (Disease.Need n : d.remedy) {
                int have = npc.count(n::matches) + (chest == null ? 0 : Economy.count(chest, n::matches));
                if (have < Math.max(STOCK, n.count() * 3)) out.addAll(n.items());
            }
        }
        return out;
    }

    @Override
    public double score() {
        if (!(npc.level() instanceof ServerLevel sl) || !WorkDay.workTime(sl) || npc.record().sick()) return 0;
        Container chest = WorkSite.ownChest(npc);
        if (chest == null) return 0;
        if (missing(chest, npc).isEmpty()) return 0;
        return Epidemics.outbreak(sl, npc.getTownHall()) != null ? 0.6 : 0.4;
    }

    @Override
    public void start() {
        target = null;
        picked = 0;
        returning = false;
        wanted = missing(WorkSite.ownChest(npc), npc);
    }

    private BlockPos centre() {
        BlockPos c = npc.record().hut();
        if (c == null) c = npc.record().workplace();
        return c == null ? npc.blockPosition() : c;
    }

    /** Ce bloc est-il une herbe voulue, prête à cueillir ? */
    private boolean ripe(BlockState st) {
        if (st.is(Blocks.SWEET_BERRY_BUSH)) return wanted.contains(Items.SWEET_BERRIES) && st.getValue(SweetBerryBushBlock.AGE) >= 2;
        Item item = st.getBlock().asItem();
        return item != Items.AIR && wanted.contains(item);
    }

    /** Cherche quelques colonnes au hasard (pas tout le pays d'un coup). */
    @Nullable
    private BlockPos search(ServerLevel sl) {
        BlockPos c = centre();
        for (int i = 0; i < 24; i++) {
            int x = c.getX() + sl.random.nextInt(RANGE * 2 + 1) - RANGE;
            int z = c.getZ() + sl.random.nextInt(RANGE * 2 + 1) - RANGE;
            BlockPos column = new BlockPos(x, 0, z);
            if (!sl.isLoaded(column)) continue;
            BlockPos top = sl.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, column).below();
            if (ripe(sl.getBlockState(top))) return top;
        }
        return null;
    }

    @Override
    protected Status tick() {
        if (!(npc.level() instanceof ServerLevel sl)) return Status.FAILURE;
        if (returning || picked >= BASKET || !WorkDay.workTime(sl) || ticks > 2400) return bringBack(sl);
        if (target == null) {
            target = search(sl);
            if (target == null) return ticks > 200 && picked == 0 ? Status.FAILURE : (ticks > 200 ? bringBack(sl) : Status.RUNNING);
        }
        if (!ripe(sl.getBlockState(target))) {
            target = null;
            return Status.RUNNING;
        }
        if (!moveNear(target, 2.0)) {
            if (ticks > travelLimit(target)) target = null;
            return Status.RUNNING;
        }
        pick(sl, target);
        target = null;
        wanted = missing(WorkSite.ownChest(npc), npc);
        if (wanted.isEmpty()) returning = true;
        return Status.RUNNING;
    }

    /** Cueille : la fleur entière, ou les baies du buisson (qui redescend d'un âge, comme pour le joueur). */
    private void pick(ServerLevel sl, BlockPos pos) {
        BlockState st = sl.getBlockState(pos);
        npc.swing(InteractionHand.MAIN_HAND);
        if (st.is(Blocks.SWEET_BERRY_BUSH)) {
            int age = st.getValue(SweetBerryBushBlock.AGE);
            int n = 1 + sl.random.nextInt(2) + (age == 3 ? 1 : 0);
            npc.storeItem(new ItemStack(Items.SWEET_BERRIES, n));
            sl.setBlock(pos, st.setValue(SweetBerryBushBlock.AGE, 1), 2);
            npc.playSound(SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, 0.8f, 1.0f);
            picked += n;
            return;
        }
        Item item = st.getBlock().asItem();
        sl.destroyBlock(pos, false, npc);
        npc.storeItem(new ItemStack(item));
        picked++;
    }

    /** Retour à l'officine : les herbes vont au coffre. */
    private Status bringBack(ServerLevel sl) {
        returning = true;
        BlockPos chestPos = WorkSite.utility(npc, WorkSite.Utility.CHEST);
        Container chest = WorkSite.ownChest(npc);
        if (chestPos == null || chest == null) return Status.FAILURE;
        if (!moveNear(chestPos, 2.5)) return ticks > travelLimit(chestPos) + 2400 ? Status.FAILURE : Status.RUNNING;
        var inv = npc.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !Disease.anyHerb(s)) continue;
            inv.setItem(i, Economy.insert(chest, s));
        }
        inv.setChanged();
        return picked > 0 ? Status.SUCCESS : Status.FAILURE;
    }
}
