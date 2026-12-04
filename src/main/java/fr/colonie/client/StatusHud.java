package fr.colonie.client;

import fr.colonie.player.Gift;
import fr.colonie.player.PlayerProfile;
import fr.colonie.player.Status;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Les fenêtres « système », bleues et translucides, en haut de l'écran (compétence améliorée, niveau
 * supérieur, titre obtenu…), et l'Œil du Sage : la fiche de la créature visée, près du viseur.
 */
public final class StatusHud {
    private StatusHud() {}

    private static final int BACK = 0xC0102236, BORDER = 0xFF79CFFF, TEXT = 0xE8F6FF;
    private static final long FADE_IN = 200, FADE_OUT = 500;

    private record Notice(Component text, boolean big, long start) {
        long life() {
            return big ? 5000 : 3000;
        }
    }

    private static final Deque<Notice> QUEUE = new ArrayDeque<>();
    private static final List<Notice> SHOWN = new ArrayList<>();

    public static void push(Component text, boolean big) {
        QUEUE.add(new Notice(text, big, 0));
        while (QUEUE.size() > 8) QUEUE.poll();
    }

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) return;
        notices(g, mc.font);
        sageEye(g, mc);
    }

    // ---------- fenêtres système ----------

    private static void notices(GuiGraphics g, Font font) {
        long now = Util.getMillis();
        SHOWN.removeIf(n -> now - n.start > n.life() + FADE_OUT);
        while (SHOWN.size() < 3 && !QUEUE.isEmpty()) {
            Notice n = QUEUE.poll();
            SHOWN.add(new Notice(n.text, n.big, now + SHOWN.size() * 150L));
        }
        int y = 34;
        for (Notice n : SHOWN) {
            long t = now - n.start;
            if (t < 0) continue;
            float a = t < FADE_IN ? t / (float) FADE_IN : t > n.life() ? 1 - (t - n.life()) / (float) FADE_OUT : 1;
            a = Math.max(0.05f, Math.min(1, a));
            float scale = n.big ? 1.25f : 1f;
            int tw = (int) (font.width(n.text) * scale);
            int bw = tw + 20, bh = (int) (9 * scale) + 10;
            int x = (g.guiWidth() - bw) / 2;
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.fill(x, y, x + bw, y + bh, fade(BACK, a));
            g.renderOutline(x, y, bw, bh, fade(BORDER, a));
            g.fill(x + 2, y + 2, x + 6, y + 3, fade(BORDER, a));
            g.fill(x + bw - 6, y + bh - 3, x + bw - 2, y + bh - 2, fade(BORDER, a));
            g.pose().translate(x + 10, y + 5, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, n.text, 0, 0, fade(0xFF000000 | TEXT, a), false);
            g.pose().popPose();
            y += bh + 4;
        }
    }

    private static int fade(int argb, float a) {
        int alpha = (int) (((argb >>> 24) & 0xFF) * a);
        return (Math.max(5, alpha) << 24) | (argb & 0xFFFFFF);
    }

    // ---------- Œil du Sage ----------

    private static void sageEye(GuiGraphics g, Minecraft mc) {
        PlayerProfile p = ClientHooks.profile();
        if (!p.hasGift(Gift.SAGE_EYE) || mc.screen != null) return;
        LivingEntity target = target(mc, 24);
        if (target == null) return;
        Font font = mc.font;
        int lvl = Status.creatureLevel(target);
        int mine = p.heroLevel();
        int color = lvl >= mine + 10 ? 0xFF5050 : lvl > mine + 3 ? 0xFF9A40 : lvl >= mine - 3 ? 0xFFE070 : 0x80FF80;
        Component name = ColonieGui.ellipsize(font, target.getDisplayName(), 150);
        Component level = Component.translatable("status.colonie.eye.level", lvl);
        Component stats = Component.translatable("status.colonie.eye.stats", String.format("%.1f", Status.attack(target)), target.getArmorValue());
        int w = Math.max(90, Math.max(font.width(name) + font.width(level) + 14, font.width(stats) + 10));
        int x = Math.min(g.guiWidth() / 2 + 14, g.guiWidth() - w - 4), y = g.guiHeight() / 2 - 32;
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        g.fill(x, y, x + w, y + 42, BACK);
        g.renderOutline(x, y, w, 42, BORDER);
        g.drawString(font, name, x + 5, y + 4, 0xFFFFFFFF, false);
        g.drawString(font, level, x + w - 5 - font.width(level), y + 4, 0xFF000000 | color, false);
        float ratio = Math.max(0, Math.min(1, target.getHealth() / Math.max(1, target.getMaxHealth())));
        g.fill(x + 5, y + 16, x + w - 5, y + 21, 0xFF3A1010);
        g.fill(x + 5, y + 16, x + 5 + (int) ((w - 10) * ratio), y + 21, 0xFFD23C3C);
        String hp = Math.round(target.getHealth()) + " / " + Math.round(target.getMaxHealth());
        g.drawString(font, hp, x + w - 5 - font.width(hp), y + 23, 0xFFFFC8C8, false);
        g.drawString(font, stats, x + 5, y + 32, 0xFFBFE6FF, false);
        g.pose().popPose();
    }

    private static LivingEntity target(Minecraft mc, double range) {
        Entity me = mc.getCameraEntity();
        if (me == null) return null;
        Vec3 eye = me.getEyePosition();
        Vec3 look = me.getViewVector(1f);
        Vec3 end = eye.add(look.scale(range));
        var block = me.pick(range, 1f, false);
        double max = block.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? range * range : block.getLocation().distanceToSqr(eye);
        AABB box = me.getBoundingBox().expandTowards(look.scale(range)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(me, eye, end, box,
                e -> e instanceof LivingEntity && e != mc.player && !e.isSpectator() && !e.isInvisible(), max);
        return hit != null && hit.getEntity() instanceof LivingEntity le && le.isAlive() ? le : null;
    }
}
