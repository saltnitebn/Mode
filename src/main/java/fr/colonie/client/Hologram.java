package fr.colonie.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import fr.colonie.ColonieMod;
import fr.colonie.build.Blueprint;
import fr.colonie.construction.ConstructionService;
import fr.colonie.core.Reg;
import fr.colonie.core.network.ColonieNetwork;
import fr.colonie.core.network.GuildActionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * L'hologramme du parchemin de chantier (Guilde des bâtisseurs), côté client : le bâtiment commandé apparaît en
 * semi-transparence là où l'on regarde ; rouge si l'emplacement ne convient pas (trop loin de l'hôtel de ville, sur
 * un bâtiment ou un autre chantier, terrain trop inégal). Maj + molette : un quart de tour. Clic droit : on envoie
 * l'emplacement au serveur, qui vérifie tout à nouveau ({@code Guild.place}).
 * <p>
 * La rotation à la molette passe par le changement d'emplacement de la barre d'objets (pure API de Minecraft) :
 * pendant que Maj est enfoncée, la molette ne change pas d'objet mais tourne le bâtiment.
 */
@EventBusSubscriber(modid = ColonieMod.MODID, value = Dist.CLIENT)
public final class Hologram {
    private Hologram() {}

    private static boolean active;
    private static int orderId;
    private static BlockPos hall = BlockPos.ZERO;
    private static int radius, w, d, h;
    private static boolean water;
    private static int rot;
    private static final List<BlockPos> REL = new ArrayList<>();
    private static final List<BlockState> STATES = new ArrayList<>();
    private static final List<BoundingBox> TAKEN = new ArrayList<>();
    private static int lastSlot = -1;
    /** Dernier calcul : origine du plan et validité (pour le rendu et le clic). */
    @Nullable
    private static BlockPos origin;
    private static boolean valid;

    /** Clic droit avec le parchemin : afficher l'hologramme, ou valider l'emplacement s'il est déjà affiché. */
    public static void click(CompoundTag scroll) {
        int id = scroll.getInt("order");
        if (active && orderId == id) {
            confirm();
            return;
        }
        CompoundTag t = new CompoundTag();
        t.putString("op", "hologram");
        t.putLong("hall", scroll.getLong("hall"));
        t.putInt("id", id);
        ColonieNetwork.toServer(new GuildActionPayload(t));
    }

