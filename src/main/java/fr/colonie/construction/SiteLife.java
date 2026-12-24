package fr.colonie.construction;

import fr.colonie.ai.WorkSite;
import fr.colonie.build.Blueprint;
import fr.colonie.colony.ColonyData;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcInteractions;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.TrustEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Predicate;

/**
 * Le chantier vivant de la Guilde des bâtisseurs : palissade autour de l'emprise et panneau « Chantier – … (%) »
 * au démarrage, échafaudages aux angles pendant la construction, sons de marteau et poussière, passants qui
 * s'arrêtent pour regarder, et l'inauguration à la fin (cloche, feux d'artifice, confiance de toute la ville).
 * <p>
 * Rien ne se crée : barrières, échafaudages et panneau sont pris au bâtisseur, dans son coffre ou au grenier de
 * l'hôtel de ville, et rendus à son coffre (ou au grenier) à la fin. Sans matériel, le chantier se fait sans.
 */
public final class SiteLife {
    private SiteLife() {}

    /** Mémoire d'un passant qui regarde le chantier : {jusqu'à (tick), x, y, z}. */
    public static final String WATCH = "guild.watch";
    /** Mémoire : ne pas se rarrêter tout de suite. */
    public static final String WATCHED = "guild.watched";

    private static final Predicate<ItemStack> FENCES = st -> st.is(ItemTags.WOODEN_FENCES);
    private static final Predicate<ItemStack> SIGNS = st -> st.is(ItemTags.SIGNS);
    private static final Predicate<ItemStack> SCAFFOLDS = st -> st.is(Items.SCAFFOLDING);

    /** Combien de barrières il faut pour entourer l'emprise. */
    public static int fencesFor(Blueprint bp) {
        return Math.min(96, 2 * (bp.w + 2) + 2 * (bp.d + 2));
    }

    /** Prend un objet au bâtisseur, à son coffre ou au grenier (dans cet ordre), ou EMPTY. */
    private static ItemStack takeOne(ServerLevel level, ColonistEntity builder, ColonyData.Colony c, Predicate<ItemStack> ok) {
        for (int i = 0; i < builder.getInventory().getContainerSize(); i++) {
            ItemStack st = builder.getInventory().getItem(i);
            if (ok.test(st)) return st.split(1);
        }
        Container own = WorkSite.ownChest(builder);
        if (own != null) {
            ItemStack got = Economy.take(own, ok, 1);
            if (!got.isEmpty()) return got;
        }
        Container hall = WorkSite.container(level, c.hall);
        return hall == null ? ItemStack.EMPTY : Economy.take(hall, ok, 1);
    }

    /** Rend un objet du chantier : au coffre du bâtisseur, sinon au grenier, sinon il le garde sur lui. */
    private static void giveBack(ServerLevel level, @Nullable ColonistEntity builder, ColonyData.Colony c, ItemStack st) {
        if (st.isEmpty()) return;
        if (builder != null) {
            Container own = WorkSite.ownChest(builder);
            if (own != null) st = Economy.insert(own, st);
        }
        if (!st.isEmpty()) {
            Container hall = WorkSite.container(level, c.hall);
            if (hall != null) st = Economy.insert(hall, st);
        }
        if (!st.isEmpty() && builder != null) builder.storeItem(st);
        if (!st.isEmpty() && builder == null) {
            // personne pour le reprendre : il reste au sol, rien ne se perd
            net.minecraft.world.Containers.dropItemStack(level, c.hall.getX() + 0.5, c.hall.getY() + 1, c.hall.getZ() + 0.5, st);
        }
    }

