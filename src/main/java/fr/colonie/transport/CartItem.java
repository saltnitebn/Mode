package fr.colonie.transport;

import fr.colonie.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** La charrette ou le carrosse en objet : clic droit sur le sol pour poser la voiture, tournée comme le joueur. */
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
        return InteractionResult.CONSUME;
    }
}
