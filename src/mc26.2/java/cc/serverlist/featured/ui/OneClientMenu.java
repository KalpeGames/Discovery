package cc.serverlist.featured.ui;

import cc.serverlist.featured.FeaturedClient;
import cc.serverlist.featured.compat.Compat;
import cc.serverlist.featured.telemetry.Telemetry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.lang.reflect.Method;

/**
 * The Discovery bar on OneClient's main menu.
 *
 * <p>OneClient (PolyPlus) replaces the title screen with its own lobby, drawn in Compose, so the
 * vanilla-button route ({@code TitleScreenMixin}) never runs there. Instead this draws a bar the
 * width of the lobby's Play card, one gap above it, and takes clicks on it; the two
 * {@code OneClient*Mixin}s call in here.
 *
 * <p>The card's place comes from PolyPlus's own layout: a 1600×900 design canvas scaled to the
 * window ({@code LobbyChromeKt}: density = MenuScale.scale(min(w/1600, h/900, maxDensity))), the
 * card 350×340 pinned 28 from the bottom-right corner ({@code LobbyLayout}). Everything PolyPlus is
 * reached by reflection, and the first failure turns the bar off for the session, so a PolyPlus
 * update can only make it disappear, never break the menu.
 */
public final class OneClientMenu {
    private static final String LOBBY_SCREEN = "org.polyfrost.polyplus.client.gui.PolyPlusLobbyScreen";
    private static final String PAUSE_SCREEN = "org.polyfrost.polyplus.client.gui.pausescreen.OneClientPauseScreen";

    // The pause menu ("step back" style): the bar sits this far above Back to Game, clearing the
    // "SINGLEPLAYER / world name / Game paused" header, under the navbar (LobbyLayout.Top).
    private static final float PAUSE_HEADER = 126, PAUSE_GAP = 20, PAUSE_BAR_H = 60, NAV_BOTTOM = 72;

    // LobbyLayout, in dp.
    private static final float MARGIN = 28, GAP = 16, UNIT_W = 350, UNIT_H = 340, BAR_H = 64, RADIUS = 18;

    private static final int BODY = 0xE00C1222;
    private static final int BODY_HOVER = 0xF0141D33;
    private static final int RING = 0x26FFFFFF;
    private static final int RING_HOVER = 0xFF2E6BFF;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xFF9AA4B8;

    private static boolean broken;
    private static Method getLobby, getPage, calm, uiHidden, inGame;
    private static Object menuScale;
    private static Method factor, maxDensity;

    private OneClientMenu() {
    }

    /** Whether the screen is OneClient's lobby (without loading any PolyPlus class). */
    public static boolean isLobby(Object screen) {
        return !broken && screen != null && LOBBY_SCREEN.equals(screen.getClass().getName());
    }

    /** Whether the screen is OneClient's pause menu. */
    public static boolean isPause(Object screen) {
        return !broken && screen != null && PAUSE_SCREEN.equals(screen.getClass().getName());
    }

    private static Method stepBack, moreOpen, customizeOpen, settingsOpen, resumeBounds;
    private static Method rectLeft, rectTop, rectRight;

    /** The pause menu's bar: Back to Game's width, above the header. */
    private static float[] pauseBar(Screen screen) {
        if (Telemetry.config() != null && "hidden".equals(Telemetry.config().titleButton)) {
            return null;
        }
        try {
            if (stepBack == null) {
                Class<?> c = screen.getClass();
                stepBack = c.getMethod("getStepBack$org_polyfrost_polyplus");
                moreOpen = c.getMethod("getMoreOpen$org_polyfrost_polyplus");
                customizeOpen = c.getMethod("getCustomizeOpen$org_polyfrost_polyplus");
                settingsOpen = c.getMethod("getSettingsOpen$org_polyfrost_polyplus");
                resumeBounds = c.getMethod("getResumeBounds$org_polyfrost_polyplus");
                Class<?> rect = resumeBounds.getReturnType();
                rectLeft = rect.getMethod("getLeft");
                rectTop = rect.getMethod("getTop");
                rectRight = rect.getMethod("getRight");
            }
            // Only the step-back style (OneClient's default) has been laid out against.
            if (!(boolean) stepBack.invoke(screen) || (boolean) moreOpen.invoke(screen)
                    || (boolean) customizeOpen.invoke(screen) || (boolean) settingsOpen.invoke(screen)) {
                return null;
            }
            Object r = resumeBounds.invoke(screen);
            float left = (float) rectLeft.invoke(r), top = (float) rectTop.invoke(r), right = (float) rectRight.invoke(r);
            if (!(right - left > 0) || !(top > 0)) {
                return null; // Not laid out yet.
            }
            var window = Minecraft.getInstance().getWindow();
            float d = Math.max(Math.min(window.getWidth() / 1600f, window.getHeight() / 900f), 0.72f);
            float y1 = top - (PAUSE_HEADER + PAUSE_GAP) * d;
            float y0 = y1 - PAUSE_BAR_H * d;
            if (y0 < (NAV_BOTTOM + 8) * d) {
                return null; // A short window: no room above the menu.
            }
            return new float[]{left, y0, right, y1, d};
        } catch (Throwable t) {
            fail(t);
            return null;
        }
    }

