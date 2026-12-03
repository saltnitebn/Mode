package fr.colonie.client;

import fr.colonie.core.Reg;
import fr.colonie.core.network.ChooseClassPayload;
import fr.colonie.npc.Appearance;
import fr.colonie.npc.ColonistEntity;
import fr.colonie.player.Ability;
import fr.colonie.player.PlayerClass;
import fr.colonie.player.PlayerProfile;
import fr.colonie.skills.Skill;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Choix de la classe, à l'arrivée dans un nouveau monde : décor de château au crépuscule, une carte par
 * classe (personnage en tenue, accroche, mana et compétences de départ, style de jeu) et un bouton
 * « Choisir » à sa couleur. Le choix est définitif : « Choisir » puis « Confirmer ».
 * <p>
 * L'écran est dessiné sur une toile virtuelle de 960 × 540, mise à l'échelle de la fenêtre (nette en 1080p
 * quelle que soit l'échelle d'interface).
 */
public class ClassChoiceScreen extends ColonieScreen {
    private static final int VW = 960, VH = 540;
    private static final int CW = 88, CH = 292, GAP = 5, CARD_Y = 118;
    private static final ResourceLocation BACKGROUND =
            ResourceLocation.fromNamespaceAndPath(fr.colonie.ColonieMod.MODID, "textures/gui/class_choice_bg.png");
    private static final ResourceLocation FRAME_OPEN = sprite("frame_open");
    private static final ResourceLocation CARD = sprite("card");
    private static final ResourceLocation CLASS_RIBBON = sprite("class_ribbon");
    private static final ResourceLocation CLASS_BUTTON = sprite("class_button");
    private static final ResourceLocation PLAQUE = sprite("plaque");
    private static final ResourceLocation BANNER = sprite("hanging_banner");
    private static final ResourceLocation INFO_BOX = sprite("info_box");

    /** Apparence des personnages d'aperçu : teint, cheveux, coupe, barbe, yeux. */
    private static final int[][] LOOKS = {
            {2, 1, 0, 2, 1}, {1, 2, 1, 0, 2}, {1, 6, 2, 2, 3}, {2, 2, 1, 0, 1}, {3, 0, 1, 0, 0},
            {4, 0, 0, 3, 0}, {1, 3, 1, 2, 4}, {3, 1, 0, 1, 1}, {2, 4, 2, 0, 2}, {3, 0, 2, 3, 1},
    };

    private final PlayerClass[] classes = PlayerClass.values();
    private final ColonistEntity[] figures = new ColonistEntity[classes.length];
    private final float[] cardGlow = new float[classes.length];
    private final float[] buttonGlow = new float[classes.length];
    private float backGlow;
    private long lastFrame;
    /** Classe en attente de confirmation, ou -1. */
    private int confirming = -1;

    private double scale, ox, oy;

    public ClassChoiceScreen() {
        super(Component.translatable("screen.colonie.class_choice"));
    }

    private static ResourceLocation sprite(String name) {
        return ResourceLocation.fromNamespaceAndPath(fr.colonie.ColonieMod.MODID, name);
    }

