package fr.colonie.client;

import com.mojang.blaze3d.platform.NativeImage;
import fr.colonie.ColonieMod;
import fr.colonie.colony.JobType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * Textures des colons, dessinées à la volée par {@link SkinPainter} et gardées en cache : une par
 * combinaison apparence + métier (les colons qui se ressemblent partagent la même).
 */
public final class SkinFactory {
    private SkinFactory() {}

    private static final Map<Long, ResourceLocation> CACHE = new HashMap<>();

    public static ResourceLocation texture(int look, @Nullable JobType job) {
        return texture(look, jobCode(job));
    }

    /** Tenue d'une classe de joueur (aperçus de l'écran de choix de classe). */
    public static ResourceLocation classTexture(int look, int classOrdinal) {
        return texture(look, SkinPainter.CLASS_BASE + classOrdinal);
    }

    private static ResourceLocation texture(int look, int code) {
        long key = (long) look << 8 | (code + 1);
        ResourceLocation rl = CACHE.get(key);
        if (rl != null) return rl;
        int[] argb = SkinPainter.paint(look, code);
        NativeImage img = new NativeImage(64, 64, true);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int c = argb[y * 64 + x];
                // NativeImage attend de l'ABGR
                img.setPixelRGBA(x, y, (c & 0xFF00FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16);
            }
        }
        rl = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "colonist_skin/" + Long.toHexString(key));
        Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(img));
        CACHE.put(key, rl);
        return rl;
    }

    private static int jobCode(@Nullable JobType job) {
        if (job == null) return SkinPainter.JOB_NONE;
        return switch (job) {
            case LUMBERJACK -> SkinPainter.JOB_LUMBERJACK;
            case MINER -> SkinPainter.JOB_MINER;
            case FARMER, BREEDER -> SkinPainter.JOB_FARMER; // l'éleveur porte la tenue des champs
            case SMITH -> SkinPainter.JOB_SMITH;
            case COOK, MERCHANT, HEALER -> SkinPainter.JOB_COOK; // le marchand et le guérisseur portent le tablier, comme le cuisinier
            case GUARD -> SkinPainter.JOB_GUARD;
            case BUILDER, ENGINEER, ARTISAN -> SkinPainter.JOB_BUILDER; // ingénieur et artisan portent la tenue du bâtisseur
        };
    }
}
