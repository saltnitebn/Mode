package fr.colonie.client;

import fr.colonie.npc.ColonistEntity;
import fr.colonie.ColonieMod;
import fr.colonie.colony.JobType;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

public class ColonistRenderer extends HumanoidMobRenderer<ColonistEntity, HumanoidModel<ColonistEntity>> {
    private static final ResourceLocation DEFAULT = tex("colonist");
    private static final java.util.Map<JobType, ResourceLocation> TEXTURES = new java.util.EnumMap<>(JobType.class);

    public ColonistRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5f);
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "textures/entity/" + name + ".png");
    }

    /** Vrai pendant le dessin du portrait d'une fiche : pas d'étiquette de nom. */
    public static boolean portrait;

    @Override
    protected boolean shouldShowName(ColonistEntity entity) {
        return !portrait && super.shouldShowName(entity);
    }

    @Override
    public ResourceLocation getTextureLocation(ColonistEntity entity) {
        JobType job = entity.getJob();
        if (job == null) return DEFAULT;
        return TEXTURES.computeIfAbsent(job, j -> tex("colonist_" + j.id()));
    }
}