    @Override
    protected void init() {
        // échelle : la toile tient dans l'écran ; en pixels réels, un multiple entier (ou demi) quand c'est possible
        double gui = Minecraft.getInstance().getWindow().getGuiScale();
        double f = Math.min(width / (double) VW, height / (double) VH);
        double real = f * gui;
        if (real >= 2) real = Math.floor(real);
        else if (real >= 1) real = Math.floor(real * 2) / 2;
        scale = real / gui;
        ox = (width - VW * scale) / 2;
        oy = (height - VH * scale) / 2;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && figures[0] == null) {
            for (int i = 0; i < classes.length; i++) figures[i] = makeFigure(i);
        }
    }

    /** Personnage d'aperçu (non ajouté au monde) : tenue et objet de sa classe. */
    private ColonistEntity makeFigure(int i) {
        ColonistEntity e = Reg.COLONIST.get().create(Minecraft.getInstance().level);
        if (e == null) return null;
        int[] l = LOOKS[i];
        e.previewClass = i;
        e.setPreviewLook(Appearance.sync(Appearance.pack(l[0], l[1], l[2], l[3], l[4], 0), false, Appearance.STAGE_ADULT, 0, 0, 0));
        ItemStack hand = new ItemStack(switch (classes[i]) {
            case SWORDSMAN -> Items.IRON_SWORD;
            case ARCHER -> Items.BOW;
            case MAGE -> Items.BLAZE_ROD;
            case PRIEST -> Items.BOOK;
            case THIEF -> Items.IRON_SWORD;
            case MERCHANT -> Items.EMERALD;
            case SMITH -> Items.MACE;
            case FARMER -> Items.IRON_HOE;
            case BARD -> Items.GOAT_HORN;
            case BRIGAND -> Items.IRON_AXE;
        });
        e.setItemSlot(EquipmentSlot.MAINHAND, hand);
        if (classes[i] == PlayerClass.SWORDSMAN) e.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        return e;
    }

    // ---------------------------------------------------------------- géométrie (toile virtuelle)

    private static int cardX(int i) {
        int n = PlayerClass.values().length;
        int total = n * CW + (n - 1) * GAP;
        return (VW - total) / 2 + i * (CW + GAP);
    }

    private static boolean in(double x, double y, int x0, int y0, int w, int h) {
        return x >= x0 && x < x0 + w && y >= y0 && y < y0 + h;
    }

    private double vx(double mouseX) {
        return (mouseX - ox) / scale;
    }

    private double vy(double mouseY) {
        return (mouseY - oy) / scale;
    }

    private static final int BACK_X = 34, BACK_Y = 430, BACK_W = 150, BACK_H = 34;

    // ---------------------------------------------------------------- dessin

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        long now = Util.getMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        double mx = vx(mouseX), my = vy(mouseY);

        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale((float) scale, (float) scale, 1f);

        // décor et cadre
        g.blit(BACKGROUND, 10, 10, VW - 20, VH - 20, 0, 0, 624, 351, 624, 351);
        g.fillGradient(10, VH - 220, VW - 10, VH - 10, ColonieTheme.alpha(ColonieTheme.DEEP, 0), ColonieTheme.alpha(ColonieTheme.DEEP, 0xA0));
        scaled(g, FRAME_OPEN, 2, 2, VW - 4, VH - 4, 2);
        scaled(g, BANNER, 36, 8, 72, 105, 3);
        scaled(g, BANNER, VW - 108, 8, 72, 105, 3);

        // titre
        scaled(g, PLAQUE, VW / 2 - 225, 16, 450, 66, 3);
        Component title = Component.translatable("screen.colonie.class_title").withStyle(ChatFormatting.BOLD);
        text(g, title, VW / 2f, 37, 3f, ColonieTheme.DARK_WOOD, false);
        text(g, Component.translatable("screen.colonie.class_subtitle"), VW / 2f, 92, 1.5f, ColonieTheme.ON_WOOD, true);

        // cartes
        List<FormattedCharSequence> tip = null;
        for (int i = 0; i < classes.length; i++) {
            int x = cardX(i);
            boolean hot = in(mx, my, x, CARD_Y, CW, CH);
            cardGlow[i] += ((hot || confirming == i ? 1f : 0f) - cardGlow[i]) * Math.min(1f, dt * 10f);
            int btnX = x + 9, btnY = CARD_Y + CH - 34, btnW = CW - 18, btnH = 24;
            boolean btnHot = in(mx, my, btnX, btnY - Math.round(cardGlow[i] * 4), btnW, btnH);
            buttonGlow[i] += ((btnHot ? 1f : 0f) - buttonGlow[i]) * Math.min(1f, dt * 14f);
            drawCard(g, i, x, CARD_Y - Math.round(cardGlow[i] * 4), now);
            if (hot && !btnHot && my < CARD_Y + CH - 40) tip = abilitiesTip(classes[i]);
        }

        // encart d'information
        int bx = 290, by = 428, bw = 520, bh = 48;
        scaled(g, INFO_BOX, bx, by, bw, bh, 2);
        g.pose().pushPose();
        g.pose().translate(bx + 12, by + 10, 0);
        g.pose().scale(3f, 3f, 1f);
        g.blitSprite(ColonieGui.ICON_COIN, 0, 0, 9, 9);
        g.pose().popPose();
        text(g, Component.literal("i").withStyle(ChatFormatting.BOLD), bx + 25.5f, by + 18, 1.5f, ColonieTheme.DARK_WOOD, false);
        Component l1 = confirming >= 0 ? Component.translatable("screen.colonie.class_confirm1", classes[confirming].displayName())
                : Component.translatable("screen.colonie.class_info1");
        Component l2 = Component.translatable(confirming >= 0 ? "screen.colonie.class_confirm2" : "screen.colonie.class_info2");
        int infoColor = confirming >= 0 ? ColonieTheme.TITLE_ON_DARK : ColonieTheme.ON_WOOD;
        text(g, l1, bx + bw / 2f + 18, by + 10, 1.2f, infoColor, true);
        text(g, l2, bx + bw / 2f + 18, by + 27, 1.2f, ColonieTheme.ON_WOOD, true);

        // retour
        boolean backHot = in(mx, my, BACK_X, BACK_Y, BACK_W, BACK_H);
        backGlow += ((backHot ? 1f : 0f) - backGlow) * Math.min(1f, dt * 14f);
        scaled(g, CLASS_BUTTON, BACK_X, BACK_Y, BACK_W, BACK_H, 2);
        g.fill(BACK_X + 4, BACK_Y + 4, BACK_X + BACK_W - 4, BACK_Y + BACK_H - 4, ColonieTheme.alpha(ColonieTheme.LEATHER, 0xB0));
        glow(g, BACK_X, BACK_Y, BACK_W, BACK_H, backGlow, now);
        text(g, Component.literal("◀ ").append(Component.translatable("screen.colonie.class_back")), BACK_X + BACK_W / 2f, BACK_Y + 11, 1.6f,
                ColonieTheme.mix(ColonieTheme.ON_WOOD, ColonieTheme.TITLE_ON_DARK, backGlow), true);

        g.pose().popPose();
        if (tip != null) setTooltipForNextRenderPass(tip);
    }

    private void drawCard(GuiGraphics g, int i, int x, int y, long now) {
        PlayerClass c = classes[i];
        int color = ColonieTheme.CLASS_COLORS[i % ColonieTheme.CLASS_COLORS.length];
        float glow = cardGlow[i];
        scaled(g, CARD, x, y, CW, CH, 2);
        if (glow > 0.02f) {
            float pulse = confirming == i ? 0.75f + 0.25f * (float) Math.sin(now / 180.0) : 1f;
            outline(g, x - 1, y - 1, CW + 2, CH + 2, ColonieTheme.alpha(ColonieTheme.OLD_GOLD, (int) (glow * pulse * 255)));
            outline(g, x - 2, y - 2, CW + 4, CH + 4, ColonieTheme.alpha(ColonieTheme.OLD_GOLD, (int) (glow * pulse * 90)));
        }
        g.blitSprite(ColonieGui.GEM, x + CW / 2 - 3, y - 3, 7, 7);

        // ruban du nom
        tint(g, color);
        scaled(g, CLASS_RIBBON, x + 4, y + 9, CW - 8, 18, 2);
        g.setColor(1f, 1f, 1f, 1f);
        int nameColor = ColonieTheme.textOn(color);
        text(g, c.displayName(), x + CW / 2f, y + 14, 1.1f, nameColor, nameColor != ColonieTheme.DARK_WOOD);

        // personnage
        ColonistEntity e = figures[i];
        if (e != null) {
            float yaw = 200f + (float) Math.sin(now / 1400.0 + i) * 12f + glow * 25f * (float) Math.sin(now / 500.0);
            e.yBodyRot = yaw;
            e.yBodyRotO = yaw;
            e.setYRot(yaw);
            e.yHeadRot = yaw;
            e.yHeadRotO = yaw;
            e.setXRot(0);
            ColonistRenderer.portrait = true;
            try {
                InventoryScreen.renderEntityInInventory(g, x + CW / 2f, y + 88, 52f,
                        new Vector3f(0, e.getBbHeight() / 2f + 0.0625f, 0), new Quaternionf().rotateZ((float) Math.PI), null, e);
            } finally {
                ColonistRenderer.portrait = false;
            }
            if (glow > 0.05f) sparkles(g, x, y, glow, now, color);
        }

        // accroche
        String base = "class.colonie." + c.id();
        int ty = y + 142;
        for (FormattedCharSequence l : font.split(Component.translatable(base + ".tagline"), CW - 12)) {
            g.drawString(font, l, x + CW / 2 - font.width(l) / 2, ty, ColonieTheme.INK, false);
            ty += 10;
        }

        // chiffres : mana, compétences de départ (juste sous l'accroche)
        int sy = Math.max(y + 164, ty + 4);
        g.blitSprite(ColonieGui.ICON_MANA, x + 10, sy, 9, 9);
        smallText(g, Component.translatable("screen.colonie.class_mana", PlayerProfile.BASE_MANA + c.manaBonus()), x + 21, sy + 1, CW - 26, ColonieTheme.INK_XP);
        List<Map.Entry<Skill, Integer>> skills = new ArrayList<>(c.startSkills().entrySet());
        skills.sort(Map.Entry.<Skill, Integer>comparingByValue(Comparator.reverseOrder()));
        for (int k = 0; k < Math.min(2, skills.size()); k++) {
            Map.Entry<Skill, Integer> s = skills.get(k);
            int ly = sy + 13 + k * 13;
            g.blitSprite(k == 0 ? ColonieGui.ICON_STAR : ColonieGui.ICON_SCROLL, x + 10, ly, 9, 9);
            Component line = Component.empty().append(s.getKey().displayName()).append(" " + s.getValue());
            smallText(g, line, x + 21, ly + 1, CW - 26, ColonieTheme.INK);
        }

        // style de jeu
        int styY = sy + 44;
        for (FormattedCharSequence l : font.split(Component.translatable("screen.colonie.class_style",
                Component.translatable(base + ".style")), CW - 10)) {
            g.drawString(font, l, x + CW / 2 - font.width(l) / 2, styY, ColonieTheme.INK_TITLE, false);
            styY += 10;
        }

        // bouton
        int btnX = x + 9, btnY = y + CH - 34, btnW = CW - 18, btnH = 24;
        boolean conf = confirming == i;
        int btnColor = conf ? ColonieTheme.OLD_GOLD : color;
        // bouton de la planche (bois et rivets) recouvert de la couleur de la classe, bordure laissée visible
        scaled(g, CLASS_BUTTON, btnX, btnY, btnW, btnH, 1.5f);
        g.fill(btnX + 3, btnY + 3, btnX + btnW - 3, btnY + btnH - 3, ColonieTheme.alpha(btnColor, 0xB8));
        glow(g, btnX, btnY, btnW, btnH, buttonGlow[i], now);
        int bt = ColonieTheme.textOn(btnColor);
        Component label = Component.translatable(conf ? "screen.colonie.class_confirm" : "screen.colonie.class_pick").withStyle(ChatFormatting.BOLD);
        float ls = Math.min(1.25f, (btnW - 8) / (float) Math.max(1, font.width(label)));
        text(g, label, btnX + btnW / 2f, btnY + 12 - 4 * ls, ls, bt, bt != ColonieTheme.DARK_WOOD);
    }

    /** Petites étincelles dorées qui montent autour du personnage survolé. */
    private void sparkles(GuiGraphics g, int x, int y, float glow, long now, int color) {
        for (int k = 0; k < 7; k++) {
            double period = 1600 + k * 170;
            double t = ((now + k * 397) % (long) period) / period;
            int sx = x + 14 + (int) ((k * 37 + (int) (t * 9)) % (CW - 28));
            int sy = y + 128 - (int) (t * 96);
            int a = (int) (glow * 230 * Math.sin(Math.PI * t));
            int col = k % 2 == 0 ? ColonieTheme.OLD_GOLD : ColonieTheme.mix(color, 0xFFFFFFFF, 0.5);
            g.fill(sx, sy, sx + 2, sy + 2, ColonieTheme.alpha(col, a));
        }
    }

    private void glow(GuiGraphics g, int x, int y, int w, int h, float glow, long now) {
        if (glow <= 0.02f) return;
        float pulse = 0.85f + 0.15f * (float) Math.sin(now / 220.0);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, ColonieTheme.alpha(ColonieTheme.HOVER_GLOW, (int) (glow * pulse * 0x38)));
        outline(g, x, y, w, h, ColonieTheme.alpha(ColonieTheme.HOVER_GLOW, (int) (glow * 255)));
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Sprite dessiné à l'échelle {@code k} (pixels de l'art agrandis), occupant w × h sur la toile. */
    private static void scaled(GuiGraphics g, ResourceLocation sprite, int x, int y, int w, int h, float k) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(k, k, 1f);
        g.blitSprite(sprite, 0, 0, Math.round(w / k), Math.round(h / k));
        g.pose().popPose();
    }

    private static void tint(GuiGraphics g, int color) {
        g.setColor((color >> 16 & 0xFF) / 255f, (color >> 8 & 0xFF) / 255f, (color & 0xFF) / 255f, 1f);
    }

    /** Texte à gauche, réduit si besoin pour tenir dans {@code maxW} (sans couper les mots). */
    private void smallText(GuiGraphics g, Component t, int x, int y, int maxW, int color) {
        float s = Math.min(1f, maxW / (float) Math.max(1, font.width(t)));
        g.pose().pushPose();
        g.pose().translate(x, y + (1 - s) * 4, 0);
        g.pose().scale(s, s, 1f);
        g.drawString(font, t, 0, 0, color, false);
        g.pose().popPose();
    }

    /** Texte centré en {@code cx}, à l'échelle {@code s}. */
    private void text(GuiGraphics g, Component t, float cx, float y, float s, int color, boolean shadow) {
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(s, s, 1f);
        g.drawString(font, t, -font.width(t) / 2, 0, color, shadow);
        g.pose().popPose();
    }

    private List<FormattedCharSequence> abilitiesTip(PlayerClass c) {
        List<FormattedCharSequence> out = new ArrayList<>();
        String base = "class.colonie." + c.id();
        out.add(c.displayName().copy().withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD).getVisualOrderText());
        out.addAll(font.split(Component.translatable(base + ".desc").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), 220));
        out.add(FormattedCharSequence.EMPTY);
        out.add(Component.translatable("screen.colonie.abilities").withStyle(ChatFormatting.GOLD).getVisualOrderText());
        for (Ability a : c.abilities()) {
            out.addAll(font.split(Component.literal("• ").append(a.displayName().copy().withStyle(ChatFormatting.YELLOW))
                    .append(" : ").append(a.description()), 220));
        }
        out.add(FormattedCharSequence.EMPTY);
        out.addAll(font.split(Component.translatable("screen.colonie.kit", Component.translatable(base + ".kit"))
                .withStyle(ChatFormatting.GRAY), 220));
        return out;
    }

    // ---------------------------------------------------------------- clics

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        double mx = vx(mouseX), my = vy(mouseY);
        if (in(mx, my, BACK_X, BACK_Y, BACK_W, BACK_H)) {
            click(1f);
            onClose();
            return true;
        }
        for (int i = 0; i < classes.length; i++) {
            int x = cardX(i);
            if (!in(mx, my, x, CARD_Y - 4, CW, CH + 4)) continue;
            boolean onButton = in(mx, my, x + 9, CARD_Y + CH - 38, CW - 18, 28);
            if (confirming == i && onButton) {
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.2f, 0.6f));
                fr.colonie.core.network.ColonieNetwork.toServer(new ChooseClassPayload(classes[i].id()));
                onClose();
            } else {
                confirming = i;
                Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1f));
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static void click(float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
    }
}