    /** Le plan arrive du serveur. */
    public static void receive(CompoundTag t) {
        orderId = t.getInt("id");
        hall = BlockPos.of(t.getLong("hall"));
        radius = t.getInt("radius");
        w = t.getInt("w");
        d = t.getInt("d");
        h = t.getInt("h");
        water = t.getBoolean("water");
        REL.clear();
        STATES.clear();
        long[] pos = t.getLongArray("pos");
        int[] states = t.getIntArray("states");
        for (int i = 0; i < pos.length && i < states.length; i++) {
            REL.add(BlockPos.of(pos[i]));
            STATES.add(Block.stateById(states[i]));
        }
        TAKEN.clear();
        for (Tag raw : t.getList("taken", Tag.TAG_INT_ARRAY)) {
            int[] a = ((IntArrayTag) raw).getAsIntArray();
            if (a.length == 6) TAKEN.add(new BoundingBox(a[0], a[1], a[2], a[3], a[4], a[5]));
        }
        active = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            lastSlot = mc.player.getInventory().selected;
            mc.player.displayClientMessage(Component.translatable("guild.colonie.hologram.help"), true);
        }
    }

    private static void confirm() {
        Minecraft mc = Minecraft.getInstance();
        if (origin == null || mc.player == null) return;
        if (!valid) {
            mc.player.displayClientMessage(Component.translatable("guild.colonie.place.invalid"), true);
            return;
        }
        CompoundTag t = new CompoundTag();
        t.putString("op", "place");
        t.putLong("hall", hall.asLong());
        t.putInt("id", orderId);
        t.putLong("origin", origin.asLong());
        t.putInt("rot", rot);
        ColonieNetwork.toServer(new GuildActionPayload(t));
        active = false;
    }

    private static Rotation rotation() {
        return Rotation.values()[Math.floorMod(rot, 4)];
    }

    /** Le joueur tient-il le parchemin de cette commande ? */
    private static boolean holding() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        for (ItemStack s : new ItemStack[]{mc.player.getMainHandItem(), mc.player.getOffhandItem()}) {
            if (!s.is(Reg.SITE_SCROLL.get())) continue;
            CompoundTag t = fr.colonie.construction.SiteScrollItem.data(s);
            if (t != null && t.getInt("order") == orderId) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.player == null || mc.level == null) return;
        int slot = mc.player.getInventory().selected;
        if (mc.player.isShiftKeyDown() && lastSlot >= 0 && slot != lastSlot) {
            // Maj + molette : on tourne au lieu de changer d'objet
            int diff = Math.floorMod(slot - lastSlot + 4, 9) - 4;
            rot += diff > 0 ? 1 : -1;
            mc.player.getInventory().selected = lastSlot;
            slot = lastSlot;
        }
        lastSlot = slot;
        if (!holding()) {
            active = false;
            return;
        }
        update(mc);
    }

    /** Où l'on regarde, et l'emplacement convient-il ? */
    private static void update(Minecraft mc) {
        Level level = mc.level;
        HitResult hit = mc.player.pick(64.0, 1.0f, water); // À VÉRIFIER : Entity#pick(double, float, boolean)
        if (!(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) {
            origin = null;
            return;
        }
        BlockPos at = bh.getBlockPos();
        Rotation r = rotation();
        // le plancher du plan (y = 0) remplace le sol, comme sur le serveur
        BlockPos center = new BlockPos(at.getX(), ConstructionService.ground(level, at.getX(), at.getZ()), at.getZ());
        BlockPos o = center.subtract(Blueprint.rotate(new BlockPos(w / 2, 0, d / 2), r));
        origin = o;
        valid = check(level, o, r);
    }

    /** Les mêmes règles que le serveur, en plus simple (le serveur a le dernier mot). */
    private static boolean check(Level level, BlockPos o, Rotation r) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                BlockPos c = o.offset(Blueprint.rotate(new BlockPos(x, 0, z), r));
                double dx = c.getX() - hall.getX(), dz = c.getZ() - hall.getZ();
                if (dx * dx + dz * dz > (double) radius * radius) return false;
                if (Math.abs(dx) <= 3 && Math.abs(dz) <= 3) return false;
                int g = ConstructionService.ground(level, c.getX(), c.getZ());
                BlockState gs = level.getBlockState(new BlockPos(c.getX(), g, c.getZ()));
                boolean wet = !gs.getFluidState().isEmpty();
                if (wet && !water) return false;
                if (!wet && !ConstructionService.natural(gs)) return false;
                for (int y = 1; y <= Math.min(8, h); y++) {
                    if (!ConstructionService.natural(level.getBlockState(new BlockPos(c.getX(), g + y, c.getZ())))) return false;
                }
                min = Math.min(min, g);
                max = Math.max(max, g);
            }
        }
        if (max - min > 3) return false;
        BlockPos a = o.offset(Blueprint.rotate(new BlockPos(-1, 0, -1), r));
        BlockPos b = o.offset(Blueprint.rotate(new BlockPos(w, h, d), r));
        BoundingBox mine = BoundingBox.fromCorners(a, b);
        for (BoundingBox t : TAKEN) if (t.intersects(mine)) return false;
        return true;
    }

    // ------------------------------------------------------------------ rendu

    /** Dessine l'hologramme après les blocs translucides. // À VÉRIFIER : noms de RenderLevelStageEvent (Forge 52). */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (!active || origin == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        // Forge 52 : l'évènement ne donne plus qu'une matrice modèle-vue ; on la remet dans une pile neuve
        PoseStack ps = new PoseStack();
        ps.mulPose(event.getPoseStack());
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Rotation r = rotation();
        float red = valid ? 0.6f : 1.0f, green = valid ? 1.0f : 0.3f, blue = valid ? 0.7f : 0.3f;
        VertexConsumer ghost = new Tint(buffers.getBuffer(Sheets.translucentCullBlockSheet()), red, green, blue, 0.45f);
        MultiBufferSource only = type -> ghost;
        var blocks = mc.getBlockRenderer();
        int n = 0;
        for (int i = 0; i < REL.size() && n < 6000; i++, n++) {
            BlockPos p = origin.offset(Blueprint.rotate(REL.get(i), r));
            BlockState s = STATES.get(i).rotate(r);
            ps.pushPose();
            ps.translate(p.getX() - cam.x, p.getY() - cam.y, p.getZ() - cam.z);
            try {
                // À VÉRIFIER : BlockRenderDispatcher#renderSingleBlock et Sheets.translucentCullBlockSheet()
                blocks.renderSingleBlock(s, ps, only, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            } catch (RuntimeException ignored) {
                // un bloc à rendu spécial : on le saute
            }
            ps.popPose();
        }
        buffers.endBatch(Sheets.translucentCullBlockSheet());
        // le contour de l'emprise, vert ou rouge
        BlockPos a = origin;
        BlockPos b = origin.offset(Blueprint.rotate(new BlockPos(w - 1, h - 1, d - 1), r));
        AABB box = new AABB(Math.min(a.getX(), b.getX()), a.getY(), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1, a.getY() + h, Math.max(a.getZ(), b.getZ()) + 1).move(-cam.x, -cam.y, -cam.z);
        // À VÉRIFIER : LevelRenderer.renderLineBox(PoseStack, VertexConsumer, AABB, r, g, b, a) en 1.21.1
        LevelRenderer.renderLineBox(ps, buffers.getBuffer(RenderType.lines()), box, red, green, blue, 1.0f);
        buffers.endBatch(RenderType.lines());
    }

    /**
     * Les sommets passent par ici : on multiplie leur couleur (teinte verte ou rouge) et leur opacité.
     * // À VÉRIFIER : méthodes de VertexConsumer en 1.21 (addVertex, setColor, setUv, setUv1, setUv2, setNormal).
     */
    private record Tint(VertexConsumer in, float r, float g, float b, float a) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            in.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            in.setColor((int) (red * r), (int) (green * g), (int) (blue * b), (int) (alpha * a));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            in.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            in.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            in.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            in.setNormal(x, y, z);
            return this;
        }
    }
}
