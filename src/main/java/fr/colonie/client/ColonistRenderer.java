package fr.colonie.client;

import com.mojang.blaze3d.vertex.PoseStack;
import fr.colonie.ColonieMod;
import fr.colonie.npc.Appearance;
import fr.colonie.npc.ColonistEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Rendu des colons : modèle de joueur (bras fins pour les femmes, couches extérieures pour chapeaux,
 * tabliers, capes) et peau dessinée selon l'apparence et le métier ({@link SkinFactory}). Rendu autonome :
 * rien n'est modifié dans le rendu des joueurs (compatible OptiFine et mods de capes).
 */
public class ColonistRenderer extends HumanoidMobRenderer<ColonistEntity, PlayerModel<ColonistEntity>> {
    private static final ResourceLocation DEFAULT = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "textures/entity/colonist.png");

    private final PlayerModel<ColonistEntity> wide;
    private final PlayerModel<ColonistEntity> slim;

    /** Vrai pendant le dessin du portrait d'une fiche : pas d'étiquette de nom. */
    public static boolean portrait;

    public ColonistRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
        this.wide = this.model;
        this.slim = new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
    }

    @Override
    public void render(ColonistEntity entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        int look = entity.getLook();
        this.model = (look & Appearance.VALID) != 0 && Appearance.female(look) ? slim : wide;
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    @Override
    protected boolean shouldShowName(ColonistEntity entity) {
        return !portrait && super.shouldShowName(entity);
    }

    @Override
    public ResourceLocation getTextureLocation(ColonistEntity entity) {
        int look = entity.getLook();
        if ((look & Appearance.VALID) == 0) return DEFAULT;
        if (entity.previewClass >= 0) return SkinFactory.classTexture(look, entity.previewClass);
        return SkinFactory.texture(look, entity.getJob());
    }
}
