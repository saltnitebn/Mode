package fr.colonie.construction;

import fr.colonie.colony.ColonyData;
import fr.colonie.colony.JobType;
import fr.colonie.core.Reg;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.GuildHologramPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Le « Parchemin de chantier », remis au joueur après une commande à la Guilde des bâtisseurs. Clic droit : le
 * bâtiment apparaît en hologramme là où l'on regarde (Maj + molette : le tourner d'un quart de tour) ; clic droit
 * encore : l'emplacement est validé (ou refusé : trop loin de l'hôtel de ville, sur un bâtiment, terrain trop
 * inégal) et le parchemin est rendu à la Guilde. L'hologramme est dessiné côté client ({@code client.Hologram}).
 */
public class SiteScrollItem extends Item {
    public SiteScrollItem(Properties properties) {
        super(properties);
    }

    /** Le parchemin d'une commande. */
    public static ItemStack create(ColonyData.Colony c, ProjectOrder o) {
        ItemStack s = new ItemStack(Reg.SITE_SCROLL.get());
        CompoundTag t = new CompoundTag();
        t.putLong("hall", c.hall.asLong());
        t.putInt("order", o.id);
        t.putString("type", o.type.id);
        if (o.job != null) t.putString("job", o.job.id());
        t.putInt("level", o.level);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return s;
    }

    /** Les données du parchemin (hôtel de ville, n° de commande), ou null. */
    @Nullable
    public static CompoundTag data(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        if (d == null) return null;
        CompoundTag t = d.copyTag();
        return t.contains("order") ? t : null;
    }

    public static boolean holds(ServerPlayer sp, int orderId) {
        for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
            ItemStack s = sp.getInventory().getItem(i);
            CompoundTag t = s.is(Reg.SITE_SCROLL.get()) ? data(s) : null;
            if (t != null && t.getInt("order") == orderId) return true;
        }
        return false;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        CompoundTag t = data(stack);
        if (t == null) return InteractionResultHolder.pass(stack);
        // le client montre l'hologramme puis envoie l'emplacement choisi ; le serveur vérifie tout
        if (level.isClientSide) fr.colonie.client.Hologram.click(t);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    // À VÉRIFIER : signature 1.21.1 de Item#appendHoverText (avec Item.TooltipContext)
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CompoundTag t = data(stack);
        if (t == null) return;
        BuildingType type = BuildingType.byId(t.getString("type"));
        JobType job = t.contains("job") ? JobType.byName(t.getString("job")) : null;
        if (type != null) {
            tooltip.add(Component.translatable("guild.colonie.order_name", type.displayName(job), t.getInt("level"))
                    .withStyle(ChatFormatting.GOLD));
        }
        tooltip.add(Component.translatable("item.colonie.site_scroll.tip").withStyle(ChatFormatting.GRAY));
    }

    // ================================================================ côté serveur

    /** Les messages du parchemin et de la Table des plans. */
    public static void handle(ServerPlayer sp, CompoundTag t) {
        String op = t.getString("op");
        if (!op.equals("hologram") && !op.equals("place")) {
            Guild.handle(sp, t);
            return;
        }
        ServerLevel level = sp.serverLevel();
        ColonyData.Colony c = ColonyData.get(level).colony(BlockPos.of(t.getLong("hall")));
        if (c == null || c.npcOwned || !c.isLord(sp.getUUID())) return;
        ProjectOrder o = Guild.byId(c, t.getInt("id"));
        if (o == null || o.status != ProjectOrder.Status.PAYE || o.pos != null) {
            sp.displayClientMessage(Component.translatable("guild.colonie.place.already").withStyle(ChatFormatting.RED), true);
            return;
        }
        if (op.equals("hologram")) {
            CompoundTag h = Guild.hologram(level, c, o);
            if (h != null) ColonieNetwork.toPlayer(sp, new GuildHologramPayload(h));
            return;
        }
        BlockPos origin = BlockPos.of(t.getLong("origin"));
        if (origin.distSqr(sp.blockPosition()) > 96 * 96) return;
        Rotation rot = Rotation.values()[Math.floorMod(t.getInt("rot"), 4)];
        String err = Guild.place(level, c, o, origin, rot);
        if (err != null) {
            sp.displayClientMessage(Component.translatable(err).withStyle(ChatFormatting.RED), true);
            return;
        }
        // le parchemin est rendu à la Guilde
        for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
            ItemStack s = sp.getInventory().getItem(i);
            CompoundTag d = s.is(Reg.SITE_SCROLL.get()) ? data(s) : null;
            if (d != null && d.getInt("order") == o.id) {
                s.shrink(1);
                break;
            }
        }
        sp.sendSystemMessage(Component.translatable("guild.colonie.placed", o.displayName(), o.pos.toShortString())
                .withStyle(ChatFormatting.GREEN));
        if (Guild.builders(level, c) == 0) {
            sp.sendSystemMessage(Component.translatable("guild.colonie.no_builder").withStyle(ChatFormatting.GOLD));
        }
    }
}
