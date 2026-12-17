package cc.serverlist.featured.ui;

import cc.serverlist.featured.FeaturedClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.io.InputStream;

/**
 * The page's own little icons, pixel art bundled with the mod: a person by player counts, the
 * heart, the comment bubble, the arrow and the language flags. They are drawn on a grid about
 * twice as fine as the font's: each texel a whole number of screen pixels (half the GUI scale,
 * rounded), so no row or column comes out thinner than the rest, each centred in the box its
 * callers lay out. The colour's alpha fades them; its other channels tint (white leaves them as drawn).
 *
 * <p>Without Fabric API the game never loads a mod's own resources, so each PNG is read out of
 * the jar on first use and registered as a texture by hand.
 */
final class Icons {
    static final Icon PERSON = new Icon("person", 8, 8, 12, 13);
    static final Icon HEART = new Icon("heart", 9, 8, 15, 13);
    static final Icon COMMENT = new Icon("comment", 9, 8, 16, 12);
    /** The person with a green plus, for adding a friend. */
    static final Icon ADD_PERSON = new Icon("add_person", 9, 8, 17, 15);
    /** Discord's mascot, for the link to Discovery's Discord server. */
    static final Icon DISCORD = new Icon("discord", 11, 8, 22, 16);
    static final Icon ARROW = new Icon("arrow", 7, 7, 14, 13);
    static final Icon ARROW_LEFT = new Icon("arrow_left", 7, 7, 14, 13);

    /** A heart and the space after it, before its count. */
    static final int HEART_ADVANCE = 9 + 3;
    /** The person and the space after it, before the count. */
    static final int PERSON_ADVANCE = 8 + 3;

    /** A flag is 16 texels with its dark edge and a clear margin: an 8 GUI px box at one texel per half scale. */
    static final int FLAG = 8;
    private static final java.util.Map<String, Icon> FLAGS = new java.util.concurrent.ConcurrentHashMap<>();

    private Icons() {
    }

    /** The flag for a language code (see Languages), or null for one there is no flag for. */
    static Icon flag(String code) {
        if (!cc.serverlist.featured.api.Languages.known(code)) {
            return null;
        }
        return FLAGS.computeIfAbsent(code, c -> new Icon("flag_" + c, FLAG, FLAG, 16, 16));
    }

    /** {@code w} by {@code h} is the box in GUI pixels; the texture is {@code texW} by {@code texH}. */
    record Icon(String name, int w, int h, int texW, int texH, Identifier id, boolean[] state) {
        Icon(String name, int w, int h, int texW, int texH) {
            this(name, w, h, texW, texH, Identifier.fromNamespaceAndPath(FeaturedClient.MOD_ID, "icons/" + name), new boolean[2]);
        }

        void draw(GuiGraphicsExtractor g, int x, int y) {
            draw(g, x, y, 0xFFFFFFFF);
        }

        void draw(GuiGraphicsExtractor g, int x, int y, int color) {
            draw(g, x, y, color, 1);
        }

        /** {@code times} as big: the box and every texel scale together, so it stays crisp. */
        void draw(GuiGraphicsExtractor g, int x, int y, int color, int times) {
            if (!ready()) {
                return;
            }
            // Centred in its box, snapped to the screen's pixels.
            int s = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
            int texel = Math.max(1, Math.round(s / 2f)) * times;
            float size = texel / (float) s;
            float ox = Math.round((w * times - texW * size) / 2f * s) / (float) s;
            float oy = Math.round((h * times - texH * size) / 2f * s) / (float) s;
            g.pose().pushMatrix();
            g.pose().translate(x + ox, y + oy);
            g.pose().scale(size, size);
            g.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, 0f, 0f, texW, texH, texW, texH, color);
            g.pose().popMatrix();
        }

        /**
         * Centred in a box the caller gives, by the size it actually comes out at: at some GUI
         * scales {@code times} as big is a little larger or smaller than {@code w * times}.
         */
        void drawCentered(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int color, int times) {
            drawCentered(g, bx, by, bw, bh, color, times, texW / 2f);
        }

        /** As above, with texel column {@code pivotX} on the box's centre line rather than the middle. */
        void drawCentered(GuiGraphicsExtractor g, int bx, int by, int bw, int bh, int color, int times, float pivotX) {
            if (!ready()) {
                return;
            }
            int s = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
            int texel = Math.max(1, Math.round(s / 2f)) * times;
            // The offset in whole screen pixels, so every texel stays the same size.
            float ox = Math.round(bw * s / 2f - pivotX * texel) / (float) s;
            float oy = Math.round((bh * s - texH * texel) / 2f) / (float) s;
            float size = texel / (float) s;
            g.pose().pushMatrix();
            g.pose().translate(bx + ox, by + oy);
            g.pose().scale(size, size);
            g.blit(RenderPipelines.GUI_TEXTURED, id, 0, 0, 0f, 0f, texW, texH, texW, texH, color);
            g.pose().popMatrix();
        }

        /** Registers the texture the first time; false if it could not be read. */
        private boolean ready() {
            if (state[0]) {
                return state[1];
            }
            state[0] = true;
            String path = "/assets/" + FeaturedClient.MOD_ID + "/textures/gui/icons/" + name + ".png";
            try (InputStream in = Icons.class.getResourceAsStream(path)) {
                if (in == null) {
                    FeaturedClient.LOGGER.warn("Missing icon {}", path);
                    return false;
                }
                NativeImage image = NativeImage.read(in);
                try {
                    Minecraft.getInstance().getTextureManager().register(id,
                            cc.serverlist.featured.compat.Compat.uploadTexture("serverlist icon " + name, image, false));
                } finally {
                    image.close();
                }
                state[1] = true;
            } catch (Throwable t) {
                FeaturedClient.LOGGER.warn("Could not load icon {}: {}", name, t.toString());
            }
            return state[1];
        }
    }
}
