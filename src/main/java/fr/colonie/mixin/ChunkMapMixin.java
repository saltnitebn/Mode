package fr.colonie.mixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.BooleanSupplier;

/**
 * Quitter la partie pendant que le jeu génère du terrain (une ville ou une route en chantier au loin) le bloquait
 * pour toujours sur « Sauvegarde du monde » : à l'arrêt, le déchargement a un temps illimité et redemande sans fin
 * un chunk que la génération, qui attend le même fil, ne peut pas rendre. On lui laisse la main régulièrement.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    @Shadow
    @Final
    ServerLevel level;

    @ModifyVariable(method = "processUnloads", at = @At("HEAD"), argsOnly = true)
    private BooleanSupplier colonie$breathe(BooleanSupplier hasTime) {
        if (level.getServer().isRunning()) return hasTime;
        long end = System.nanoTime() + 50_000_000L;
        return () -> System.nanoTime() < end && hasTime.getAsBoolean();
    }
}
