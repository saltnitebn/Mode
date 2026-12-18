package fr.colonie.transport;

import fr.colonie.ColonieMod;
import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * La charrette ou le carrosse en objet : clic droit sur le sol pour poser la voiture, tournée comme le joueur ; clic
 * droit sur un cheval, un âne, une mule ou un chameau pour la poser derrière lui, déjà attelée.
 */
@EventBusSubscriber(modid = ColonieMod.MODID)
public class CartItem extends Item {
    private final int kind;

    public CartItem(int kind, Properties props) {
        super(props);
        this.kind = kind;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        if (!(level instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
        BlockPos at = ctx.getClickedPos().relative(ctx.getClickedFace());
        CartEntity cart = new CartEntity(Reg.CART_ENTITY.get(), sl);
        cart.setKind(kind);
        if (ctx.getPlayer() != null) cart.setOwner(ctx.getPlayer().getUUID());
        cart.setChests(1); // la charrette est faite avec un coffre (voir sa recette), qui la suit quand on l'agrandit ; le carrosse n'en a pas
        cart.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, ctx.getPlayer() == null ? 0f : ctx.getPlayer().getYRot(), 0f);
        if (!sl.noCollision(cart, cart.getBoundingBox())) return InteractionResult.FAIL;
        sl.addFreshEntity(cart);
        if (ctx.getPlayer() == null || !ctx.getPlayer().getAbilities().instabuild) ctx.getItemInHand().shrink(1);
        if (ctx.getPlayer() != null) ctx.getPlayer().displayClientMessage(Component.translatable("msg.colonie.cart_how"), true);
        return InteractionResult.CONSUME;
    }

    /**
     * Clic droit sur une bête de trait avec la voiture en main : la voiture se pose derrière elle, attelée. Sans cela, le
     * clic ferait monter en selle (ou ouvrirait l'inventaire de la bête), et l'objet ne servirait à rien.
     */
    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        ItemStack held = event.getItemStack();
        if (!(held.getItem() instanceof CartItem item) || !(event.getTarget() instanceof AbstractHorse animal)) return;
        if (animal.isBaby() || animal.isVehicle()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Player player = event.getEntity();
        CartEntity cart = new CartEntity(Reg.CART_ENTITY.get(), sl);
        cart.setKind(item.kind);
        cart.setOwner(player.getUUID());
        cart.setChests(1);
        float yaw = animal.getYRot();
        double back = 2.8 * CartEntity.scale(item.kind);
        Vec3 behind = animal.position().add(Vec3.directionFromRotation(0, yaw).scale(-back));
        cart.moveTo(behind.x, animal.getY(), behind.z, yaw, 0f);
        if (!sl.noCollision(cart, cart.getBoundingBox())) {
            // pas la place derrière : on essaie devant, la bête viendra se mettre au bout des brancards
            Vec3 front = animal.position().add(Vec3.directionFromRotation(0, yaw).scale(back));
            cart.moveTo(front.x, animal.getY(), front.z, yaw + 180f, 0f);
            if (!sl.noCollision(cart, cart.getBoundingBox())) {
                player.displayClientMessage(Component.translatable("msg.colonie.cart_no_room"), true);
                return;
            }
        }
        sl.addFreshEntity(cart);
        if (!player.getAbilities().instabuild) held.shrink(1);
        cart.hitchTo(animal, player);
    }
}
