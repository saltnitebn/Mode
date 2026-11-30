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
    private static final ResourceLocation LUMBERJACK = tex("colonist_lumberjack");
    private static final ResourceLocation MINER = tex("colonist_miner");
    private static final ResourceLocation FARMER = tex("colonist_farmer");

    public ColonistRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5f);
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "textures/entity/" + name + ".png");
    }

    @Override
    public ResourceLocation getTextureLocation(ColonistEntity entity) {
        JobType job = entity.getJob();
        if (job == null) return DEFAULT;
        return switch (job) {
            case LUMBERJACK -> LUMBERJACK;
            case MINER -> MINER;
            case FARMER -> FARMER;
        };
    }
}