    /** Au démarrage : la palissade autour de l'emprise (une entrée devant la porte) et le panneau du chantier. */
    public static void setUp(ServerLevel level, ColonyData.Colony c, Project p, ProjectOrder o, ColonistEntity builder) {
        Blueprint bp = ConstructionService.blueprint(level, c, p);
        if (bp == null || p.type == BuildingType.UPGRADE) return;
        int placed = 0, wanted = 0;
        for (int x = -1; x <= bp.w; x++) {
            for (int z = -1; z <= bp.d; z++) {
                boolean edge = x == -1 || z == -1 || x == bp.w || z == bp.d;
                if (!edge) continue;
                if (z == -1 && Math.abs(x - bp.doorX) <= 1) continue; // l'entrée du chantier, devant la porte
                BlockPos w = ConstructionService.world(p, x, 0, z);
                BlockPos at = new BlockPos(w.getX(), ConstructionService.ground(level, w.getX(), w.getZ()) + 1, w.getZ());
                if (!level.getBlockState(at).canBeReplaced() || !level.getBlockState(at).getFluidState().isEmpty()) continue;
                wanted++;
                ItemStack fence = takeOne(level, builder, c, FENCES);
                if (fence.isEmpty()) continue;
                Block b = Block.byItem(fence.getItem());
                level.setBlock(at, b.defaultBlockState(), 3);
                p.siteBlocks.add(at.immutable());
                placed++;
            }
        }
        if (placed < wanted && !c.npcOwned) {
            p.fencesMissing = wanted - placed; // affiché au menu de l'hôtel de ville
        } else if (placed < wanted) {
            Guild.announce(level, c, Component.translatable("guild.colonie.site.no_fences", wanted - placed)
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        // le panneau, à côté de l'entrée
        BlockPos w = ConstructionService.world(p, bp.doorX + 2, 0, -2);
        BlockPos at = new BlockPos(w.getX(), ConstructionService.ground(level, w.getX(), w.getZ()) + 1, w.getZ());
        if (level.getBlockState(at).canBeReplaced() && level.getBlockState(at).getFluidState().isEmpty()) {
            ItemStack sign = takeOne(level, builder, c, SIGNS);
            if (!sign.isEmpty() && Block.byItem(sign.getItem()).defaultBlockState().hasProperty(StandingSignBlock.ROTATION)) {
                Direction facing = p.rotation.rotate(Direction.NORTH); // la façade du bâtiment regarde vers le nord du plan
                BlockState s = Block.byItem(sign.getItem()).defaultBlockState().setValue(StandingSignBlock.ROTATION,
                        RotationSegment.convertToSegment(facing));
                level.setBlock(at, s, 3);
                p.sign = at.immutable();
                p.siteBlocks.add(at.immutable());
                updateSign(level, p, o);
            } else if (!sign.isEmpty()) {
                giveBack(level, builder, c, sign); // un panneau mural : on le rend
            }
        }
        ColonyData.get(level).markDirty();
    }

    /** « Chantier – Maison (42 %) », mis à jour en direct. */
    public static void updateSign(ServerLevel level, Project p, ProjectOrder o) {
        if (p.sign == null || !level.isLoaded(p.sign)) return;
        if (!(level.getBlockEntity(p.sign) instanceof SignBlockEntity be)) return;
        SignText text = new SignText()
                .setMessage(0, Component.translatable("sign.colonie.site.1"))
                .setMessage(1, o.type.displayName(o.job))
                .setMessage(2, Component.translatable("sign.colonie.site.3", o.level, o.progress))
                .setMessage(3, o.paused ? Component.translatable("sign.colonie.site.paused") : Component.empty());
        be.setText(text, true);
        be.setText(text, false);
        be.setWaxed(true);
        be.setChanged();
        level.sendBlockUpdated(p.sign, be.getBlockState(), be.getBlockState(), 3);
    }

    /** Les échafaudages aux quatre angles montent avec le bâtiment (s'il y en a au grenier). */
    public static void scaffold(ServerLevel level, ColonyData.Colony c, Project p, ColonistEntity builder, int height) {
        Blueprint bp = ConstructionService.blueprint(level, c, p);
        if (bp == null || height < 2) return;
        int[][] corners = {{-1, -1}, {bp.w, -1}, {-1, bp.d}, {bp.w, bp.d}};
        for (int[] k : corners) {
            BlockPos w = ConstructionService.world(p, k[0], 0, k[1]);
            int g = ConstructionService.ground(level, w.getX(), w.getZ());
            for (int y = g + 1; y <= Math.min(p.origin.getY() + height, g + 24); y++) {
                BlockPos at = new BlockPos(w.getX(), y, w.getZ());
                BlockState cur = level.getBlockState(at);
                if (cur.is(Blocks.SCAFFOLDING)) continue;
                if (!cur.canBeReplaced() || !cur.getFluidState().isEmpty()) break;
                ItemStack s = takeOne(level, builder, c, SCAFFOLDS);
                if (s.isEmpty()) return;
                // posé sur la colonne du dessous : distance 0, il tient. // À VÉRIFIER : propriétés de ScaffoldingBlock
                level.setBlock(at, Blocks.SCAFFOLDING.defaultBlockState().setValue(ScaffoldingBlock.DISTANCE, 0), 3);
                p.siteBlocks.add(at.immutable());
            }
        }
    }

    /** À la fin (ou à l'annulation) : palissade, panneau et échafaudages sont démontés et rendus. */
    public static void packUp(ServerLevel level, ColonyData.Colony c, Project p, @Nullable ColonistEntity builder) {
        // du haut vers le bas, pour que les échafaudages ne tombent pas
        List<BlockPos> all = new java.util.ArrayList<>(p.siteBlocks);
        all.sort((a, b) -> Integer.compare(b.getY(), a.getY()));
        for (BlockPos at : all) {
            if (!level.isLoaded(at)) continue;
            BlockState s = level.getBlockState(at);
            if (!(s.is(BlockTags.WOODEN_FENCES) || s.is(Blocks.SCAFFOLDING) || s.is(BlockTags.STANDING_SIGNS))) continue;
            Item item = s.getBlock().asItem();
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
            if (item != Items.AIR) giveBack(level, builder, c, new ItemStack(item));
        }
        p.siteBlocks.clear();
        p.sign = null;
    }

    /** Le marteau du bâtisseur : son et poussière du bloc posé. */
    public static void hammer(ServerLevel level, BlockPos pos, BlockState placed) {
        level.playSound(null, pos, SoundEvents.ANVIL_STEP, SoundSource.BLOCKS, 0.35f, 1.6f + level.random.nextFloat() * 0.3f);
        if (!placed.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, placed), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    6, 0.3, 0.3, 0.3, 0.05);
        }
    }

