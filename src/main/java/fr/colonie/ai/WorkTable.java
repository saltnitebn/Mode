package fr.colonie.ai;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.colony.TownLife;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.WorkTableBlockEntity;
import fr.colonie.construction.Guild;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.population.PopulationService;
import fr.colonie.social.PlayerShops;
import fr.colonie.social.StallDisplay;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import javax.annotation.Nullable;

/**
 * La table de métier (le bloc de l'atelier) : l'établi et le rangement de l'ouvrier, en un seul bloc. Un ouvrier qui
 * avait un coffre à côté le vide dans sa table, objet par objet, puis le range : rien n'est créé, rien n'est perdu.
 * Dans la colonie d'un joueur, un ouvrier sans atelier fabrique sa table lui-même et la pose à son poste.
 * Le marchand fait exception : son étal reste le coffre du comptoir (voir {@link fr.colonie.social.Shops}).
 */
public final class WorkTable {
    private WorkTable() {}

    /** L'établi posé en attendant d'avoir sa table (il le reprendra) ; gardé dans la sauvegarde de l'habitant. */
    private static final String SPARE_TABLE = "colonieSpareTable";
    /** Le joueur vient de retirer sa table : il attend un jour avant d'en refaire une, le temps qu'on la repose. */
    private static final String MEM_LOST = "tableLost";

    /** La table de ce colon, ou null (pas d'atelier, marchand, ou terrain pas chargé). */
    @Nullable
    public static WorkTableBlockEntity of(ColonistEntity npc) {
        NpcRecord r = npc.record();
        BlockPos hut = r.hut();
        if (hut == null || r.job() == JobType.MERCHANT || !npc.level().isLoaded(hut)) return null;
        return npc.level().getBlockEntity(hut) instanceof WorkTableBlockEntity be ? be : null;
    }

    /** Bûcheron : la consigne de sa table est-elle de raser le terrain (sans rien replanter) ? */
    public static boolean clearLand(ColonistEntity npc) {
        WorkTableBlockEntity be = of(npc);
        return be != null && be.clearLand();
    }

    // ---------- l'ancien coffre ----------

