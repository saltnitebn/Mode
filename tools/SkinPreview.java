import fr.colonie.client.SkinPainter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Aperçu des peaux des colons, hors du jeu : vue de face et de dos de plusieurs colons.
 * javac -d /tmp/sp src/main/java/fr/colonie/client/SkinPainter.java tools/SkinPreview.java
 * java -cp /tmp/sp SkinPreview sortie.png
 */
public class SkinPreview {
    static final int S = 5;

    public static void main(String[] args) throws Exception {
        int[][] cases = {
                // job, role, attire, female, stage, tone, hair, style, beard, eyes, variant
                {-1, 0, 0, 0, 1, 1, 5, 0, 2, 3, 0}, {-1, 0, 0, 1, 1, 2, 1, 0, 0, 1, 0}, {-1, 0, 0, 0, 1, 5, 0, 1, 1, 0, 1},
                {0, 0, 0, 0, 1, 2, 4, 0, 2, 2, 0}, {0, 0, 0, 1, 1, 1, 5, 1, 0, 3, 1},
                {1, 0, 0, 0, 1, 3, 1, 1, 3, 1, 0}, {1, 0, 0, 0, 1, 0, 6, 2, 2, 3, 2},
                {2, 0, 0, 0, 1, 4, 0, 0, 0, 0, 0}, {2, 0, 0, 1, 1, 3, 1, 3, 0, 1, 1},
                {3, 0, 0, 0, 1, 2, 2, 1, 2, 1, 0}, {3, 0, 0, 0, 1, 6, 0, 1, 1, 0, 1},
                {4, 0, 0, 0, 1, 1, 3, 0, 3, 2, 0}, {4, 0, 0, 1, 1, 2, 2, 2, 0, 1, 1},
                {5, 0, 0, 0, 1, 2, 1, 0, 2, 1, 0}, {5, 0, 0, 1, 1, 4, 0, 1, 0, 0, 1}, {5, 0, 0, 0, 1, 0, 5, 1, 0, 3, 2},
                {6, 0, 0, 0, 1, 3, 1, 0, 1, 1, 0}, {6, 0, 0, 1, 1, 1, 4, 3, 0, 2, 2},
                {-1, 2, 0, 0, 1, 1, 2, 0, 2, 1, 0}, {-1, 0, 2, 1, 1, 0, 5, 0, 0, 3, 0}, {-1, 1, 0, 0, 2, 2, 1, 3, 2, 1, 0},
                {-1, 3, 0, 0, 2, 1, 1, 1, 0, 4, 1}, {2, 0, 1, 0, 1, 2, 2, 0, 0, 1, 0}, {-1, 0, 1, 0, 2, 3, 1, 0, 2, 0, 1},
                {-1, 4, 0, 0, 1, 4, 0, 0, 3, 0, 0}, {-1, 5, 0, 1, 1, 2, 3, 0, 0, 2, 0},
                {-1, 0, 0, 0, 0, 2, 5, 0, 0, 3, 1}, {-1, 0, 0, 1, 0, 5, 0, 1, 0, 0, 2}, {-1, 0, 0, 1, 2, 1, 3, 0, 0, 3, 1},
        };
        if (args.length > 1 && args[1].equals("classes")) {
            cases = new int[9][];
            int[] tones = {2, 1, 2, 1, 3, 4, 2, 3, 1};
            for (int i = 0; i < 9; i++) cases[i] = new int[]{100 + i, 0, 0, 0, 1, tones[i], i % 4, i % 3, i % 4, i % 5, 0};
        }
        int cols = 8;
        int cellW = 2 * 16 * S + 12, cellH = 32 * S + 12;
        int rows = (cases.length + cols - 1) / cols;
        BufferedImage out = new BufferedImage(cols * cellW, rows * cellH, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++) for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, 0xFF6E8A5A);
        BufferedImage sheet = new BufferedImage(cases.length * 64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < cases.length; i++) {
            int[] c = cases[i];
            int look = (c[5] & 7) | (c[6] & 7) << 3 | (c[7] & 3) << 6 | (c[8] & 3) << 8 | (c[9] & 7) << 10 | (c[10] & 3) << 13
                    | (c[3] == 1 ? 1 << 15 : 0) | (c[4] & 3) << 16 | (c[1] & 7) << 18 | (c[2] & 3) << 21 | 1 << 23;
            int[] px = SkinPainter.paint(look, c[0]);
            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) sheet.setRGB(i * 64 + x, y, px[y * 64 + x]);
            boolean slim = c[3] == 1;
            int ox = (i % cols) * cellW + 4, oy = (i / cols) * cellH + 6;
            front(out, px, ox, oy, slim, false);
            front(out, px, ox + 16 * S + 4, oy, slim, true);
        }
        ImageIO.write(out, "png", new File(args[0]));
        ImageIO.write(sheet, "png", new File(args[0].replace(".png", "_raw.png")));
    }

    /** Vue de face (ou de dos) : couche de base puis couche extérieure. */
    static void front(BufferedImage out, int[] px, int ox, int oy, boolean slim, boolean back) {
        int aw = slim ? 3 : 4;
        // tête : face avant (8,8) / arrière (24,8), couche (40,8)/(56,8)
        part(out, px, back ? 24 : 8, 8, 8, 8, ox + 4 * S, oy, back);
        part(out, px, back ? 56 : 40, 8, 8, 8, ox + 4 * S, oy, back);
        // corps (20,20)/(32,20), veste (20,36)/(32,36)
        part(out, px, back ? 32 : 20, 20, 8, 12, ox + 4 * S, oy + 8 * S, back);
        part(out, px, back ? 32 : 20, 36, 8, 12, ox + 4 * S, oy + 8 * S, back);
        // bras droit (44,20) / dos (44+aw+4, 20) ; gauche (36,52)
        int rax = back ? 40 + 4 + aw + 4 : 44, lax = back ? 32 + 4 + aw + 4 : 36;
        int rx = back ? ox + 12 * S : ox + (4 - aw) * S, lx = back ? ox + (4 - aw) * S : ox + 12 * S;
        part(out, px, rax, 20, aw, 12, rx, oy + 8 * S, back);
        part(out, px, rax, 36, aw, 12, rx, oy + 8 * S, back);
        part(out, px, lax, 52, aw, 12, lx, oy + 8 * S, back);
        part(out, px, lax + 16, 52, aw, 12, lx, oy + 8 * S, back);
        // jambes : droite (4,20)/(12,20), gauche (20,52)/(28,52) ; couches (4,36), (4,52)
        int rl = back ? 12 : 4, ll = back ? 28 : 20;
        int rlx = back ? ox + 8 * S : ox + 4 * S, llx = back ? ox + 4 * S : ox + 8 * S;
        part(out, px, rl, 20, 4, 12, rlx, oy + 20 * S, back);
        part(out, px, rl, 36, 4, 12, rlx, oy + 20 * S, back);
        part(out, px, ll, 52, 4, 12, llx, oy + 20 * S, back);
        part(out, px, ll - 16, 52, 4, 12, llx, oy + 20 * S, back);
    }

    static void part(BufferedImage out, int[] px, int u, int v, int w, int h, int ox, int oy, boolean back) {
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = px[(v + y) * 64 + u + x];
            if ((c >>> 24) == 0) continue;
            for (int dy = 0; dy < S; dy++) for (int dx = 0; dx < S; dx++) out.setRGB(ox + x * S + dx, oy + y * S + dy, c);
        }
    }
}
