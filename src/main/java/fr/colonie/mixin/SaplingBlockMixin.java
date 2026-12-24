package fr.colonie.mixin;

import fr.colonie.core.ColonieConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * La forêt repousse lentement : une pousse ne profite que d'un tick de croissance sur N (config {@code lenteurArbres}).
 * Seule la pousse naturelle passe par ici : la poudre d'os et la main verte du paysan ne sont pas ralenties.
 * (L'événement SaplingGrowTreeEvent de Forge 52 ne convient pas : il n'est envoyé que pour les arbres géants.)
 */
@Mixin(SaplingBlock.class)
public abstract class SaplingBlockMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void colonie$slowGrowth(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (random.nextInt(ColonieConfig.TREE_GROWTH_SLOWDOWN.get()) != 0) ci.cancel();
    }
}