    /** Il s'installe à sa table : elle devient son rangement, et l'ancien coffre y est vidé puis rangé. */
    public static void settle(ColonistEntity npc) {
        WorkTableBlockEntity to = of(npc);
        if (to == null || !(npc.level() instanceof ServerLevel level)) return;
        NpcRecord r = npc.record();
        BlockPos at = to.getBlockPos(), old = r.chest();
        if (!at.equals(old)) {
            if (old != null && !level.isLoaded(old)) return; // son stock est loin : pas de déménagement sans lui
            Container from = WorkSite.container(level, old);
            if (from != null && !(level.getBlockState(old).getBlock() instanceof HutBlock)) {
                if (!fits(from, to)) return; // la table est déjà pleine : il garde son coffre et réessaiera
                int moved = 0;
                for (int i = 0; i < from.getContainerSize(); i++) {
                    ItemStack s = from.getItem(i);
                    if (s.isEmpty()) continue;
                    ItemStack rest = Economy.insert(to, s);
                    moved += s.getCount() - rest.getCount();
                    from.setItem(i, rest);
                }
                from.setChanged();
                putAway(level, npc, old, to);
                ColonyData.Colony c = npc.colony();
                if (moved > 0 && c != null && !c.npcOwned) {
                    PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.table_moved",
                            r.fullName(), moved).withStyle(ChatFormatting.AQUA));
                }
            }
            r.setChest(at);
        }
        r.setTable(at);
        takeSpareTable(level, npc, to);
    }

    /** Tout le contenu tient-il dans la table ? (essayé sur une copie) */
    private static boolean fits(Container from, Container to) {
        SimpleContainer copy = new SimpleContainer(to.getContainerSize());
        for (int i = 0; i < to.getContainerSize(); i++) copy.setItem(i, to.getItem(i).copy());
        for (int i = 0; i < from.getContainerSize(); i++) {
            ItemStack s = from.getItem(i);
            if (!s.isEmpty() && !Economy.insert(copy, s).isEmpty()) return false;
        }
        return true;
    }

    /** Le coffre vide est rangé (l'objet va dans la table), sauf un coffre double, une boutique ou un comptoir d'échoppe. */
    private static void putAway(ServerLevel level, ColonistEntity npc, BlockPos chest, WorkTableBlockEntity to) {
        BlockState state = level.getBlockState(chest);
        if (!state.is(Blocks.CHEST) || state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) return;
        StallDisplay.clear(level, chest);
        TownLife.closeCraftStall(level, chest);
        if (TownLife.isStallSign(level, chest.above()) || PlayerShops.get(level).at(chest) != null) return;
        level.removeBlock(chest, false);
        store(npc, to, new ItemStack(Items.CHEST));
    }

    private static void store(ColonistEntity npc, WorkTableBlockEntity to, ItemStack stack) {
        ItemStack rest = Economy.insert(to, stack);
        if (!rest.isEmpty()) npc.storeItem(rest);
    }

    // ---------- l'établi provisoire ----------

    /** Il a posé un établi pour fabriquer sa table : à reprendre une fois la table posée. */
    static void rememberSpareTable(ColonistEntity npc, BlockPos pos) {
        npc.getPersistentData().putLong(SPARE_TABLE, pos.asLong());
    }

    private static void takeSpareTable(ServerLevel level, ColonistEntity npc, WorkTableBlockEntity to) {
        ItemStack spare = pickUpSpareTable(level, npc);
        if (!spare.isEmpty()) store(npc, to, spare);
    }

    /** Démonte l'établi provisoire et le renvoie en objet (rien s'il n'y en a pas, ou s'il est loin). */
    private static ItemStack pickUpSpareTable(ServerLevel level, ColonistEntity npc) {
        if (!npc.getPersistentData().contains(SPARE_TABLE)) return ItemStack.EMPTY;
        BlockPos p = BlockPos.of(npc.getPersistentData().getLong(SPARE_TABLE));
        if (!level.isLoaded(p)) return ItemStack.EMPTY;
        npc.getPersistentData().remove(SPARE_TABLE);
        if (!level.getBlockState(p).is(Blocks.CRAFTING_TABLE)) return ItemStack.EMPTY;
        level.removeBlock(p, false);
        return new ItemStack(Items.CRAFTING_TABLE);
    }

    /** Un meuble (établi, coffre, autre table…) : on ne pose pas sa table dessus. */
    private static boolean furniture(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        return st.is(Blocks.CRAFTING_TABLE) || st.hasBlockEntity();
    }

    // ---------- fabriquer sa table ----------

    /** La table d'un métier, en objet. */
    @Nullable
    public static Item item(JobType job) {
        for (var b : Reg.BLOCKS.getEntries()) {
            if (b.get() instanceof HutBlock h && h.job() == job) return h.asItem();
        }
        return null;
    }

    public static boolean isTableOf(@Nullable JobType job, ItemStack s) {
        return job != null && s.getItem() instanceof BlockItem bi && bi.getBlock() instanceof HutBlock h && h.job() == job;
    }

    /**
     * Doit-il se fabriquer une table ? Dans la colonie d'un joueur seulement : en ville de PNJ, l'atelier est un
     * bâtiment qu'on obtient en s'établissant ou en succédant à son maître. L'échoppe du marchand se pose à la main.
     */
    public static boolean needsOwn(ColonistEntity npc) {
        NpcRecord r = npc.record();
        JobType job = r.job();
        if (job == null || job == JobType.MERCHANT || job == JobType.ENGINEER || job == JobType.GUARD) return false;
        if (r.hut() != null || r.workplace() == null || r.master() != null || r.retired()) return false;
        ColonyData.Colony c = npc.colony();
        return c != null && !c.npcOwned;
    }

    /** … et s'y met-il maintenant (de jour, et pas juste après que le joueur a retiré la sienne) ? */
    public static boolean makesOwn(ColonistEntity npc) {
        if (!needsOwn(npc) || !WorkDay.workTime(npc.level())) return false;
        return !(npc.brain().memory().get(MEM_LOST) instanceof Long t) || npc.level().getGameTime() - t > 24000;
    }

    /** Sa table a disparu (cassée ou déplacée par le joueur). */
    public static void lost(ColonistEntity npc) {
        npc.brain().memory().put(MEM_LOST, npc.level().getGameTime());
    }

    /** Pose la table (l'objet est dans son sac) près de son poste, et s'y installe. */
    public static boolean placeOwn(ColonistEntity npc, @Nullable BlockPos around) {
        NpcRecord r = npc.record();
        JobType job = r.job();
        if (job == null || !(npc.level() instanceof ServerLevel level)) return false;
        BlockPos base = around != null ? around : r.workplace() != null ? r.workplace() : npc.blockPosition();
        Direction front = facing(npc, base);
        // derrière l'entrée de la mine : le tunnel part devant
        if (around == null && job == JobType.MINER) base = base.relative(front, 2);
        // l'établi provisoire est repris d'abord : la table ne doit pas être posée dessus
        ItemStack spare = pickUpSpareTable(level, npc);
        if (!spare.isEmpty()) npc.storeItem(spare);
        java.util.function.Predicate<BlockPos> open = WorkSite.openGround(npc);
        BlockPos spot = WorkSite.findSpot(level, base, p -> !furniture(level, p.below()) && open.test(p)
                && Guild.sites(level, p).stream().noneMatch(b -> b.isInside(p)));
        if (spot == null) return false;
        Item item = item(job);
        if (item == null || npc.remove(s -> s.is(item), 1) < 1) return false;
        BlockState state = ((BlockItem) item).getBlock().defaultBlockState().setValue(HutBlock.FACING, front);
        level.setBlockAndUpdate(spot, state);
        level.playSound(null, spot, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 1f, 0.9f);
        npc.swing(InteractionHand.MAIN_HAND);
        if (!ColonyData.get(level).claim(spot, npc.getUUID())) return false;
        BlockPos post = r.workplace();
        r.setHut(spot.immutable());
        if (post == null) r.setWorkplace(spot.immutable());
        settle(npc);
        ColonyData.Colony c = npc.colony();
        if (c != null) {
            PopulationService.tellLord(level.getServer(), c, Component.translatable("msg.colonie.table_made", r.fullName(),
                    job.displayName(), spot.toShortString()).withStyle(ChatFormatting.GREEN));
        }
        return true;
    }

    /** Tournée vers l'hôtel de ville ; pour le mineur, le tunnel déjà commencé garde ainsi sa direction. */
    private static Direction facing(ColonistEntity npc, BlockPos base) {
        if (npc.getTownHall() == null) return Direction.SOUTH;
        BlockPos d = base.subtract(npc.getTownHall());
        Direction out = Direction.getNearest(d.getX(), 0, d.getZ());
        return out.getAxis().isVertical() ? Direction.SOUTH : out.getOpposite();
    }
}
