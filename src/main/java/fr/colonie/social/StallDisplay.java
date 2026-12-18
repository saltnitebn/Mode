package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.colony.Economy;
import fr.colonie.colony.JobType;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Voir ce que le marchand vend, sans ouvrir son coffre :
 * <ul>
 *   <li>sur l'étal : les (au plus) quatre marchandises les plus chères sont posées sur le couvercle du coffre,
 *   à côté du panneau « Échoppe de … ». Ce ne sont que des images (des entités d'affichage, sans boîte de
 *   collision, qu'on ne peut ni ramasser ni casser) : rien n'est sorti du coffre, rien n'est créé.
 *   Elles suivent le stock à chaque passage du marchand ;</li>
 *   <li>en lisant le panneau (clic droit) : la liste complète, avec la quantité et le prix que <em>vous</em>
 *   paieriez (remise de classe, de guilde, d'amitié, cours de la ville comprises).</li>
 * </ul>
 * L'achat lui-même se fait toujours en parlant au marchand (sa fiche).
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public final class StallDisplay {
    private StallDisplay() {}

    /** Étiquette des images posées sur un étal ; la suivante dit quel objet et à quelle place. */
    private static final String TAG = "colonie_etal";
    private static final int SHOWN = 4;
    /** Les quatre places du couvercle (le pied du panneau est au milieu). */
    private static final double[][] SPOTS = {{0.25, 0.25}, {0.75, 0.25}, {0.25, 0.75}, {0.75, 0.75}};
    private static final double LID = 0.875;

    // ================================================================ ce qu'il y a à vendre

    /** Le stock à vendre d'une échoppe (sans les objets volés), regroupé par objet, le plus cher d'abord. */
    private static List<Map.Entry<ItemStack, Integer>> stock(Container stall) {
        Map<Item, Integer> count = new LinkedHashMap<>();
        Map<Item, ItemStack> samples = new LinkedHashMap<>();
        for (int i = 0; i < stall.getContainerSize(); i++) {
            ItemStack s = stall.getItem(i);
            if (s.isEmpty() || fr.colonie.player.Justice.isStolen(s)) continue;
            count.merge(s.getItem(), s.getCount(), Integer::sum);
            samples.putIfAbsent(s.getItem(), s);
        }
        List<Map.Entry<ItemStack, Integer>> out = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : count.entrySet()) out.add(Map.entry(samples.get(e.getKey()), e.getValue()));
        out.sort(Comparator.comparingInt((Map.Entry<ItemStack, Integer> e) -> -Economy.price(e.getKey())));
        return out;
    }

    // ================================================================ l'étal

    /** Met à jour les marchandises posées sur l'étal de ce marchand (appelé à chacun de ses passages). */
    public static void refresh(ColonistEntity npc, ServerLevel sl) {
        NpcRecord r = npc.record();
        BlockPos chest = r.chest();
        if (chest == null || !sl.isLoaded(chest)) return;
        boolean open = r.job() == JobType.MERCHANT && sl.getBlockState(chest).is(Blocks.CHEST)
                && sl.getBlockState(chest.above()).is(BlockTags.STANDING_SIGNS);
        Container c = open ? WorkSite.container(sl, chest) : null;
        List<String> want = new ArrayList<>();
        List<ItemStack> items = new ArrayList<>();
        if (c != null) {
            List<Map.Entry<ItemStack, Integer>> st = stock(c);
            for (int i = 0; i < Math.min(SHOWN, st.size()); i++) {
                ItemStack s = st.get(i).getKey();
                want.add(TAG + ":" + i + ":" + BuiltInRegistries.ITEM.getKey(s.getItem()));
                items.add(s.copyWithCount(1));
            }
        }
        // ce qui est déjà posé : on garde ce qui est juste, on enlève le reste
        List<String> have = new ArrayList<>();
        for (Display.ItemDisplay d : shown(sl, chest)) {
            String key = d.getTags().stream().filter(t -> t.startsWith(TAG + ":")).findFirst().orElse("");
            if (want.contains(key) && !have.contains(key)) have.add(key);
            else d.discard();
        }
        for (int i = 0; i < want.size(); i++) {
            if (!have.contains(want.get(i))) place(sl, chest, i, items.get(i), want.get(i));
        }
    }

    private static List<Display.ItemDisplay> shown(ServerLevel sl, BlockPos chest) {
        return sl.getEntitiesOfClass(Display.ItemDisplay.class, new AABB(chest).inflate(0.1, 0.6, 0.1),
                d -> d.getTags().contains(TAG));
    }

    /** Pose l'image d'un objet sur le couvercle : à plat pour un objet, en petit cube pour un bloc. */
    private static void place(ServerLevel sl, BlockPos chest, int spot, ItemStack shown, String key) {
        boolean block = shown.getItem() instanceof BlockItem;
        float scale = block ? 0.22f : 0.38f;
        CompoundTag tag = new CompoundTag();
        tag.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.ITEM_DISPLAY).toString());
        tag.put("item", shown.save(sl.registryAccess()));
        tag.putString("item_display", block ? "fixed" : "ground");
        CompoundTag tr = new CompoundTag();
        // un objet couché sur le couvercle (quart de tour autour de l'axe X) ; un bloc reste debout
        tr.put("left_rotation", floats(block ? new float[]{0, 0, 0, 1} : new float[]{-0.70710677f, 0, 0, 0.70710677f}));
        tr.put("right_rotation", floats(new float[]{0, 0, 0, 1}));
        tr.put("translation", floats(new float[]{0, 0, 0}));
        tr.put("scale", floats(new float[]{scale, scale, scale}));
        tag.put("transformation", tr);
        Entity e = EntityType.create(tag, sl).orElse(null);
        if (e == null) return;
        double y = chest.getY() + LID + (block ? scale / 2 : 0.01);
        e.moveTo(chest.getX() + SPOTS[spot][0], y, chest.getZ() + SPOTS[spot][1], spot * 90f, 0f);
        e.addTag(TAG);
        e.addTag(key);
        sl.addFreshEntity(e);
    }

    private static ListTag floats(float[] v) {
        ListTag l = new ListTag();
        for (float f : v) l.add(FloatTag.valueOf(f));
        return l;
    }

    /** Retire les images posées sur ce coffre (l'étal ferme, voir {@link Shops}). */
    public static void clear(ServerLevel sl, BlockPos chest) {
        shown(sl, chest).forEach(Entity::discard);
    }

    /** Le coffre d'une échoppe est cassé : on retire ce qui était posé dessus. */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        BlockPos pos = event.getPos();
        BlockPos chest = sl.getBlockState(pos).is(Blocks.CHEST) ? pos
                : sl.getBlockState(pos).is(BlockTags.STANDING_SIGNS) ? pos.below() : null;
        if (chest != null) shown(sl, chest).forEach(Entity::discard);
    }

    // ================================================================ lire le panneau

    /** Clic droit sur le panneau « Échoppe de … » : la liste de ce qui est à vendre, au prix du joueur. */
    @SubscribeEvent
    public static void onClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getHand() != InteractionHand.MAIN_HAND) return;
        ServerLevel sl = p.serverLevel();
        BlockPos pos = event.getPos();
        if (!sl.getBlockState(pos).is(BlockTags.STANDING_SIGNS)) return;
        NpcRecord merchant = owner(sl, pos.below());
        if (merchant == null) return;
        Container c = WorkSite.container(sl, pos.below());
        if (c == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        list(p, merchant, c);
    }

    /** Le marchand qui tient l'échoppe de ce coffre, ou null. */
    @Nullable
    private static NpcRecord owner(ServerLevel sl, BlockPos chest) {
        if (!sl.getBlockState(chest).is(Blocks.CHEST)) return null;
        for (NpcRecord r : NpcRegistry.get(sl.getServer()).all()) {
            if (r.job() == JobType.MERCHANT && chest.equals(r.chest())) return r;
        }
        return null;
    }

    private static void list(ServerPlayer p, NpcRecord merchant, Container stall) {
        List<Map.Entry<ItemStack, Integer>> st = stock(stall);
        if (st.isEmpty()) {
            p.sendSystemMessage(Component.translatable("msg.colonie.stall_list.empty", merchant.firstName())
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        p.sendSystemMessage(Component.translatable("msg.colonie.stall_list.header", merchant.firstName())
                .withStyle(ChatFormatting.GOLD));
        for (Map.Entry<ItemStack, Integer> e : st) {
            int unit = Commerce.buyPrice(p, merchant, merchant.hall(), e.getKey());
            p.sendSystemMessage(Component.translatable("msg.colonie.stall_list.line", e.getValue(),
                    e.getKey().getHoverName(), unit).withStyle(ChatFormatting.YELLOW));
        }
        int pct = (int) Math.round(Commerce.discount(p, merchant) * 100);
        p.sendSystemMessage(Component.translatable("msg.colonie.stall_list.footer", merchant.firstName(), pct,
                Commerce.wallet(p)).withStyle(ChatFormatting.GRAY));
    }
}
