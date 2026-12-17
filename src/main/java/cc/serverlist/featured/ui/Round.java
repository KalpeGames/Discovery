package cc.serverlist.featured.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Corners for the Discovery page's tiles, icons, heads and buttons, the way Minecraft's own
 * panels do them: square, with one GUI pixel cut out of each corner. Nothing is smoothed; it is
 * all whole GUI pixels, so it stays crisp at every scale.
 *
 * <p>The radius callers pass only says whether a shape has corners at all: above 0 it gets the
 * cut, 0 leaves it square. (It used to be a curve's radius, and the call sites still read that
 * way.) {@link #fill} draws the shape, {@link #image} an image cut to it, {@link #mask} paints the
 * background over the corners of something already drawn, and {@link #outline} a one-pixel ring
 * that leaves the corner pixel out, like a vanilla tooltip's border.
 */
final class Round {
    /** How much is cut from each corner, in GUI pixels. */
    private static final int CUT = 1;

    private Round() {
    }

    /** The radius that suits a square this size. Any positive value gives the same cut corner. */
    static int forSize(int size) {
        return Math.max(2, size / 8);
    }

    private static int cut(int r, int w, int h) {
        return r <= 0 || w < 3 || h < 3 ? 0 : CUT;
    }

    static void fill(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        fill(g, x, y, w, h, r, color, true, true);
    }

    /** As {@link #fill}, cutting only the top corners, the bottom ones, or both. */
    static void fill(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color, boolean top, boolean bottom) {
        int c = cut(r, w, h);
        if (c == 0 || (!top && !bottom)) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        int t = top ? c : 0;
        int b = bottom ? c : 0;
        g.fill(x, y + t, x + w, y + h - b, color);
        if (top) {
            g.fill(x + c, y, x + w - c, y + c, color);
        }
        if (bottom) {
            g.fill(x + c, y + h - c, x + w - c, y + h, color);
        }
    }

    /** An image cut to the same corners, on any background. */
    static void image(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h,
                      float u0, float u1, float v0, float v1, int r, boolean top, boolean bottom) {
        int c = cut(r, w, h);
        if (c == 0 || (!top && !bottom)) {
            g.blit(id, x, y, x + w, y + h, u0, u1, v0, v1);
            return;
        }
        int t = top ? c : 0;
        int b = bottom ? c : 0;
        float du = (u1 - u0) / w;
        float dv = (v1 - v0) / h;
        g.blit(id, x, y + t, x + w, y + h - b, u0, u1, v0 + t * dv, v1 - b * dv);
        if (top) {
            g.blit(id, x + c, y, x + w - c, y + c, u0 + c * du, u1 - c * du, v0, v0 + c * dv);
        }
        if (bottom) {
            g.blit(id, x + c, y + h - c, x + w - c, y + h, u0 + c * du, u1 - c * du, v1 - c * dv, v1);
        }
    }

    /** As {@link #fill}: the cut is whole GUI pixels, so a band over an image lines up with it already. */
    static void fillLikeImage(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color, boolean top, boolean bottom) {
        fill(g, x, y, w, h, r, color, top, bottom);
    }

    /** Paints {@code bg} over the corners of something already drawn at this rectangle. */
    static void mask(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int bg) {
        int c = cut(r, w, h);
        if (c == 0) {
            return;
        }
        g.fill(x, y, x + c, y + c, bg);
        g.fill(x + w - c, y, x + w, y + c, bg);
        g.fill(x, y + h - c, x + c, y + h, bg);
        g.fill(x + w - c, y + h - c, x + w, y + h, bg);
    }

    /** A one-GUI-pixel line round the edge, the corner pixels left out. */
    static void outline(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        int c = cut(r, w, h);
        g.fill(x + c, y, x + w - c, y + 1, color);
        g.fill(x + c, y + h - 1, x + w - c, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
        if (c == 0) {
            // Square: the corner pixels belong to the ring.
            g.fill(x, y, x + 1, y + 1, color);
            g.fill(x + w - 1, y, x + w, y + 1, color);
            g.fill(x, y + h - 1, x + 1, y + h, color);
            g.fill(x + w - 1, y + h - 1, x + w, y + h, color);
        }
    }

    /**
     * The outline, dashed along the sides: the "nothing here yet" box. Each side's dashes are
     * centred so the gaps at both ends match.
     */
    static void dashed(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        int dash = 3;
        int gap = 2;
        dashes(g, x + 1, x + w - 1, y, true, dash, gap, color);
        dashes(g, x + 1, x + w - 1, y + h - 1, true, dash, gap, color);
        dashes(g, y + 1, y + h - 1, x, false, dash, gap, color);
        dashes(g, y + 1, y + h - 1, x + w - 1, false, dash, gap, color);
    }

    /** Dashes from {@code from} to {@code to} along one side, a gap at each end, centred. */
    private static void dashes(GuiGraphicsExtractor g, int from, int to, int at, boolean across, int dash, int gap, int color) {
        int len = to - from - gap * 2;
        int n = (len + gap) / (dash + gap);
        if (n <= 0) {
            return;
        }
        int start = from + gap + (len - (n * (dash + gap) - gap)) / 2;
        for (int i = 0; i < n; i++) {
            int a = start + i * (dash + gap);
            if (across) {
                g.fill(a, at, a + dash, at + 1, color);
            } else {
                g.fill(at, a, at + 1, a + dash, color);
            }
        }
    }
}
