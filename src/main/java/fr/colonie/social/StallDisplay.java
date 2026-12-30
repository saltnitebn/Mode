package fr.colonie.social;

import fr.colonie.ColonieMod;
import fr.colonie.ai.WorkSite;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.npc.NpcRecord;
import fr.colonie.npc.NpcRegistry;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Voir ce que le marchand vend, sans ouvrir son coffre :
 * <ul>
 *   <li>sur l'étal : les (au plus) quatre marchandises les plus chères sont posées sur le couvercle du coffre,
 *   à côté du panneau du métier. Ce ne sont que des images (des entités d'affichage, sans boîte de
 *   collision, qu'on ne peut ni ramasser ni casser) : rien n'est sorti du coffre, rien n'est créé.
 *   Elles suivent le stock à chaque passage du marchand ;</li>
 *   <li>en cliquant sur la balance, le panneau ou le coffre : l'écran d'échange (voir {@link TradeMenu}).</li>
 * </ul>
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

    // ================================================================ l'étal

    /** Met à jour les marchandises posées sur l'étal de ce marchand (appelé à chacun de ses passages). */
    public static void refresh(ColonistEntity npc, ServerLevel sl) {
        NpcRecord r = npc.record();
        BlockPos chest = r.chest();
        if (chest == null || !sl.isLoaded(chest)) return;
        boolean open = Trades.shopkeeper(r) && sl.getBlockState(chest).is(Blocks.CHEST)
                && sl.getBlockState(chest.above()).is(BlockTags.STANDING_SIGNS);
        Container c = open ? WorkSite.container(sl, chest) : null;
        List<String> want = new ArrayList<>();
        List<ItemStack> items = new ArrayList<>();
        if (c != null) {
            List<Trades.Ware> st = Trades.wares(sl, r, c);
            for (int i = 0; i < Math.min(SHOWN, st.size()); i++) {
                ItemStack s = st.get(i).sample();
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

    // ================================================================ cliquer sur l'étal

    /**
     * Clic droit sur le panneau, le coffre ou la table de métier d'une échoppe ouverte : l'écran d'échange, comme sur la
     * balance. Le coffre d'une ville ne s'ouvre qu'accroupi (et se servir est un vol) ; dans sa colonie, le joueur ouvre
     * le coffre normalement.
     */
    @SubscribeEvent
    public static void onClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.isSecondaryUseActive()) return;
        ServerLevel sl = p.serverLevel();
        BlockPos pos = event.getPos();
        boolean sign = sl.getBlockState(pos).is(BlockTags.STANDING_SIGNS);
        BlockPos stall = sign ? pos.below() : pos;
        if (!fr.colonie.colony.TownLife.isStall(sl, stall)) return;
        NpcRecord keeper = Shops.keeper(sl, stall);
        if (keeper == null) return;
        if (!sign) {
            var c = keeper.hall() == null ? null : fr.colonie.colony.ColonyData.get(sl).colony(keeper.hall());
            if (c == null || !c.npcOwned || p.isCreative() && p.hasPermissions(2) && !sl.getBlockState(stall).is(Blocks.CHEST)) return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() == InteractionHand.MAIN_HAND) TradeMenu.send(p, stall, Component.empty());
    }
}
