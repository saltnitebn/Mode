package fr.colonie.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.colonie.ColonieMod;
import fr.colonie.transport.CartEntity;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;

/**
 * Le rendu de la charrette et du carrosse : un plateau de planches sur deux grandes roues, deux brancards vers
 * l'avant ; le carrosse a en plus une caisse fermée avec un toit. Les coffres posés sur la charrette se voient.
 */
public class CartRenderer extends EntityRenderer<CartEntity> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "cart"), "main");
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(ColonieMod.MODID, "textures/entity/cart.png");

    private final ModelPart root;
    private final ModelPart cabin;
    private final BlockRenderDispatcher blocks;

    public CartRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.root = ctx.bakeLayer(LAYER);
        this.cabin = root.getChild("cabin");
        this.blocks = ctx.getBlockRenderDispatcher();
        this.shadowRadius = 0.9f;
    }

    /**
     * Le modèle, en seizièmes de bloc (y vers le bas, le sol à y = 24, l'avant vers -z) : texture de 128 × 128,
     * planches claires en haut, bois sombre (roues, brancards) en bas.
     */
    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        // le plateau et ses ridelles
        root.addOrReplaceChild("bed", CubeListBuilder.create().texOffs(0, 0).addBox(-10f, 0f, -14f, 20, 2, 28),
                PartPose.offset(0f, 14f, 0f));
        root.addOrReplaceChild("side_l", CubeListBuilder.create().texOffs(0, 32).addBox(-10f, -5f, -14f, 1, 5, 28),
                PartPose.offset(0f, 14f, 0f));
        root.addOrReplaceChild("side_r", CubeListBuilder.create().texOffs(0, 32).addBox(9f, -5f, -14f, 1, 5, 28),
                PartPose.offset(0f, 14f, 0f));
        root.addOrReplaceChild("front", CubeListBuilder.create().texOffs(60, 32).addBox(-9f, -5f, -14f, 18, 5, 1),
                PartPose.offset(0f, 14f, 0f));
        root.addOrReplaceChild("back", CubeListBuilder.create().texOffs(60, 32).addBox(-9f, -5f, 13f, 18, 5, 1),
                PartPose.offset(0f, 14f, 0f));
        // les roues (de part et d'autre, sous le milieu du plateau) et l'essieu
        root.addOrReplaceChild("wheel_l", CubeListBuilder.create().texOffs(0, 72).addBox(-1f, -6f, -6f, 2, 12, 12),
                PartPose.offset(-11.5f, 18f, 2f));
        root.addOrReplaceChild("wheel_r", CubeListBuilder.create().texOffs(0, 72).addBox(-1f, -6f, -6f, 2, 12, 12),
                PartPose.offset(11.5f, 18f, 2f));
        root.addOrReplaceChild("axle", CubeListBuilder.create().texOffs(0, 100).addBox(-12f, -1f, -1f, 24, 2, 2),
                PartPose.offset(0f, 18f, 2f));
        // les brancards, vers la bête
        root.addOrReplaceChild("shaft_l", CubeListBuilder.create().texOffs(40, 72).addBox(-0.5f, -0.5f, -20f, 1, 1, 20),
                PartPose.offset(-6f, 15f, -14f));
        root.addOrReplaceChild("shaft_r", CubeListBuilder.create().texOffs(40, 72).addBox(-0.5f, -0.5f, -20f, 1, 1, 20),
                PartPose.offset(6f, 15f, -14f));
        // la caisse du carrosse : parois, toit, banquette du cocher
        root.addOrReplaceChild("cabin", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-9f, -30f, -9f, 18, 30, 1)
                        .texOffs(0, 0).addBox(-9f, -30f, 12f, 18, 30, 1)
                        .texOffs(64, 0).addBox(-10f, -30f, -9f, 1, 30, 22)
                        .texOffs(64, 0).addBox(9f, -30f, -9f, 1, 30, 22)
                        .texOffs(0, 100).addBox(-11f, -32f, -11f, 22, 2, 26)
                        .texOffs(60, 40).addBox(-8f, -6f, -14f, 16, 2, 4),
                PartPose.offset(0f, 14f, 0f));
        return LayerDefinition.create(mesh, 128, 128);
    }

    @Override
    public void render(CartEntity cart, float yaw, float partialTicks, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180f - yaw));
        float size = CartEntity.scale(cart.kind());
        pose.scale(size, size, size);
        pose.pushPose();
        pose.scale(-1f, -1f, 1f);
        pose.translate(0f, -1.5f, 0f);
        cabin.visible = cart.coach();
        root.render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        // les coffres posés sur le plateau : l'un derrière l'autre sur la charrette ; sur les grandes voitures, en
        // rangées de six (deux de front, trois de long), empilées
        boolean big = cart.chests() > 2;
        for (int i = 0; i < cart.chests(); i++) {
            pose.pushPose();
            if (big) {
                int layer = i / 6, k = i % 6;
                pose.translate(k % 2 == 0 ? -0.6f : 0.05f, 0.65f + layer * 0.55f, -0.85f + (k / 2) * 0.57f);
                pose.scale(0.55f, 0.55f, 0.55f);
            } else {
                pose.translate(-0.4f, 0.65f, i == 0 ? -0.75f : 0.05f);
                pose.scale(0.8f, 0.8f, 0.8f);
            }
            blocks.renderSingleBlock(Blocks.CHEST.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        pose.popPose();
        super.render(cart, yaw, partialTicks, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(CartEntity cart) {
        return TEXTURE;
    }
}