    /** Les passants s'arrêtent 3 à 5 secondes pour regarder le chantier. */
    public static void onlookers(ServerLevel level, BlockPos center, int radius) {
        long now = level.getGameTime();
        for (ColonistEntity e : level.getEntitiesOfClass(ColonistEntity.class, new AABB(center).inflate(radius, 6, radius),
                x -> x.isAlive() && !x.isDowned() && x.getTarget() == null)) {
            NpcRecord r = e.record();
            if (r.job() == JobType.BUILDER || r.companion() != null || r.caravan() != 0 || r.clan() != 0) continue;
            Object last = e.brain().memory().get(WATCHED);
            if (last instanceof Long l && l > now) continue;
            if (level.random.nextInt(4) != 0) continue;
            int ticks = 60 + level.random.nextInt(41); // 3 à 5 secondes
            e.brain().memory().put(WATCH, new long[]{now + ticks, center.getX(), center.getY(), center.getZ()});
            e.brain().memory().put(WATCHED, now + 2400); // pas plus d'une fois toutes les deux minutes
        }
    }

    /**
     * L'inauguration : la cloche sonne, des feux d'artifice partent (ceux du grenier, sinon des étincelles),
     * un message dans le chat, et +5 de confiance pour tous les habitants de la ville.
     */
    public static void inaugurate(ServerLevel level, ColonyData.Colony c, Project p, ProjectOrder o) {
        Blueprint bp = ConstructionService.blueprint(level, c, p);
        int w = bp == null ? 5 : bp.w, d = bp == null ? 5 : bp.d, h = bp == null ? 5 : bp.h;
        BlockPos center = p.type == BuildingType.UPGRADE ? p.origin : ConstructionService.world(p, w / 2, 0, d / 2);
        // À VÉRIFIER : SoundEvents.BELL_BLOCK / BELL_RESONATE sont des SoundEvent (pas des Holder) en 1.21.1
        level.playSound(null, center, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 3.0f, 1.0f);
        level.playSound(null, center, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 2.0f, 1.0f);
        Container hall = WorkSite.container(level, c.hall);
        int launched = 0;
        while (launched < 3 && hall != null) {
            ItemStack rocket = Economy.take(hall, st -> st.is(Items.FIREWORK_ROCKET), 1);
            if (rocket.isEmpty()) break;
            // À VÉRIFIER : constructeur FireworkRocketEntity(Level, x, y, z, ItemStack)
            level.addFreshEntity(new FireworkRocketEntity(level, center.getX() + 0.5 + level.random.nextGaussian() * 2, center.getY() + 1.0,
                    center.getZ() + 0.5 + level.random.nextGaussian() * 2, rocket));
            launched++;
        }
        if (launched == 0) {
            level.sendParticles(ParticleTypes.FIREWORK, center.getX() + 0.5, center.getY() + h + 2, center.getZ() + 0.5, 80, w / 2.0, 1.5, d / 2.0, 0.15);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, center.getX() + 0.5, center.getY() + 1.5, center.getZ() + 0.5, 30, w / 2.0, 1, d / 2.0, 0.1);
        }
        Guild.announce(level, c, Component.translatable("guild.colonie.inauguration", o.displayName(), ColonyData.displayName(c))
                .withStyle(net.minecraft.ChatFormatting.GOLD));
        // +5 de confiance pour tous les habitants : envers le seigneur (colonie du joueur), ou les joueurs présents
        List<java.util.UUID> players = new java.util.ArrayList<>();
        if (!c.npcOwned && c.owner != null) players.add(c.owner);
        else for (ServerPlayer sp : level.players()) if (ColonyData.inColony(c.hall, sp.blockPosition())) players.add(sp.getUUID());
        long day = NpcInteractions.today(level);
        for (NpcRecord r : WorkSite.members(level, c.hall)) {
            if (r.status() != NpcRecord.Status.VIVANT) continue;
            for (java.util.UUID pl : players) r.applyTrust(pl, TrustEvent.INAUGURATION, 1.0, day);
        }
        fr.colonie.npc.NpcRegistry.get(level.getServer()).setDirty();
    }
}
