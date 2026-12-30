package fr.colonie.construction;

import fr.colonie.ColonieMod;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.block.HutBlock;
import fr.colonie.colony.block.TownHallBlock;
import fr.colonie.core.Reg;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.population.PopulationService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Les dégâts des villes : quand un creeper, de la TNT, une boule de feu ou le Wither fait sauter des blocs dans
 * une ville, ou qu'un monstre en arrache (l'enderman qui emporte un bloc, le zombie qui enfonce une porte), on
 * note chaque bloc perdu et ce qu'il était. Le bâtisseur de la ville viendra le remettre (voir {@link RepairAction}),
 * avec de vrais matériaux, et le maire, le seigneur ou le roi le paie sur le trésor.
 * <p>Ce que le joueur fait sauter lui-même dans sa propre colonie n'est pas « réparé » : c'est voulu.
 * La végétation (herbes, fleurs, feuilles, cultures) repousse toute seule et n'est pas notée.
 * Les blocs essentiels (hôtel de ville, ateliers, cimetière, tombes) ne sautent plus : on ne saurait pas les
 * remettre avec leur contenu, et la ville en dépend.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class Repairs extends SavedData {
    private static final String NAME = "colonie_repairs";
    /** Au plus autant de blocs à réparer par ville (au-delà, les plus récents ne sont pas notés). */
    public static final int MAX_PER_TOWN = 4000;
    /** Un dégât qu'on n'a pas pu réparer en dix jours (matériau introuvable) est oublié. */
    public static final long FORGET_AFTER = 24000L * 10;

    /** Un bloc perdu : où, ce qu'il était, ses inscriptions (panneau, bannière), et quand. */
    public record Damage(BlockPos pos, BlockState state, @Nullable CompoundTag data, long since) {}

    /** Le chantier de réparation d'une ville : les blocs à remettre, et le compte du chantier en cours. */
    public static final class Town {
        final LinkedHashMap<BlockPos, Damage> damage = new LinkedHashMap<>();
        /** Blocs remis et pièces payées depuis le début du chantier en cours. */
        public int fixed;
        public long paid;
        /** Un matériau qui manque et qu'on peut fabriquer (planches, vitres, portes…) : le bâtisseur s'en charge. */
        @Nullable
        public Item missing;
        public int missingCount;
        /** Depuis quand on cherche ce matériau. */
        public long missingSince;
    }

    private final Map<BlockPos, Town> towns = new HashMap<>();

    public static Repairs get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Repairs::new, Repairs::load, null), NAME);
    }

    // ------------------------------------------------------------------ consultation

    /** Les blocs à réparer dans cette ville (du plus bas au plus haut : on reconstruit par le bas). */
    public List<Damage> pending(BlockPos hall) {
        Town t = towns.get(hall);
        if (t == null || t.damage.isEmpty()) return List.of();
        List<Damage> out = new ArrayList<>(t.damage.values());
        out.sort((a, b) -> Integer.compare(a.pos.getY(), b.pos.getY()));
        return out;
    }

    public int count(BlockPos hall) {
        Town t = towns.get(hall);
        return t == null ? 0 : t.damage.size();
    }

    @Nullable
    public Town town(BlockPos hall) {
        return towns.get(hall);
    }

    @Nullable
    public Damage at(BlockPos hall, BlockPos pos) {
        Town t = towns.get(hall);
        return t == null ? null : t.damage.get(pos);
    }

    public void done(BlockPos hall, BlockPos pos) {
        Town t = towns.get(hall);
        if (t != null && t.damage.remove(pos) != null) setDirty();
    }

    public Collection<BlockPos> halls() {
        return towns.keySet();
    }

    /** Le chantier est fini : on remet le compte à zéro (et on oublie la ville si plus rien n'est à faire). */
    public void closeJob(BlockPos hall) {
        Town t = towns.get(hall);
        if (t == null) return;
        t.fixed = 0;
        t.paid = 0;
        if (t.damage.isEmpty()) towns.remove(hall);
        setDirty();
    }

    /** Oublie les dégâts trop anciens et ceux des villes disparues. */
    public void expire(ServerLevel level, long now) {
        ColonyData data = ColonyData.get(level);
        var it = towns.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (data.colony(e.getKey()) == null) {
                it.remove();
                setDirty();
                continue;
            }
            if (e.getValue().damage.values().removeIf(d -> now - d.since > FORGET_AFTER)) setDirty();
            if (e.getValue().damage.isEmpty()) {
                it.remove();
                setDirty();
            }
        }
    }

    // ------------------------------------------------------------------ chaque minute

    /**
     * Appelé chaque minute de jeu : on oublie les vieux dégâts, et une ville de PNJ abîmée qui n'a pas de bâtisseur
     * en nomme un (le maire, le seigneur ou le roi choisit le plus doué en construction d'un métier où l'on est
     * plusieurs, ou un habitant sans travail). Dans sa colonie, c'est le joueur qui choisit ses bâtisseurs.
     */
    public static void tick(ServerLevel level) {
        Repairs rep = get(level);
        rep.expire(level, level.getGameTime());
        if (rep.towns.isEmpty()) return;
        ColonyData data = ColonyData.get(level);
        for (BlockPos hall : List.copyOf(rep.towns.keySet())) {
            ColonyData.Colony c = data.colony(hall);
            if (c == null || !c.npcOwned || rep.count(hall) == 0 || !level.isLoaded(hall)) continue;
            appointBuilder(level, c);
        }
    }

    /** Un bâtisseur vivant dans cette ville ? */
    public static boolean hasBuilder(ServerLevel level, BlockPos hall) {
        for (fr.colonie.npc.NpcRecord r : fr.colonie.ai.WorkSite.members(level, hall)) {
            if (r.job() == fr.colonie.colony.JobType.BUILDER) return true;
        }
        return false;
    }

    public static void appointBuilder(ServerLevel level, ColonyData.Colony c) {
        if (hasBuilder(level, c.hall)) return;
        int r = Math.max(48, ColonyData.radius(c.hall) + 16);
        List<ColonistEntity> people = level.getEntitiesOfClass(ColonistEntity.class, new net.minecraft.world.phys.AABB(c.hall).inflate(r, 48, r),
                e -> e.isAlive() && !e.isChild() && !e.ephemeral() && c.hall.equals(e.getTownHall())
                        && e.record().role() == fr.colonie.npc.NpcRole.NONE && e.record().job() != fr.colonie.colony.JobType.GUARD
                        && !e.record().fence());
        ColonistEntity pick = null;
        for (ColonistEntity e : people) if (e.record().job() == null) pick = e;
        if (pick == null) {
            Map<fr.colonie.colony.JobType, List<ColonistEntity>> byJob = new java.util.EnumMap<>(fr.colonie.colony.JobType.class);
            for (ColonistEntity e : people) if (e.record().job() != null && fr.colonie.colony.Farm.of(e.record()) == null) byJob.computeIfAbsent(e.record().job(), k -> new ArrayList<>()).add(e);
            List<ColonistEntity> most = null;
            for (List<ColonistEntity> l : byJob.values()) if (l.size() >= 2 && (most == null || l.size() > most.size())) most = l;
            if (most == null) return; // personne à qui confier les réparations sans laisser un métier vide
            for (ColonistEntity e : most) {
                if (pick == null || e.record().skills().level(fr.colonie.skills.Skill.CONSTRUCTION)
                        > pick.record().skills().level(fr.colonie.skills.Skill.CONSTRUCTION)) pick = e;
            }
        }
        if (pick == null) return;
        pick.assignJob(fr.colonie.colony.JobType.BUILDER);
        Component msg = Component.translatable("msg.colonie.repair.appointed", RepairAction.payer(level, c), pick.record().fullName(),
                ColonyData.displayName(c)).withStyle(ChatFormatting.YELLOW);
        for (ServerPlayer p : level.players()) {
            if (ColonyData.inColony(c.hall, p.blockPosition())) p.sendSystemMessage(msg);
        }
    }

    // ------------------------------------------------------------------ matériaux

    /**
     * Ce qu'il faut pour remettre ce bloc (null : rien, il se pose avec l'autre moitié, ou ne se répare pas).
     * Rien ne se crée : la terre labourée et l'herbe se refont avec de la terre, la roche avec des pavés.
     */
    @Nullable
    public static Item material(BlockState s) {
        if (secondHalf(s)) return null;
        if (s.is(Blocks.FARMLAND) || s.is(Blocks.MYCELIUM) || s.is(Blocks.ROOTED_DIRT) || s.is(Blocks.GRASS_BLOCK)
                || s.is(Blocks.PODZOL)) return Items.DIRT;
        if (s.is(Blocks.STONE)) return Items.COBBLESTONE;
        if (s.is(Blocks.DEEPSLATE)) return Items.COBBLED_DEEPSLATE;
        return ConstructionService.itemFor(s);
    }

    /** Le bloc qu'on pose vraiment : la roche détruite est rebouchée avec des pavés, l'herbe avec de la terre (elle repousse). */
    public static BlockState placed(BlockState s) {
        if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.MYCELIUM) || s.is(Blocks.PODZOL)) return Blocks.DIRT.defaultBlockState();
        if (s.is(Blocks.STONE)) return Blocks.COBBLESTONE.defaultBlockState();
        if (s.is(Blocks.DEEPSLATE)) return Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        return s;
    }

    /** La tête d'un lit, le haut d'une porte : posés en même temps que l'autre moitié. */
    public static boolean secondHalf(BlockState s) {
        if (s.getBlock() instanceof BedBlock) return s.getValue(BedBlock.PART) == BedPart.HEAD;
        return s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
    }

    /** L'autre moitié d'un lit ou d'une porte (null pour un bloc simple). */
    @Nullable
    public static BlockPos partner(BlockPos pos, BlockState s) {
        if (s.getBlock() instanceof BedBlock) return pos.relative(BedBlock.getConnectedDirection(s));
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
        }
        return null;
    }

    /** Ce bloc vaut-il d'être noté ? (pas l'air, l'eau, le feu, ni ce qui repousse tout seul) */
    static boolean worth(BlockState s) {
        if (s.isAir() || s.getBlock() instanceof LiquidBlock || s.getBlock() instanceof BaseFireBlock || s.getBlock() instanceof TntBlock) return false;
        Block b = s.getBlock();
        if (s.is(BlockTags.LEAVES) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || b instanceof CropBlock
                || b instanceof StemBlock || b instanceof DoublePlantBlock || s.is(Blocks.SWEET_BERRY_BUSH)) return false;
        if (s.canBeReplaced()) return false; // herbes, neige, lianes…
        if (b instanceof net.minecraft.world.level.block.InfestedBlock) return false; // les poissons d'argent
        if (essential(s)) return false;
        return secondHalf(s) || material(s) != null;
    }

    /** Roche, terre, sable, gravier, minerais : le terrain naturel. */
    static boolean natural(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.CLAY) || s.is(net.minecraftforge.common.Tags.Blocks.ORES) || s.is(Blocks.FARMLAND) || s.is(Blocks.DIRT_PATH);
    }

    /** Hôtel de ville, ateliers, cimetière, tombes : ils ne sautent pas. */
    static boolean essential(BlockState s) {
        return s.getBlock() instanceof TownHallBlock || s.getBlock() instanceof HutBlock || s.is(Reg.CEMETERY.get()) || s.is(Reg.GRAVE.get());
    }

    // ------------------------------------------------------------------ enregistrement des dégâts

    /** Note un bloc perdu dans cette ville (et l'autre moitié d'un lit ou d'une porte). */
    private boolean note(ServerLevel level, ColonyData.Colony c, BlockPos pos, BlockState state, long now) {
        if (!worth(state)) return false;
        // sous terre (une mine, une grotte) : la roche et la terre arrachées ne sont pas « réparées »,
        // on ne rebouche pas les galeries ; seul ce qui a été bâti (une cave, un escalier…) est remis
        if (natural(state) && pos.getY() < level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                pos.getX(), pos.getZ()) - 6) return false;
        Town t = towns.computeIfAbsent(c.hall, k -> new Town());
        if (t.damage.size() >= MAX_PER_TOWN || t.damage.containsKey(pos)) return false;
        t.damage.put(pos.immutable(), new Damage(pos.immutable(), state, inscription(level, pos), now));
        BlockPos other = partner(pos, state);
        if (other != null && !t.damage.containsKey(other)) {
            BlockState o = level.getBlockState(other);
            if (o.is(state.getBlock())) t.damage.put(other.immutable(), new Damage(other.immutable(), o, null, now));
        }
        setDirty();
        return true;
    }

    /** Le texte d'un panneau, les motifs d'une bannière : on les remettra (pas le contenu d'un coffre, tombé par terre). */
    @Nullable
    private static CompoundTag inscription(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof SignBlockEntity || be instanceof BannerBlockEntity) return be.saveWithFullMetadata(level.registryAccess());
        return null;
    }

    /** La ville où se trouve ce bloc (ou null). */
    @Nullable
    private static ColonyData.Colony townAt(ColonyData data, BlockPos pos) {
        BlockPos hall = data.nearestTownHall(pos, ColonyData.maxRadius());
        ColonyData.Colony c = hall == null ? null : data.colony(hall);
        return c != null && ColonyData.inColony(c.hall, pos) ? c : null;
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        List<BlockPos> blocks = event.getAffectedBlocks();
        if (blocks.isEmpty()) return;
        Explosion ex = event.getExplosion();
        if (ex.getBlockInteraction() == Explosion.BlockInteraction.KEEP || ex.getBlockInteraction() == Explosion.BlockInteraction.TRIGGER_BLOCK) return;
        ColonyData data = ColonyData.get(level);
        if (data.nearestTownHall(BlockPos.containing(ex.center()), ColonyData.maxRadius() + 16) == null) return; // loin des villes
        // les blocs essentiels des villes ne sautent pas
        blocks.removeIf(p -> essential(level.getBlockState(p)) && townAt(data, p) != null);
        Entity source = ex.getIndirectSourceEntity();
        Repairs rep = get(level);
        long now = level.getGameTime();
        Map<ColonyData.Colony, Integer> hit = new LinkedHashMap<>();
        for (BlockPos p : blocks) {
            ColonyData.Colony c = townAt(data, p);
            if (c == null) continue;
            // le seigneur qui fait sauter quelque chose dans sa propre colonie le fait exprès
            if (!c.npcOwned && source instanceof Player pl && pl.getUUID().equals(c.owner)) continue;
            if (rep.note(level, c, p, level.getBlockState(p), now)) hit.merge(c, 1, Integer::sum);
        }
        hit.forEach((c, n) -> announce(level, c, n));
    }

    /** Un monstre arrache un bloc (l'enderman l'emporte, le zombie enfonce la porte, le Wither creuse). */
    @SubscribeEvent
    public static void onGameEvent(VanillaGameEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getVanillaEvent() != GameEvent.BLOCK_DESTROY.value()) return;
        Entity cause = event.getCause();
        BlockState state = event.getContext().affectedState();
        if (!(cause instanceof Enemy) || cause instanceof ColonistEntity || state == null) return;
        BlockPos pos = BlockPos.containing(event.getEventPosition());
        ColonyData.Colony c = townAt(ColonyData.get(level), pos);
        if (c == null) return;
        Repairs rep = get(level);
        Town t = rep.towns.get(c.hall);
        boolean fresh = t == null || t.damage.isEmpty();
        if (rep.note(level, c, pos, state, level.getGameTime()) && fresh) announce(level, c, 1);
    }

    /** Prévient le seigneur (colonie du joueur) ou les joueurs présents (ville de PNJ) que la ville est abîmée. */
    private static void announce(ServerLevel level, ColonyData.Colony c, int n) {
        if (!c.npcOwned) {
            // sans bâtisseur, rien ne sera réparé : on le dit au seigneur
            String key = hasBuilder(level, c.hall) ? "msg.colonie.repair.damaged" : "msg.colonie.repair.damaged_nobuilder";
            PopulationService.tellLord(level.getServer(), c, Component.translatable(key, ColonyData.displayName(c), n)
                    .withStyle(ChatFormatting.GOLD));
            return;
        }
        Component msg = Component.translatable("msg.colonie.repair.damaged", ColonyData.displayName(c), n).withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : level.players()) {
            if (ColonyData.inColony(c.hall, p.blockPosition())) p.sendSystemMessage(msg);
        }
    }

    // ------------------------------------------------------------------ sauvegarde

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag all = new ListTag();
        towns.forEach((hall, t) -> {
            CompoundTag tt = new CompoundTag();
            tt.putLong("hall", hall.asLong());
            tt.putInt("fixed", t.fixed);
            tt.putLong("paid", t.paid);
            ListTag list = new ListTag();
            for (Damage d : t.damage.values()) {
                CompoundTag dt = new CompoundTag();
                dt.putLong("p", d.pos.asLong());
                dt.put("s", NbtUtils.writeBlockState(d.state));
                if (d.data != null) dt.put("d", d.data);
                dt.putLong("t", d.since);
                list.add(dt);
            }
            tt.put("damage", list);
            all.add(tt);
        });
        tag.put("towns", all);
        return tag;
    }

    private static Repairs load(CompoundTag tag, HolderLookup.Provider registries) {
        Repairs r = new Repairs();
        var blocks = registries.lookupOrThrow(Registries.BLOCK);
        for (Tag raw : tag.getList("towns", Tag.TAG_COMPOUND)) {
            CompoundTag tt = (CompoundTag) raw;
            Town t = new Town();
            t.fixed = tt.getInt("fixed");
            t.paid = tt.getLong("paid");
            for (Tag rd : tt.getList("damage", Tag.TAG_COMPOUND)) {
                CompoundTag dt = (CompoundTag) rd;
                BlockState s = NbtUtils.readBlockState(blocks, dt.getCompound("s"));
                if (s.isAir()) continue;
                BlockPos p = BlockPos.of(dt.getLong("p"));
                t.damage.put(p, new Damage(p, s, dt.contains("d") ? dt.getCompound("d") : null, dt.getLong("t")));
            }
            r.towns.put(BlockPos.of(tt.getLong("hall")), t);
        }
        return r;
    }
}