    /** The bar in framebuffer pixels {x0, y0, x1, y1, px per dp}, or null when it shouldn't show. */
    private static float[] bar(Screen screen) {
        if (isPause(screen)) {
            return pauseBar(screen);
        }
        if (!isLobby(screen) || !visible(screen)) {
            return null;
        }
        var window = Minecraft.getInstance().getWindow();
        float w = window.getWidth();
        float h = window.getHeight();
        float d = density(w, h);
        if (!(d > 0)) {
            return null;
        }
        float x1 = w - MARGIN * d;
        float x0 = x1 - UNIT_W * d;
        float y1 = h - MARGIN * d - UNIT_H * d - GAP * d;
        float y0 = y1 - BAR_H * d;
        // A window too short for the card and the bar both: leave the top of the screen alone.
        if (y0 < 140 * d) {
            return null;
        }
        return new float[]{x0, y0, x1, y1, d};
    }

    private static boolean visible(Screen screen) {
        if (Telemetry.config() != null && "hidden".equals(Telemetry.config().titleButton)) {
            return false;
        }
        try {
            if (getLobby == null) {
                getLobby = screen.getClass().getMethod("getLobby$org_polyfrost_polyplus");
                Class<?> shell = getLobby.getReturnType();
                getPage = shell.getMethod("getPage");
                calm = shell.getMethod("calm");
                uiHidden = shell.getMethod("getUiHidden");
                inGame = shell.getMethod("getInGame");
            }
            Object lobby = getLobby.invoke(screen);
            return lobby != null
                    && "Home".equals(String.valueOf(getPage.invoke(lobby)))
                    && (boolean) calm.invoke(lobby)
                    && !(boolean) uiHidden.invoke(lobby)
                    && !(boolean) inGame.invoke(lobby);
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    /** Pixels per dp, as PolyPlus's lobby works it out. */
    private static float density(float w, float h) {
        float fit = Math.min(w / 1600f, h / 900f);
        try {
            if (maxDensity == null) {
                maxDensity = Class.forName("org.polyfrost.compose.minecraft.screen.ComposeScreenKt").getMethod("providedMaxDensity");
            }
            float max = (float) maxDensity.invoke(null);
            if (max > 0 && Float.isFinite(max)) {
                fit = Math.min(fit, max);
            }
        } catch (Throwable ignored) {
            // Older polycompose: no cap.
        }
        float f = 1f;
        try {
            if (factor == null) {
                Class<?> c = Class.forName("org.polyfrost.polyplus.client.gui.MenuScale");
                menuScale = c.getField("INSTANCE").get(null);
                factor = c.getMethod("getFactor");
            }
            f = (float) factor.invoke(menuScale);
        } catch (Throwable ignored) {
            // The user's UI scale unknown: PolyPlus's default is 1.
        }
        // MenuScale.scale(fit): fit × factor, kept between min(0.25, fit) and fit.
        return Math.clamp(fit * f, Math.min(0.25f, fit), fit);
    }

    public static void draw(Screen screen, GuiGraphicsExtractor g, int mouseX, int mouseY) {
        float[] b = bar(screen);
        if (b == null) {
            return;
        }
        var window = Minecraft.getInstance().getWindow();
        float gs = window.getGuiScale();
        float d = b[4];
        int x0 = Math.round(b[0]), y0 = Math.round(b[1]), x1 = Math.round(b[2]), y1 = Math.round(b[3]);
        double mx = Minecraft.getInstance().mouseHandler.xpos() * window.getWidth() / Math.max(1, window.getScreenWidth());
        double my = Minecraft.getInstance().mouseHandler.ypos() * window.getHeight() / Math.max(1, window.getScreenHeight());
        boolean hover = mx >= x0 && mx < x1 && my >= y0 && my < y1;
        Identifier id = picture(x1 - x0, y1 - y0, d, hover);
        if (id == null) {
            return;
        }
        int w = x1 - x0, h = y1 - y0;
        g.pose().pushMatrix();
        g.pose().scale(1f / gs, 1f / gs);
        g.blit(RenderPipelines.GUI_TEXTURED, id, x0, y0, 0f, 0f, w, h, w, h);
        g.pose().popMatrix();
    }

    // The bar is drawn once per size with Java2D, anti-aliased, in OneClient's own font, and
    // uploaded as two textures (resting, hovered); the game's pixel font looks out of place there.
    private static final Identifier[] PICTURE = {
            Identifier.fromNamespaceAndPath("serverlist", "oneclient/bar"),
            Identifier.fromNamespaceAndPath("serverlist", "oneclient/bar_hover")};
    private static int pictureW = -1, pictureH = -1;
    private static float pictureD = -1;
    private static java.awt.Font titleFont, subFont;

    private static Identifier picture(int w, int h, float d, boolean hover) {
        if (w != pictureW || h != pictureH || d != pictureD) {
            try {
                for (int i = 0; i < 2; i++) {
                    Compat.releaseTexture(PICTURE[i]);
                    try (var image = render(w, h, d, i == 1)) {
                        Compat.registerTexture(PICTURE[i], "discovery oneclient bar", image, false);
                    }
                }
                pictureW = w;
                pictureH = h;
                pictureD = d;
            } catch (Throwable t) {
                fail(t);
                return null;
            }
        }
        return PICTURE[hover ? 1 : 0];
    }

    private static java.awt.Font font(String[] paths, int style) {
        for (String path : paths) {
            try (var in = OneClientMenu.class.getClassLoader().getResourceAsStream(path)) {
                if (in != null) {
                    return java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, in);
                }
            } catch (Exception ignored) {
                // Try the next.
            }
        }
        return new java.awt.Font(java.awt.Font.SANS_SERIF, style, 12);
    }

    private static com.mojang.blaze3d.platform.NativeImage render(int w, int h, float d, boolean hover) throws Exception {
        if (titleFont == null) {
            titleFont = font(new String[]{"assets/oneconfig/fonts/Poppins/Poppins-Medium.ttf",
                    "assets/polycompose/fonts/inter/Inter-SemiBold.ttf"}, java.awt.Font.BOLD);
            subFont = font(new String[]{"assets/oneconfig/fonts/Poppins/Poppins-Regular.ttf",
                    "assets/polycompose/fonts/inter/Inter-Regular.ttf"}, java.awt.Font.PLAIN);
        }
        var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS, java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE);

        float r = Math.min(RADIUS * d, h * 0.28f);
        float ring = Math.max(1f, 1.5f * d);
        var outer = new java.awt.geom.RoundRectangle2D.Float(0, 0, w, h, 2 * r, 2 * r);
        g.setColor(new java.awt.Color(hover ? RING_HOVER : RING, true));
        g.fill(outer);
        g.setColor(new java.awt.Color(hover ? BODY_HOVER : BODY, true));
        g.setComposite(java.awt.AlphaComposite.Src);
        g.fill(new java.awt.geom.RoundRectangle2D.Float(ring, ring, w - 2 * ring, h - 2 * ring, 2 * (r - ring), 2 * (r - ring)));
        g.setComposite(java.awt.AlphaComposite.SrcOver);

        float pad = h * 12f / 64f;
        int icon = Math.round(h - 2 * pad);
        try (var in = OneClientMenu.class.getClassLoader().getResourceAsStream("assets/serverlist/icon.png")) {
            if (in != null) {
                var art = javax.imageio.ImageIO.read(in);
                g.drawImage(art.getScaledInstance(icon, icon, java.awt.Image.SCALE_SMOOTH), Math.round(pad), Math.round(pad), null);
            }
        }

        var title = titleFont.deriveFont(21f * d);
        var sub = subFont.deriveFont(14f * d);
        var tm = g.getFontMetrics(title);
        var sm = g.getFontMetrics(sub);
        float gap = 1.5f * d;
        float block = tm.getAscent() + tm.getDescent() * 0.4f + gap + sm.getAscent();
        float tx = pad * 2 + icon;
        float top = (h - block) / 2f;
        g.setFont(title);
        g.setColor(new java.awt.Color(TEXT, true));
        g.drawString("Discovery", tx, top + tm.getAscent());
        g.setFont(sub);
        g.setColor(new java.awt.Color(MUTED, true));
        g.drawString("Find a server to play", tx, top + tm.getAscent() + tm.getDescent() * 0.4f + gap + sm.getAscent());

        // A chevron on the right, as the lobby's own "All servers ->" has.
        float cx = w - 22 * d, cy = h / 2f, ch = 7 * d;
        g.setStroke(new java.awt.BasicStroke(2.2f * d, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.setColor(new java.awt.Color(hover ? TEXT : MUTED, true));
        var arrow = new java.awt.geom.Path2D.Float();
        arrow.moveTo(cx - ch / 2, cy - ch);
        arrow.lineTo(cx + ch / 2, cy);
        arrow.lineTo(cx - ch / 2, cy + ch);
        g.draw(arrow);
        g.dispose();

        var out = new com.mojang.blaze3d.platform.NativeImage(w, h, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out.setPixel(x, y, img.getRGB(x, y));
            }
        }
        return out;
    }

    /** A click at GUI coordinates; true when it was on the bar and opened Discovery. */
    public static boolean click(Screen screen, double guiX, double guiY, int button) {
        if (button != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        float[] b = bar(screen);
        if (b == null) {
            return false;
        }
        double gs = Minecraft.getInstance().getWindow().getGuiScale();
        double px = guiX * gs, py = guiY * gs;
        if (px < b[0] || px >= b[2] || py < b[1] || py >= b[3]) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
        Compat.setScreen(mc, new FeaturedScreen(screen));
        return true;
    }

    private static void fail(Throwable t) {
        if (!broken) {
            broken = true;
            FeaturedClient.LOGGER.warn("OneClient menu changed; the Discovery bar is off: {}", t.toString());
        }
    }
}
