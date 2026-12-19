package cc.serverlist.featured.ui;

import cc.serverlist.featured.FeaturedClient;
import cc.serverlist.featured.api.Categories;
import cc.serverlist.featured.api.ServerListApi;
import cc.serverlist.featured.api.Social;
import cc.serverlist.featured.api.SocialApi;
import cc.serverlist.featured.api.TrackedServer;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import com.mojang.blaze3d.platform.InputConstants;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * One server, as a popup over the Discovery page: the banner with the name over it, the
 * numbers, tags and Join, what the server says about itself, a chart of its players, the
 * facts, and more servers like it. The page stays dimmed behind it; clicking outside, Esc or
 * the cross closes it. The panel scrolls inside itself.
 *
 * <p>Not a screen of its own. It draws over {@link FeaturedScreen}, so the page keeps its
 * scroll, its pings and its telemetry session. It is laid out in screen units, outside the
 * page's side-padding scale, so the popup is the same size whatever that setting is.
 */
final class ServerDetail {
    private static final long OPEN_MS = 220;
    private static final long CLOSE_MS = 160;
    /** The panel's corner, and the band at its top and bottom the content scrolls under. */
    private static final int PR = 6;
    private static final int PAD = 12;
    private static final int COL_GAP = 12;
    private static final int SECTION_GAP = 12;
    private static final int BTN_H = 22;
    private static final int CELL = 0x14FFFFFF;
    private static final int CELL_HOVER = 0x24FFFFFF;
    private static final DateTimeFormatter SINCE = DateTimeFormatter.ofPattern("d MMM yyyy");
    private static final DateTimeFormatter PEAK_AT = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH);

    private final FeaturedScreen screen;
    private final Font font;

    private TrackedServer server;
    private FeaturedScreen.Card from;
    private long startedAt;
    private boolean closing;
    private int scroll;
    private boolean pressed;
    private boolean dragging;
    private double pressX;
    private double pressY;
    private int pressScroll;
    private String pressHit;
    private int contentH;
    private long copiedAt;
    private CompletableFuture<ServerListApi.History> history;
    /** Which of {@link ServerListApi#HISTORY_RANGES} the chart shows; a week to start with. */
    private int rangeIndex = 1;
    private static final String[] RANGE_LABELS = {"24h", "7d", "30d", "90d"};
    private final List<int[]> rangeHits = new ArrayList<>();
    private static final Identifier CHART_ID = Identifier.fromNamespaceAndPath(FeaturedClient.MOD_ID, "chart");
    private String chartKey;
    private int[] chartTops;
    /** Hearts and comments for the server shown, and what this player may do there. */
    private CompletableFuture<SocialApi.Page> social;
    private String socialSlug;
    /** The comment field: one of the screen's widgets (made by its init), placed and shown by us. */
    private EditBox commentBox;
    private boolean posting;
    private boolean heartBusy;
    /** A line of feedback under the heart button or the comment field, for a few seconds. */
    private String notice;
    private boolean noticeAtHeart;
    private long noticeAt;
    private static final long NOTICE_MS = 3500;
    private int boxX, boxY, boxW;
    private int postX, postW;
    /** How many of the loaded comments are drawn; "Show more" adds to it. */
    private int shownComments = 4;
    /** A delete or report waiting for its second click, as "cdel:<id>" or "crep:<id>". */
    private String confirm;
    private final Set<String> reported = new HashSet<>();
    private final List<CommentHit> commentHits = new ArrayList<>();
    private static final int MAX_COMMENT = 140;

    private record CommentHit(String action, int x, int y, int w, int h) {
    }

    // The panel and its buttons as laid out this frame, for the clicks. Screen units.
    private int px, py, pw, ph;
    private int joinX, joinY, joinW, heartX, heartY, heartW, favX, favY, favW, copyX, copyY, copyW;
    private int closeX, closeY;
    private static final int CLOSE_S = 14;
    /** The close cross, drawn in pixels so it sits dead centre in its box. */
    private static final String[] CROSS = {
            "##....##",
            ".##..##.",
            "..####..",
            "...##...",
            "...##...",
            "..####..",
            ".##..##.",
            "##....##"};
    private static final String[] HEART_PX = {
            ".##.##.",
            "#######",
            "#######",
            ".#####.",
            "..###..",
            "...#..."};
    private static final String[] STAR_PX = {
            "...#...",
            "..###..",
            "#######",
            ".#####.",
            "..###..",
            ".##.##.",
            ".#...#."};
    private static final String[] COPY_PX = {
            "#####..",
            "#...#..",
            "#.#####",
            "#.#...#",
            "###...#",
            "..#...#",
            "..#####"};
    private static final String[] CHECK_PX = {
            "......#",
            ".....##",
            "#...##.",
            "##.##..",
            ".###...",
            "..#...."};
    /** The height of the bar the content scrolls under once the banner has gone. */
    private static final int STICKY_H = 24;
    private final List<Link> links = new ArrayList<>();
    private final List<FeaturedScreen.Card> similar = new ArrayList<>();

    private record Link(String label, String url, int x, int y, int w, int h) {
    }

    ServerDetail(FeaturedScreen screen) {
        this.screen = screen;
        this.font = Minecraft.getInstance().font;
    }

    boolean active() {
        return server != null;
    }

    void open(FeaturedScreen.Card card) {
        server = card.server();
        from = card;
        startedAt = Util.getMillis();
        closing = false;
        scroll = 0;
        copiedAt = 0;
        chartKey = null;
        setRange(rangeIndex);
        loadSocial();
        screen.detailChanged(true);
    }

    void close() {
        if (server == null || closing) {
            return;
        }
        closing = true;
        startedAt = Util.getMillis();
        unfocusBox();
    }

    /** The comment field, made by the screen's init so it is one of its widgets; kept across resizes. */
    EditBox makeBox() {
        EditBox old = commentBox;
        commentBox = new EditBox(font, 0, 0, 100, 8, old, Component.literal("Comment"));
        commentBox.setBordered(false);
        commentBox.setMaxLength(MAX_COMMENT);
        commentBox.setHint(Component.literal("Say something...").withStyle(ChatFormatting.DARK_GRAY));
        commentBox.visible = false;
        return commentBox;
    }

    private void loadSocial() {
        socialSlug = server.slug();
        social = SocialApi.load(socialSlug);
        shownComments = 4;
        confirm = null;
        notice = null;
        posting = false;
        if (commentBox != null) {
            commentBox.setValue("");
        }
        unfocusBox();
    }

    /** The loaded page, or null while it loads or when it could not be. */
    private SocialApi.Page page() {
        return social != null && social.isDone() && !social.isCompletedExceptionally() ? social.getNow(null) : null;
    }

    private boolean boxFocused() {
        return commentBox != null && screen.getFocused() == commentBox;
    }

    private void unfocusBox() {
        if (boxFocused()) {
            screen.setFocused(null);
        }
    }

    private void say(String text, boolean atHeart) {
        notice = text;
        noticeAtHeart = atHeart;
        noticeAt = Util.getMillis();
    }

    private String liveNotice(boolean atHeart) {
        return notice != null && noticeAtHeart == atHeart && Util.getMillis() - noticeAt < NOTICE_MS ? notice : null;
    }

    /** Why this player can't {@code what} ("heart it", "comment") here yet, in a few words. */
    private static String whyNot(SocialApi.Me me, String what) {
        if (me.banned) {
            return "You can't " + what + " any more";
        }
        if (me.played == 0 && !cc.serverlist.featured.telemetry.Telemetry.enabled()) {
            return "Turn on play stats to " + what;
        }
        int need = Math.max(1, (me.need - me.played + 59) / 60);
        return me.played == 0
                ? "Play " + (me.need / 60) + " min here to " + what
                : "Play " + need + " more min to " + what;
    }

    private static String errorText(String error, SocialApi.Me me) {
        return switch (error == null ? "" : error) {
            case "play" -> me != null ? whyNot(me, "comment") : "Play here first";
            case "banned" -> "You can't heart or comment any more";
            case "filtered" -> "That can't be posted";
            case "link" -> "Links aren't allowed in comments";
            case "length" -> "Keep it under " + MAX_COMMENT + " characters";
            case "slow" -> "Slow down: try again in a minute";
            case "signin" -> "Couldn't confirm your Minecraft login";
            case "offline" -> "Couldn't reach serverlist.cc";
            default -> "Something went wrong";
        };
    }

    /** 0 → 1 as the popup opens; 1 → 0 as it closes, then inactive. */
    private float progress() {
        long elapsed = Util.getMillis() - startedAt;
        if (closing) {
            float t = 1f - Math.min(1f, elapsed / (float) CLOSE_MS);
            if (t <= 0f) {
                server = null;
                from = null;
                closing = false;
                screen.detailChanged(false);
                return 0f;
            }
            return t;
        }
        return Math.min(1f, elapsed / (float) OPEN_MS);
    }

    private static float easeOut(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** The panel's rectangle for a screen this size: centred, at most 470 wide. */
    private void layoutPanel() {
        int w = screen.width;
        int h = screen.height;
        pw = Math.min(470, w - 20);
        ph = Math.min(h - 20, 460);
        px = (w - pw) / 2;
        py = (h - ph) / 2;
    }

    // ------------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------------

    void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        float t = easeOut(progress());
        if (server == null) {
            return;
        }
        TrackedServer s = server;
        ServerData ping = screen.liveFor(s);
        layoutPanel();
        g.fill(0, 0, screen.width, screen.height, ((int) (t * 0x99) << 24) | 0x030504);
        if (t < 0.05f) {
            return;
        }
        int lift = Math.round((1f - t) * 12);
        py += lift;
        boolean live = !closing && t >= 0.999f;
        int mx = live ? mouseX : -1;
        int my = live ? mouseY : -1;
        boolean inPanel = FeaturedScreen.inside(mx, my, px, py, pw, ph);

        Round.fill(g, px, py, pw, ph, PR, FeaturedScreen.PANEL_SOLID);
        links.clear();
        similar.clear();
        rangeHits.clear();
        commentHits.clear();
        boolean boxWas = commentBox != null && commentBox.visible;
        if (commentBox != null) {
            commentBox.visible = false;
        }
        boxW = 0;
        // Once scrolled, the content goes under a title bar that grows in as the banner leaves,
        // never less than the corner's radius tall so the banner's square edge can't show there.
        int bar = scroll <= 0 ? 0 : Math.max(PR, Math.min(scroll, STICKY_H));
        g.enableScissor(px, py + bar, px + pw, py + ph - PR);
        int bottom = drawBody(g, s, ping, py - scroll, inPanel && my >= py + bar ? mx : -1, inPanel ? my : -1);
        contentH = bottom + scroll - py + PAD;
        g.disableScissor();
        // The field draws after the panel, unclipped, so it is shown only while all of it is in view.
        if (commentBox != null && boxW > 0) {
            boolean inView = boxY >= py + bar && boxY + 18 <= py + ph - PR && !closing;
            commentBox.visible = inView;
            commentBox.setX(boxX + 7);
            commentBox.setY(boxY + 5);
            commentBox.setWidth(Math.max(10, boxW - 14 - postW));
            if (!inView && boxWas) {
                unfocusBox();
            }
        } else {
            unfocusBox();
        }
        if (bar > PR) {
            g.enableScissor(px, py, px + pw, py + bar);
            int iy = py + bar - STICKY_H + (STICKY_H - 14) / 2;
            screen.drawIcon(g, s, ping, px + PAD, iy, 14, 1);
            int tx = px + PAD + 14 + 6;
            g.text(font, screen.truncate(s.name(), pw - (tx - px) - CLOSE_S - 16), tx, iy + 3, FeaturedScreen.WHITE, false);
            g.disableScissor();
            g.fill(px + 1, py + bar - 1, px + pw - 1, py + bar, 0x1FFFFFFF);
        }

        // The cross, always in the corner.
        closeX = px + pw - CLOSE_S - 5;
        closeY = py + (STICKY_H - CLOSE_S) / 2;
        boolean closeHover = FeaturedScreen.inside(mx, my, closeX, closeY, CLOSE_S, CLOSE_S);
        Round.fill(g, closeX, closeY, CLOSE_S, CLOSE_S, 3, closeHover ? 0xE0222826 : 0xB00A0D0B);
        FeaturedScreen.drawPixels(g, CROSS, closeX + (CLOSE_S - 8) / 2, closeY + (CLOSE_S - 8) / 2, closeHover ? FeaturedScreen.WHITE : 0xFFCFD6D1);

        int max = maxScroll();
        if (max > 0) {
            int trackY = py + PR + 2;
            int trackH = ph - PR * 2 - 4;
            int thumbH = Math.max(16, trackH * trackH / (max + trackH));
            int thumbY = trackY + (trackH - thumbH) * scroll / max;
            Round.fill(g, px + pw - 5, thumbY, 3, thumbH, 1, inPanel && mx >= px + pw - 12 ? 0x99FFFFFF : 0x55FFFFFF);
            if (scroll < 8) {
                // Where the content goes on: the content fades out at the foot of the panel,
                // and a small pill sits in the fade.
                int fadeTop = py + ph - PR - 30;
                g.fillGradient(px + 1, fadeTop, px + pw - 1, py + ph - PR, 0x000C100E, 0xF20C100E);
                String hint = "▾ " + FeaturedScreen.tiny("Scroll for more");
                int hw = font.width(hint) + 14;
                int hx = px + (pw - hw) / 2;
                int hy = py + ph - 22;
                Round.fill(g, hx, hy, hw, 15, 3, 0xE00A0D0B);
                Round.outline(g, hx, hy, hw, 15, 3, 0x30FFFFFF);
                g.text(font, hint, hx + 7, hy + 4, 0xFFCFD6D1, false);
            }
        }
    }

    private int maxScroll() {
        return Math.max(0, contentH - ph);
    }

    private boolean pinged(ServerData ping) {
        return ping.state() == ServerData.State.SUCCESSFUL || ping.state() == ServerData.State.INCOMPATIBLE;
    }

    private int online(TrackedServer s, ServerData ping) {
        return pinged(ping) && ping.players != null ? ping.players.online() : s.players();
    }

    private int maxPlayers(TrackedServer s, ServerData ping) {
        return pinged(ping) && ping.players != null ? ping.players.max() : s.maxPlayers();
    }

    private List<String[]> linkDefs(TrackedServer s) {
        List<String[]> out = new ArrayList<>();
        if (s.discord() != null) {
            out.add(new String[]{"Discord", s.discord().startsWith("http") ? s.discord() : "https://" + s.discord()});
        }
        if (s.website() != null) {
            out.add(new String[]{"Website", s.website()});
        }
        if (s.store() != null) {
            out.add(new String[]{"Store", s.store()});
        }
        return out;
    }

    /** Hearts and comments to show over the banner; the page's own read keeps them current. */
    private Social.Counts social(TrackedServer s) {
        return Social.of(s);
    }

    /** Everything inside the panel, from {@code top}; returns the bottom of the last piece. */
    private int drawBody(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int top, int mx, int my) {
        int bannerH = FeaturedScreen.clamp(Math.min(pw * 24 / 100, ph * 30 / 100), 70, 120);
        drawBanner(g, s, ping, top, bannerH, mx, my);

        int x = px + PAD;
        int w = pw - PAD * 2;
        int y = top + bannerH + PAD;
        boolean wide = w >= 360;
        int leftW = wide ? (w - COL_GAP) * 58 / 100 : w;
        int rightX = wide ? x + leftW + COL_GAP : x;
        int rightW = wide ? w - leftW - COL_GAP : w;

        int leftBottom = drawStats(g, s, ping, x, y, leftW);
        leftBottom = drawTags(g, s, x, leftBottom + 8, leftW);
        leftBottom = drawActions(g, s, x, leftBottom + 10, leftW, mx, my);
        // Comments, when there are any, take the right column and About goes under Join;
        // without them About has the right column to itself. A host network's server (Swift)
        // has no comments here: its screenshots take that column instead.
        cc.serverlist.featured.api.HostNetworks.Info host = cc.serverlist.featured.api.HostNetworks.info(s);
        List<String> shots = host == null ? List.of() : host.screenshots();
        boolean comments = host == null;
        boolean gallery = !shots.isEmpty();
        int rightBottom;
        if (gallery && wide) {
            rightBottom = drawGallery(g, s, shots, rightX, y, rightW);
            leftBottom = drawAbout(g, s, ping, x, leftBottom + SECTION_GAP + 4, leftW, mx, my);
        } else if (gallery) {
            int ry = drawGallery(g, s, shots, x, leftBottom + SECTION_GAP, w) + 10;
            rightBottom = drawAbout(g, s, ping, x, ry, w, mx, my);
        } else if (comments && wide) {
            rightBottom = drawComments(g, s, rightX, y, rightW, mx, my);
            leftBottom = drawAbout(g, s, ping, x, leftBottom + SECTION_GAP + 4, leftW, mx, my);
        } else {
            int ry = wide ? y : leftBottom + SECTION_GAP;
            ry = comments ? drawComments(g, s, rightX, ry, rightW, mx, my) + 10 : ry;
            rightBottom = drawAbout(g, s, ping, rightX, ry, rightW, mx, my);
        }
        y = Math.max(leftBottom, rightBottom) + SECTION_GAP;
        y = drawActivity(g, x, y, w, mx, my) + SECTION_GAP;
        y = drawFacts(g, s, ping, x, y, w) + SECTION_GAP;
        y = drawSimilar(g, s, x, y, w, mx, my);
        return y;
    }

    /** The art across the top, with the icon, name, address and the hearts over its foot. */
    private void drawBanner(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int y, int h, int mx, int my) {
        RemoteTextures.Tex banner = Artwork.banner(s, pw, true);
        if (banner != null) {
            FeaturedScreen.blitCover(g, banner, px, y, pw, h, 0f, 1f, PR, true, false);
        } else {
            int a = Artwork.accent(s, ping);
            int c1 = a == 0 ? 0xFF1C2320 : FeaturedScreen.shade(a, 0.55f);
            int c2 = a == 0 ? 0xFF101412 : FeaturedScreen.shade(a, 0.25f);
            Round.fill(g, px, y, pw, h, PR, c1, true, false);
            g.fillGradient(px, y + PR, px + pw, y + h, c1, c2);
        }
        int band = 52;
        g.fillGradient(px, y + h - band - 12, px + pw, y + h - band, 0x00000000, 0x80080B09);
        g.fill(px, y + h - band, px + pw, y + h, 0x80080B09);

        int icon = 36;
        int ix = px + PAD;
        int iy = y + h - band + (band - icon) / 2;
        screen.drawIcon(g, s, ping, ix, iy, icon, 1);
        int tx = ix + icon + 10;
        Social.Counts social = social(s);
        String hearts = social == null ? null : FeaturedScreen.compact(social.hearts());
        String comments = social == null ? null : FeaturedScreen.compact(social.comments());
        int socialW = social == null ? 0 : Icons.HEART_ADVANCE + font.width(hearts) + 10 + 10 + font.width(comments);
        int room = px + pw - PAD - socialW - 10 - tx;
        // The flag after the name (none for English), twice its card size beside the big name.
        Icons.Icon flag = FeaturedScreen.flagFor(s);
        int flagW = flag == null ? 0 : Icons.FLAG * 2 + 6;
        int nameRoom = room - flagW;
        // The name as big as fits: twice the font, else one and a half, else plain and cut short.
        float nameScale = font.width(s.name()) * 2f <= nameRoom ? 2f : font.width(s.name()) * 1.5f <= nameRoom ? 1.5f : 1f;
        int nameEnd;
        int nameTop;
        if (nameScale > 1f) {
            int nameH = Math.round(8 * nameScale);
            nameTop = iy + 2 + (16 - nameH);
            screen.textScaled(g, Component.literal(s.name()), tx, nameTop, nameScale, FeaturedScreen.WHITE);
            nameEnd = tx + Math.round(font.width(s.name()) * nameScale);
        } else {
            String cut = screen.truncate(s.name(), nameRoom);
            nameTop = iy + 10;
            g.text(font, cut, tx, nameTop, FeaturedScreen.WHITE);
            nameEnd = tx + font.width(cut);
        }
        if (flag != null) {
            int times = nameScale >= 2f ? 2 : 1;
            int fs = Icons.FLAG * times;
            int fx = nameEnd + 6;
            int fy = nameTop + (Math.round(7 * nameScale) - fs) / 2;
            flag.draw(g, fx, fy, 0xFFFFFFFF, times);
            if (FeaturedScreen.inside(mx, my, fx, fy, fs, fs)) {
                g.setTooltipForNextFrame(font, Component.literal("Played in " + cc.serverlist.featured.api.Languages.name(cc.serverlist.featured.api.Languages.of(s))), mx, my);
            }
        }
        g.text(font, screen.truncate(s.address(), room), tx, iy + icon - 11, 0xFFB9C2BC, false);
        if (social != null) {
            int sx = px + pw - PAD - socialW;
            int sy = iy + (icon - 8) / 2;
            Icons.HEART.draw(g, sx, sy - 1);
            g.text(font, hearts, sx + Icons.HEART_ADVANCE, sy, 0xFFE6EBE7, false);
            int bx = sx + Icons.HEART_ADVANCE + font.width(hearts) + 10;
            FeaturedScreen.drawBubble(g, bx, sy, 0xFFCFD6D1);
            g.text(font, comments, bx + 10, sy, 0xFFE6EBE7, false);
        }
    }

    /** Online now, yesterday and the record, as three boxes. */
    private int drawStats(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int w) {
        List<String[]> cells = new ArrayList<>();
        boolean down = FeaturedScreen.unreachable(s, ping);
        cells.add(new String[]{"Online", down ? "offline" : FeaturedScreen.fmt(online(s, ping)), "live"});
        if (s.dayAgo() >= 0) {
            cells.add(new String[]{"Yesterday", FeaturedScreen.fmt(s.dayAgo()), ""});
        } else if (s.weekAgo() >= 0) {
            cells.add(new String[]{"Last week", FeaturedScreen.fmt(s.weekAgo()), ""});
        }
        if (s.peakPlayers() > 0) {
            cells.add(new String[]{"Record", FeaturedScreen.fmt(s.peakPlayers()), ""});
        }
        int n = cells.size();
        int gap = 6;
        int cw = (w - (n - 1) * gap) / n;
        int ch = 34;
        for (int i = 0; i < n; i++) {
            int cx = x + i * (cw + gap);
            Round.fill(g, cx, y, cw, ch, 4, CELL);
            String[] c = cells.get(i);
            int vx = cx + 7;
            String value = c[1];
            int fit = cw - (vx - cx) - 5;
            if (font.width(value) * 1.5f > fit && !c[1].equals("offline")) {
                // 216,762 doesn't fit big: 217ᴋ does.
                value = FeaturedScreen.compact(Integer.parseInt(c[1].replace(",", "")));
            }
            if (font.width(value) * 1.5f <= fit) {
                screen.textScaled(g, Component.literal(value), vx, y + 6, 1.5f, FeaturedScreen.WHITE);
            } else {
                g.text(font, screen.truncate(value, cw - (vx - cx) - 5), vx, y + 7, FeaturedScreen.WHITE);
            }
            g.text(font, screen.truncate(FeaturedScreen.tiny(c[0]), cw - 12), cx + 7, y + ch - 11, FeaturedScreen.MUTED, false);
        }
        return y + ch;
    }

    /** The tags as plain grey chips, like the buttons: no genre colours. */
    private int drawTags(GuiGraphicsExtractor g, TrackedServer s, int x, int y, int w) {
        int cx = x;
        boolean any = false;
        for (String label : FeaturedScreen.chipLabels(s)) {
            String text = FeaturedScreen.tiny(label);
            int cw = font.width(text) + 12;
            if (cx + cw > x + w) {
                break;
            }
            Round.fill(g, cx, y, cw, 14, 3, CELL);
            g.text(font, text, cx + 6, FeaturedScreen.tinyY(y, 14), 0xFFCFD6D1, false);
            cx += cw + 4;
            any = true;
        }
        return any ? y + 14 : y - 8;
    }

    /** Join, the heart, Save and Copy IP. */
    private int drawActions(GuiGraphicsExtractor g, TrackedServer s, int x, int y, int w, int mx, int my) {
        boolean social = true;
        int gap = 5;
        heartW = social ? BTN_H + 4 : 0;
        int rest = w - heartW - (social ? gap : 0);
        joinW = rest * 40 / 100;
        favW = (rest - joinW - gap * 2) / 2;
        copyW = rest - joinW - favW - gap * 2;
        joinX = x;
        joinY = heartY = favY = copyY = y;
        drawJoin(g, joinX, y, joinW, BTN_H, FeaturedScreen.inside(mx, my, joinX, y, joinW, BTN_H));
        int bx = x + joinW + gap;
        if (social) {
            heartX = bx;
            SocialApi.Page page = page();
            SocialApi.Me me = page == null ? null : page.me;
            boolean on = me != null && me.hearted;
            // Dimmed until this player may heart it: they have to have played here.
            boolean able = on || me != null && me.eligible();
            boolean hover = FeaturedScreen.inside(mx, my, heartX, y, heartW, BTN_H);
            Round.fill(g, heartX, y, heartW, BTN_H, 4, on ? 0xFF6A1F29 : hover && able ? 0x33FF5F6D : 0x1FFF5F6D);
            Icons.HEART.draw(g, heartX + (heartW - Icons.HEART.w()) / 2, y + (BTN_H - Icons.HEART.h()) / 2, able ? 0xFFFFFFFF : 0x80FFFFFF);
            String said = liveNotice(true);
            if (said != null) {
                g.setTooltipForNextFrame(font, Component.literal(said), heartX - 8, y + BTN_H + 16);
            } else if (hover) {
                String tip = page == null ? (this.social != null && this.social.isDone() ? "Couldn't reach serverlist.cc" : "Loading...")
                        : me == null ? "Sign in to Minecraft to heart servers"
                        : on ? "Hearted · click to take it back"
                        : me.eligible() ? "Heart this server"
                        : whyNot(me, "heart it");
                g.setTooltipForNextFrame(font, Component.literal(tip), mx, my);
            }
            bx += heartW + gap;
        } else {
            heartX = -1000;
        }
        favX = bx;
        boolean saved = screen.isStarred(s);
        button(g, favX, y, favW, FeaturedScreen.tiny(saved ? "Saved" : "Save"), STAR_PX, saved ? FeaturedScreen.GOLD : FeaturedScreen.WHITE, mx, my);
        copyX = favX + favW + gap;
        boolean copied = Util.getMillis() - copiedAt < 1500;
        button(g, copyX, y, copyW, FeaturedScreen.tiny(copied ? "Copied" : "Copy IP"), copied ? CHECK_PX : COPY_PX, copied ? FeaturedScreen.DOT_GREEN : FeaturedScreen.WHITE, mx, my);
        if (FeaturedScreen.inside(mx, my, copyX, y, copyW, BTN_H) && !copied) {
            g.setTooltipForNextFrame(font, Component.literal(s.address()).withStyle(ChatFormatting.GRAY), mx, my);
        }
        return y + BTN_H;
    }

    /** A quiet button: outlined, a pixel icon and the word, centred together. */
    private void button(GuiGraphicsExtractor g, int x, int y, int w, String label, String[] icon, int color, int mx, int my) {
        boolean hover = FeaturedScreen.inside(mx, my, x, y, w, BTN_H);
        // No outline: the fill is the button, and it lightens under the mouse.
        Round.fill(g, x, y, w, BTN_H, 4, hover ? 0x33FFFFFF : CELL);
        int iconW = icon[0].length();
        boolean withIcon = font.width(label) + iconW + 5 <= w - 10;
        String text = screen.truncate(label, w - 8);
        int total = font.width(text) + (withIcon ? iconW + 5 : 0);
        int tx = x + (w - total) / 2;
        if (withIcon) {
            FeaturedScreen.drawPixels(g, icon, tx, y + (BTN_H - icon.length) / 2, color);
            tx += iconW + 5;
        }
        g.text(font, text, tx, FeaturedScreen.tinyY(y, BTN_H), color, false);
    }

    /** The green Join: a play triangle and the word, with the bevel the vanilla buttons have. */
    private void drawJoin(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hover) {
        Round.fill(g, x, y, w, h, 4, hover ? 0xFF4CB052 : 0xFF3FA046);
        String label = FeaturedScreen.tiny("Join");
        int th = 7;
        int total = 4 + 6 + font.width(label);
        int tx = x + (w - total) / 2;
        int ty = y + (h - th) / 2;
        for (int i = 0; i < th; i++) {
            int len = Math.min(i, th - 1 - i) + 1;
            g.fill(tx, ty + i, tx + len, ty + i + 1, FeaturedScreen.WHITE);
        }
        g.text(font, label, tx + 10, FeaturedScreen.tinyY(y, h), FeaturedScreen.WHITE, false);
    }

    /**
     * Comments from players of the server, newest first, and the field to add one. Only players
     * with playtime here may write: for anyone else the field says what it takes.
     */
    private int drawComments(GuiGraphicsExtractor g, TrackedServer s, int x, int y, int w, int mx, int my) {
        SocialApi.Page page = page();
        g.text(font, FeaturedScreen.tiny("Comments"), x, y, 0xFFE6EBE7, false);
        if (page != null && page.count > 0) {
            String n = FeaturedScreen.compact(page.count);
            g.text(font, n, x + w - font.width(n), y, FeaturedScreen.MUTED, false);
        }
        y += 13;
        if (page == null) {
            boolean failed = social != null && social.isDone();
            Round.fill(g, x, y, w, 22, 4, CELL);
            g.text(font, FeaturedScreen.tiny(failed ? "Couldn't load comments" : "Loading..."), x + 7, FeaturedScreen.tinyY(y, 22), FeaturedScreen.MUTED, false);
            return y + 22;
        }
        List<SocialApi.Comment> list;
        synchronized (page) {
            list = List.copyOf(page.comments);
        }
        int n = Math.min(shownComments, list.size());
        for (int k = 0; k < n; k++) {
            y = drawComment(g, page, list.get(k), x, y, w, mx, my) + 5;
        }
        if (list.isEmpty()) {
            g.text(font, FeaturedScreen.tiny("No comments yet"), x, y + 1, FeaturedScreen.MUTED, false);
            y += 14;
        } else if (n < list.size() || page.more) {
            String more = FeaturedScreen.tiny(page.loadingMore ? "Loading..." : "Show more");
            int mw = font.width(more);
            boolean hover = FeaturedScreen.inside(mx, my, x, y - 1, mw + 4, 11);
            g.text(font, more, x, y, hover ? FeaturedScreen.WHITE : FeaturedScreen.MUTED, false);
            commentHits.add(new CommentHit("cmore", x, y - 1, mw + 4, 11));
            y += 14;
        }
        return drawCommentField(g, page, x, y, w, mx, my);
    }

    private int drawComment(GuiGraphicsExtractor g, SocialApi.Page page, SocialApi.Comment c, int x, int y, int w, int mx, int my) {
        List<FormattedCharSequence> lines = font.split(Component.literal(c.text()), w - 14);
        int n = Math.min(4, lines.size());
        int h = 22 + n * 10;
        boolean hover = FeaturedScreen.inside(mx, my, x, y, w, h);
        Round.fill(g, x, y, w, h, 4, CELL);
        // Their face, by UUID so a name change doesn't lose it; a plain tile until it loads.
        RemoteTextures.Tex face = RemoteTextures.get("head:" + c.uuid(), "https://mc-heads.net/avatar/" + c.uuid().replace("-", "") + "/64");
        if (face != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, face.id(), x + 6, y + 6, 0f, 0f, 8, 8, 8, 8);
            Round.mask(g, x + 6, y + 6, 8, 8, 2, CELL);
        } else {
            Round.fill(g, x + 6, y + 6, 8, 8, 2, FeaturedScreen.TILE_BG);
        }
        boolean mine = page.me != null && c.uuid().equals(page.me.uuid);
        // The action on the right, shown on hover, or while it waits for its second click.
        String action = mine ? "cdel:" + c.id() : "crep:" + c.id();
        String label = null;
        int labelColor = FeaturedScreen.MUTED;
        if (!mine && reported.contains(c.id())) {
            label = hover ? FeaturedScreen.tiny("Reported") : null;
        } else if (action.equals(confirm)) {
            label = FeaturedScreen.tiny(mine ? "Delete?" : "Report?");
            labelColor = 0xFFFF7A86;
        } else if (hover && page.me != null) {
            label = FeaturedScreen.tiny(mine ? "Delete" : "Report");
        }
        int labelW = label == null ? 0 : font.width(label) + 8;
        // The name first; then when, then how long they had played, as far as there is room.
        int room = w - 18 - 6 - labelW;
        String name = screen.truncate(c.name(), room);
        String meta = " · " + ago(c.at()) + (c.played() >= 60 ? " · " + played(c.played()) : "");
        if (font.width(name) + font.width(meta) > room) {
            meta = " · " + ago(c.at());
        }
        if (font.width(name) + font.width(meta) > room) {
            meta = "";
        }
        g.text(font, name, x + 18, y + 6, mine ? FeaturedScreen.GOLD : 0xFFCFD6D1, false);
        g.text(font, screen.truncate(meta, room - font.width(name)), x + 18 + font.width(name), y + 6, FeaturedScreen.MUTED, false);
        if (label != null) {
            int lx = x + w - 6 - font.width(label);
            boolean on = FeaturedScreen.inside(mx, my, lx - 4, y + 3, labelW, 13);
            g.text(font, label, lx, y + 6, on && labelColor == FeaturedScreen.MUTED ? FeaturedScreen.WHITE : labelColor, false);
            if (!label.equals(FeaturedScreen.tiny("Reported"))) {
                commentHits.add(new CommentHit(action, lx - 4, y + 3, labelW, 13));
            }
        }
        for (int i = 0; i < n; i++) {
            g.text(font, lines.get(i), x + 7, y + 19 + i * 10, 0xFFE6EBE7, false);
        }
        return y + h;
    }

    /** The field, or in its place what it takes to write here. */
    private int drawCommentField(GuiGraphicsExtractor g, SocialApi.Page page, int x, int y, int w, int mx, int my) {
        SocialApi.Me me = page.me;
        int h = 18;
        if (me == null || !me.eligible()) {
            Round.fill(g, x, y, w, h, 4, 0x0AFFFFFF);
            String why = me == null ? "Sign in to Minecraft to comment" : whyNot(me, "comment");
            g.text(font, screen.truncate(FeaturedScreen.tiny(why), w - 14), x + 7, FeaturedScreen.tinyY(y, h), 0xFF6F7A73, false);
            return y + h;
        }
        boolean focused = boxFocused();
        boolean hover = FeaturedScreen.inside(mx, my, x, y, w, h);
        Round.fill(g, x, y, w, h, 4, focused ? 0x1AFFFFFF : hover ? 0x10FFFFFF : 0x08FFFFFF);
        Round.outline(g, x, y, w, h, 4, focused ? 0x66FFFFFF : hover ? 0x45FFFFFF : 0x30FFFFFF);
        boxX = x;
        boxY = y;
        boxW = w;
        String text = commentBox == null ? "" : commentBox.getValue();
        postW = 0;
        if (posting || !text.isBlank()) {
            String post = FeaturedScreen.tiny(posting ? "Posting" : "Post");
            postW = font.width(post) + 12;
            postX = x + w - postW;
            boolean on = !posting && FeaturedScreen.inside(mx, my, postX, y, postW, h);
            g.text(font, post, postX + 5, FeaturedScreen.tinyY(y, h), on ? FeaturedScreen.WHITE : FeaturedScreen.DOT_GREEN, false);
            if (!posting) {
                commentHits.add(new CommentHit("post", postX, y, postW, h));
            }
        }
        commentHits.add(new CommentHit("box", x, y, w - postW, h));
        y += h;
        String said = liveNotice(false);
        if (said != null) {
            g.text(font, FeaturedScreen.tiny(said), x + 2, y + 4, 0xFFFF7A86, false);
            y += 13;
        } else if (text.length() > MAX_COMMENT - 30) {
            String left = (MAX_COMMENT - text.length()) + "";
            g.text(font, left, x + w - font.width(left) - 2, y + 4, FeaturedScreen.MUTED, false);
            y += 13;
        }
        return y;
    }

    /** "now", "5m", "3h", "2d", "6w", "4mo", "2y". */
    private static String ago(Instant at) {
        long s = Math.max(0, (System.currentTimeMillis() - at.toEpochMilli()) / 1000);
        if (s < 60) {
            return "now";
        }
        if (s < 3600) {
            return s / 60 + "m";
        }
        if (s < 86400) {
            return s / 3600 + "h";
        }
        long d = s / 86400;
        if (d < 14) {
            return d + "d";
        }
        if (d < 60) {
            return d / 7 + "w";
        }
        if (d < 365) {
            return d / 30 + "mo";
        }
        return d / 365 + "y";
    }

    /** "45m played", "12h played". */
    private static String played(int seconds) {
        int m = seconds / 60;
        return (m < 60 ? m + "m" : m / 60 + "h") + " played";
    }

    /** What the server says about itself: its MOTD in its own colours, description, friends on it, links. */
    private int drawAbout(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int w, int mx, int my) {
        g.text(font, FeaturedScreen.tiny("About"), x, y, 0xFFE6EBE7, false);
        y += 13;
        Component motd = FeaturedScreen.liveMotd(ping);
        if (motd == null && !s.motd().isEmpty()) {
            motd = Component.literal(s.motd());
        }
        if (motd != null) {
            List<Component> lines = FeaturedScreen.motdLines(motd);
            if (lines.size() > 2) {
                lines = lines.subList(0, 2);
            }
            if (!lines.isEmpty()) {
                int mh = lines.size() * 10 + 8;
                Round.fill(g, x, y, w, mh, 4, 0x66000000);
                for (int i = 0; i < lines.size(); i++) {
                    List<FormattedCharSequence> split = font.split(lines.get(i), w - 10);
                    if (!split.isEmpty()) {
                        FormattedCharSequence seq = split.get(0);
                        g.text(font, seq, x + (w - font.width(seq)) / 2, y + 5 + i * 10, 0xFFAAAAAA);
                    }
                }
                y += mh + 6;
            }
        }
        if (s.description() != null && !s.description().isBlank()) {
            y = drawDescription(g, s.description(), x, y, w) + 4;
        }
        List<String> friends = screen.friendsOn(s);
        if (!friends.isEmpty()) {
            String text = friends.size() == 1 ? friends.get(0) + " is playing"
                    : friends.get(0) + " and " + (friends.size() - 1) + (friends.size() == 2 ? " friend are" : " friends are") + " playing";
            g.fill(x, y + 2, x + 3, y + 5, FeaturedScreen.DOT_GREEN);
            g.text(font, screen.truncate(text, w - 6), x + 6, y, FeaturedScreen.MUTED, false);
            y += 12;
        }
        List<String[]> defs = linkDefs(s);
        if (!defs.isEmpty()) {
            int gap = 4;
            int bw = (w - (defs.size() - 1) * gap) / defs.size();
            for (int i = 0; i < defs.size(); i++) {
                int bx = x + i * (bw + gap);
                String[] def = defs.get(i);
                boolean hover = FeaturedScreen.inside(mx, my, bx, y, bw, 16);
                Round.fill(g, bx, y, bw, 16, 3, hover ? CELL_HOVER : CELL);
                String label = screen.truncate(FeaturedScreen.tiny(def[0]) + " ↗", bw - 4);
                g.text(font, label, bx + (bw - font.width(label)) / 2, FeaturedScreen.tinyY(y, 16), FeaturedScreen.WHITE, false);
                links.add(new Link(def[0], def[1], bx, y, bw, 16));
                if (hover) {
                    g.setTooltipForNextFrame(font, Component.literal(def[1]).withStyle(ChatFormatting.GRAY), mx, my);
                }
            }
            y += 16;
        }
        return y;
    }

    /**
     * The description as its owner wrote it: each line break kept, a blank line between
     * paragraphs drawn as a half-line gap, runs of spaces and stray markdown markers tidied.
     * Up to {@link #DESCRIPTION_LINES} lines, the last one ending "..." when there's more.
     */
    private int drawDescription(GuiGraphicsExtractor g, String text, int x, int y, int w) {
        String[] paras = text.replace("\r\n", "\n").replace('\r', '\n').trim().split("\n");
        int drawn = 0;
        boolean gap = false;
        for (int p = 0; p < paras.length; p++) {
            String line = paras[p].replaceAll("[\\t ]+", " ").replaceAll("(\\*\\*|__)", "").trim();
            if (line.isEmpty()) {
                gap = drawn > 0;
                continue;
            }
            if (gap) {
                y += 5;
                gap = false;
            }
            boolean bullet = line.matches("^[-*•]\\s+.*");
            if (bullet) {
                line = line.replaceFirst("^[-*•]\\s+", "");
            }
            int indent = bullet ? 8 : 0;
            List<FormattedCharSequence> wrapped = font.split(Component.literal(line), w - indent);
            for (int i = 0; i < wrapped.size(); i++) {
                if (drawn == DESCRIPTION_LINES) {
                    return y;
                }
                boolean last = drawn == DESCRIPTION_LINES - 1
                        && (i < wrapped.size() - 1 || p < paras.length - 1);
                if (bullet && i == 0) {
                    g.text(font, "•", x + 1, y, FeaturedScreen.MUTED, false);
                }
                if (last) {
                    String plain = screen.truncate(plain(wrapped.get(i)) + "...", w - indent);
                    g.text(font, plain, x + indent, y, 0xFFC8CEC9, false);
                } else {
                    g.text(font, wrapped.get(i), x + indent, y, 0xFFC8CEC9, false);
                }
                y += 10;
                drawn++;
            }
        }
        return y;
    }

    private static final int DESCRIPTION_LINES = 16;

    private static String plain(FormattedCharSequence seq) {
        StringBuilder b = new StringBuilder();
        seq.accept((i, style, cp) -> {
            b.appendCodePoint(cp);
            return true;
        });
        return b.toString();
    }

    /**
     * A host network's screenshots, stacked at 16:9 down the column, rounded like the rest of
     * the panel; a dark placeholder while one loads. Returns the bottom of the last.
     */
    private int drawGallery(GuiGraphicsExtractor g, TrackedServer s, List<String> shots, int x, int y, int w) {
        g.text(font, FeaturedScreen.tiny("Screenshots"), x, y, 0xFFE6EBE7, false);
        y += 13;
        int h = w * 9 / 16;
        for (int i = 0; i < shots.size(); i++) {
            if (i > 0) {
                y += 6;
            }
            RemoteTextures.Tex tex = RemoteTextures.get("shot/" + s.slug() + "/" + i, shots.get(i), true);
            if (tex != null) {
                FeaturedScreen.blitCover(g, tex, x, y, w, h, 0f, 1f, 4, true, true);
            } else {
                Round.fill(g, x, y, w, h, 4, CELL);
            }
            y += h;
        }
        return y;
    }

    /** The facts in small boxes, three to a row. */
    private int drawFacts(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int w) {
        List<String[]> facts = new ArrayList<>();
        String version = FeaturedScreen.versionLabel(s, ping);
        if (version != null) {
            facts.add(new String[]{"Version", Categories.clean(version)});
        }
        facts.add(new String[]{"Address", s.address()});
        if (s.website() != null) {
            facts.add(new String[]{"Website", s.website().replaceFirst("^https?://", "").replaceFirst("/$", "")});
        }
        int cols = w >= 300 ? 3 : 2;
        int gap = 6;
        int cw = (w - (cols - 1) * gap) / cols;
        int ch = 30;
        for (int i = 0; i < facts.size(); i++) {
            int fx = x + (i % cols) * (cw + gap);
            int fy = y + (i / cols) * (ch + gap);
            Round.fill(g, fx, fy, cw, ch, 4, CELL);
            g.text(font, FeaturedScreen.tiny(facts.get(i)[0]), fx + 7, fy + 6, FeaturedScreen.MUTED, false);
            g.text(font, screen.truncate(facts.get(i)[1], cw - 14), fx + 7, fy + 17, FeaturedScreen.WHITE, false);
        }
        int rows = (facts.size() + cols - 1) / cols;
        return y + rows * ch + (rows - 1) * gap;
    }

    /** Players online: the chart on a panel, the range picker in its corner, the summary under it. */
    private int drawActivity(GuiGraphicsExtractor g, int x, int y, int w, int mx, int my) {
        ServerListApi.History h = historyNow();
        int pad = 10;
        int chartH = FeaturedScreen.clamp(ph / 4, 70, 110);
        int panelH = pad + 16 + chartH + 8 + 8 + pad;
        Round.fill(g, x, y, w, panelH, 5, CELL);
        g.text(font, FeaturedScreen.tiny("Players online"), x + pad, y + pad + 2, 0xFFE6EBE7, false);
        drawRangePicker(g, x + w - pad, y + pad - 2, mx, my);
        drawChart(g, h, x + pad, y + pad + 16, w - pad * 2, chartH, mx, my);
        int sy = y + pad + 16 + chartH + 8;
        if (h != null && h.size() > 1) {
            long sum = 0;
            int n = 0;
            int hi = 0;
            int lo = Integer.MAX_VALUE;
            for (int v : h.avg()) {
                if (v >= 0) {
                    sum += v;
                    n++;
                    hi = Math.max(hi, v);
                    lo = Math.min(lo, v);
                }
            }
            if (n > 0) {
                int sx = x + pad;
                String[][] parts = {{"Avg", FeaturedScreen.fmt((int) (sum / n))}, {"Peak", FeaturedScreen.fmt(hi)}, {"Low", FeaturedScreen.fmt(lo)}};
                for (int i = 0; i < parts.length; i++) {
                    String label = FeaturedScreen.tiny(parts[i][0]) + " ";
                    g.text(font, label, sx, sy, FeaturedScreen.MUTED, false);
                    sx += font.width(label);
                    g.text(font, parts[i][1], sx, sy, FeaturedScreen.WHITE, false);
                    sx += font.width(parts[i][1]);
                    if (i < parts.length - 1) {
                        g.text(font, " · ", sx, sy, 0xFF4E5852, false);
                        sx += font.width(" · ");
                    }
                }
            }
        }
        return y + panelH;
    }

    /** More like this: a row of the page's own cards, same main tag. */
    private int drawSimilar(GuiGraphicsExtractor g, TrackedServer s, int x, int y, int w, int mx, int my) {
        int cols = FeaturedScreen.clamp((w + 6) / (96 + 6), 2, 5);
        List<TrackedServer> list = screen.similarTo(s, cols);
        if (list.isEmpty()) {
            return y;
        }
        g.text(font, FeaturedScreen.tiny("More like this"), x, y, 0xFFE6EBE7, false);
        y += 13;
        int cw = (w - (cols - 1) * 6) / cols;
        int ch = FeaturedScreen.cardHeightFor(cw);
        for (int i = 0; i < list.size(); i++) {
            FeaturedScreen.Card card = new FeaturedScreen.Card(list.get(i), x + i * (cw + 6), y, cw, ch, false, "similar", i);
            similar.add(card);
            screen.drawCard(g, card, i, mx, my, false);
        }
        return y + ch;
    }

    // ---- the range picker and the chart ----------------------------------------------

    private ServerListApi.History historyNow() {
        return history != null && history.isDone() && !history.isCompletedExceptionally() ? history.getNow(null) : null;
    }

    private void drawRangePicker(GuiGraphicsExtractor g, int right, int y, int mx, int my) {
        int cx = right;
        for (int i = RANGE_LABELS.length - 1; i >= 0; i--) {
            String label = FeaturedScreen.tiny(RANGE_LABELS[i]);
            int bw = font.width(label) + 9;
            cx -= bw;
            boolean on = i == rangeIndex;
            boolean hover = FeaturedScreen.inside(mx, my, cx, y, bw, 14);
            Round.fill(g, cx, y, bw, 14, 3, on ? 0x1FFFFFFF : hover ? 0x14FFFFFF : 0x66000000);
            if (on) {
                Round.outline(g, cx, y, bw, 14, 3, 0xCCFFFFFF);
            }
            // Digits stand full height, so these centre as capitals do, not as small capitals.
            g.text(font, label, cx + 5, y + (14 - 7) / 2, on || hover ? FeaturedScreen.WHITE : FeaturedScreen.MUTED, false);
            rangeHits.add(new int[]{i, cx, y, bw, 14});
            cx -= 3;
        }
    }

    private void setRange(int i) {
        rangeIndex = i;
        history = ServerListApi.history(server.slug(), ServerListApi.HISTORY_RANGES[i]);
    }

    /**
     * The series as a green line over a fading fill, dashed gridlines with their values in a
     * gutter, the busiest moment tagged, a dot on now, and under the mouse the reading at that
     * moment. Each pixel column averages the buckets it covers.
     */
    private void drawChart(GuiGraphicsExtractor g, ServerListApi.History h, int x, int y, int w, int hgt, int mx, int my) {
        int labelW = 26;
        int plotX = x + labelW;
        int plotW = w - labelW;
        int base = y + hgt - 11;
        int plotH = base - y - 12;
        // The server's own colour, as on its Discord card; green when its icon gives none.
        int accent = Artwork.accent(server, null);
        int line = accent == 0 ? FeaturedScreen.DOT_GREEN : 0xFF000000 | (FeaturedScreen.lift(accent) & 0xFFFFFF);
        if (h == null || h.size() < 2) {
            String msg = history != null && history.isCompletedExceptionally() ? FeaturedScreen.tiny("No history yet") : FeaturedScreen.tiny("Loading") + FeaturedScreen.dots();
            g.text(font, msg, x + (w - font.width(msg)) / 2, y + hgt / 2 - 4, FeaturedScreen.MUTED, false);
            return;
        }
        int[] points = h.avg();
        int peak = 1;
        int peakAt = 0;
        for (int i = 0; i < points.length; i++) {
            if (points[i] > peak) {
                peak = points[i];
                peakAt = i;
            }
        }
        int ceil = niceCeiling(peak);
        for (int i = 0; i <= 3; i++) {
            int gy = base - plotH * i / 3;
            if (i == 0) {
                g.fill(plotX, gy, plotX + plotW, gy + 1, 0x26FFFFFF);
            } else {
                for (int dx = 0; dx < plotW; dx += 5) {
                    g.fill(plotX + dx, gy, plotX + Math.min(plotW, dx + 2), gy + 1, 0x14FFFFFF);
                }
            }
            String v = shortNum(ceil * i / 3);
            g.text(font, v, plotX - 4 - font.width(v), gy - 4, 0xFF6F7A73, false);
        }

        int scale = (int) Math.max(1, Math.round(Minecraft.getInstance().getWindow().getGuiScale()));
        int cols = plotW * scale;
        int plotHN = plotH * scale;
        String key = server.slug() + "|" + h.range() + "|" + System.identityHashCode(h) + "|" + cols + "x" + plotHN + "|" + ceil + "|" + Integer.toHexString(line);
        if (!key.equals(chartKey)) {
            buildChart(h, cols, plotHN, ceil, line, scale);
            chartKey = key;
        }
        int[] tops = chartTops;
        g.blit(CHART_ID, plotX, base - plotH, plotX + plotW, base, 0f, 1f, 0f, 1f);

        // The busiest moment, tagged; the latest reading, a dot.
        if (tops != null && tops.length == cols) {
            int pcol = (int) Math.min(cols - 1, (long) peakAt * cols / points.length + cols / points.length / 2);
            if (tops[pcol] != Integer.MIN_VALUE) {
                int pxl = plotX + pcol / scale;
                int pyl = base - plotH + tops[pcol] / scale;
                g.fill(pxl - 1, pyl - 1, pxl + 2, pyl + 2, line);
                String when = h.at()[peakAt] > 0 ? " · " + FeaturedScreen.tiny(PEAK_AT.format(Instant.ofEpochMilli(h.at()[peakAt]).atZone(ZoneId.systemDefault()))) : "";
                String tag = FeaturedScreen.tiny("Peak") + " " + FeaturedScreen.fmt(peak) + when;
                int tw = font.width(tag);
                int tagX = FeaturedScreen.clamp(pxl + 5, plotX, plotX + plotW - tw);
                if (tagX < pxl + 5 && tagX + tw > pxl - 2) {
                    tagX = Math.max(plotX, pxl - 5 - tw);
                }
                g.text(font, tag, tagX, Math.max(y, pyl - 9), 0xFFCFD6D1, false);
            }
            for (int c = cols - 1; c >= 0; c--) {
                if (tops[c] != Integer.MIN_VALUE) {
                    int ex = plotX + c / scale;
                    int ey = base - plotH + tops[c] / scale;
                    Round.fill(g, ex - 2, ey - 2, 5, 5, 2, line);
                    break;
                }
            }
        }

        long first = h.at()[0];
        String from = first > 0 ? ago(System.currentTimeMillis() - first) : "";
        g.text(font, FeaturedScreen.tiny(from), plotX, base + 3, 0xFF6F7A73, false);
        String now = FeaturedScreen.tiny("now");
        g.text(font, now, plotX + plotW - font.width(now), base + 3, 0xFF6F7A73, false);

        if (mx >= plotX && mx < plotX + plotW && my >= y && my <= base) {
            int px = Math.min(cols - 1, (mx - plotX) * scale + scale / 2);
            if (tops != null && tops.length == cols && tops[px] != Integer.MIN_VALUE) {
                int topY = base - plotH + tops[px] / scale;
                g.fill(mx, y, mx + 1, base, 0x50FFFFFF);
                g.fill(mx - 1, topY - 1, mx + 2, topY + 2, FeaturedScreen.WHITE);
                int i = Math.min(points.length - 1, (int) ((long) px * points.length / cols));
                int v = (int) Math.round((plotHN - 1 - tops[px]) * (double) ceil / (plotHN - 1));
                String when = h.at()[i] > 0 ? ago(System.currentTimeMillis() - h.at()[i]) : "";
                String label = FeaturedScreen.fmt(v) + (when.isEmpty() ? "" : " · " + FeaturedScreen.tiny(when));
                int lw = font.width(label) + 6;
                int lx = FeaturedScreen.clamp(mx - lw / 2, plotX, plotX + plotW - lw);
                Round.fill(g, lx, y - 2, lw, 12, 2, 0xF00A0D0B);
                g.text(font, label, lx + 3, y, FeaturedScreen.WHITE, false);
            }
        }
    }

    /**
     * Paints the plot into {@link #CHART_ID}: per pixel column the average of the buckets it
     * covers, a fill fading from the line to the baseline, and the line two pixels thick.
     */
    private void buildChart(ServerListApi.History h, int cols, int plotHN, int ceil, int lineColor, int scale) {
        int[] points = h.avg();
        int[] tops = new int[cols];
        NativeImage image = new NativeImage(cols, plotHN, true);
        int rgb = lineColor & 0xFFFFFF;
        for (int px = 0; px < cols; px++) {
            int i0 = (int) ((long) px * points.length / cols);
            int i1 = Math.max(i0 + 1, (int) ((long) (px + 1) * points.length / cols));
            long sum = 0;
            int n = 0;
            for (int i = i0; i < i1 && i < points.length; i++) {
                if (points[i] >= 0) {
                    sum += points[i];
                    n++;
                }
            }
            if (n == 0) {
                tops[px] = Integer.MIN_VALUE;
                continue;
            }
            int v = (int) (sum / n);
            int top = plotHN - 1 - (int) ((long) (plotHN - 1) * v / ceil);
            tops[px] = top;
            for (int row = top; row < plotHN; row++) {
                int alpha = 0x3C + (0x04 - 0x3C) * row / Math.max(1, plotHN - 1);
                image.setPixel(px, row, (alpha << 24) | rgb);
            }
        }
        int thick = Math.max(2, scale / 2 + 1);
        int prev = Integer.MIN_VALUE;
        for (int px = 0; px < cols; px++) {
            int t = tops[px];
            if (t == Integer.MIN_VALUE) {
                prev = t;
                continue;
            }
            int a = (prev == Integer.MIN_VALUE ? t : Math.min(t, prev)) - thick / 2;
            int b = (prev == Integer.MIN_VALUE ? t : Math.max(t, prev)) + thick - thick / 2;
            for (int row = Math.max(0, a); row < Math.min(plotHN, b); row++) {
                image.setPixel(px, row, lineColor);
            }
            prev = t;
        }
        chartTops = tops;
        try {
            cc.serverlist.featured.compat.Compat.registerTexture(CHART_ID, "serverlist chart", image, false);
        } finally {
            image.close();
        }
    }

    private static int niceCeiling(int n) {
        int want = (int) Math.ceil(n * 1.12);
        int mag = 1;
        while (mag * 10 <= want) {
            mag *= 10;
        }
        for (double m : new double[]{1, 1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10}) {
            if (mag * m >= want) {
                return (int) Math.round(mag * m);
            }
        }
        return mag * 10;
    }

    private static String shortNum(int n) {
        if (n >= 10_000) {
            return FeaturedScreen.tiny(Math.round(n / 1000.0) + "k");
        }
        if (n >= 1000) {
            return FeaturedScreen.tiny(String.format(Locale.US, "%.1fk", n / 1000.0).replace(".0k", "k"));
        }
        return String.valueOf(n);
    }

    private static String ago(long ms) {
        long m = ms / 60_000;
        if (m < 2) {
            return "now";
        }
        if (m < 90) {
            return m + "m ago";
        }
        long hrs = Math.round(ms / 3_600_000.0);
        if (hrs < 36) {
            return hrs + "h ago";
        }
        return Math.round(ms / 86_400_000.0) + "d ago";
    }

    // ------------------------------------------------------------------
    // Input, in screen units
    // ------------------------------------------------------------------

    /**
     * Outside the panel closes it. Inside, the button going down only notes what is under it;
     * the action happens when it comes back up over the same thing, and a drag scrolls.
     */
    boolean mouseClicked(double mx, double my, int button) {
        if (server == null || closing) {
            return true;
        }
        if (!FeaturedScreen.inside(mx, my, px, py, pw, ph)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT || button == InputConstants.MOUSE_BUTTON_RIGHT) {
                close();
            }
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) {
            return true;
        }
        pressed = true;
        dragging = false;
        pressX = mx;
        pressY = my;
        pressScroll = scroll;
        pressHit = hitAt(mx, my);
        if (pressHit == null || !pressHit.equals("box") && !pressHit.equals("post")) {
            unfocusBox();
        }
        if (pressHit == null || !pressHit.startsWith("cdel:") && !pressHit.startsWith("crep:")) {
            confirm = null;
        }
        return true;
    }

    boolean mouseDragged(double mx, double my, int button) {
        if (!pressed || button != InputConstants.MOUSE_BUTTON_LEFT || server == null || closing) {
            return false;
        }
        double ox = mx - pressX;
        double oy = my - pressY;
        if (!dragging) {
            if (ox * ox + oy * oy < 16) {
                return true;
            }
            dragging = true;
        }
        scroll = FeaturedScreen.clamp((int) Math.round(pressScroll - oy), 0, maxScroll());
        return true;
    }

    boolean mouseReleased(double mx, double my, int button) {
        if (!pressed || button != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (!dragging) {
            mouseDragged(mx, my, button);
        }
        pressed = false;
        if (dragging || server == null || closing) {
            return true;
        }
        String hit = hitAt(mx, my);
        if (hit != null && hit.equals(pressHit)) {
            activate(hit);
        }
        return true;
    }

    private String hitAt(double mx, double my) {
        if (!FeaturedScreen.inside(mx, my, px, py, pw, ph)) {
            return null;
        }
        if (FeaturedScreen.inside(mx, my, closeX, closeY, CLOSE_S, CLOSE_S)) {
            return "close";
        }
        if (FeaturedScreen.inside(mx, my, joinX, joinY, joinW, BTN_H)) {
            return "join";
        }
        if (heartW > 0 && FeaturedScreen.inside(mx, my, heartX, heartY, heartW, BTN_H)) {
            return "heart";
        }
        for (CommentHit h : commentHits) {
            if (FeaturedScreen.inside(mx, my, h.x(), h.y(), h.w(), h.h())) {
                return h.action();
            }
        }
        if (FeaturedScreen.inside(mx, my, favX, favY, favW, BTN_H)) {
            return "star";
        }
        if (FeaturedScreen.inside(mx, my, copyX, copyY, copyW, BTN_H)) {
            return "copy";
        }
        for (int i = 0; i < links.size(); i++) {
            Link link = links.get(i);
            if (FeaturedScreen.inside(mx, my, link.x(), link.y(), link.w(), link.h())) {
                return "link:" + i;
            }
        }
        for (int[] hit : rangeHits) {
            if (FeaturedScreen.inside(mx, my, hit[1], hit[2], hit[3], hit[4]) && hit[0] != rangeIndex) {
                return "range:" + hit[0];
            }
        }
        for (int i = 0; i < similar.size(); i++) {
            FeaturedScreen.Card c = similar.get(i);
            if (FeaturedScreen.inside(mx, my, c.x(), c.y(), c.w(), c.h())) {
                if (FeaturedScreen.inside(mx, my, c.joinX(), c.joinY(), FeaturedScreen.JOIN_W, FeaturedScreen.JOIN_H)) {
                    return "sjoin:" + i;
                }
                if (FeaturedScreen.inside(mx, my, c.starX(), c.starY(), FeaturedScreen.STAR_HIT, FeaturedScreen.STAR_HIT)) {
                    return "sstar:" + i;
                }
                return "sopen:" + i;
            }
        }
        return null;
    }

    private void activate(String hit) {
        screen.click();
        if (hit.equals("close")) {
            close();
        } else if (hit.equals("join")) {
            screen.join(server, from);
        } else if (hit.equals("heart")) {
            toggleHeart();
        } else if (hit.equals("box")) {
            screen.setFocused(commentBox);
        } else if (hit.equals("post")) {
            post();
        } else if (hit.equals("cmore")) {
            SocialApi.Page page = page();
            if (page != null) {
                if (shownComments < page.comments.size()) {
                    shownComments += 6;
                } else if (page.more) {
                    shownComments += 6;
                    SocialApi.more(socialSlug, page);
                }
            }
        } else if (hit.startsWith("cdel:") || hit.startsWith("crep:")) {
            commentAction(hit);
        } else if (hit.equals("star")) {
            screen.toggleSaved(server);
        } else if (hit.equals("copy")) {
            Minecraft.getInstance().keyboardHandler.setClipboard(server.address());
            copiedAt = Util.getMillis();
        } else if (hit.startsWith("link:")) {
            int i = Integer.parseInt(hit.substring(5));
            if (i < links.size()) {
                screen.openLink(links.get(i).url());
            }
        } else if (hit.startsWith("range:")) {
            setRange(Integer.parseInt(hit.substring(6)));
        } else if (hit.startsWith("s")) {
            int i = Integer.parseInt(hit.substring(hit.indexOf(':') + 1));
            if (i >= similar.size()) {
                return;
            }
            FeaturedScreen.Card c = similar.get(i);
            if (hit.startsWith("sjoin:")) {
                screen.join(c.server(), c);
            } else if (hit.startsWith("sstar:")) {
                screen.toggleSaved(c.server());
            } else {
                server = c.server();
                from = c;
                scroll = 0;
                copiedAt = 0;
                chartKey = null;
                setRange(rangeIndex);
                loadSocial();
            }
        }
    }

    private void toggleHeart() {
        SocialApi.Page page = page();
        if (page == null) {
            say(social != null && social.isDone() ? "Couldn't reach serverlist.cc" : "Loading...", true);
            return;
        }
        SocialApi.Me me = page.me;
        if (me == null) {
            say("Sign in to Minecraft to heart servers", true);
            return;
        }
        if (!me.hearted && !me.eligible()) {
            say(whyNot(me, "heart it"), true);
            return;
        }
        if (heartBusy) {
            return;
        }
        // Shown at once, put right if the API says otherwise.
        boolean on = !me.hearted;
        String slug = socialSlug;
        me.hearted = on;
        page.hearts = Math.max(0, page.hearts + (on ? 1 : -1));
        Social.put(slug, page.hearts, page.count);
        heartBusy = true;
        SocialApi.heart(slug, on).thenAccept(r -> Minecraft.getInstance().execute(() -> {
            heartBusy = false;
            if (r.ok()) {
                page.hearts = r.body().get("hearts").getAsInt();
                me.hearted = r.body().get("hearted").getAsBoolean();
            } else {
                me.hearted = !on;
                page.hearts = Math.max(0, page.hearts + (on ? -1 : 1));
                if (slug.equals(socialSlug)) {
                    say(errorText(r.error(), me), true);
                }
            }
            Social.put(slug, page.hearts, page.count);
        }));
    }

    private void post() {
        SocialApi.Page page = page();
        if (page == null || page.me == null || posting || commentBox == null) {
            return;
        }
        String text = commentBox.getValue().trim();
        if (text.isEmpty()) {
            return;
        }
        posting = true;
        String slug = socialSlug;
        SocialApi.comment(slug, text).thenAccept(r -> Minecraft.getInstance().execute(() -> {
            if (!slug.equals(socialSlug)) {
                return;
            }
            posting = false;
            if (r.ok()) {
                synchronized (page) {
                    page.comments.add(0, SocialApi.comment(r.body().getAsJsonObject("comment")));
                }
                page.count = r.body().get("count").getAsInt();
                shownComments = Math.max(shownComments, 1);
                Social.put(slug, page.hearts, page.count);
                commentBox.setValue("");
                unfocusBox();
            } else {
                say(errorText(r.error(), page.me), false);
            }
        }));
    }

    /** Delete your own comment or report someone else's, each on a second click. */
    private void commentAction(String hit) {
        if (!hit.equals(confirm)) {
            confirm = hit;
            return;
        }
        confirm = null;
        SocialApi.Page page = page();
        if (page == null) {
            return;
        }
        String id = hit.substring(5);
        String slug = socialSlug;
        if (hit.startsWith("crep:")) {
            reported.add(id);
            SocialApi.report(id);
            return;
        }
        SocialApi.delete(id).thenAccept(r -> Minecraft.getInstance().execute(() -> {
            if (r.ok()) {
                synchronized (page) {
                    page.comments.removeIf(c -> c.id().equals(id));
                }
                page.count = r.body().has("count") ? r.body().get("count").getAsInt() : Math.max(0, page.count - 1);
                Social.put(slug, page.hearts, page.count);
            } else if (slug.equals(socialSlug)) {
                say(errorText(r.error(), page.me), false);
            }
        }));
    }

    /** Development only: start scrolled down, for screenshots of the lower half. */
    void devScroll(int px) {
        scroll = px;
        contentH = Math.max(contentH, px + 2000);
    }

    boolean mouseScrolled(double mx, double my, double sy) {
        scroll = FeaturedScreen.clamp((int) Math.round(scroll - sy * 30), 0, maxScroll());
        return true;
    }

    boolean keyPressed(int key) {
        if (boxFocused()) {
            // Typing: Enter posts and Esc lets go of the field; everything else is the field's.
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                post();
                return true;
            }
            if (key == InputConstants.KEY_ESCAPE) {
                unfocusBox();
                return true;
            }
            return false;
        }
        if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_BACKSPACE) {
            close();
            return true;
        }
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            screen.join(server, from);
            return true;
        }
        return false;
    }
}
