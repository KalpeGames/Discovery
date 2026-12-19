package cc.serverlist.featured.ui;

import cc.serverlist.featured.compat.Compat;

import cc.serverlist.featured.FeaturedClient;
import cc.serverlist.featured.api.Categories;
import cc.serverlist.featured.api.Featured;
import cc.serverlist.featured.api.HostNetworks;
import cc.serverlist.featured.api.ServerListApi;
import cc.serverlist.featured.api.Social;
import cc.serverlist.featured.api.TrackedServer;
import cc.serverlist.featured.friends.Friends;
import cc.serverlist.featured.lobby.Lobby;
import cc.serverlist.featured.telemetry.Favourites;
import cc.serverlist.featured.telemetry.RecentServers;
import cc.serverlist.featured.telemetry.Telemetry;
import cc.serverlist.featured.telemetry.TelemetryConfig;
import cc.serverlist.featured.update.Updater;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import com.mojang.blaze3d.platform.InputConstants;

import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Featured Servers page: a hero and a strip of server cards per category.
 *
 * <p>The look borrows Minecraft's own furniture wherever it has some â€” the list background and
 * separators from the multiplayer screen, the button, scrollbar and page-arrow sprites, the ping
 * bars â€” and lays it out the way a streaming front page does: a hero at the top, then one
 * sideways-scrolling strip of cards per category, the page itself scrolling down through them.
 *
 * <p>Ranking and the card data come from serverlist.cc's tracker; each visible card is also
 * pinged from this client the way the vanilla list does it, so the players-online figure and
 * the latency are what <em>this</em> player would get.
 */
public class FeaturedScreen extends Screen {
    // ---- geometry ------------------------------------------------------
    private static final int HEADER_H = 38;
    /** The bar's controls are this tall, floating over the page with no bar behind them. */
    static final int BAR_CONTROL_H = 22;
    private static final int BAR_Y = 9;
    /** The genre chips' row, and the carousel arrows on it. */
    private static final int CHIPS_H = 16;
    private static final float TITLE_SCALE = 1.5f;
    /** The line under the last strip: how many servers there are to browse. */
    private static final int PAGE_FOOTER_H = 26;
    /** The first-open notice about play stats: a band across the foot of the page. */
    /** The first-open notice: a small card in the bottom-right corner, three buttons wide. */
    private static final int NOTICE_BTN_W = 68;
    private static final int NOTICE_PAD = 8;
    private static final int NOTICE_W = NOTICE_BTN_W * 3 + 4 * 2 + NOTICE_PAD * 2;
    private static final int NOTICE_H = NOTICE_PAD + 9 + 4 + 20 + 6 + 20 + NOTICE_PAD;
    private static final String PRIVACY_URL = "https://serverlist.cc/privacy";
    /** Discovery's own Discord server, behind the button left of the gear. */
    private static final String DISCORD_URL = "https://discord.gg/hpSDrs7sbQ";
    /** Room for the magnifier at the search field's left end and the clear cross at its right. */
    private static final int SEARCH_ICON_W = 22;
    private static final int SEARCH_CLEAR_W = 16;
    private static final int ROW_TITLE_H = 16;
    private static final int ROW_GAP = 12;
    private static final float ROW_TITLE_SCALE = 1.5f;
    /** How much of the next card shows past the strip's edge, so it reads as scrollable. */
    private static final int PEEK = 24;
    /** The arrows are vanilla buttons with the book-page sprite inside, so they read as buttons. */
    private static final int ARROW_W = 14;
    private static final int ARROW_H = 14;
    private static final int ARROW_SPRITE_W = 23;
    private static final int ARROW_SPRITE_H = 13;
    private static final int FOOTER_H = 0;
    static final int GRID_PAD = 6;
    private static final int GAP = 6;
    /**
     * Tiles, Roblox-style: the art at 16:9, the name and the count under it, six to a row where
     * there is room. 68 lets six fit on a 1080p screen at the default GUI scale (480 wide).
     */
    private static final int TILE_MIN_W = 92;
    private static final int MAX_COLUMNS = 5;
    /** Under a card's art: the icon, name and count, then the footer with its tag. */
    private static final int CARD_BODY_H = 47;
    /** The card's footer, inside {@link #CARD_BODY_H}: hairline and one line of tag and counts. */
    private static final int CARD_FOOT_H = 17;
    /** A tile's full height; follows the width, so it is set in {@link #layout}. */
    private static int CARD_H = 64;
    /** A tile's width this frame, set in {@link #layout}. */
    private static int cardW = TILE_MIN_W;
    /** The compact card: icon, name, count and Join on one band, no art. Recently played uses it. */
    private static final int COMPACT_H = 32;
    /** A Jump back in card's width: four to the row, set in {@link #layout}. */
    private static int compactW = 100;
    /** The narrowest a Jump back in / Favourites card gets before the row shows fewer. */
    private static final int COMPACT_MIN_W = 128;
    /** Corner radius of tiles, cards and heads. */
    static final int RADIUS = 4;
    /** The friends row at the top of the page: heads, names, where they are. */
    private static final int HEAD = 38;
    private static final int FRIEND_W = 50;
    /** Head, the name under it, and a second grey line when any tile has one. */
    private static final int FRIENDS_NAME_H = HEAD + 4 + 9;
    private static final int FRIENDS_SUB_H = 10;
    // The page's own colours: flat and dark, so the server art is the colour on the page.
    static final int PAGE_BG = 0xFF17171A;
    static final int HEADER_BG = 0xFF111113;
    static final int TILE_BG = 0xFF26262B;
    static final int TILE_HOVER = 0xFF303036;
    // The page's look: see-through dark panels over the game's own blurred background.
    static final int OVERLAY = 0x80060A08;
    static final int OVERLAY_EDGE = 0x00060A08;
    static final int PANEL = 0xCC0C100E;
    static final int PANEL_HOVER = 0xDD18201C;
    static final int PANEL_SOLID = 0xFF0C100E;
    static final int SKELETON = 0x1AFFFFFF;
    static final int PILL = 0xFFE6EBE7;
    static final int PILL_TEXT = 0xFF101411;
    static final int MUTED = 0xFF9AA59E;
    static final int MUTED_DIM = 0xFF707B74;
    static final int DOT_GREEN = 0xFF63D46B;
    static final int HEART = 0xFFFF5F6D;
    static final int GOLD = 0xFFE8C35A;
    private static final int CARD_PAD = 8;
    /** A card's bottom row sits a little closer to the edge than the side padding, to give the status line room. */
    private static final int CARD_BOTTOM_PAD = 6;
    private static final int BANNER_H = 67;
    static final int ICON = 32;
    static final int CHIP_H = 12;
    /** The play button: nearly square, a little wider than tall so the triangle has room. */
    static final int JOIN_W = 26;
    static final int JOIN_H = 18;
    static final int STAR = 9;
    static final int STAR_HIT = 16;
    private static final int HERO_H = 160;
    private static final java.util.regex.Pattern VERSION_LIKE = java.util.regex.Pattern.compile("\\d+\\.\\d+");
    private static final java.util.regex.Pattern MANY_SPACES = java.util.regex.Pattern.compile("\\s{2,}");
    static final int HERO_ICON = 48;
    static final int SCROLLBAR_W = 6;
    private static final int SEARCH_LIMIT = 40;
    /**
     * How many cards the browsing grid holds at most. Only the ones on screen are drawn or
     * pinged, so this bounds the record list and the scrollbar, not the work per frame.
     */
    private static final int BROWSE_LIMIT = 300;
    /** How many cracked servers their strip carries. */
    private static final int CRACKED_ROW_LIMIT = 200;
    /** The line above the grid saying how many servers and how they are sorted. */
    private static final int GRID_BAR_H = 16;
    private static final int CRACKED_COLOR = 0xFFFF7744;

    // ---- palette (vanilla's own greys and chat colours) ----------------
    static final int WHITE = 0xFFFFFFFF;
    static final int GRAY = 0xFFA0A0A0;
    static final int DARK_GRAY = 0xFF555555;
    static final int GREEN = 0xFF55FF55;
    static final int RED = 0xFFFF5555;
    static final int YELLOW = 0xFFFFFF55;
    static final int AQUA = 0xFF55FFFF;

    // ---- vanilla textures and sprites ----------------------------------
    static final Identifier MENU_LIST_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/menu_list_background.png");
    private static final Identifier MENU_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/menu_background.png");
    private static final Identifier HEADER_SEPARATOR = Identifier.withDefaultNamespace("textures/gui/header_separator.png");
    static final Identifier TEXT_FIELD = Identifier.withDefaultNamespace("widget/text_field");
    private static final Identifier TEXT_FIELD_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/text_field_highlighted");
    private static final Identifier SEARCH_ICON = Identifier.withDefaultNamespace("icon/search");
    private static final Identifier PAGE_BACKWARD = Identifier.withDefaultNamespace("widget/page_backward");
    private static final Identifier PAGE_BACKWARD_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/page_backward_highlighted");
    private static final Identifier PAGE_FORWARD = Identifier.withDefaultNamespace("widget/page_forward");
    private static final Identifier PAGE_FORWARD_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/page_forward_highlighted");
    static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button");
    static final Identifier BUTTON_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/button_highlighted");
    static final Identifier BUTTON_DISABLED = Identifier.withDefaultNamespace("widget/button_disabled");
    private static final Identifier SCROLLER = Identifier.withDefaultNamespace("widget/scroller");
    private static final Identifier SCROLLER_BACKGROUND = Identifier.withDefaultNamespace("widget/scroller_background");
    private static final Identifier[] PING_SPRITES = {
            Identifier.withDefaultNamespace("server_list/ping_1"),
            Identifier.withDefaultNamespace("server_list/ping_2"),
            Identifier.withDefaultNamespace("server_list/ping_3"),
            Identifier.withDefaultNamespace("server_list/ping_4"),
            Identifier.withDefaultNamespace("server_list/ping_5")
    };
    private static final Identifier[] PINGING_SPRITES = {
            Identifier.withDefaultNamespace("server_list/pinging_1"),
            Identifier.withDefaultNamespace("server_list/pinging_2"),
            Identifier.withDefaultNamespace("server_list/pinging_3"),
            Identifier.withDefaultNamespace("server_list/pinging_4"),
            Identifier.withDefaultNamespace("server_list/pinging_5")
    };
    private static final Identifier UNREACHABLE_SPRITE = Identifier.withDefaultNamespace("server_list/unreachable");
    private static final Identifier INCOMPATIBLE_SPRITE = Identifier.withDefaultNamespace("server_list/incompatible");

    /** Pings run on their own threads, as vanilla's list does; the pool outlives any one screen. */
    private static final ExecutorService PING_POOL = Executors.newFixedThreadPool(5, r -> {
        Thread t = new Thread(r, "serverlist-ping");
        t.setDaemon(true);
        return t;
    });

    /**
     * One strip of cards on the page, as the API laid it out. {@code servers} is what is drawn;
     * {@code source} is the row it came from, which grows as pages are appended.
     */
    private record Row(String id, Component label, String subtitle, List<TrackedServer> servers, Featured.Row source) {
        static Row of(Featured.Row r) {
            return new Row(r.id(), Component.literal(r.title()), r.subtitle(), r.servers(), r);
        }

        /** Every row is a strip now; Top servers' old two-row block is gone. */
        boolean grid() {
            return false;
        }

        /** Compact cards are a quarter of the row, four across. */
        int cardW() {
            return compact() ? compactW : cardW;
        }

        int pitch() {
            return cardW() + GAP;
        }

        /** The tiles under the title: one band, or two for the grid. */
        int height() {
            return grid() ? TOP_H : cardH();
        }

        /**
         * Recently played and Favourites are lists of places, not a shop window: the short
         * card, no art.
         */
        boolean compact() {
            return "recent".equals(id) || "favourites".equals(id);
        }

        int cardH() {
            return compact() ? COMPACT_H : CARD_H;
        }
    }

    /**
     * The left button while it is down on the page: what releasing it here would do, and where
     * a drag scrolls from. A card acts on release over the same spot, never on the press.
     */
    private static final class Press {
        final double x;
        final double y;
        final String target;
        final int strip;
        final int pageStart;
        final float stripStart;
        final boolean scrollbar;
        boolean dragging;
        boolean sideways;
        double lastX;
        long lastAt;
        double velocity;

        Press(double x, double y, String target, int strip, int pageStart, float stripStart, boolean scrollbar) {
            this.x = x;
            this.y = y;
            this.target = target;
            this.strip = strip;
            this.pageStart = pageStart;
            this.stripStart = stripStart;
            this.scrollbar = scrollbar;
            this.lastX = x;
            this.lastAt = Util.getMillis();
        }
    }

    /** How far the mouse moves with the button down before it is a drag and not a click. */
    private static final int DRAG_SLOP = 4;

    /** Where a strip is and where it is heading sideways, eased a little each frame. */
    private static final class StripScroll {
        float current;
        float target;
        /** Sideways wheel not yet worth a card: a trackpad sends a swipe as many small pieces. */
        double pending;
    }

    /** A strip as laid out this frame, for the wheel and the arrows: its rect and how far it can go. */
    private record Strip(int rowIndex, int x, int y, int w, int h, int maxScroll) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }

        /** The page arrows live on the title row, right-aligned, clear of the cards. */
        int backX() {
            return x + w - ARROW_W * 2 - 3;
        }

        int forwardX() {
            return x + w - ARROW_W;
        }

        int arrowY() {
            return y - ROW_TITLE_H + (ROW_TITLE_H - 4 - ARROW_H) / 2;
        }
    }

    /**
     * One card as laid out this frame; the click handler reads these back. {@code row} and
     * {@code pos} say where on the page it was â€” {@code hero}, a strip's id, or {@code search}.
     */
    record Card(TrackedServer server, int x, int y, int w, int h, boolean hero, String row, int pos) {
        /** The art's height on a card. */
        int artH() {
            return artHeightFor(w);
        }

        int joinX() {
            return x + w - (hero ? CARD_PAD : compact() ? 6 : 3) - JOIN_W;
        }

        int joinY() {
            if (h <= COMPACT_H) {
                return y + (h - JOIN_H) / 2;
            }
            if (!hero) {
                return y + artH() - 3 - JOIN_H;
            }
            return y + h - CARD_PAD - FEATURED_ICON / 2 - JOIN_H / 2;
        }

        boolean compact() {
            return !hero && h <= COMPACT_H;
        }

        /** The star's hit box: a comfortable square in the banner's top-right corner. */
        int starX() {
            return x + w - 2 - STAR_HIT;
        }

        int starY() {
            return y + 2;
        }

        int iconX() {
            return x + CARD_PAD;
        }

        int iconY() {
            return hero ? y + h - CARD_PAD - HERO_ICON : y + 1 + BANNER_H - ICON / 2;
        }
    }

    /** A 9Ã—9 star, drawn a pixel at a time so it matches the font's weight at any GUI scale. */
    private static final String[] STAR_ROWS = {
            "....#....",
            "....#....",
            "...###...",
            "#########",
            ".#######.",
            "..#####..",
            "..#####..",
            ".##...##.",
            ".#.....#."
    };

    private Screen parent;
    private final ServerStatusPinger pinger = new ServerStatusPinger();
    /**
     * Servers already in the player's own multiplayer list, so their stars show filled. Held by
     * {@link ServerListApi#siteKey}, so a list entry for {@code tarna.hypixel.net} lights the
     * star on Hypixel.
     */
    final Set<String> saved = new HashSet<>();
    private final Map<String, ServerData> live = new HashMap<>();
    private final List<Card> cards = new ArrayList<>();
    private final List<Strip> strips = new ArrayList<>();
    /** Per-strip sideways scroll, kept by row id so a reload doesn't jump the strips back. */
    private final Map<String, StripScroll> stripScroll = new HashMap<>();

    /** The page as the API laid it out, or null until it has loaded. */
    private Featured featured;
    /**
     * The full tracker list behind search, fetched the first time someone types; null before
     * then, when a query is matched against the featured servers only.
     */
    private List<TrackedServer> searchable;
    /** Search results, when a query is typed; otherwise the page is {@link #rows}. */
    private List<TrackedServer> shown = List.of();
    /** How many servers the grid's search or filters matched, before {@link #BROWSE_LIMIT} cut it. */
    private int shownTotal;
    /** The grid is the filtered full list rather than search results (see {@link Browse}). */
    private boolean browsing;
    /** "See all" or a genre chip: the grid instead of the strips, until Back. */
    private boolean seeAll;
    /** Which row See all shows; null for every server (Top servers' See all). */
    private String seeAllRow;

    /** The page's three views, the tabs at the top left. */
    enum Tab { DISCOVER, SAVED, RECENT }
    private Tab tab = Tab.DISCOVER;

    /** Something on the page that does a thing when clicked, as laid out this frame. */
    private record Link(String action, int x, int y, int w, int h) {
    }
    private final List<Link> links = new ArrayList<>();

    /** The carousel: what it shows, where it is (in slots, unbounded) and where it is heading. */
    private List<Featured.Slot> carousel = List.of();
    private float carouselPos;
    private int carouselTarget;
    private long carouselMovedAt = Util.getMillis();
    /** The carousel's band as last drawn, page units: x, y, w, h; empty when not drawn. */
    private final List<Integer> carouselRect = new ArrayList<>();
    private int carouselTileW = 160, carouselTileH = 76;
    /** Where the three whole tiles sit; between these and the content's edges, the peeks. */
    private int carouselL, carouselR;
    /** The full list behind search couldn't be fetched; search what the page has. */
    private boolean searchFailed;
    /** "/" focused the search field; the same key's character must not land in it. */
    private boolean slashFocus;
    /** The friend heads as laid out this frame, for the hover and the click. */
    private final List<FriendHit> friendHits = new ArrayList<>();
    /** The Add box and a friend's menu, over the strip. */
    private final FriendsPanel friendsPanel = new FriendsPanel(this);
    private List<Row> rows = List.of();
    /** The server in the hero slot, or null when searching or when the width has no room. */
    private TrackedServer hero;
    private String query = "";
    private TrackedServer selected;
    private int scroll;
    private Press press;
    private int columns = 1;
    private boolean loading;
    private String error;

    private EditBox search;
    private Button retryButton;
    /** Right of the search field while Modrinth has a newer build; see {@link Updater}. */
    private GearButton updateButton;
    private GearButton settingsButton;
    private GearButton discordButton;
    /** Into the lobby; only on the builds that have one, and not while already in it. */
    private GearButton lobbyButton;
    private Updater.State shownUpdateState;
    private String shownUpdateLabel;

    private long lastClickAt;
    private TrackedServer lastClicked;

    // What the page reports back (see Telemetry): one impression per card per open, how far
    // along each strip the player got, the search they typed as a length and a count, and why
    // the page closed. Nothing here is a name or a query.
    private static boolean everOpened;
    private long openedAt = System.currentTimeMillis();
    private boolean opened, closed;
    private final Set<String> impressed = new HashSet<>();
    private final Map<String, Integer> reached = new HashMap<>();
    private int searchLen = -1, searchResults;
    private String closeReason;
    private boolean noticeShowing;
    private final List<Button> noticeButtons = new ArrayList<>();

    int gridX, gridY, gridW, gridH;
    int innerX, innerY, innerW, innerH;
    /** The server page that opens over the rows when a card is clicked; inactive most of the time. */
    private final ServerDetail detail = new ServerDetail(this);
    /** The hero's height: its full size on a normal window, no more than half the page on a small one. */
    private int heroH;
    /** The search field's frame; the EditBox sits inside it, between the magnifier and the cross. */
    private int fieldX, fieldW;
    /** The header, laid out in {@link #layout}: tabs, Esc, the head, the gear. */
    private int tabsX, tabsW, escX, escW, meXPos, settingsXPos, discordXPos, lobbyXPos, updateX;
    /** The network switch beside the tabs ([SwiftServers | All servers]); width 0 when off a network. */
    private int hostToggleX, hostSegW0, hostSegW1;
    private final int[] tabX = new int[3];
    private final int[] tabW = new int[3];
    /** The update button's width, 0 while it is hidden; the search field gives it room. */
    private int updateW;

    /**
     * True while the player is on a server they joined from this page, so that leaving it
     * comes back here rather than to the multiplayer list (see {@code MinecraftMixin}).
     */
    public static volatile boolean joinedFromPage;

    /**
     * The screen to show after leaving a server. Vanilla lands on the multiplayer list; a server
     * joined from Discovery lands back on Discovery, with the title screen behind it as the
     * multiplayer list would have had. Called from the disconnect hooks (MinecraftMixin, and
     * PauseScreenMixin on 1.21.8).
     */
    public static Screen afterDisconnect(Screen next) {
        if (next instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen && joinedFromPage) {
            joinedFromPage = false;
            return new FeaturedScreen(new net.minecraft.client.gui.screens.TitleScreen());
        }
        return next;
    }

    /** A server whose page opens as soon as the page has it. */
    private String openOnLoad;

    /** A search to start with, set before the page opens (a partner lobby's search). */
    private String pendingQuery;

    /** Opens on the page with this server's card on top once it is in hand (a partner lobby asked). */
    public FeaturedScreen openingServer(String slug) {
        openOnLoad = slug;
        return this;
    }

    /** Opens searching for {@code q}. */
    public FeaturedScreen searching(String q) {
        pendingQuery = q;
        return this;
    }

    public FeaturedScreen(Screen parent) {
        super(Component.literal("Discovery"));
        this.parent = parent;
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        building = true;
        updateW = updateWidth();
        layout();

        // The field's frame and magnifier are drawn by drawHeader; the box itself is borderless
        // text laid inside it, so the icon has room and the hit area is the whole frame.
        EditBox old = search;
        search = new EditBox(font, fieldX + SEARCH_ICON_W, tinyY(BAR_Y, BAR_CONTROL_H),
                fieldW - SEARCH_ICON_W - SEARCH_CLEAR_W, 8, old, Component.literal("Search"));
        search.setBordered(false);
        search.setTextColor(WHITE);
        updateSearchHint();
        search.setMaxLength(64);
        if (pendingQuery != null) {
            search.setValue(pendingQuery.length() > 64 ? pendingQuery.substring(0, 64) : pendingQuery);
            query = search.getValue();
            pendingQuery = null;
        }
        search.setResponder(q -> {
            if (slashFocus) {
                // The "/" that focused the field arrives as a character too: drop it.
                slashFocus = false;
                if (q.endsWith("/")) {
                    search.setValue(q.substring(0, q.length() - 1));
                    return;
                }
            }
            query = q;
            scroll = 0;
            recompute();
            if (q.isBlank()) {
                flushSearch(null);
            }
        });
        addRenderableWidget(search);
        addRenderableWidget(friendsPanel.makeBox());
        addRenderableWidget(detail.makeBox());
        Friends.refresh(false);

        retryButton = addRenderableWidget(Button.builder(Component.literal("Retry"), b -> load(true))
                .bounds(tipX(gridX + gridW / 2) - 40, tipY(gridY + gridH / 2 + 6), 80, 20).build());

        // Gear and head between the search field and Esc. Sort & filter is the settings' first tab.
        settingsButton = addRenderableWidget(new GearButton(settingsX(), BAR_Y, BAR_CONTROL_H, b -> {
            closeReason = "settings";
            Compat.setScreen(minecraft, new SettingsScreen(this, SettingsScreen.Tab.FILTER));
        }));
        settingsButton.setTooltip(Tooltip.create(Component.literal("Settings: sort & filter, and the page")));

        discordButton = addRenderableWidget(GearButton.icon(discordXPos, BAR_Y, BAR_CONTROL_H, "Discord", Icons.DISCORD, b -> {
            Screen self = this;
            Compat.confirmLink(minecraft, self, DISCORD_URL);
        }));
        discordButton.setTooltip(Tooltip.create(Component.literal("Join the Discovery Discord")));

        lobbyButton = null;
        if (lobbyShown) {
            lobbyButton = addRenderableWidget(GearButton.text(lobbyX(), BAR_Y, BAR_CONTROL_H, LOBBY_LABEL, b -> {
                closeReason = "lobby";
                leaveCurrentWorld();
                Lobby.join(minecraft, this);
            }));
            lobbyButton.setTooltip(Tooltip.create(Component.literal("Lobby: a small world to walk around in, run on your own computer")));
        }

        updateButton = addRenderableWidget(GearButton.text(updateX, BAR_Y, BAR_CONTROL_H, tiny("Update"), b -> Updater.download()));
        shownUpdateState = null;
        refreshUpdateButton();

        if (saved.isEmpty()) {
            ServerList list = new ServerList(minecraft);
            list.load();
            for (int i = 0; i < list.size(); i++) {
                String key = ServerListApi.siteKey(list.get(i).ip);
                if (key != null) {
                    saved.add(key);
                }
            }
        }

        if (closed) {
            // Back from a failed join or a disconnect: the same page, opened again.
            closed = false;
            opened = false;
            openedAt = System.currentTimeMillis();
            impressed.clear();
        }
        if (featured == null) {
            load(false);
        } else {
            recompute();
            pageOpened(0, true);
        }
        if (detail.active()) {
            detailChanged(true);
        }

        noticeShowing = !Telemetry.config().noticeSeen && Telemetry.enabled();
        noticeButtons.clear();
        if (noticeShowing) {
            // A title, two short lines, then the three buttons in a row along the card's bottom.
            int by = noticeY() + NOTICE_H - NOTICE_PAD - 20;
            int bx = noticeX() + NOTICE_PAD;
            noticeButtons.add(addRenderableWidget(Button.builder(Component.literal("OK").withStyle(ChatFormatting.GREEN), b -> dismissNotice())
                    .bounds(bx, by, NOTICE_BTN_W, 20).build()));
            noticeButtons.add(addRenderableWidget(Button.builder(Component.literal("Turn off"), b -> {
                Telemetry.setEnabled(false);
                dismissNotice();
            }).bounds(bx + NOTICE_BTN_W + 4, by, NOTICE_BTN_W, 20).build()));
            noticeButtons.add(addRenderableWidget(Button.builder(Component.literal("Learn more"), b -> openPrivacy())
                    .bounds(bx + (NOTICE_BTN_W + 4) * 2, by, NOTICE_BTN_W, 20).build()));
        }
        updateButtons();
        building = false;
    }

    /** True while {@link #init} runs, so nothing in it starts another rebuild. */
    private boolean building;

    private static boolean devDetailDone;

    /** Development only: SERVERLIST_AUTO_DETAIL=<slug> opens that server's popup once, for screenshots. */
    private void devAutoDetail() {
        // SERVERLIST_DEV_PAGE: tab:saved, chip:smp, query:sky or scroll:300, for screenshots.
        String page = devDetailDone ? null : FeaturedClient.devEnv("SERVERLIST_DEV_PAGE");
        if (page != null && page.indexOf(':') > 0) {
            String what = page.substring(0, page.indexOf(':'));
            String arg = page.substring(page.indexOf(':') + 1);
            switch (what) {
                case "tab" -> switchTab(Tab.valueOf(arg.toUpperCase(Locale.ROOT)));
                case "chip" -> openSeeAll(arg);
                case "query" -> search.setValue(arg);
                case "scroll" -> scroll = clamp(Integer.parseInt(arg), 0, maxScroll());
                case "carousel" -> {
                    carouselPos = Float.parseFloat(arg);
                    devCarouselFrozen = true;
                }
                default -> { }
            }
        }
        if (openOnLoad != null) {
            TrackedServer wanted = serverFor(openOnLoad);
            if (wanted != null) {
                openOnLoad = null;
                // Grown from the middle of the screen, as there is no tile on a page to grow from.
                detail.open(new Card(wanted, (width - cardW) / 2, (height - CARD_H) / 2, cardW, CARD_H, false, "lobby", 0));
                return;
            }
        }
        String slug = FeaturedClient.devEnv("SERVERLIST_AUTO_DETAIL");
        TrackedServer s = slug == null || devDetailDone ? null : serverFor(slug);
        if (s != null) {
            devDetailDone = true;
            detail.open(new Card(s, innerX, innerY, cardW, CARD_H, false, "dev", 0));
            String sc = FeaturedClient.devEnv("SERVERLIST_AUTO_DETAIL_SCROLL");
            if (sc != null) {
                detail.devScroll(Integer.parseInt(sc));
            }
        }
    }

    private void dismissNotice() {
        Telemetry.markNoticeSeen();
        noticeShowing = false;
        for (Button b : noticeButtons) {
            b.visible = false;
        }
    }

    private void leaveSeeAll() {
        seeAll = false;
        seeAllRow = null;
        scroll = 0;
        recompute();
    }

    /** Opens a row, or every server for {@code null}, as a grid. */
    private void openSeeAll(String rowId) {
        tab = Tab.DISCOVER;
        seeAll = true;
        seeAllRow = rowId == null || "top".equals(rowId) ? null : rowId;
        scroll = 0;
        recompute();
    }

    private void switchTab(Tab to) {
        if (tab == to && !seeAll) {
            return;
        }
        tab = to;
        seeAll = false;
        seeAllRow = null;
        scroll = 0;
        recompute();
    }

    /** The API's row with this id, or null. */
    private Featured.Row rowSource(String id) {
        if (id != null && id.startsWith(HOST_ROW_PREFIX)) {
            return hostRows.get(id);
        }
        if (featured == null || id == null) {
            return null;
        }
        for (Featured.Row r : featured.rows()) {
            if (r.id().equals(id)) {
                return r;
            }
        }
        return null;
    }

    /** The row a genre grid is showing, or null for any other grid. */
    private Featured.Row seeAllSource() {
        return tab == Tab.DISCOVER && seeAll ? rowSource(seeAllRow) : null;
    }

    private void openPrivacy() {
        Screen self = this;
        Compat.confirmLink(minecraft, self, PRIVACY_URL);
    }

    /** Once per open: how the page was reached and how long its data took. */
    private void pageOpened(long fetchMs, boolean cached) {
        if (opened) {
            return;
        }
        opened = true;
        String source = parent instanceof net.minecraft.client.gui.screens.TitleScreen ? "title"
                : parent instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen ? "multiplayer"
                : parent instanceof net.minecraft.client.gui.screens.PauseScreen ? "pause" : "other";
        Telemetry.event("page_open", "source", source, "fetchMs", fetchMs, "cached", cached, "cold", !everOpened);
        everOpened = true;
    }

    /** A card was on screen: counted once per card per open, by where it was shown. */
    private void impression(Card c) {
        String key = c.row() + ":" + c.server().slug();
        if (impressed.add(key)) {
            Telemetry.event("impression", "slug", RecentServers.reportable(c.server()), "row", c.row(), "pos", c.pos());
        }
        reached.merge(c.row(), c.pos(), Math::max);
    }

    /** The search so far, sent when it is over: cleared, closed, or a result joined. */
    private void flushSearch(String picked) {
        if (searchLen < 0) {
            return;
        }
        Telemetry.event("search", "len", searchLen, "results", searchResults, "picked", picked);
        searchLen = -1;
    }

    @Override
    protected void setInitialFocus() {
        // Nothing focused: typing should not start in the search box, and Enter should join.
    }

    /** The featured tile's icon, on its bottom row. */
    private static final int FEATURED_ICON = 28;
    /** How many columns the featured tile spans in Top servers; 0 with no featured server. */
    private static int topSpan;
    /** Top servers' block height under its title, as {@link #topLayout} works it out. */
    private static int TOP_H = 100;

    /**
     * Sizes the Top block. The featured tile is two tile rows tall and three columns wide on
     * a wide window (six tiles' worth), two on a four-column one; narrower than that it takes
     * the whole width and two more rows of tiles go under it.
     */
    private void topLayout(boolean hasFeatured) {
        topSpan = !hasFeatured ? 0 : columns >= 5 ? 3 : columns == 4 ? 2 : columns;
        TOP_H = topSpan == columns ? CARD_H * 4 + GAP * 3 : CARD_H * 2 + GAP;
    }

    private void layout() {
        gridX = 0;
        gridY = HEADER_H;
        gridW = width;
        // Side padding: the page below the header is laid out at the full width and drawn scaled
        // into the space between the margins, so a row still holds as many cards. Its height in
        // page units grows by the same factor, so it still reaches the bottom of the screen.
        int level = Telemetry.config() == null ? 0 : Telemetry.config().sidePadding;
        contentPad = Math.round(width * MAX_SIDE_PADDING * level / TelemetryConfig.SIDE_PADDING_MAX);
        contentScale = (width - 2f * contentPad) / width;
        gridH = Math.round((height - HEADER_H) / contentScale) - FOOTER_H;
        innerW = contentWidthFor(gridW);
        innerX = gridX + (gridW - innerW) / 2;
        innerY = gridY + GRID_PAD;
        innerH = gridH - GRID_PAD * 2;

        columns = columnsFor(width);
        cardW = cardWidthFor(width);
        CARD_H = cardHeightFor(cardW);
        // The neighbours peek in at both ends inside the content's width, never past it.
        int peek = clamp(innerW * 7 / 100, 16, 44);
        carouselL = innerX + peek;
        carouselR = innerX + innerW - peek;
        carouselTileW = (carouselR - carouselL - GAP * 2) / 3;
        carouselTileH = carouselTileW * 160 / 338;
        // Four across where each still has room for a name beside its Play button, else fewer.
        int compactCols = clamp((innerW + GAP) / (COMPACT_MIN_W + GAP), 2, 4);
        compactW = (innerW - (compactCols - 1) * GAP) / compactCols;
        heroH = clamp(innerH / 2, 100, HERO_H);
        layoutHeader();
    }

    /**
     * The content's width on a page this wide: the margins either side are where the carousel's
     * neighbours peek in, about a tenth of the screen each, and the content stops growing at 640.
     */
    static int contentWidthFor(int pageW) {
        int margin = Math.max(12, Math.round(pageW * 0.09f));
        return Math.min(pageW - margin * 2, 640);
    }

    /** The header in screen units, lined up with the content's edges where there is room. */
    private void layoutHeader() {
        int x0 = tipX(innerX);
        int x1 = tipX(innerX + innerW);
        if (x1 - x0 < 400) {
            x0 = 8;
            x1 = width - 8;
        }
        String[] labels = tabLabels();
        tabsX = x0;
        int tx = x0 + 2;
        for (int i = 0; i < labels.length; i++) {
            tabW[i] = font.width(labels[i]) + 14;
            tabX[i] = tx;
            tx += tabW[i];
        }
        tabsW = tx + 2 - x0;
        HostNetworks.Network network = HostNetworks.current();
        // The network switch: two stacked buttons in the bottom-left corner.
        hostSegW0 = network == null ? 0 : Math.max(font.width(tiny(network.name())), font.width(tiny("All servers"))) + 20;
        hostSegW1 = hostSegW0;
        hostToggleX = 8;
        // On a narrow window things give way so the search field keeps room: first the lobby
        // button, then Esc's word, then the Discord button.
        for (int squeeze = 0; squeeze < 4; squeeze++) {
            escShort = squeeze >= 2;
            // A network's page is the network's, not ours: no Discovery Discord button on it.
            discordShown = squeeze < 3 && hostPage() == null;
            escW = font.width(tiny("Esc")) + 8 + 10 + (escShort ? 0 : 6 + font.width(escLabel()));
            escX = x1 - escW;
            meXPos = escX - 5 - BAR_CONTROL_H;
            settingsXPos = meXPos - 4 - BAR_CONTROL_H;
            discordXPos = discordShown ? settingsXPos - 4 - BAR_CONTROL_H : settingsXPos;
            int left = discordXPos;
            lobbyShown = squeeze == 0 && lobbyOffered();
            if (lobbyShown) {
                lobbyXPos = discordXPos - 4 - GearButton.textWidth(LOBBY_LABEL);
                left = lobbyXPos;
            }
            if (updateW > 0) {
                updateX = left - 4 - updateW;
                left = updateX;
            }
            fieldX = tabsX + tabsW + 5;
            fieldW = left - 5 - fieldX;
            if (fieldW >= 110) {
                break;
            }
        }
        fieldW = Math.max(40, fieldW);
    }

    /** Whether the header had room for the lobby button, and for Esc's word. */
    private boolean lobbyShown, escShort, discordShown = true;

    /** The lobby button: only on builds that have one, and not while already in it. */
    private boolean lobbyOffered() {
        return Lobby.available() && !Lobby.inLobby(minecraft);
    }

    /** "Search 3,108 servers by name, IP or tag", as short as the field needs. */
    private void updateSearchHint() {
        if (search == null) {
            return;
        }
        int n = onlineTotal();
        String full = n > 0 ? "Search " + fmt(n) + " servers by name, IP or tag" : "Search servers by name, IP or tag";
        String hint = tiny(full);
        int room = fieldW - SEARCH_ICON_W - SEARCH_CLEAR_W - 6;
        if (font.width(hint) > room) {
            hint = tiny(n > 0 ? "Search " + fmt(n) + " servers" : "Search servers");
        }
        if (font.width(hint) > room) {
            hint = tiny("Search");
        }
        search.setHint(Component.literal(hint).withStyle(s -> s.withColor(0x6F7A73)));
    }

    /** A card's art height for its width. */
    static int artHeightFor(int w) {
        return Math.round(w * 0.38f);
    }

    /** A card's full height for its width: the art, then the icon row and the footer. */
    static int cardHeightFor(int w) {
        return artHeightFor(w) + CARD_BODY_H;
    }

    /** At the largest side padding, each margin is this share of the screen's width. */
    private static final float MAX_SIDE_PADDING = 0.07f;
    /** The page's drawing scale and left margin (screen pixels) under the side-padding setting. */
    static float contentScale = 1f;
    static int contentPad;

    /** Where the page ends on screen, whatever its scale: the notice band sits on this. */
    private int screenBottom() {
        return height - FOOTER_H;
    }

    /** A screen point in page units. The header above the page is never scaled. */
    static double contentX(double mx, double my) {
        return my < HEADER_H ? mx : (mx - contentPad) / contentScale;
    }

    static double contentY(double my) {
        return my < HEADER_H ? my : HEADER_H + (my - HEADER_H) / contentScale;
    }

    private static double cx(MouseButtonEvent e) {
        return contentX(e.x(), e.y());
    }

    private static double cy(MouseButtonEvent e) {
        return contentY(e.y());
    }

    /** A page point back on screen, for tooltips, which are placed after the page is drawn. */
    static int tipX(int x) {
        return Math.round(contentPad + x * contentScale);
    }

    static int tipY(int y) {
        return Math.round(HEADER_H + (y - HEADER_H) * contentScale);
    }

    /** How many whole cards a strip shows on a screen this wide, as {@link #layout} works it out. */
    static int columnsFor(int screenWidth) {
        int inner = contentWidthFor(screenWidth);
        return clamp((inner + GAP) / (TILE_MIN_W + GAP), 2, MAX_COLUMNS);
    }

    /** A card's width on a screen this wide: `columns` cards filling the content's width. */
    static int cardWidthFor(int screenWidth) {
        int inner = contentWidthFor(screenWidth);
        int cols = columnsFor(screenWidth);
        return (inner - (cols - 1) * GAP) / cols;
    }

    @Override
    public void tick() {
        pinger.tick();
        RemoteTextures.trim();
        Friends.refresh(false);
        refreshUpdateButton();
    }

    /**
     * The update button follows {@link Updater}'s state, which changes on its own thread: offered,
     * downloading with a percentage, waiting for the game to close, or failed with a retry. It
     * sits left of the search field and hides with it while a server page is open.
     */
    private int settingsX() {
        return settingsXPos;
    }


    private static final String LOBBY_LABEL = tiny("Lobby");

    private int lobbyX() {
        return lobbyXPos;
    }

    /** What the update button says in this state; null while there is nothing to offer. */
    private static String updateLabel() {
        return switch (Updater.state()) {
            case AVAILABLE -> tiny("Update");
            case DOWNLOADING -> Updater.progress() + "%";
            case READY -> tiny("Restart");
            case FAILED -> tiny("Retry update");
            default -> null;
        };
    }

    /** The update button's width in its current state, steady while the percentage counts up. */
    private int updateWidth() {
        Updater.State st = Updater.state();
        if (updateLabel() == null) {
            return 0;
        }
        String widest = st == Updater.State.DOWNLOADING ? "100%" : updateLabel();
        return GearButton.textWidth(widest);
    }

    private void refreshUpdateButton() {
        boolean open = detail.active();
        if (settingsButton != null) {
            settingsButton.visible = !open;
        }
        if (lobbyButton != null) {
            lobbyButton.visible = !open;
        }
        if (discordButton != null) {
            discordButton.visible = !open && discordShown;
            discordButton.setX(discordXPos);
        }
        if (settingsButton != null) {
            // Sort & filter lives in settings now: a dot on the gear while it changes the page.
            TelemetryConfig fc = Telemetry.config();
            settingsButton.badge = Browse.active(fc) || fc.showCracked;
        }
        if (updateButton == null) {
            return;
        }
        int w = updateWidth();
        if (w != updateW) {
            // Shown, hidden or a different word: the search field makes room, so lay out again.
            if (!building) {
                rebuildWidgets();
            }
            return;
        }
        String label = updateLabel();
        updateButton.visible = label != null && !open;
        if (label == null) {
            return;
        }
        Updater.State st = Updater.state();
        if (st == shownUpdateState && label.equals(shownUpdateLabel)) {
            return;
        }
        shownUpdateState = st;
        shownUpdateLabel = label;
        updateButton.setLabel(label);
        updateButton.setWidth(w);
        updateButton.setX(updateX);
        updateButton.setY(BAR_Y);
        updateButton.active = st == Updater.State.AVAILABLE || st == Updater.State.FAILED;
        updateButton.setTooltip(Tooltip.create(Component.literal(switch (st) {
            case AVAILABLE -> "Discovery " + Updater.offeredVersion() + " is out on Modrinth. Click to download it; it installs when you close Minecraft.";
            case DOWNLOADING -> "Downloading Discovery " + Updater.offeredVersion() + " from Modrinth.";
            case READY -> "Discovery " + Updater.offeredVersion() + " is downloaded and checked. It installs when you close Minecraft.";
            default -> "The update didn't download: " + Updater.error() + ". Click to try again.";
        })));
    }

    @Override
    public void removed() {
        pinger.removeAll();
        if (closed) {
            return;
        }
        closed = true;
        flushSearch(null);
        for (Row row : rows) {
            Integer maxPos = reached.get(row.id());
            if (maxPos != null) {
                int pages = (row.source().nextOffset() + ServerListApi.ROW_PAGE - 1) / ServerListApi.ROW_PAGE;
                Telemetry.event("row_reach", "row", row.id(), "pages", pages, "maxPos", maxPos);
            }
        }
        Telemetry.event("page_close", "duration", (System.currentTimeMillis() - openedAt) / 1000,
                "rows", rows.size(), "reason", closeReason == null ? "other" : closeReason);
        closeReason = null;
    }

    @Override
    public void onClose() {
        // Esc and Back leave See all or a tab first, back to the page it came from.
        if (seeAll && !detail.active()) {
            leaveSeeAll();
            return;
        }
        if (tab != Tab.DISCOVER && !detail.active()) {
            switchTab(Tab.DISCOVER);
            return;
        }
        if (closeReason == null) {
            closeReason = "back";
        }
        // The title screen only fades in once, at launch, but if this page was opened before
        // that fade had run (the launch-time button click, or the dev auto-open) it would run
        // on the way back, two seconds of blank. It has been seen; skip it.
        if (parent instanceof net.minecraft.client.gui.screens.TitleScreen title) {
            ((cc.serverlist.featured.mixin.TitleScreenAccessor) title).serverlist$setFading(false);
        }
        Compat.setScreen(minecraft, parent);
    }

    // ------------------------------------------------------------------
    // Data
    // ------------------------------------------------------------------

    private void load(boolean force) {
        loading = true;
        error = null;
        updateButtons();
        long startedAt = System.currentTimeMillis();
        boolean cached = !force && ServerListApi.featured(false).isDone();
        ServerListApi.featured(force).whenComplete((page, err) -> minecraft.execute(() -> {
            loading = false;
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                error = cause.getMessage() == null ? cause.toString() : cause.getMessage();
                FeaturedClient.LOGGER.warn("Featured servers fetch failed: {}", error);
                Telemetry.event("error", "kind", "featured_fetch", "status", httpStatus(error));
            } else {
                featured = page;
                recompute();
                pageOpened(System.currentTimeMillis() - startedAt, cached);
                devAutoDetail();
            }
            updateButtons();
        }));
    }

    /**
     * The list a query is matched against. The featured page only carries the servers it
     * shows, so the first search fetches the whole tracker list behind it and re-runs the
     * query when it lands; until then, and if it fails, the featured servers are what there is.
     * A server in both comes from the featured page, which knows its tags and art.
     */
    private List<TrackedServer> searchPool() {
        if (!hostServers.isEmpty() && hostPage() != null) {
            return hostServers;
        }
        if (searchable != null) {
            return searchable;
        }
        if (featured == null) {
            return List.of();
        }
        ServerListApi.servers(false).whenComplete((list, err) -> minecraft.execute(() -> {
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                Telemetry.event("error", "kind", "search_fetch", "status", httpStatus(cause.getMessage()));
                searchFailed = true;
            }
            if (err != null || featured == null) {
                return;
            }
            Map<String, TrackedServer> rich = new HashMap<>();
            for (TrackedServer s : featured.servers()) {
                rich.put(s.slug(), s);
            }
            List<TrackedServer> merged = new ArrayList<>(list.size());
            for (TrackedServer s : list) {
                merged.add(rich.getOrDefault(s.slug(), s));
            }
            searchable = merged;
            recompute();
        }));
        return featured.servers();
    }

    /**
     * Appends the next page of a row, once, and rebuilds the strips when it lands. A page that
     * fails is simply asked for again the next time the strip nears its end.
     */
    private void loadMore(Featured.Row row) {
        if (row.loading || row.exhausted() || Util.getMillis() < row.retryAt) {
            return;
        }
        row.loading = true;
        ServerListApi.rowPage(row.id(), row.nextOffset()).whenComplete((page, err) -> minecraft.execute(() -> {
            row.loading = false;
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                FeaturedClient.LOGGER.warn("Row page {}@{} failed: {}", row.id(), row.nextOffset(), cause.toString());
                Telemetry.event("error", "kind", "row_fetch", "status", httpStatus(cause.getMessage()));
                row.retryAt = Util.getMillis() + 10_000;
                return;
            }
            row.append(page);
            FeaturedClient.LOGGER.debug("Row {}: +{} cards, {} of {}", row.id(), page.size(), row.servers().size(), row.total());
            if (query.isBlank()) {
                recompute();
            }
        }));
    }

    // ---- a hosting network's own page ----------------------------------------------

    /**
     * The rows of a hosting network's page, by id, while the player is on one of its addresses
     * (see HostNetworks); empty otherwise. Rebuilt by {@link #hostPageRows}.
     */
    private final Map<String, Featured.Row> hostRows = new LinkedHashMap<>();
    /** The network's servers, busiest first, the server the player is on left out. */
    private List<TrackedServer> hostServers = List.of();
    /** On a network's page whose servers haven't arrived yet: the loading cards show. */
    private boolean hostWaiting;

    /** The categories a network's listings are filed under, in the order its own site shows them. */
    private static final String[][] HOST_CATEGORIES = {
            {"smp", "SMP"}, {"pvp", "PvP"}, {"minigames", "Minigames"}, {"creative", "Creative"},
            {"modded", "Modded"}, {"other", "Other"}};

    /** The network whose page is showing, or null for the normal page. */
    private HostNetworks.Network hostPage() {
        return HostNetworks.pageFor();
    }

    /**
     * On a hosting network's address the whole front page is that network's: its busiest
     * servers, its events, its own picks and a row per category, with chips to switch to the
     * whole list and to its website. Null when not on a network (or the player left its page),
     * and while its feed is loading, when the normal page shows meanwhile.
     */
    private List<Row> hostPageRows() {
        hostRows.clear();
        hostServers = List.of();
        HostNetworks.Network n = hostPage();
        if (n == null) {
            return null;
        }
        hostWaiting = false;
        List<TrackedServer> all = HostNetworks.servers(n, () -> {
            if (query.isBlank()) {
                carousel = carouselSlots();
                recompute();
            }
        });
        if (all == null) {
            // Still coming: the network's page waits with the loading cards rather than
            // flashing the whole list first. If the fetch failed, the whole list it is.
            hostWaiting = !HostNetworks.failed(n);
            return null;
        }
        String here = HostNetworks.here();
        List<TrackedServer> servers = new ArrayList<>();
        for (TrackedServer s : all) {
            if (!s.host().equals(here)) {
                servers.add(s);
            }
        }
        hostServers = servers;
        if (servers.isEmpty()) {
            return null;
        }
        int live = 0;
        int playing = 0;
        List<TrackedServer> events = new ArrayList<>();
        List<TrackedServer> trending = new ArrayList<>();
        List<TrackedServer> gems = new ArrayList<>();
        Map<String, List<TrackedServer>> byCategory = new LinkedHashMap<>();
        for (TrackedServer s : servers) {
            if (s.online()) {
                live++;
                playing += s.players();
            }
            HostNetworks.Info info = HostNetworks.info(s);
            if (info == null) {
                continue;
            }
            if (info.event() != null) {
                events.add(s);
            }
            if (info.trending()) {
                trending.add(s);
            }
            if (info.gem()) {
                gems.add(s);
            }
            if (info.category() != null) {
                byCategory.computeIfAbsent(info.category(), k -> new ArrayList<>()).add(s);
            }
        }
        // A row has to fill the width or it isn't shown: a strip of two cards and a hole looks
        // broken. Small picks fold into one "Picked by" row; small categories into "More".
        int fill = Math.max(4, columns);
        addHostRow("popular", "Popular on " + n.name(), live + " online \u00b7 " + fmt(playing) + " playing", servers);
        List<TrackedServer> picked = new ArrayList<>();
        for (List<TrackedServer> group : List.of(events, trending, gems)) {
            for (TrackedServer s : group) {
                if (!picked.contains(s)) {
                    picked.add(s);
                }
            }
        }
        if (events.size() >= fill) {
            addHostRow("events", "Events", events.size() + " happening", events);
        }
        if (trending.size() >= fill) {
            addHostRow("trending", "Trending", "picked by " + n.name(), trending);
        }
        if (gems.size() >= fill) {
            addHostRow("gems", "Hidden gems", "small servers worth a look", gems);
        }
        // Everything with art from the network's Discover: its showcase.
        List<TrackedServer> showcase = new ArrayList<>(picked);
        for (TrackedServer s : servers) {
            if (s.bannerCard() != null && !showcase.contains(s)) {
                showcase.add(s);
            }
        }
        if (showcase.size() >= fill) {
            addHostRow("discover", "On " + n.name() + " Discover", "listed and reviewed by " + n.name(), showcase);
        }
        List<TrackedServer> more = new ArrayList<>();
        for (String[] cat : HOST_CATEGORIES) {
            List<TrackedServer> list = byCategory.get(cat[0]);
            if (list == null) {
                continue;
            }
            if (list.size() < fill || "other".equals(cat[0])) {
                more.addAll(list);
                continue;
            }
            int on = 0;
            for (TrackedServer s : list) {
                on += s.players();
            }
            addHostRow("cat:" + cat[0], cat[1], list.size() + " servers \u00b7 " + fmt(on) + " playing", list);
        }
        if (!more.isEmpty()) {
            more.sort((a, b) -> Integer.compare(b.players(), a.players()));
            addHostRow("more", "More servers", more.size() + (more.size() == 1 ? " server" : " servers"), more);
        }
        List<Row> out = new ArrayList<>();
        for (Featured.Row r : hostRows.values()) {
            out.add(Row.of(r));
        }
        return out;
    }

    private void addHostRow(String id, String title, String subtitle, List<TrackedServer> servers) {
        if (!servers.isEmpty()) {
            hostRows.put(HOST_ROW_PREFIX + id, Featured.Row.local(HOST_ROW_PREFIX + id, title, subtitle, servers));
        }
    }

    /** The carousel on a network's page: its busiest running servers that have art. */
    private List<Featured.Slot> hostCarousel() {
        List<Featured.Slot> out = new ArrayList<>();
        for (TrackedServer s : hostServers) {
            if (s.bannerCard() != null && (s.online() || out.size() < 3)) {
                out.add(new Featured.Slot(s, false));
            }
            if (out.size() >= 6) {
                break;
            }
        }
        return out;
    }

    private static final String HOST_ROW_PREFIX = "host:";

    /**
     * "Recently played": the servers this player has logged into, most recent first, as a strip
     * ahead of the API's rows. Tracked ones use the tracker's record (art, tags, count); the
     * rest get a stand-in the live ping fills. Null when there is nothing to show yet.
     */
    private Row recentRow(Map<String, TrackedServer> known) {
        List<RecentServers.Entry> recent = RecentServers.list();
        if (recent.isEmpty()) {
            return null;
        }
        List<TrackedServer> servers = new ArrayList<>();
        boolean unresolved = false;
        long seconds = 0;
        for (RecentServers.Entry e : recent) {
            TrackedServer s = known.get(e.address);
            if (s == null) {
                unresolved = true;
                s = RecentServers.standIn(e);
            }
            servers.add(s);
            seconds += e.seconds;
            if (servers.size() >= 20) {
                break;
            }
        }
        // Names for the untracked ones may be in the full list; ask for it once.
        if (unresolved && searchable == null) {
            searchPool();
        }
        String subtitle = "last on " + RecentServers.ago(recent.get(0).lastAt)
                + (seconds >= 60 ? " \u00b7 " + RecentServers.playtime(seconds) + " played" : "");
        return Row.of(Featured.Row.local("recent", "Jump back in", subtitle, servers));
    }

    /**
     * "Favourites": the servers starred on the page, most recently starred first, in the same
     * short card as Recently played and resolved the same way. Null when nothing is starred.
     */
    private Row favouritesRow(Map<String, TrackedServer> known) {
        List<Favourites.Entry> favourites = Favourites.list();
        if (favourites.isEmpty()) {
            return null;
        }
        List<TrackedServer> servers = new ArrayList<>();
        boolean unresolved = false;
        for (Favourites.Entry e : favourites) {
            TrackedServer s = known.get(e.address);
            if (s == null) {
                unresolved = true;
                s = RecentServers.standIn(e.address, e.name);
            }
            servers.add(s);
        }
        if (unresolved && searchable == null) {
            searchPool();
        }
        String subtitle = servers.size() == 1 ? "1 server starred" : servers.size() + " servers starred";
        return Row.of(Featured.Row.local("favourites", "Favourites", subtitle, servers));
    }

    /**
     * "Cracked servers": the busiest servers the tracker found let anyone in without a Mojang
     * account. They only come with the full list, so the first time this asks for it and the
     * strip appears when it lands. Null until then, or when there are none.
     */
    private Row crackedRow() {
        if (searchable == null) {
            searchPool();
            return null;
        }
        List<TrackedServer> servers = new ArrayList<>();
        int total = 0;
        for (TrackedServer s : searchable) {
            if (s.cracked()) {
                total++;
                if (servers.size() < CRACKED_ROW_LIMIT) {
                    servers.add(s);
                }
            }
        }
        if (servers.isEmpty()) {
            return null;
        }
        String subtitle = "no Mojang account needed Â· " + fmt(total) + " online";
        return Row.of(Featured.Row.local("cracked", "Cracked servers", subtitle, servers));
    }

    /** Every server record in hand, by normalised address: the page first, then the full list. */
    private Map<String, TrackedServer> knownByAddress() {
        Map<String, TrackedServer> known = new HashMap<>();
        if (featured != null) {
            if (featured.hero() != null) {
                known.put(ServerListApi.normalizeAddress(featured.hero().address()), featured.hero());
            }
            for (TrackedServer s : featured.servers()) {
                known.putIfAbsent(ServerListApi.normalizeAddress(s.address()), s);
            }
            for (Featured.Row r : featured.rows()) {
                for (TrackedServer s : r.servers()) {
                    known.putIfAbsent(ServerListApi.normalizeAddress(s.address()), s);
                }
            }
        }
        if (searchable != null) {
            for (TrackedServer s : searchable) {
                known.putIfAbsent(ServerListApi.normalizeAddress(s.address()), s);
            }
        }
        return known;
    }

    /**
     * Rebuilds the page â€” a grid of search results or of the filtered full list, or the hero
     * and every strip â€” keeping the selection. Sort &amp; filter apply to the grid either way
     * (see {@link Browse}); with them at their defaults and nothing typed it is the strips.
     */
    private void recompute() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        TelemetryConfig c = Telemetry.config();
        hero = null;
        carousel = carouselSlots();
        updateSearchHint();
        boolean tabGrid = tab != Tab.DISCOVER;
        browsing = q.isEmpty() && !tabGrid && (Browse.active(c) || seeAll);
        if (!q.isEmpty() || browsing || tabGrid) {
            // What the grid draws from: the tab's own list, a genre's row, or every server.
            List<TrackedServer> pool;
            Featured.Row genre = q.isEmpty() ? seeAllSource() : null;
            if (tabGrid) {
                Map<String, TrackedServer> known = knownByAddress();
                Row own = tab == Tab.SAVED ? favouritesRow(known) : recentRow(known);
                pool = own == null ? List.of() : own.servers();
            } else if (genre != null) {
                pool = genre.servers();
            } else {
                pool = searchPool();
            }
            List<TrackedServer> matched = new ArrayList<>();
            for (TrackedServer s : pool) {
                if (!tabGrid && !Browse.keep(s, c)) {
                    continue;
                }
                if (q.isEmpty()
                        || s.name().toLowerCase(Locale.ROOT).contains(q)
                        || s.host().toLowerCase(Locale.ROOT).contains(q)
                        || s.slug().contains(q)
                        || s.motd().toLowerCase(Locale.ROOT).contains(q)) {
                    matched.add(s);
                }
            }
            List<TrackedServer> sorted = tabGrid ? matched : Browse.sort(matched, c);
            // A plain search keeps its short list of the best matches; sorted or filtered, the
            // player is browsing and gets far more.
            int limit = Browse.active(c) || seeAll || tabGrid ? BROWSE_LIMIT : SEARCH_LIMIT;
            shownTotal = genre != null && !Browse.active(c) ? Math.max(sorted.size(), genre.total()) : sorted.size();
            shown = sorted.size() > limit ? List.copyOf(sorted.subList(0, limit)) : sorted;
            rows = List.of();
            if (!q.isEmpty()) {
                searchLen = q.length();
                searchResults = shown.size();
            }
            if (shown.isEmpty() && genre != null && !genre.exhausted()) {
                loadMore(genre);
            }
        } else {
            shown = List.of();
            shownTotal = 0;
            List<Row> built = new ArrayList<>();
            Map<String, TrackedServer> known = knownByAddress();
            // Either local row can be turned off in the settings.
            List<Row> hostPage = hostPageRows();
            if (hostPage != null) {
                hero = null;
                topLayout(false);
                rows = spreadOut(hostPage);
                carousel = carouselSlots();
            } else if (hostWaiting) {
                rows = List.of();
                carousel = List.of();
            } else {
            Row recent = Telemetry.config().showRecent ? recentRow(known) : null;
            if (recent != null) {
                built.add(recent);
            }
            Row favourites = Telemetry.config().showFavourites ? favouritesRow(known) : null;
            // Favourites go under Top servers, not above it: on a normal window the first
            // screen should show servers, not two rows of places the player already knows.
            int favouritesAt = built.size();
            // Cracked servers, when the player has asked for them: a strip of their own after
            // Top and Rising, from the full list (the API's rows never carry them).
            Row cracked = c.showCracked ? crackedRow() : null;
            int crackedAt = built.size();
            if (featured != null) {
                // The hero needs the width; on a narrow window it takes its place in the top
                // row instead, where the API left a gap for it.
                // No hero any more: the featured server is the first tile of Top servers,
                // marked Featured the way Roblox marks a sponsored game.
                hero = null;
                for (Featured.Row r : featured.rows()) {
                    Row row = Row.of(r);
                    if ("top".equals(r.id())) {
                        // The API's Top row is the raw count. Here it is every server the page
                        // knows, ranked by Browse's Top score (size, momentum, fit), with the
                        // featured server in front as its own big tile.
                        TrackedServer pick = featured.hero();
                        Map<String, TrackedServer> pool = new LinkedHashMap<>();
                        for (TrackedServer s : r.servers()) {
                            pool.putIfAbsent(s.slug(), s);
                        }
                        for (TrackedServer s : featured.servers()) {
                            pool.putIfAbsent(s.slug(), s);
                        }
                        List<TrackedServer> ranked = new ArrayList<>(pool.size() + 1);
                        if (pick != null) {
                            ranked.add(pick);
                        }
                        for (TrackedServer s : Browse.sort(new ArrayList<>(pool.values()), c)) {
                            if (Browse.keep(s, c) && (pick == null || !s.slug().equals(pick.slug()))) {
                                ranked.add(s);
                            }
                        }
                        row = new Row(row.id(), row.label(), row.subtitle(), ranked, r);
                        topLayout(pick != null);
                    }
                    built.add(row);
                    if ("top".equals(r.id())) {
                        favouritesAt = built.size();
                    }
                    if (cracked != null && ("rising".equals(r.id()) || "top".equals(r.id()))) {
                        crackedAt = built.size();
                    }
                }
            }
            if (cracked != null) {
                built.add(Math.min(crackedAt, built.size()), cracked);
            }
            if (favourites != null) {
                built.add(Math.min(favouritesAt, built.size()), favourites);
            }
            rows = spreadOut(built);
            }
        }
        if (selected != null && rowOf(selected) < 0 && !shown.contains(selected) && selected != hero) {
            selected = null;
        }
        scroll = Math.min(scroll, maxScroll());
        for (Row r : rows) {
            StripScroll ss = scrollOf(r);
            ss.target = Math.min(ss.target, rowMaxScroll(r));
            ss.current = Math.min(ss.current, rowMaxScroll(r));
        }
        updateButtons();
    }

    /** How far into a row {@link #spreadOut} looks for servers to bring forward: the API's first page. */
    private static final int SPREAD_LOOK = 20;

    /**
     * The API ranks every genre row by players, so the big networks that list several genres
     * (Hypixel, Complex, Minehut...) would open nearly every strip. Going down the page, the
     * cards a row shows before any scrolling go to servers no row above has already opened
     * with; the repeats keep their place after those, so nothing leaves a row. A server whose
     * main tag has a row further down waits for that one, so 2b2t opens Anarchy, not SMP.
     * Top servers is left as ranked, and Jump back in and Favourites are the player's own.
     */
    private List<Row> spreadOut(List<Row> built) {
        Set<String> led = new HashSet<>();
        Map<String, Integer> home = new HashMap<>();
        List<Row> out = new ArrayList<>(built.size());
        for (int r = 0; r < built.size(); r++) {
            Row row = built.get(r);
            if (row.compact()) {
                out.add(row);
                continue;
            }
            List<TrackedServer> servers = row.servers();
            if (row.grid()) {
                int rest = topSpan > 0 && topSpan < columns ? columns - topSpan : columns;
                int shown = Math.min(servers.size(), (topSpan > 0 ? 1 : 0) + rest * 2);
                for (int i = 0; i < shown; i++) {
                    led.add(servers.get(i).slug());
                }
                out.add(row);
                continue;
            }
            int lead = Math.max(1, columns);
            int look = Math.min(servers.size(), SPREAD_LOOK);
            List<TrackedServer> front = new ArrayList<>(lead);
            Set<String> moved = new HashSet<>();
            for (int i = 0; i < look && front.size() < lead; i++) {
                TrackedServer s = servers.get(i);
                if (!led.contains(s.slug()) && home.computeIfAbsent(s.slug(), k -> homeRow(s, built)) <= r) {
                    front.add(s);
                    moved.add(s.slug());
                }
            }
            List<TrackedServer> order = new ArrayList<>(servers.size());
            order.addAll(front);
            for (TrackedServer s : servers) {
                if (!moved.contains(s.slug())) {
                    order.add(s);
                }
            }
            for (int i = 0; i < Math.min(lead, order.size()); i++) {
                led.add(order.get(i).slug());
            }
            out.add(new Row(row.id(), row.label(), row.subtitle(), order, row.source()));
        }
        return out;
    }

    /** Tags whose genre row doesn't name them in its id, title or subtitle. */
    private static final Map<String, String> TAG_ROWS = Map.of(
            "mmorpg", "rpg", "roleplay", "rpg", "adventure", "rpg",
            "kitpvp", "pvp", "crystal pvp", "pvp", "uhc", "pvp");

    /**
     * The index of the genre row for a server's first tag, which is its main one: the row with
     * that id, else the first whose title or subtitle names it. -1 when none on the page does.
     */
    private static int homeRow(TrackedServer s, List<Row> rows) {
        if (s.tags() == null || s.tags().isEmpty()) {
            return -1;
        }
        String tag = s.tags().get(0).toLowerCase(Locale.ROOT);
        String id = TAG_ROWS.getOrDefault(tag, tag);
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id().equals(id)) {
                return i;
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.compact() || row.grid()) {
                continue;
            }
            String words = (row.label().getString() + ", " + (row.subtitle() == null ? "" : row.subtitle())).toLowerCase(Locale.ROOT);
            if (java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(tag) + "\\b").matcher(words).find()) {
                return i;
            }
        }
        return -1;
    }

    /** Which strip holds this server, or -1 (the hero and search results are not in a strip). */
    private int rowOf(TrackedServer s) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).servers().contains(s)) {
                return i;
            }
        }
        return -1;
    }

    private StripScroll scrollOf(Row row) {
        return stripScroll.computeIfAbsent(row.id(), k -> new StripScroll());
    }

    private int rowMaxScroll(Row r) {
        if (r.grid()) {
            return 0;
        }
        int content = r.servers().size() * r.pitch() - GAP;
        return Math.max(0, content - innerW);
    }

    /** The page's own widgets step aside while a server page is open. */
    void detailChanged(boolean open) {
        search.visible = !open;
        if (open) {
            clearFocus();
        }
        for (Button b : noticeButtons) {
            b.visible = noticeShowing && !open;
        }
        refreshUpdateButton();
        updateButtons();
    }

    /** A link from a server page: the same confirmation vanilla asks for. */
    void openLink(String url) {
        // Only web links: a listing's URL must never open a file or hand off to another app.
        String scheme = url.contains(":") ? url.substring(0, url.indexOf(':')).toLowerCase(java.util.Locale.ROOT) : "";
        if (!scheme.equals("https") && !scheme.equals("http")) {
            return;
        }
        Screen self = this;
        Compat.confirmLink(minecraft, self, url);
    }

    private void updateButtons() {
        if (retryButton != null) {
            retryButton.visible = error != null && !loading && shown.isEmpty() && rows.isEmpty();
        }
    }

    /** The live-ping record for a card, started on first sight exactly as the vanilla list does it. */
    ServerData liveFor(TrackedServer s) {
        ServerData data = live.get(s.slug());
        if (data == null) {
            data = new ServerData(s.name(), s.address(), ServerData.Type.OTHER);
            live.put(s.slug(), data);
        }
        if (data.state() == ServerData.State.INITIAL) {
            data.setState(ServerData.State.PINGING);
            data.motd = CommonComponents.EMPTY;
            data.status = CommonComponents.EMPTY;
            ServerData target = data;
            boolean paced = HostNetworks.forAddress(s.address()) != null;
            PING_POOL.submit(() -> {
                try {
                    if (paced) {
                        // A network's servers all sit behind one proxy, which takes only so
                        // many connections from an address at once and refuses the rest.
                        HostNetworks.awaitPingSlot();
                    }
                    Compat.pingServer(minecraft, pinger, target, () -> {
                    }, () -> {
                        target.setState(
                                target.protocol == SharedConstants.getCurrentVersion().protocolVersion()
                                        ? ServerData.State.SUCCESSFUL
                                        : ServerData.State.INCOMPATIBLE);
                        if (target.ping > 0) {
                            Telemetry.event("ping", "slug", RecentServers.reportable(s), "ms", target.ping);
                        }
                    });
                } catch (UnknownHostException e) {
                    FeaturedClient.LOGGER.warn("Ping: {} did not resolve", s.address());
                    target.setState(ServerData.State.UNREACHABLE);
                    target.motd = Component.translatable("multiplayer.status.cannot_resolve").withStyle(ChatFormatting.RED);
                } catch (Exception e) {
                    FeaturedClient.LOGGER.warn("Ping: {} not reached: {}", s.address(), e.toString());
                    target.setState(ServerData.State.UNREACHABLE);
                    target.motd = Component.translatable("multiplayer.status.cannot_connect").withStyle(ChatFormatting.RED);
                }
            });
        }
        return data;
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    private void join(TrackedServer s) {
        Card from = null;
        for (Card c : cards) {
            if (c.server() == s) {
                from = c;
                break;
            }
        }
        join(s, from);
    }

    void join(TrackedServer s, Card from) {
        String command = HostNetworks.joinCommandFor(s);
        if (command != null && minecraft.player != null) {
            // On a partner's lobby: through the lobby's own command, no reconnect.
            closeReason = "join";
            Telemetry.pageJoin(RecentServers.reportable(s), from != null ? from.row() : null, from != null ? from.pos() : -1, false);
            Compat.setScreen(minecraft, null);
            minecraft.player.connection.sendCommand(command.startsWith("/") ? command.substring(1) : command);
            return;
        }
        ServerData data = liveFor(s);
        closeReason = "join";
        flushSearch(from != null && "search".equals(from.row()) ? RecentServers.reportable(s) : null);
        Telemetry.pageJoin(RecentServers.reportable(s), from != null ? from.row() : null, from != null ? from.pos() : -1, from != null && from.hero());
        leaveCurrentWorld();
        ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(s.address()), data, false, null);
    }

    /** Whether the star is lit: the server is in the player's Favourites. */
    boolean isStarred(TrackedServer s) {
        return Favourites.contains(s.address());
    }

    /**
     * Joining from the pause menu's Discovery: leave the server the player is on first, the way
     * the pause menu's Disconnect does, rather than staying logged in there until the new login
     * finishes (which is what vanilla's connect screen does, and what other players on the old
     * server saw as the player standing still). The page was opened over that world's pause menu,
     * which is gone with it, so Back goes to the title screen from here on.
     */
    private void leaveCurrentWorld() {
        if (minecraft.level == null) {
            return;
        }
        Telemetry.switchingServers();
        boolean local = minecraft.isLocalServer();
        minecraft.level.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
        if (local) {
            minecraft.disconnectWithSavingScreen();
        } else {
            minecraft.disconnectWithProgressScreen();
        }
        parent = new TitleScreen();
    }

    /**
     * The star: adds the server to Favourites, and to the player's own multiplayer list unless
     * it is already there (by site, so any subdomain they saved counts). Un-starring takes it out
     * of Favourites, and out of the list only if the star was what put it there.
     */
    void toggleSaved(TrackedServer s) {
        ServerList servers = new ServerList(minecraft);
        servers.load();
        String key = ServerListApi.siteKey(s.address());
        List<ServerData> existing = new ArrayList<>();
        for (int i = 0; i < servers.size(); i++) {
            ServerData d = servers.get(i);
            if (key != null && key.equals(ServerListApi.siteKey(d.ip))) {
                existing.add(d);
            }
        }
        Favourites.Entry removed = Favourites.remove(s.address());
        if (removed != null) {
            if (removed.addedToList && !existing.isEmpty()) {
                for (ServerData d : existing) {
                    servers.remove(d);
                }
                saved.remove(key);
                servers.save();
            }
        } else {
            boolean added = false;
            if (existing.isEmpty()) {
                ServerData copy = new ServerData(s.name(), s.address(), ServerData.Type.OTHER);
                ServerData pinged = live.get(s.slug());
                if (pinged != null && pinged.getIconBytes() != null) {
                    copy.setIconBytes(pinged.getIconBytes());
                }
                servers.add(copy, false);
                saved.add(key);
                servers.save();
                added = true;
            }
            Favourites.add(s.address(), RecentServers.reportable(s), s.name(), added);
        }
        // The Favourites row appears, grows or goes; keep what is on screen where it was.
        int before = maxScroll() + innerH;
        boolean hadRow = rows.stream().anyMatch(r -> "favourites".equals(r.id()));
        recompute();
        boolean hasRow = rows.stream().anyMatch(r -> "favourites".equals(r.id()));
        if (hadRow != hasRow && scroll > 0 && shown.isEmpty()) {
            scroll = clamp(scroll + (maxScroll() + innerH - before), 0, maxScroll());
        }
    }

    void click() {
        AbstractWidget.playButtonClickSound(minecraft.getSoundManager());
    }

    // ------------------------------------------------------------------
    // Input
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // The server popup is over everything, header included, and in screen units.
        if (detail.active()) {
            return detail.mouseClicked(event.x(), event.y(), event.button());
        }
        double mx = cx(event);
        double my = cy(event);
        if (overNotice(mx, my)) {
            super.mouseClicked(event, doubleClick); // its buttons
            return true;
        }
        if (friendsPanel.open()) {
            // Inside, its buttons; anywhere else closes it, and that is all the click does.
            if (friendsPanel.contains(mx, my)) {
                if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                    friendsPanel.click(mx, my);
                }
            } else {
                friendsPanel.close();
            }
            return true;
        }
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        double sx = event.x();
        double sy = event.y();
        if (left && hostSegW0 > 0 && HostNetworks.current() != null) {
            for (int i = 0; i < 2; i++) {
                if (inside(sx, sy, hostToggleX, hostSwitchY(i), hostSegW0, BAR_CONTROL_H)) {
                    boolean wantHost = i == 0;
                    if (wantHost != (hostPage() != null)) {
                        click();
                        runLink(wantHost ? "host:back" : "host:leave");
                    }
                    return true;
                }
            }
        }
        if (left && sy < HEADER_H) {
            for (int i = 0; i < tabX.length; i++) {
                if (inside(sx, sy, tabX[i], BAR_Y, tabW[i], BAR_CONTROL_H)) {
                    click();
                    switchTab(Tab.values()[i]);
                    return true;
                }
            }
            if (inside(sx, sy, escX, BAR_Y, escW, BAR_CONTROL_H)) {
                click();
                closeReason = "back";
                Compat.setScreen(minecraft, parent);
                return true;
            }
            if (inside(sx, sy, meX(), BAR_Y, BAR_CONTROL_H, BAR_CONTROL_H)) {
                click();
                closeReason = "settings";
                Compat.setScreen(minecraft, new SettingsScreen(this, SettingsScreen.Tab.FRIENDS));
                return true;
            }
            if (inside(sx, sy, fieldX, BAR_Y, fieldW, BAR_CONTROL_H)) {
                if (!query.isEmpty() && inside(sx, sy, clearX(), BAR_Y, SEARCH_CLEAR_W, BAR_CONTROL_H)) {
                    click();
                    search.setValue("");
                    return true;
                }
                if (!super.mouseClicked(event, doubleClick)) {
                    setFocused(search);
                }
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && shown.isEmpty()) {
            // Right-click a friend: their menu.
            for (FriendHit f : friendHits) {
                if (f.id() != null && inside(mx, my, f.x(), f.y(), f.w(), f.h())) {
                    click();
                    friendsPanel.openMenu(f.id());
                    return true;
                }
            }
        }
        if (!left) {
            return false;
        }
        clearFocus();
        if (!inside(mx, my, gridX, gridY, gridW, gridH)) {
            return false;
        }
        if (mx >= scrollbarX()) {
            // The scrollbar: the thumb follows the mouse from where it was grabbed.
            if (maxScroll() > 0) {
                press = new Press(mx, my, null, -1, scroll, 0f, true);
            }
            return true;
        }
        // Links act straight away: chips, See all, the carousel's arrows and bars, Back.
        for (Link link : links) {
            if (inside(mx, my, link.x(), link.y(), link.w(), link.h())) {
                click();
                runLink(link.action());
                return true;
            }
        }
        // Cards act when the button comes back up over the same spot (see mouseReleased), so a
        // press that turns into a drag scrolls instead of opening or joining anything.
        int stripIndex = -1;
        for (Strip strip : strips) {
            if (strip.contains(mx, my)) {
                stripIndex = strip.rowIndex();
            }
        }
        float stripStart = stripIndex >= 0 ? scrollOf(rows.get(stripIndex)).current : 0f;
        String target = hitAt(mx, my);
        press = new Press(mx, my, target, stripIndex, scroll, stripStart, false);
        return true;
    }

    private void runLink(String action) {
        if (action.equals("chip:all")) {
            if (seeAll) {
                leaveSeeAll();
            }
        } else if (action.startsWith("chip:")) {
            openSeeAll(action.substring(5));
        } else if (action.equals("host:leave") || action.equals("host:back")) {
            boolean back = action.equals("host:back");
            HostNetworks.Network n = HostNetworks.current();
            HostNetworks.showPage(back);
            tab = Tab.DISCOVER;
            Telemetry.event("host_page", "network", n != null ? n.id() : null, "show", back);
            seeAll = false;
            seeAllRow = null;
            scroll = 0;
            carouselPos = carouselTarget = 0;
            recompute();
            carousel = carouselSlots();
            rebuildWidgets(); // the header gains or loses the Discord button
        } else if (action.equals("host:web")) {
            HostNetworks.Network n = HostNetworks.current();
            if (n != null && n.fullListUrl() != null) {
                Telemetry.event("host_web", "network", n.id());
                openLink(n.fullListUrl());
            }
        } else if (action.startsWith("seeall:")) {
            openSeeAll(action.substring(7));
        } else if (action.equals("carousel:prev")) {
            moveCarousel(-1);
        } else if (action.equals("carousel:next")) {
            moveCarousel(1);
        } else if (action.startsWith("carousel:")) {
            int i = Integer.parseInt(action.substring(9));
            int now = carouselIndex();
            moveCarousel(i - now);
        } else if (action.equals("clear")) {
            if (Browse.active(Telemetry.config())) {
                Browse.reset(Telemetry.config());
                Telemetry.saveConfig();
            }
            leaveSeeAll();
        } else if (action.equals("back")) {
            leaveSeeAll();
        } else if (action.startsWith("sort:")) {
            quickSort(action.substring(5));
        }
    }

    /**
     * What a click at this point would do, as a key that is equal for the same action on the
     * same card: {@code join|<row>|<pos>|<slug>}, {@code star|...} or {@code open|...}; null for
     * none.
     */
    private String hitAt(double mx, double my) {
        if (shown.isEmpty()) {
            for (FriendHit f : friendHits) {
                if (inside(mx, my, f.x(), f.y(), f.w(), f.h())) {
                    return "friend|" + (f.id() == null ? "add" : f.id());
                }
            }
        }
        Card c = cardAt(mx, my);
        if (c == null) {
            return null;
        }
        String where = "|" + c.row() + "|" + c.pos() + "|" + c.server().slug();
        if ("carousel".equals(c.row())) {
            return "open" + where;
        }
        if (inside(mx, my, c.joinX(), c.joinY(), JOIN_W, JOIN_H)) {
            return "join" + where;
        }
        if (!c.compact() && inside(mx, my, c.starX(), c.starY(), STAR_HIT, STAR_HIT)) {
            return "star" + where;
        }
        return "open" + where;
    }

    private Card cardAt(double mx, double my) {
        if (mx < innerX || mx >= innerX + innerW || !inside(mx, my, gridX, gridY, gridW, gridH)) {
            return null;
        }
        for (Card c : cards) {
            if (inside(mx, my, c.x(), c.y(), c.w(), c.h())) {
                return c;
            }
        }
        return null;
    }

    /** Carries out a {@link #hitAt} key on the card now under the mouse. */
    private void activate(String hit, double mx, double my) {
        if (hit.startsWith("friend|")) {
            click();
            String which = hit.substring(7);
            if (which.equals("add")) {
                friendsPanel.openAdd();
                return;
            }
            // A friend on a listed server: that server's page. Anywhere else: their menu.
            UUID id = UUID.fromString(which);
            for (Friends.Friend f : Friends.snapshot().friends()) {
                if (f.id().equals(id)) {
                    TrackedServer on = f.on() == null ? null : serverFor(f.on());
                    FriendHit tile = null;
                    for (FriendHit h : friendHits) {
                        if (id.equals(h.id())) {
                            tile = h;
                        }
                    }
                    if (on != null && tile != null) {
                        openServer(on, tile);
                    } else {
                        friendsPanel.openMenu(id);
                    }
                }
            }
            return;
        }
        Card c = cardAt(mx, my);
        if (c == null) {
            return;
        }
        click();
        if (hit.startsWith("join|")) {
            join(c.server(), c);
        } else if (hit.startsWith("star|")) {
            toggleSaved(c.server());
        } else {
            if (selected != c.server()) {
                Telemetry.event("select", "slug", RecentServers.reportable(c.server()), "row", c.row(), "pos", c.pos(), "hero", c.hero());
            }
            selected = c.server();
            detail.open(c);
        }
    }

    /**
     * Dragging scrolls: the page up and down, a strip sideways when the drag starts out more
     * sideways than not on a strip that has somewhere to go, and the scrollbar's thumb. It only
     * counts as a drag past a few pixels, so a slightly shaky click is still a click.
     */
    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (detail.active()) {
            return detail.mouseDragged(event.x(), event.y(), event.button()) || super.mouseDragged(event, dx, dy);
        }
        if (press == null || event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return super.mouseDragged(event, dx, dy);
        }
        dragTo(cx(event), cy(event));
        return true;
    }

    /** Scrolls for the mouse being at (mx, my) with the button held since {@link #press}. */
    private void dragTo(double mx, double my) {
        double ox = mx - press.x;
        double oy = my - press.y;
        if (!press.dragging) {
            if (!press.scrollbar && ox * ox + oy * oy < DRAG_SLOP * DRAG_SLOP) {
                return;
            }
            press.dragging = true;
            press.sideways = !press.scrollbar && press.strip >= 0 && Math.abs(ox) > Math.abs(oy)
                    && rowMaxScroll(rows.get(press.strip)) > 0;
        }
        long now = Util.getMillis();
        if (press.sideways) {
            Row row = rows.get(press.strip);
            StripScroll ss = scrollOf(row);
            float to = clamp((int) Math.round(press.stripStart - ox), 0, rowMaxScroll(row));
            ss.current = to;
            ss.target = to;
            ss.pending = 0;
            // Pixels per millisecond, smoothed, for the fling on release.
            long dt = Math.max(1, now - press.lastAt);
            press.velocity = press.velocity * 0.6 + ((mx - press.lastX) / dt) * 0.4;
        } else if (press.scrollbar) {
            int max = maxScroll();
            int thumbH = Math.max(16, innerH * innerH / (max + innerH));
            int travel = Math.max(1, innerH - thumbH);
            scroll = clamp((int) Math.round(press.pageStart + oy * max / travel), 0, max);
        } else {
            scroll = clamp((int) Math.round(press.pageStart - oy), 0, maxScroll());
        }
        press.lastX = mx;
        press.lastAt = now;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean handled = super.mouseReleased(event);
        if (detail.active()) {
            press = null;
            return detail.mouseReleased(event.x(), event.y(), event.button()) || handled;
        }
        if (press == null || event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            press = null;
            return handled;
        }
        // Movement reaches the screen once a frame, the release straight away: at a low frame
        // rate the whole drag can land here first. Catch up, so a press that moved is a drag.
        if (!press.dragging) {
            dragTo(cx(event), cy(event));
        }
        Press p = press;
        press = null;
        if (p.dragging) {
            if (p.sideways) {
                Row row = rows.get(p.strip);
                StripScroll ss = scrollOf(row);
                // A drag still moving when let go carries on a little way, then lands on a card edge.
                boolean moving = Util.getMillis() - p.lastAt < 80;
                float fling = moving ? (float) (-p.velocity * 180) : 0f;
                ss.target = snap(ss.current + fling, rowMaxScroll(row), row.pitch());
            }
            return true;
        }
        if (p.target != null && p.target.equals(hitAt(cx(event), cy(event)))) {
            activate(p.target, cx(event), cy(event));
            return true;
        }
        return handled;
    }

    /**
     * The wheel scrolls the page; over a strip, a sideways wheel (or shift + wheel) scrolls the
     * strip instead, which is how every trackpad and tilt-wheel user will try it first.
     *
     * <p>A trackpad reports a finger that is mostly moving down as a little sideways too, so
     * it is the larger axis that decides, and a strip only moves once a whole notch's worth of
     * sideways has built up â€” a mouse's tilt wheel sends exactly one per click.
     */
    @Override
    public boolean mouseScrolled(double screenX, double screenY, double sx, double sy) {
        double mx = contentX(screenX, screenY);
        double my = contentY(screenY);
        if (friendsPanel.open()) {
            friendsPanel.close();
        }
        if (detail.active()) {
            return detail.mouseScrolled(screenX, screenY, sy);
        }
        if (!inside(mx, my, gridX, gridY, gridW, gridH)) {
            return super.mouseScrolled(screenX, screenY, sx, sy);
        }
        boolean shift = Compat.shiftDown(minecraft);
        if (shift || Math.abs(sx) > Math.abs(sy)) {
            for (Strip strip : strips) {
                if (strip.contains(mx, my)) {
                    StripScroll ss = scrollOf(rows.get(strip.rowIndex()));
                    ss.pending += shift && sx == 0 ? -sy : sx;
                    // One card per notch, always landing on a card edge.
                    while (Math.abs(ss.pending) >= 1) {
                        int pitch = rows.get(strip.rowIndex()).pitch();
                        int step = ss.pending > 0 ? pitch : -pitch;
                        ss.pending -= Math.signum(ss.pending);
                        ss.target = snap(ss.target + step, strip.maxScroll(), pitch);
                    }
                    return true;
                }
            }
        }
        if (sy != 0) {
            scroll = clamp((int) Math.round(scroll - sy * 40), 0, maxScroll());
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean typing = getFocused() instanceof EditBox;
        int key = event.key();
        if (friendsPanel.open() && friendsPanel.keyPressed(key)) {
            return true;
        }
        if (detail.active()) {
            return detail.keyPressed(key) || super.keyPressed(event);
        }
        if (key == InputConstants.KEY_ESCAPE && !typing) {
            closeReason = "esc";
        }
        if (!typing) {
            if (key == InputConstants.KEY_SLASH && search.visible) {
                setFocused(search);
                slashFocus = true;
                return true;
            }
            if ((key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) && selected != null) {
                join(selected);
                return true;
            }
            if (!shown.isEmpty()) {
                int step = switch (key) {
                    case InputConstants.KEY_RIGHT -> 1;
                    case InputConstants.KEY_LEFT -> -1;
                    case InputConstants.KEY_DOWN -> columns;
                    case InputConstants.KEY_UP -> -columns;
                    default -> 0;
                };
                if (step != 0) {
                    int i = selected == null ? -1 : shown.indexOf(selected);
                    i = i < 0 ? 0 : clamp(i + step, 0, shown.size() - 1);
                    selected = shown.get(i);
                    ensureVisibleInGrid(i);
                    return true;
                }
            } else if (!rows.isEmpty() && (key == InputConstants.KEY_RIGHT || key == InputConstants.KEY_LEFT
                    || key == InputConstants.KEY_DOWN || key == InputConstants.KEY_UP)) {
                moveSelection(key);
                return true;
            }
        }
        return super.keyPressed(event);
    }

    /** Arrow keys: left/right along a strip, up/down between strips (the hero counts as one). */
    private void moveSelection(int key) {
        int row = selected == null ? -1 : selected == hero ? -1 : rowOf(selected);
        int index = row < 0 ? 0 : rows.get(row).servers().indexOf(selected);
        if (selected == null) {
            row = hero != null ? -1 : 0;
            index = 0;
        } else if (key == InputConstants.KEY_RIGHT || key == InputConstants.KEY_LEFT) {
            if (row >= 0) {
                index = clamp(index + (key == InputConstants.KEY_RIGHT ? 1 : -1), 0, rows.get(row).servers().size() - 1);
            }
        } else {
            int lowest = rows.size() - 1;
            int first = hero != null ? -1 : 0;
            row = clamp(row + (key == InputConstants.KEY_DOWN ? 1 : -1), first, lowest);
            if (row >= 0) {
                index = clamp(index, 0, rows.get(row).servers().size() - 1);
            }
        }
        selected = row < 0 ? hero : rows.get(row).servers().get(index);
        ensureVisibleInRows(row, index);
    }

    /**
     * Strip positions always land on a card edge, or on the very end, so the first visible card
     * is never a sliver. The end wins when it is within half a card of the nearest edge.
     */
    private float snap(float value, int max, int pitch) {
        float snapped = Math.round(value / pitch) * pitch;
        if (snapped > max - pitch / 2f) {
            snapped = max;
        }
        return clamp(Math.round(snapped), 0, max);
    }

    private void ensureVisibleInRows(int row, int index) {
        int top = 0;
        if (row >= 0) {
            top = heroOffset() + ROW_TITLE_H;
            for (int i = 0; i < row; i++) {
                top += ROW_TITLE_H + rows.get(i).height() + ROW_GAP;
            }
            Row r = rows.get(row);
            if (!r.grid()) {
                StripScroll ss = scrollOf(r);
                int left = index * r.pitch();
                if (left < ss.target) {
                    ss.target = left;
                } else if (left + r.cardW() > ss.target + innerW) {
                    ss.target = left + r.cardW() - innerW;
                }
            }
        }
        int h = row < 0 ? heroH : rows.get(row).height();
        int titleTop = row < 0 ? top : top - ROW_TITLE_H;
        if (titleTop < scroll) {
            scroll = titleTop;
        } else if (top + h > scroll + innerH) {
            scroll = top + h - innerH;
        }
        scroll = clamp(scroll, 0, maxScroll());
    }

    private void ensureVisibleInGrid(int index) {
        int row = index / columns;
        int top = gridTop() + row * (CARD_H + GAP);
        if (top < scroll) {
            scroll = top;
        } else if (top + CARD_H > scroll + innerH) {
            scroll = top + CARD_H - innerH;
        }
        scroll = clamp(scroll, 0, maxScroll());
    }

    /** What sits above the first row on the front page: the carousel, the chips, friends. */
    private int heroOffset() {
        if (rows.isEmpty()) {
            return 0;
        }
        int h = carousel.isEmpty() ? 0 : carouselTileH + 8;
        h += CHIPS_H + 12;
        if (showFriends()) {
            h += friendsH() + ROW_GAP;
        }
        return h;
    }

    /** Above a grid's first cards: the chips on a genre's grid, then the count line. */
    private int gridTop() {
        return (chipsInGrid() ? CHIPS_H + 10 : 0) + GRID_BAR_H;
    }

    /** Head, then two lines: a friend's name and where they are, or the Add tile's "Add friends". */
    private int friendsH() {
        return FRIENDS_NAME_H + FRIENDS_SUB_H;
    }

    private int maxScroll() {
        int content;
        if (!shown.isEmpty()) {
            int gridRows = (shown.size() + columns - 1) / columns;
            content = gridTop() + gridRows * (CARD_H + GAP) - GAP;
        } else {
            content = heroOffset() - ROW_GAP + PAGE_FOOTER_H;
            for (Row r : rows) {
                content += ROW_TITLE_H + r.height() + ROW_GAP;
            }
        }
        return Math.max(0, content - innerH);
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (overNotice(mouseX, mouseY)) {
            mouseX = mouseY = -1;
        }
        boolean modal = detail.active();
        if (!shown.isEmpty() || modal || rows.isEmpty()) {
            friendsPanel.close();
        }
        tickCarousel(mouseX, mouseY);
        // The game, or the title panorama, blurred behind, and a shade over it so text reads.
        g.fill(0, 0, width, height, OVERLAY);
        int pageMouseX = modal || mouseY < HEADER_H ? -1 : (int) Math.floor(contentX(mouseX, mouseY));
        int pageMouseY = modal || mouseY < HEADER_H ? -1 : (int) Math.floor(contentY(mouseY));
        boolean scaled = contentScale < 0.999f;
        if (scaled) {
            g.pose().pushMatrix();
            g.pose().translate(contentPad, HEADER_H);
            g.pose().scale(contentScale, contentScale);
            g.pose().translate(0, -HEADER_H);
        }
        boolean overPanel = friendsPanel.contains(pageMouseX, pageMouseY);
        drawPage(g, overPanel ? -1 : pageMouseX, overPanel ? -1 : pageMouseY);
        friendsPanel.draw(g, friendHits, pageMouseX, pageMouseY);
        if (scaled) {
            g.pose().popMatrix();
        }
        drawNotice(g);
        drawHeader(g, modal ? -1 : mouseX, modal ? -1 : mouseY);
        drawHostSwitch(g, modal ? -1 : mouseX, modal ? -1 : mouseY);
        if (modal) {
            // A layer of its own: within one, text is drawn after shapes, so the page's words
            // would show through the panel.
            g.nextStratum();
            detail.draw(g, mouseX, mouseY);
        }
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    /**
     * The bar across the top, floating over the page with no background of its own: the
     * Discover / Saved / Recent tabs, the search field, the filter, settings and the player's
     * head, and Esc. The widgets themselves (the text in the field, the gear) draw after this.
     */
    /** Top edge of the network switch's button {@code i} (0 = the network, 1 = All servers). */
    private int hostSwitchY(int i) {
        return height - 8 - (2 - i) * BAR_CONTROL_H - (1 - i) * 4;
    }

    /**
     * On a hosting network, two stacked buttons in the bottom-left corner: the network's own
     * page, and the whole list. The one showing is the light pill.
     */
    private void drawHostSwitch(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        HostNetworks.Network network = HostNetworks.current();
        if (hostSegW0 == 0 || network == null) {
            return;
        }
        boolean onHost = hostPage() != null;
        String[] labels = {tiny(network.name()), tiny("All servers")};
        for (int i = 0; i < 2; i++) {
            int y = hostSwitchY(i);
            boolean on = (i == 0) == onHost;
            boolean hover = !on && inside(mouseX, mouseY, hostToggleX, y, hostSegW0, BAR_CONTROL_H);
            Round.fill(g, hostToggleX, y, hostSegW0, BAR_CONTROL_H, RADIUS, on ? PILL : hover ? PANEL_HOVER : 0xE0101412);
            Round.outline(g, hostToggleX, y, hostSegW0, BAR_CONTROL_H, RADIUS, on ? PILL : hover ? 0x8CFFFFFF : 0x33FFFFFF);
            g.text(font, labels[i], hostToggleX + (hostSegW0 - font.width(labels[i])) / 2 + 1, tinyY(y, BAR_CONTROL_H), on ? PILL_TEXT : hover ? WHITE : MUTED, false);
        }
    }

    private void drawHeader(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        // The page scrolls up under the bar and fades out just before it.
        g.fillGradient(0, HEADER_H - 2, width, HEADER_H + 6, OVERLAY_EDGE, 0x00000000);

        // Tabs: one panel, the current tab a light pill with dark text.
        Round.fill(g, tabsX, BAR_Y, tabsW, BAR_CONTROL_H, RADIUS, PANEL);
        Round.outline(g, tabsX, BAR_Y, tabsW, BAR_CONTROL_H, RADIUS, 0x14FFFFFF);
        String[] labels = tabLabels();
        for (int i = 0; i < labels.length; i++) {
            boolean on = tab.ordinal() == i;
            boolean hover = !on && inside(mouseX, mouseY, tabX[i], BAR_Y + 2, tabW[i], BAR_CONTROL_H - 4);
            if (on) {
                Round.fill(g, tabX[i], BAR_Y + 2, tabW[i], BAR_CONTROL_H - 4, 3, PILL);
            } else if (hover) {
                Round.fill(g, tabX[i], BAR_Y + 2, tabW[i], BAR_CONTROL_H - 4, 3, 0x1AFFFFFF);
            }
            int ty = tinyY(BAR_Y + 2, BAR_CONTROL_H - 4);
            g.text(font, labels[i], tabX[i] + (tabW[i] - font.width(labels[i])) / 2 + 1, ty, on ? PILL_TEXT : hover ? WHITE : MUTED, false);
        }

        drawMe(g, mouseX, mouseY);
        drawEsc(g, mouseX, mouseY);
        if (detail.active()) {
            return;
        }
        boolean focused = search.isFocused();
        boolean fieldHover = inside(mouseX, mouseY, fieldX, BAR_Y, fieldW, BAR_CONTROL_H);
        Round.fill(g, fieldX, BAR_Y, fieldW, BAR_CONTROL_H, RADIUS, focused ? PANEL_HOVER : PANEL);
        Round.outline(g, fieldX, BAR_Y, fieldW, BAR_CONTROL_H, RADIUS, focused ? 0x8CFFFFFF : fieldHover ? 0x33FFFFFF : 0x14FFFFFF);
        drawPixels(g, MAGNIFIER, fieldX + 7, BAR_Y + (BAR_CONTROL_H - MAGNIFIER.length) / 2, focused ? WHITE : MUTED);
        if (!query.isEmpty()) {
            boolean hover = inside(mouseX, mouseY, clearX(), BAR_Y, SEARCH_CLEAR_W, BAR_CONTROL_H);
            String cross = "×";
            g.text(font, cross, clearX() + (SEARCH_CLEAR_W - font.width(cross)) / 2, BAR_Y + (BAR_CONTROL_H - 8) / 2, hover ? WHITE : MUTED);
        } else if (!focused && fieldW > 120) {
            // The key that jumps here.
            int kx = fieldX + fieldW - 18;
            int ky = BAR_Y + 4;
            Round.fill(g, kx, ky, 12, BAR_CONTROL_H - 8, 2, 0x14FFFFFF);
            Round.outline(g, kx, ky, 12, BAR_CONTROL_H - 8, 2, 0x26FFFFFF);
            g.text(font, "/", kx + 4, ky + (BAR_CONTROL_H - 8 - 8) / 2 + 1, MUTED, false);
        }
    }

    private String[] tabLabels() {
        return new String[]{tiny("Discover"), "★ " + tiny("Saved"), tiny("Recent")};
    }

    /** What Esc does from here, on its own button at the right end: back to the lobby or the menu. */
    private String escLabel() {
        return tiny(Lobby.inLobby(minecraft) ? "Lobby" : "Back");
    }

    private void drawEsc(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        boolean hover = inside(mouseX, mouseY, escX, BAR_Y, escW, BAR_CONTROL_H);
        Round.fill(g, escX, BAR_Y, escW, BAR_CONTROL_H, RADIUS, hover ? PANEL_HOVER : PANEL);
        Round.outline(g, escX, BAR_Y, escW, BAR_CONTROL_H, RADIUS, hover ? 0x8CFFFFFF : 0x14FFFFFF);
        String key = tiny("Esc");
        int kw = font.width(key) + 8;
        int kx = escX + 5;
        int ky = BAR_Y + 4;
        Round.fill(g, kx, ky, kw, BAR_CONTROL_H - 8, 2, 0x1AFFFFFF);
        Round.outline(g, kx, ky, kw, BAR_CONTROL_H - 8, 2, 0x26FFFFFF);
        g.text(font, key, kx + 4, tinyY(ky, BAR_CONTROL_H - 8), MUTED, false);
        if (!escShort) {
            g.text(font, escLabel(), kx + kw + 6, tinyY(BAR_Y, BAR_CONTROL_H), WHITE, false);
        }
    }

    /** The status code in a fetch error ("HTTP 503 from …"), or 0 when it never got one. */
    private static int httpStatus(String message) {
        if (message == null) {
            return 0;
        }
        int i = message.indexOf("HTTP ");
        if (i < 0 || i + 8 > message.length()) {
            return 0;
        }
        try {
            return Integer.parseInt(message.substring(i + 5, i + 8));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final String[] MAGNIFIER = {
            "..####....",
            ".#....#...",
            "#......#..",
            "#......#..",
            "#......#..",
            "#......#..",
            ".#....#...",
            "..####.#..",
            ".......##.",
            "........##",
    };

    /** A speech bubble, 8 by 7, for comment counts. */
    private static final String[] BUBBLE = {
            "########",
            "########",
            "########",
            "########",
            "########",
            ".##.....",
            ".#......",
    };

    /** The comment bubble beside a count at text row {@code y}; only the colour's alpha is used. */
    static void drawBubble(GuiGraphicsExtractor g, int x, int y, int color) {
        Icons.COMMENT.draw(g, x - 1, y - 1, (color & 0xFF000000) | 0xFFFFFF);
    }

    /** A little pixel drawing, '#' for a pixel, in one colour. */
    /**
     * Where to draw tinycaps so they sit in the middle of a box: the small capitals fill only rows
     * 2 to 6 of a glyph, so centring the whole 8-row cell leaves them low.
     */
    static int tinyY(int boxY, int boxH) {
        return boxY + (boxH - 5) / 2 - 2;
    }

    /**
     * Small capitals with numbers in them ("ᴀʟʟ · 3,114"): digits stand two rows taller than the
     * small capitals, so centring the line leaves them riding high. Runs of digits go one pixel
     * lower to sit in the middle with the letters.
     */
    void drawTinyWithDigits(GuiGraphicsExtractor g, String text, int x, int y, int color) {
        int i = 0;
        while (i < text.length()) {
            boolean digits = isDigitish(text.charAt(i));
            int j = i;
            while (j < text.length() && isDigitish(text.charAt(j)) == digits) {
                j++;
            }
            String run = text.substring(i, j);
            g.text(font, run, x, digits ? y + 1 : y, color, false);
            x += font.width(run);
            i = j;
        }
    }

    private static boolean isDigitish(char c) {
        return (c >= '0' && c <= '9') || c == ',' || c == '.' || c == '%';
    }

    static void drawPixels(GuiGraphicsExtractor g, String[] rows, int x, int y, int color) {
        for (int r = 0; r < rows.length; r++) {
            String line = rows[r];
            for (int c = 0; c < line.length(); c++) {
                if (line.charAt(c) != '#') {
                    continue;
                }
                int end = c;
                while (end < line.length() && line.charAt(end) == '#') {
                    end++;
                }
                g.fill(x + c, y + r, x + end, y + r + 1, color);
                c = end;
            }
        }
    }

    /** A small solid triangle pointing left or right, {@code h} tall. */
    static void drawTriangle(GuiGraphicsExtractor g, int x, int y, int h, boolean right, int color) {
        for (int i = 0; i < h; i++) {
            int len = Math.min(i, h - 1 - i) + 1;
            if (right) {
                g.fill(x, y + i, x + len, y + i + 1, color);
            } else {
                g.fill(x + (h + 1) / 2 - len, y + i, x + (h + 1) / 2, y + i + 1, color);
            }
        }
    }

    /** The player's own head, left of Esc; it opens the Friends settings. */
    private void drawMe(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int x = meX();
        String name = minecraft.getUser().getName();
        boolean hover = inside(mouseX, mouseY, x, BAR_Y, BAR_CONTROL_H, BAR_CONTROL_H);
        RemoteTextures.Tex head = RemoteTextures.get("head:" + name, "https://mc-heads.net/avatar/" + name + "/64");
        if (head != null) {
            Round.image(g, head.id(), x, BAR_Y, BAR_CONTROL_H, BAR_CONTROL_H, 0f, 1f, 0f, 1f, RADIUS, true, true);
        } else {
            Round.fill(g, x, BAR_Y, BAR_CONTROL_H, BAR_CONTROL_H, RADIUS, PANEL);
        }
        if (hover) {
            Round.outline(g, x, BAR_Y, BAR_CONTROL_H, BAR_CONTROL_H, RADIUS, WHITE);
            g.setTooltipForNextFrame(font, Component.literal(name + ". Click for friends settings."), mouseX, mouseY);
        }
    }

    private int meX() {
        return meXPos;
    }

    private int clearX() {
        return fieldX + fieldW - SEARCH_CLEAR_W;
    }

    /** "3,108 servers online": the Top row's length, plus the hero it leaves out. */
    private int onlineTotal() {
        if (!hostServers.isEmpty() && hostPage() != null) {
            return hostServers.size();
        }
        if (featured == null) {
            return 0;
        }
        for (Featured.Row r : featured.rows()) {
            if ("top".equals(r.id())) {
                return r.total() + (featured.hero() != null ? 1 : 0);
            }
        }
        return featured.servers().size();
    }

    private String onlineCount() {
        int n = onlineTotal();
        return n <= 0 ? null : tiny(fmt(n) + " servers online");
    }

    // ---- the page -----------------------------------------------------

    private void drawPage(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        cards.clear();
        strips.clear();
        links.clear();
        boolean searching = !query.isBlank() && shown.isEmpty() && searchable == null && !searchFailed;
        boolean hostLoading = hostWaiting && tab == Tab.DISCOVER && !seeAll && query.isBlank();
        if ((featured == null && error == null) || searching || hostLoading) {
            drawSkeleton(g, searching);
            return;
        }
        if (shown.isEmpty() && rows.isEmpty()) {
            String msg;
            String sub = null;
            if (error != null && featured == null) {
                msg = tiny("Couldn't reach serverlist.cc");
                sub = error;
            } else if (tab == Tab.SAVED && query.isBlank()) {
                msg = tiny("No saved servers yet");
                sub = "Star a server and it shows up here.";
            } else if (tab == Tab.RECENT && query.isBlank()) {
                msg = tiny("Nothing here yet");
                sub = "Servers you join show up here.";
            } else if (Browse.active(Telemetry.config())) {
                msg = tiny("No servers match these filters");
                sub = "Change them in settings, top right.";
            } else {
                msg = tiny("No servers match");
            }
            g.text(font, msg, gridX + gridW / 2 - font.width(msg) / 2, gridY + gridH / 2 - 14, WHITE, false);
            if (sub != null) {
                String line = truncate(sub, gridW - 40);
                g.text(font, line, gridX + gridW / 2 - font.width(line) / 2, gridY + gridH / 2 - 2, MUTED, false);
            }
            return;
        }

        g.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        if (!shown.isEmpty()) {
            drawSearchGrid(g, mouseX, mouseY);
        } else {
            drawRows(g, mouseX, mouseY);
        }
        g.disableScissor();
        drawThumb(g, mouseX, mouseY);
    }

    /** The slim scroll thumb at the right edge of the screen, brighter under the mouse. */
    private void drawThumb(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int max = maxScroll();
        if (max <= 0) {
            return;
        }
        int thumbH = Math.max(16, innerH * innerH / (max + innerH));
        int thumbY = innerY + (innerH - thumbH) * scroll / max;
        boolean hot = (press != null && press.scrollbar) || inside(mouseX, mouseY, scrollbarX(), gridY, gridX + gridW - scrollbarX(), gridH);
        Round.fill(g, gridX + gridW - 5, thumbY, 3, thumbH, 1, hot ? 0x99FFFFFF : 0x40FFFFFF);
    }

    /** Where the page's scrollbar grab area starts: the last few pixels at the right. */
    private int scrollbarX() {
        return gridX + gridW - 10;
    }

    /**
     * Loading: grey shapes where the cards will be, still, so the page doesn't jump when they
     * arrive. A search waiting on the full list says so, with dots that count up and back.
     */
    private void drawSkeleton(GuiGraphicsExtractor g, boolean searching) {
        int y = innerY;
        if (searching) {
            String label = tiny("Searching") + dots();
            g.text(font, label, innerX, y + 3, MUTED, false);
            y += GRID_BAR_H;
        } else {
            for (int k = 0; k < 3; k++) {
                int x = innerX + k * (carouselTileW + GAP);
                Round.fill(g, x, y, carouselTileW, carouselTileH, RADIUS + 1, SKELETON);
            }
            y += carouselTileH + 8;
            int cx = innerX;
            int[] chipW = {46, 26, 48, 26, 44};
            for (int w : chipW) {
                Round.fill(g, cx, y, w, CHIPS_H, 3, SKELETON);
                cx += w + 4;
            }
            y += CHIPS_H + 12;
        }
        int rowsShown = searching ? 3 : 2;
        for (int r = 0; r < rowsShown && y < gridY + gridH; r++) {
            if (!searching) {
                Round.fill(g, innerX, y + 3, 70, 6, 2, SKELETON);
                y += ROW_TITLE_H;
            }
            for (int c = 0; c < columns; c++) {
                int x = innerX + c * (cardW + GAP);
                drawSkeletonCard(g, x, y, cardW, CARD_H);
            }
            y += CARD_H + (searching ? GAP : ROW_GAP);
        }
    }

    private void drawSkeletonCard(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        int artH = artHeightFor(w);
        Round.fill(g, x, y, w, h, RADIUS, PANEL);
        Round.fill(g, x, y, w, artH, RADIUS, SKELETON, true, false);
        int iy = y + artH + 5;
        Round.fill(g, x + 5, iy, 18, 18, 3, SKELETON);
        Round.fill(g, x + 28, iy + 2, Math.min(50, w - 34), 5, 2, SKELETON);
        Round.fill(g, x + 28, iy + 11, Math.min(36, w - 34), 4, 2, SKELETON);
        Round.fill(g, x + 5, y + h - 10, 30, 4, 2, SKELETON);
    }

    /** "", ".", "..", "...", "..", "." and round again: the searching dots. */
    static String dots() {
        int[] seq = {1, 2, 3, 2};
        return ".".repeat(seq[(int) (Util.getMillis() / 350L % seq.length)]);
    }

    /**
     * Search results, a tab, a genre or See all, as a plain grid the whole width under a line
     * saying how many there are and how they are sorted. A genre's grid keeps the chip row on
     * top, so the next genre is one click away.
     */
    private void drawSearchGrid(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int y = innerY - scroll;
        if (chipsInGrid()) {
            drawChips(g, y, mouseX, mouseY, false);
            y += CHIPS_H + 10;
        }
        drawGridBar(g, y, mouseX, mouseY);
        int top = y + GRID_BAR_H;
        String rowId = tab != Tab.DISCOVER ? tab.name().toLowerCase(Locale.ROOT) : browsing ? "browse" : "search";
        for (int i = 0; i < shown.size(); i++) {
            int col = i % columns;
            int row = i / columns;
            int x = innerX + col * (cardW + GAP);
            int cy = top + row * (CARD_H + GAP);
            Card card = new Card(shown.get(i), x, cy, cardW, CARD_H, false, rowId, i);
            cards.add(card);
            if (cy + CARD_H < gridY - gridH || cy > gridY + gridH * 2) {
                continue;
            }
            if (cy + CARD_H < gridY || cy > gridY + gridH) {
                Artwork.prefetch(card.server(), cardW, false, true);
                continue;
            }
            impression(card);
            if (inside(mouseX, mouseY, x, cy, cardW, CARD_H)) {
                Artwork.prefetch(card.server(), innerW, true, true);
            }
            drawCard(g, card, i, mouseX, mouseY, true);
        }
        // A genre's grid grows as it is scrolled, a page at a time.
        Featured.Row source = seeAllSource();
        if (source != null && !source.exhausted() && query.isBlank()) {
            int lastY = top + ((shown.size() - 1) / columns) * (CARD_H + GAP);
            if (lastY < gridY + gridH * 2) {
                loadMore(source);
            }
        }
    }

    /** The grid's top line: "312 servers · Most players", and Back or Clear filters. */
    private void drawGridBar(GuiGraphicsExtractor g, int y, int mouseX, int mouseY) {
        TelemetryConfig c = Telemetry.config();
        String count = shownTotal > shown.size()
                ? "Top " + fmt(shown.size()) + " of " + fmt(shownTotal) + " servers"
                : fmt(shownTotal) + (shownTotal == 1 ? " server" : " servers");
        if (seeAllSource() != null && !Browse.active(c)) {
            // A genre's grid loads as it scrolls; the count is the genre's.
            count = fmt(shownTotal) + " servers";
        } else if (tab == Tab.SAVED && query.isBlank()) {
            count = fmt(shownTotal) + " saved";
        } else if (tab == Tab.RECENT && query.isBlank()) {
            count = fmt(shownTotal) + " played recently";
        } else if (searchable == null && !query.isBlank()) {
            count += " (loading the full list...)";
        }
        String line = tiny(count);
        String summary = tab == Tab.DISCOVER ? " · " + tiny(Browse.summary(c)) : "";
        int textY = y + (GRID_BAR_H - 8) / 2 - 1;
        int room = innerW;
        if (tab == Tab.DISCOVER && (Browse.active(c) || seeAll)) {
            String clear = tiny(Browse.active(c) ? "Clear filters" : "Back");
            int w = font.width(clear);
            int x = innerX + innerW - w;
            boolean hover = inside(mouseX, mouseY, x, textY - 2, w, 12);
            g.text(font, clear, x, textY, hover ? WHITE : 0xFF7FD4FF, false);
            links.add(new Link(Browse.active(c) ? "clear" : "back", x, textY - 2, w, 12));
            room -= w + 12;
        }
        if (tab == Tab.DISCOVER) {
            // The order, one click away: a small switch at the right of the line.
            int cx = innerX + room;
            Browse.Sort now = Browse.Sort.of(c.sort);
            for (int i = QUICK_SORTS.length - 1; i >= 0; i--) {
                if (QUICK_SORTS[i] == Browse.Sort.RATING && !cc.serverlist.featured.api.Social.hasRatings()) {
                    continue; // nothing is rated yet
                }
                String label = tiny(QUICK_SORT_LABELS[i]);
                int pw = font.width(label) + 9;
                cx -= pw;
                boolean on = now == QUICK_SORTS[i];
                boolean hover = !on && inside(mouseX, mouseY, cx, y + 2, pw, 12);
                if (on) {
                    Round.fill(g, cx, y + 2, pw, 12, 3, PILL);
                } else if (hover) {
                    Round.fill(g, cx, y + 2, pw, 12, 3, 0x1AFFFFFF);
                }
                g.text(font, label, cx + 5, tinyY(y + 2, 12), on ? PILL_TEXT : hover ? WHITE : MUTED, false);
                links.add(new Link("sort:" + QUICK_SORTS[i].id, cx, y + 2, pw, 12));
                cx -= 2;
            }
            String by = tiny("Sort");
            cx -= font.width(by) + 5;
            g.text(font, by, cx, textY, MUTED_DIM, false);
            room = cx - 12 - innerX;
        }
        // What the filters are doing, only when it fits whole.
        if (font.width(line + summary) <= room) {
            line += summary;
        }
        g.text(font, truncate(line, room), innerX, textY, MUTED, false);
    }

    private static final Browse.Sort[] QUICK_SORTS = {Browse.Sort.TOP, Browse.Sort.PLAYERS, Browse.Sort.HEARTS, Browse.Sort.RATING};
    private static final String[] QUICK_SORT_LABELS = {"Top", "Players", "Hearts", "Rating"};

    private void quickSort(String id) {
        TelemetryConfig c = Telemetry.config();
        if (!id.equals(c.sort)) {
            c.sort = id;
            Telemetry.saveConfig();
            scroll = 0;
            recompute();
        }
    }

    /**
     * The front page: the carousel, the genre chips, friends, then a titled strip per row that
     * scrolls sideways on its own.
     */
    private void drawRows(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int y = innerY - scroll;
        friendHits.clear();
        if (!carousel.isEmpty()) {
            if (y + carouselTileH >= gridY && y <= gridY + gridH) {
                drawCarousel(g, y, mouseX, mouseY);
            }
            y += carouselTileH + 8;
        }
        if (y + CHIPS_H >= gridY && y <= gridY + gridH) {
            drawChips(g, y, mouseX, mouseY, true);
        }
        y += CHIPS_H + 12;
        if (showFriends()) {
            int fh = friendsH();
            if (y + fh >= gridY && y <= gridY + gridH) {
                drawFriends(g, y, fh, mouseX, mouseY);
            }
            y += fh + ROW_GAP;
        }
        boolean inGrid = inside(mouseX, mouseY, gridX, gridY, gridW, gridH);

        for (int r = 0; r < rows.size(); r++) {
            Row row = rows.get(r);
            int stripY = y + ROW_TITLE_H;
            int cardH = row.cardH();
            boolean onScreen = stripY + cardH >= gridY && y <= gridY + gridH;

            StripScroll ss = scrollOf(row);
            int max = rowMaxScroll(row);
            ss.target = clamp(Math.round(ss.target), 0, max);
            if (ss.target + innerW * 2 >= max + innerW) {
                loadMore(row.source());
            }
            float diff = ss.target - ss.current;
            ss.current = Math.abs(diff) < 0.5f ? ss.target : ss.current + diff * 0.35f;

            int cw = row.cardW();
            strips.add(new Strip(r, innerX, stripY, innerW, cardH, max));
            if (y + ROW_TITLE_H + cardH >= gridY - gridH && y <= gridY + gridH * 2) {
                prefetchStrip(row, ss, row.compact());
            }
            if (onScreen) {
                drawRowTitle(g, row, y, mouseX, mouseY);
                // A little room above and below: scaled, the clip's edge lands on a fraction of
                // a pixel and shaved the cards' rounded bottom corners square.
                g.enableScissor(innerX, stripY - 3, innerX + innerW, stripY + cardH + 3);
                int offset = Math.round(ss.current);
                for (int i = 0; i < row.servers().size(); i++) {
                    int x = innerX + i * row.pitch() - offset;
                    if (x + cw < innerX || x > innerX + innerW) {
                        continue;
                    }
                    Card card = new Card(row.servers().get(i), x, stripY, cw, cardH, false, row.id(), i);
                    cards.add(card);
                    impression(card);
                    if (!card.compact() && inGrid && inside(mouseX, mouseY, x, stripY, cw, cardH)) {
                        Artwork.prefetch(card.server(), innerW, true, true);
                    }
                    if (card.compact()) {
                        drawCompactCard(g, card, i, mouseX, mouseY);
                    } else {
                        drawCard(g, card, i, mouseX, mouseY, true);
                    }
                }
                g.disableScissor();
            }
            y += ROW_TITLE_H + cardH + ROW_GAP;
        }

        String online = onlineCount();
        if (online != null) {
            int footY = y - ROW_GAP + 8;
            if (footY + 8 >= gridY && footY <= gridY + gridH) {
                g.text(font, online, innerX + (innerW - font.width(online)) / 2, footY, MUTED_DIM, false);
            }
        }
    }

    /** A row's title in small capitals, its subtitle quieter beside it, See all at the right. */
    private void drawRowTitle(GuiGraphicsExtractor g, Row row, int y, int mouseX, int mouseY) {
        int ty = y + (ROW_TITLE_H - 4 - 8) / 2 + 1;
        int right = innerX + innerW;
        if (!row.compact()) {
            String more = tiny("See all");
            int w = font.width(more) + 3 + Icons.ARROW.w();
            int x = right - w;
            boolean hover = inside(mouseX, mouseY, x, ty - 2, w, 12);
            g.text(font, more, x, ty, hover ? WHITE : 0xFFCFD6D1, false);
            Icons.ARROW.draw(g, x + w - Icons.ARROW.w(), ty, hover ? WHITE : 0xFFCFD6D1);
            links.add(new Link("seeall:" + row.id(), x, ty - 2, w, 12));
            right = x - 10;
        }
        String title = tiny(row.label().getString());
        g.text(font, title, innerX, ty, WHITE, true);
        if (row.subtitle() != null && !row.subtitle().isBlank()) {
            int sx = innerX + font.width(title) + 7;
            String sub = truncate(tiny(row.subtitle()), right - sx);
            g.text(font, sub, sx, ty, MUTED_DIM, false);
        }
    }

    // ---- the carousel ---------------------------------------------------

    /** The servers the carousel shows when the API doesn't pick any. */
    private static final String[] CAROUSEL_FALLBACK = {"donutsmp", "hypixel", "minehut", "funtime", "manacube", "minemen"};
    /** How long the carousel rests on a page before moving on by itself. */
    private static final long CAROUSEL_REST_MS = 7000;

    private List<Featured.Slot> carouselSlots() {
        if (!hostServers.isEmpty() && hostPage() != null) {
            List<Featured.Slot> host = hostCarousel();
            if (!host.isEmpty()) {
                return host;
            }
        }
        if (featured == null) {
            return List.of();
        }
        if (!featured.carousel().isEmpty()) {
            return featured.carousel();
        }
        List<Featured.Slot> out = new ArrayList<>();
        for (String slug : CAROUSEL_FALLBACK) {
            TrackedServer s = serverFor(slug);
            if (s != null) {
                out.add(new Featured.Slot(s, false));
            }
        }
        return out;
    }

    /** Eases the carousel towards its target and moves it on by itself while nobody is on it. */
    /** Development only: holds the carousel mid-slide for a screenshot. */
    private boolean devCarouselFrozen;

    private void tickCarousel(int mouseX, int mouseY) {
        int n = carousel.size();
        if (n == 0 || devCarouselFrozen) {
            return;
        }
        boolean over = !carouselRect.isEmpty() && inside(contentX(mouseX, mouseY), contentY(mouseY),
                carouselRect.get(0), carouselRect.get(1), carouselRect.get(2), carouselRect.get(3));
        long now = Util.getMillis();
        if (over || detail.active() || press != null) {
            carouselMovedAt = now;
        } else if (n > 3 && now - carouselMovedAt > CAROUSEL_REST_MS) {
            carouselTarget++;
            carouselMovedAt = now;
        }
        float diff = carouselTarget - carouselPos;
        carouselPos = Math.abs(diff) < 0.002f ? carouselTarget : carouselPos + diff * 0.16f;
    }

    private void moveCarousel(int by) {
        carouselTarget += by;
        carouselMovedAt = Util.getMillis();
    }

    /** Which slot is first on screen now, 0 to n-1. */
    private int carouselIndex() {
        return carousel.isEmpty() ? 0 : Math.floorMod(Math.round(carouselPos), carousel.size());
    }

    /**
     * Three tiles in the content's width, the ones either side peeking in at its ends and
     * fading out towards its edges. It loops round, and moves on by itself.
     */
    private void drawCarousel(GuiGraphicsExtractor g, int y, int mouseX, int mouseY) {
        int n = carousel.size();
        int tw = carouselTileW;
        int th = carouselTileH;
        int pitch = tw + GAP;
        carouselRect.clear();
        carouselRect.addAll(List.of(innerX, y, innerW, th));
        // Every slot's art starts loading now, so a tile coming round has it ready.
        for (Featured.Slot slot : carousel) {
            Artwork.prefetch(slot.server(), tw, true, true);
        }
        int base = (int) Math.floor(carouselPos);
        float frac = carouselPos - base;
        // Up to five tiles show at once: a peek, three whole and a peek. While the slide eases in,
        // the position sits just short of the next whole number for a second or so, which leaves
        // the right peek's tile at k = 4, so the loop goes that far (tiles off the band are skipped).
        for (int k = -1; k <= 4; k++) {
            int idx = Math.floorMod(base + k, n);
            Featured.Slot slot = carousel.get(idx);
            int x = Math.round(carouselL + (k - frac) * pitch);
            if (x + tw <= innerX || x >= innerX + innerW) {
                continue;
            }
            int inL = Math.max(x, carouselL);
            int inR = Math.min(x + tw, carouselR);
            boolean hovered = inR > inL && inside(mouseX, mouseY, inL, y, inR - inL, th);
            if (inR > inL) {
                // The part inside the content: the art at full strength, clipped to it, reaching
                // a unit under a peek so the two never leave a gap between them.
                // The hover frame's own edges sit on those lines too, so they stay inside.
                clip(g, inL == carouselL ? inL - 2 : inL, y - 1, inR == carouselR ? inR + 2 : inR, y + th + 1);
                Card card = new Card(slot.server(), x, y, tw, th, false, "carousel", idx);
                if (x >= carouselL - 1 && x + tw <= carouselR + 1) {
                    cards.add(card);
                    impression(card);
                }
                drawCarouselArt(g, slot, x, y, tw, th, hovered);
                g.disableScissor();
            }
            // The peeks at the ends: the same art, fading out towards the content's edge from full
            // strength, so a tile slides across without a seam.
            if (x < carouselL) {
                drawCarouselPeek(g, slot.server(), x, y, tw, th, Math.max(x, innerX), Math.min(x + tw, carouselL));
            }
            if (x + tw > carouselR) {
                drawCarouselPeek(g, slot.server(), x, y, tw, th, Math.max(x, carouselR), Math.min(x + tw, innerX + innerW));
            }
            // Icon, name and counts: whole where the art is, and in the peeks fading with it,
            // a thin slice at a time, so a tile looks the same wherever it is.
            if (inR > inL) {
                clip(g, inL, y, inR, y + th);
                drawCarouselInfo(g, slot, x, y, tw, th, 1f, hovered, mouseX, mouseY);
                g.disableScissor();
            }
            peekInfo(g, slot, x, y, tw, th, Math.max(x, innerX), Math.min(x + tw, carouselL));
            peekInfo(g, slot, x, y, tw, th, Math.max(x, carouselR), Math.min(x + tw, innerX + innerW));
        }
        if (hoverFrame != null) {
            // The hover frame, in the server's own colour (soft white when it has none), a layer
            // above the art so the banner can't cover its sides.
            g.nextStratum();
            Round.outline(g, hoverFrame[0], hoverFrame[1], hoverFrame[2], hoverFrame[3], hoverFrame[4], hoverFrameColor);
            hoverFrame = null;
        }
        // Clicking a peeking tile moves the carousel that way.
        links.add(new Link("carousel:prev", innerX, y, carouselL - innerX, th));
        links.add(new Link("carousel:next", carouselR, y, innerX + innerW - carouselR, th));
    }

    /**
     * A clip in page units that meets its neighbours exactly. Vanilla floors the clip's left
     * edge and its width separately, so under the side-padding scale two slices that share an
     * edge come out a GUI pixel apart, which striped the carousel's fading peeks and left a dark
     * seam between a tile and its peek. Here both edges are rounded the same way, in screen units.
     */
    private static void clip(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        org.joml.Vector2f a = g.pose().transformPosition(x0, y0, new org.joml.Vector2f());
        org.joml.Vector2f b = g.pose().transformPosition(x1, y1, new org.joml.Vector2f());
        g.pose().pushMatrix();
        g.pose().identity();
        g.enableScissor(Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        g.pose().popMatrix();
    }

    /** How strongly the peek shows at {@code mid}: nothing at the content's edge, whole by the tiles. */
    private float peekAlpha(float mid) {
        float a = mid < carouselL
                ? (mid - innerX) / (float) (carouselL - innerX)
                : (innerX + innerW - mid) / (float) (innerX + innerW - carouselR);
        return Math.max(0f, Math.min(1f, a));
    }

    private void peekInfo(GuiGraphicsExtractor g, Featured.Slot slot, int x, int y, int w, int h, int from, int to) {
        for (int sx = from; sx < to; sx += 2) {
            int ex = Math.min(to, sx + 2);
            float a = peekAlpha((sx + ex) / 2f);
            if (a < 0.04f) {
                continue;
            }
            clip(g, sx, y, ex, y + h);
            drawCarouselInfo(g, slot, x, y, w, h, a, false, -1, -1);
            g.disableScissor();
        }
    }

    private void drawCarouselArt(GuiGraphicsExtractor g, Featured.Slot slot, int x, int y, int w, int h, boolean hovered) {
        TrackedServer s = slot.server();
        ServerData ping = liveFor(s);
        int r = RADIUS + 1;
        RemoteTextures.Tex banner = Artwork.banner(s, w, true);
        if (banner != null) {
            blitCover(g, banner, x, y, w, h, 0f, 1f, r, true, true);
        } else {
            int accent = Artwork.accent(s, ping);
            Round.fill(g, x, y, w, h, r, accent == 0 ? 0xFF1C2320 : shade(accent, 0.55f));
        }
        if (banner != null) {
            Round.fillLikeImage(g, x, y + h - CAROUSEL_BAND, w, CAROUSEL_BAND, r, 0xB80C100E, false, true);
        } else {
            Round.fill(g, x, y + h - CAROUSEL_BAND, w, CAROUSEL_BAND, r, 0xB80C100E, false, true);
        }
        if (hovered) {
            // Drawn after the whole carousel, a layer up (see drawCarousel): in this one the
            // banner, an image, draws after shapes and hid the frame's sides.
            hoverFrame = new int[]{x, y, w, h, r};
            int accent = Artwork.accent(s, ping);
            hoverFrameColor = accent == 0 ? 0x59FFFFFF : 0xE6000000 | (lift(accent) & 0xFFFFFF);
        }
    }

    /** The hovered carousel tile's frame, waiting to be drawn above the art: x, y, w, h, radius. */
    private int[] hoverFrame;
    private int hoverFrameColor;

    /** {@code c} brought up to a readable brightness, keeping its hue: a dark logo's colour still shows on the dark page. */
    static int lift(int c) {
        int r = (c >> 16) & 0xFF, gr = (c >> 8) & 0xFF, b = c & 0xFF;
        int max = Math.max(r, Math.max(gr, b));
        if (max >= 170 || max == 0) {
            return c;
        }
        float k = 170f / max;
        return (Math.min(255, Math.round(r * k)) << 16) | (Math.min(255, Math.round(gr * k)) << 8) | Math.min(255, Math.round(b * k));
    }

    private static final int CAROUSEL_BAND = 26;

    /** A tile's icon, name and counts, at {@code a} opacity. */
    private void drawCarouselInfo(GuiGraphicsExtractor g, Featured.Slot slot, int x, int y, int w, int h, float a,
                                  boolean hovered, int mouseX, int mouseY) {
        TrackedServer s = slot.server();
        ServerData ping = liveFor(s);
        int al = Math.round(a * 255) << 24;
        int band = CAROUSEL_BAND;
        if (Artwork.banner(s, w, true) == null) {
            // No art: the icon, large, stands in for it.
            int big = Math.min(40, h / 2) / 4 * 4;
            drawIconFaded(g, s, ping, x + (w - big) / 2, y + (h - band - big) / 2, big, a);
        }
        if (slot.sponsored()) {
            int sx = x + w - 15;
            Round.fill(g, sx, y + 4, 11, 11, 2, (Math.round(a * 0xB8) << 24) | 0x0C100E);
            g.text(font, "\u2605", sx + 2, y + 6, al | (GOLD & 0xFFFFFF), false);
        }
        int icon = 18;
        int ix = x + 5;
        int iy = y + h - band + (band - icon) / 2;
        drawIconFaded(g, s, ping, ix, iy, icon, a);
        int tx = ix + icon + 6;
        int room = x + w - 6 - tx;
        drawNameAndFlag(g, s, tx, iy, room, al | 0xFFFFFF, al | 0xFFFFFF);
        // Second line: the count, and the hearts and comments at the right end of it.
        Social.Counts social = Social.of(s);
        int right = x + w - 6;
        String count = onlineText(s, ping);
        String bare = count.replace(" " + tiny("online"), "");
        boolean withPerson = true;
        if (social != null) {
            // The player count comes first: the comments make way for it, then the hearts.
            String hearts = compact(social.hearts());
            String comments = compact(social.comments());
            int heartsW = Icons.HEART_ADVANCE + font.width(hearts) + 6;
            int commentsW = 10 + font.width(comments) + 6;
            int need = font.width(bare);
            int avail = right - tx;
            // What gives way when the line is tight: the comments, then the person, then the hearts.
            boolean withHearts = need + heartsW <= avail;
            withPerson = need + Icons.PERSON_ADVANCE + (withHearts ? heartsW : 0) <= avail;
            boolean withComments = withHearts && withPerson && need + Icons.PERSON_ADVANCE + heartsW + commentsW <= avail;
            int cx = right;
            if (withComments) {
                cx = right - font.width(comments);
                g.text(font, comments, cx, iy + 10, al | 0xE6EBE7, false);
                drawBubble(g, cx - 10, iy + 10, al | 0xCFD6D1);
                cx -= 16;
            }
            if (withHearts) {
                int hx = cx - font.width(hearts);
                g.text(font, hearts, hx, iy + 10, al | 0xE6EBE7, false);
                Icons.HEART.draw(g, hx - Icons.HEART_ADVANCE, iy + 9, al | 0xFFFFFF);
                right = hx - Icons.HEART_ADVANCE - 6;
            }
        }
        int px = withPerson ? Icons.PERSON_ADVANCE : 0;
        if (px + font.width(count) > right - tx) {
            count = bare;
        }
        if (withPerson) {
            Icons.PERSON.draw(g, tx, iy + 9, al | 0xD0D6D2);
        }
        g.text(font, truncate(count, right - tx - px), tx + px, iy + 10, al | (MUTED & 0xFFFFFF), false);
        if (hovered && a > 0.9f && inside(mouseX, mouseY, tx, iy, room, 18)) {
            g.setComponentTooltipForNextFrame(font, tooltipFor(s, ping), FeaturedScreen.tipX(mouseX), FeaturedScreen.tipY(mouseY));
        }
    }

    /** {@link #drawIcon} at some opacity; while fading the corners are left square. */
    private void drawIconFaded(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int size, float a) {
        if (a >= 0.99f) {
            drawIcon(g, s, ping, x, y, size, 1);
            return;
        }
        RemoteTextures.Tex icon = Artwork.icon(s, ping);
        if (icon != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, icon.id(), x, y, 0f, 0f, size, size, size, size, (Math.round(a * 255) << 24) | 0xFFFFFF);
        }
    }

    /**
     * A tile's art in the margin, cut into thin columns that each get more see-through towards
     * the screen's edge, as a CSS mask would fade it. Only columns between {@code from} and
     * {@code to} are drawn.
     */
    private void drawCarouselPeek(GuiGraphicsExtractor g, TrackedServer s, int x, int y, int w, int h, int from, int to) {
        if (to <= from) {
            return;
        }
        RemoteTextures.Tex banner = Artwork.banner(s, w, true);
        int accent = Artwork.accent(s, liveFor(s));
        int plain = accent == 0 ? 0xFF1C2320 : shade(accent, 0.55f);
        int fadeStart = innerX;
        int fadeEnd = carouselL;
        int rightFadeStart = innerX + innerW;
        int rightFadeEnd = carouselR;
        // The cover crop of the whole tile, in texels.
        float u0 = 0f, u1 = 1f, v0 = 0f, v1 = 1f;
        if (banner != null) {
            float texAspect = banner.width() / (float) banner.height();
            float slotAspect = w / (float) h;
            if (texAspect > slotAspect) {
                float visible = slotAspect / texAspect;
                u0 = (1f - visible) / 2f;
                u1 = u0 + visible;
            } else {
                float visible = texAspect / slotAspect;
                v0 = (1f - visible) / 2f;
                v1 = v0 + visible;
            }
        }
        // In real pixels, one column at a time, so the fade is smooth; the corners are cut by one
        // GUI pixel like everything else's.
        int sc = Math.max(1, minecraft.getWindow().getGuiScale());
        int left = x * sc;
        int right = (x + w) * sc;
        int top = y * sc;
        int bottom = (y + h) * sc;
        int bandTop = (y + h - 26) * sc;
        g.pose().pushMatrix();
        g.pose().scale(1f / sc, 1f / sc);
        for (int px = from * sc; px < to * sc; ) {
            int edge = Math.min(px - left, right - 1 - px);
            int ex;
            int inset = 0;
            // One real pixel per column: the fade and the corners both come out smooth.
            ex = px + 1;
            if (edge < sc) {
                // The corner pixel cut out, as Round does it.
                inset = sc;
            }
            ex = Math.min(ex, to * sc);
            float mid = (px + ex) / 2f / sc;
            float a = mid < carouselL
                    ? (mid - fadeStart) / (float) (fadeEnd - fadeStart)
                    : (rightFadeStart - mid) / (float) (rightFadeStart - rightFadeEnd);
            a = Math.max(0f, Math.min(1f, a));
            if (a > 0.01f) {
                int alpha = Math.round(a * 255) << 24;
                int y0 = top + inset;
                int y1 = bottom - inset;
                if (banner != null) {
                    float fu0 = u0 + (u1 - u0) * (px - left) / (float) (right - left);
                    float fu1 = u0 + (u1 - u0) * (ex - left) / (float) (right - left);
                    float fv0 = v0 + (v1 - v0) * inset / (float) (bottom - top);
                    float fv1 = v1 - (v1 - v0) * inset / (float) (bottom - top);
                    // The texture's size is given K times over so the whole-number slice widths
                    // this blit takes are exact to a K-th of a texel; rounding them to whole
                    // texels is what striped the fade.
                    int k = 256;
                    int texW = banner.width() * k;
                    int texH = banner.height() * k;
                    int tuw = Math.max(1, Math.round((fu1 - fu0) * texW));
                    int tvh = Math.max(1, Math.round((fv1 - fv0) * texH));
                    g.blit(RenderPipelines.GUI_TEXTURED, banner.id(), px, y0, fu0 * texW, fv0 * texH,
                            ex - px, y1 - y0, tuw, tvh, texW, texH, alpha | 0xFFFFFF);
                } else {
                    g.fill(px, y0, ex, y1, alpha | (plain & 0xFFFFFF));
                }
                g.fill(px, Math.max(bandTop, y0), ex, y1, (Math.round(a * 0xB8) << 24) | 0x0C100E);
            }
            px = ex;
        }
        g.pose().popMatrix();
    }

    // ---- chips ----------------------------------------------------------

    /** The genre chips after All, in this order, as far as the API has the row. */
    private static final String[][] CHIPS = {
            {"smp", "SMP"}, {"minigames", "Minigames"}, {"pvp", "PvP"}, {"skyblock", "Skyblock"},
            {"lifesteal", "Lifesteal"}, {"prison", "Prison"}, {"factions", "Factions"},
            {"anarchy", "Anarchy"}, {"creative", "Creative"}, {"rpg", "RPG"}, {"earth", "Earth"}};

    /** A genre's grid shows the chips above it; See all on Top and the tabs don't. */
    private boolean chipsInGrid() {
        return tab == Tab.DISCOVER && seeAll && seeAllRow != null && query.isBlank() && featured != null;
    }

    /**
     * All with the server count, then a chip per genre that opens it as a grid. On the front
     * page the carousel's arrows and page bars sit at the right end of the same row.
     */
    private void drawChips(GuiGraphicsExtractor g, int y, int mouseX, int mouseY, boolean withCarousel) {
        int right = innerX + innerW;
        if (withCarousel && carousel.size() > 1) {
            int n = carousel.size();
            int arrow = CHIPS_H;
            int barW = 10;
            int barsW = n * barW + (n - 1) * 3;
            int nextX = right - arrow;
            int barsX = nextX - 8 - barsW;
            int prevX = barsX - 8 - arrow;
            drawChipArrow(g, prevX, y, false, mouseX, mouseY);
            drawChipArrow(g, nextX, y, true, mouseX, mouseY);
            links.add(new Link("carousel:prev", prevX, y, arrow, arrow));
            links.add(new Link("carousel:next", nextX, y, arrow, arrow));
            int current = carouselIndex();
            for (int i = 0; i < n; i++) {
                int bx = barsX + i * (barW + 3);
                g.fill(bx, y + CHIPS_H / 2 - 1, bx + barW, y + CHIPS_H / 2 + 1, i == current ? 0xFFE6EBE7 : 0x40FFFFFF);
                links.add(new Link("carousel:" + i, bx, y + 2, barW, CHIPS_H - 4));
            }
            right = prevX - 8;
        }
        int x = innerX;
        HostNetworks.Network network = HostNetworks.current();
        if (network != null && hostPage() != null && !hostServers.isEmpty()) {
            // A network's page: its own All and categories, then a way out to the whole list
            // and one to the network's site.
            x = drawChipPill(g, x, y, tiny(network.name()) + " \u00b7 " + fmt(onlineTotal()), !seeAll || seeAllRow == null || !seeAllRow.startsWith("host:cat:"), "chip:all", right, mouseX, mouseY);
            for (String[] cat : HOST_CATEGORIES) {
                String id = HOST_ROW_PREFIX + "cat:" + cat[0];
                if (hostRows.containsKey(id)) {
                    int next = drawChipPill(g, x, y, tiny(cat[1]), seeAll && id.equals(seeAllRow), "chip:" + id, right, mouseX, mouseY);
                    if (next == x) {
                        return;
                    }
                    x = next;
                }
            }
            drawChipPill(g, x + 6, y, tiny("swiftservers.org".equals(network.domain()) ? "Website" : network.domain()) + " \u2197", false, "host:web", right, mouseX, mouseY);
            return;
        }
        String all = tiny("All") + " · " + fmt(onlineTotal());
        boolean allOn = !seeAll || seeAllRow == null;
        x = drawChipPill(g, x, y, all, allOn, "chip:all", right, mouseX, mouseY);
        if (featured == null) {
            return;
        }
        for (String[] chip : CHIPS) {
            if (rowSource(chip[0]) == null) {
                continue;
            }
            int next = drawChipPill(g, x, y, tiny(chip[1]), seeAll && chip[0].equals(seeAllRow), "chip:" + chip[0], right, mouseX, mouseY);
            if (next == x) {
                break;
            }
            x = next;
        }
    }

    /** One chip; returns where the next goes, or {@code x} unchanged when it doesn't fit. */
    private int drawChipPill(GuiGraphicsExtractor g, int x, int y, String label, boolean on, String action, int right, int mouseX, int mouseY) {
        int w = font.width(label) + 14;
        if (x + w > right) {
            return x;
        }
        boolean hover = inside(mouseX, mouseY, x, y, w, CHIPS_H);
        Round.fill(g, x, y, w, CHIPS_H, 3, on ? 0x29ECF0ED : hover ? PANEL_HOVER : PANEL);
        Round.outline(g, x, y, w, CHIPS_H, 3, on ? 0xFFF0F2F1 : hover ? 0x40FFFFFF : 0x14FFFFFF);
        drawTinyWithDigits(g, label, x + 7, tinyY(y, CHIPS_H), on || hover ? WHITE : 0xFFCFD6D1);
        links.add(new Link(action, x, y, w, CHIPS_H));
        return x + w + 4;
    }

    private void drawChipArrow(GuiGraphicsExtractor g, int x, int y, boolean right, int mouseX, int mouseY) {
        boolean hover = inside(mouseX, mouseY, x, y, CHIPS_H, CHIPS_H);
        Round.fill(g, x, y, CHIPS_H, CHIPS_H, 3, hover ? PANEL_HOVER : PANEL);
        Round.outline(g, x, y, CHIPS_H, CHIPS_H, 3, hover ? 0x8CFFFFFF : 0x14FFFFFF);
        (right ? Icons.ARROW : Icons.ARROW_LEFT).draw(g, x + (CHIPS_H - 7) / 2 + (right ? 1 : 0), y + (CHIPS_H - 7) / 2, hover ? WHITE : 0xFFCFD6D1);
    }

    // ------------------------------------------------------------------
    // Friends (see friends/Friends)
    // ------------------------------------------------------------------

    /** A head as laid out this frame; {@code id} null is the Add tile. */
    record FriendHit(int x, int y, int w, int h, UUID id) {
    }

    /**
     * The friends strip shows whenever friends work, even empty: its Add tile is the only way to
     * send a first request, so hiding it until there was someone in it left new players stuck.
     */
    private boolean showFriends() {
        Friends.Snapshot snap = Friends.snapshot();
        return !rows.isEmpty() && (!snap.friends().isEmpty() || !snap.incoming().isEmpty()
                || snap.loaded() && snap.unavailable() == null);
    }

    /** The names of friends on this server. */
    List<String> friendsOn(TrackedServer s) {
        List<String> out = new ArrayList<>();
        for (Friends.Friend f : Friends.snapshot().friends()) {
            if (s.slug().equals(f.on())) {
                out.add(f.name());
            }
        }
        return out;
    }

    /** A server by slug, from anything the page has loaded; null when it hasn't seen it. */
    TrackedServer serverFor(String slug) {
        if (slug != null) {
            for (TrackedServer s : hostServers) {
                if (s.slug().equalsIgnoreCase(slug)) {
                    return s;
                }
            }
        }
        if (slug == null || featured == null) {
            return null;
        }
        if (featured.hero() != null && featured.hero().slug().equals(slug)) {
            return featured.hero();
        }
        for (TrackedServer s : featured.servers()) {
            if (s.slug().equals(slug)) {
                return s;
            }
        }
        for (Featured.Row r : featured.rows()) {
            for (TrackedServer s : r.servers()) {
                if (s.slug().equals(slug)) {
                    return s;
                }
            }
        }
        if (searchable != null) {
            for (TrackedServer s : searchable) {
                if (s.slug().equals(slug)) {
                    return s;
                }
            }
        }
        return null;
    }

    /** Opens a server's page from a friend's head. */
    void openServer(TrackedServer s, FriendHit from) {
        selected = s;
        detail.open(new Card(s, from.x() + (from.w() - HEAD) / 2, from.y(), HEAD, HEAD, false, "friends", 0));
    }

    int columnsNow() {
        return columns;
    }

    /**
     * Servers sharing this one's main tag, busiest first, as the server page's More like this:
     * from everything the page has loaded, filtered as the page is.
     */
    List<TrackedServer> similarTo(TrackedServer s, int n) {
        List<String> tags = chipLabels(s);
        String tag = null;
        for (String t : tags) {
            if (!"Cracked".equals(t)) {
                tag = t;
                break;
            }
        }
        if (tag == null || featured == null) {
            return List.of();
        }
        Map<String, TrackedServer> pool = new LinkedHashMap<>();
        for (TrackedServer o : featured.servers()) {
            pool.putIfAbsent(o.slug(), o);
        }
        for (Featured.Row r : featured.rows()) {
            for (TrackedServer o : r.servers()) {
                pool.putIfAbsent(o.slug(), o);
            }
        }
        List<TrackedServer> out = new ArrayList<>();
        for (TrackedServer o : pool.values()) {
            if (!o.slug().equals(s.slug()) && chipLabels(o).contains(tag) && Browse.keep(o, Telemetry.config())) {
                out.add(o);
            }
        }
        out.sort(Comparator.comparingInt(TrackedServer::players).reversed());
        return out.size() > n ? out.subList(0, n) : out;
    }

    private void drawFriends(GuiGraphicsExtractor g, int y, int stripH, int mouseX, int mouseY) {
        boolean inGrid = inside(mouseX, mouseY, gridX, gridY, gridW, gridH);
        Friends.Snapshot snap = Friends.snapshot();
        List<Friends.Friend> friends = snap.friends();
        int slots = Math.max(1, (innerW + GAP) / (FRIEND_W + GAP));
        int step = slots > 1 ? (innerW - HEAD) / (slots - 1) : 0;
        String tip = null;
        for (int i = -1; i < Math.min(friends.size(), slots - 1); i++) {
            int hx = innerX + (i + 1) * step;
            int x = clamp(hx - (FRIEND_W - HEAD) / 2, innerX, innerX + innerW - FRIEND_W);
            if (i < 0) {
                String hint = friends.isEmpty() ? "Add friends to see which servers they're on." : null;
                int hintX = hx + HEAD + 10;
                int hintRoom = innerX + innerW - hintX;
                int hitW = hint != null && hintRoom > 40 ? Math.min(hintRoom, font.width(hint)) + (hintX - x) : FRIEND_W;
                boolean hover = inGrid && inside(mouseX, mouseY, x, y, hitW, stripH);
                friendHits.add(new FriendHit(x, y, hitW, stripH, null));
                boolean lit = hover || friendsPanel.mode() == FriendsPanel.Mode.ADD;
                // A head-sized tile like the friends' own, with the add-a-friend icon twice its usual size.
                Round.fill(g, hx, y, HEAD, HEAD, RADIUS + 1, lit ? 0xFF2A322D : 0xFF1C2320);
                Round.outline(g, hx, y, HEAD, HEAD, RADIUS + 1, lit ? 0xFF7A847E : 0xFF3A433E);
                // Centred on the person (texel column 6), so the plus hangs off its shoulder.
                Icons.ADD_PERSON.drawCentered(g, hx, y, HEAD, HEAD, lit ? 0xFFFFFFFF : 0xFFD2D8D4, 2, 6f);
                int waiting = snap.incoming().size();
                if (waiting > 0) {
                    String n = waiting > 9 ? "9+" : String.valueOf(waiting);
                    int bw = Math.max(11, font.width(n) + 5);
                    int bx = hx + HEAD - bw + 4;
                    int by = y - 4;
                    Round.fill(g, bx, by, bw, 11, 3, RED);
                    g.text(font, n, bx + (bw - font.width(n) + 1) / 2, by + 2, WHITE);
                }
                centredOn(g, tiny("Add"), hx + HEAD / 2, y + HEAD + 4, WHITE, true);
                // The red badge carries the request count; a "2 new" line here sat on top of "Friends".
                centredOn(g, tiny("Friends"), hx + HEAD / 2, y + HEAD + 4 + FRIENDS_SUB_H, WHITE, true);
                if (hint != null && hintRoom > 40) {
                    g.text(font, truncate(hint, hintRoom), hintX, y + (HEAD - 8) / 2, hover ? WHITE : MUTED, false);
                }
                if (hover && !friendsPanel.open()) {
                    tip = waiting == 1 ? "1 friend request" : waiting > 1 ? waiting + " friend requests" : "Add a friend by their Minecraft name";
                }
                continue;
            }
            Friends.Friend f = friends.get(i);
            boolean hover = inGrid && inside(mouseX, mouseY, x, y, FRIEND_W, stripH);
            friendHits.add(new FriendHit(x, y, FRIEND_W, stripH, f.id()));
            TrackedServer on = f.on() == null ? null : serverFor(f.on());
            boolean online = f.online();
            RemoteTextures.Tex head = RemoteTextures.get("head:" + f.name(), "https://mc-heads.net/avatar/" + f.name() + "/64");
            if (head != null) {
                Round.image(g, head.id(), hx, y, HEAD, HEAD, 0f, 1f, 0f, 1f, RADIUS + 1, true, true);
                if (!online) {
                    Round.fill(g, hx, y, HEAD, HEAD, RADIUS + 1, 0xA0101012);
                }
            } else {
                Round.fill(g, hx, y, HEAD, HEAD, RADIUS + 1, PANEL);
            }
            if (hover || f.id().equals(friendsPanel.menuFor())) {
                Round.outline(g, hx - 1, y - 1, HEAD + 2, HEAD + 2, RADIUS + 2, WHITE);
            }
            if (on != null) {
                int badge = 15;
                int bx = hx + HEAD - badge + 3;
                int by = y + HEAD - badge + 3;
                Round.fill(g, bx - 2, by - 2, badge + 4, badge + 4, 4, 0xFF0F1311);
                drawIcon(g, on, liveFor(on), bx, by, badge, 1);
            } else if (online) {
                int dot = 8;
                int bx = hx + HEAD - dot + 2;
                int by = y + HEAD - dot + 2;
                Round.fill(g, bx - 2, by - 2, dot + 4, dot + 4, 3, 0xFF0F1311);
                Round.fill(g, bx, by, dot, dot, 2, DOT_GREEN);
            }
            centredOn(g, truncate(f.name(), FRIEND_W), hx + HEAD / 2, y + HEAD + 4, online ? WHITE : MUTED, true);
            centredOn(g, truncate(on != null ? on.name() : online ? "Playing" : "Offline", FRIEND_W),
                    hx + HEAD / 2, y + HEAD + 14, online ? MUTED : MUTED_DIM, false);
            if (hover && !friendsPanel.open()) {
                tip = on != null ? f.name() + " is on " + on.name() + ". Click to see it, right-click for more."
                        : online ? f.name() + " is on a server that isn't listed. Right-click for more."
                        : f.name() + " is offline. Right-click for more.";
            }
        }
        if (tip != null) {
            g.setTooltipForNextFrame(font, Component.literal(tip), FeaturedScreen.tipX(mouseX), FeaturedScreen.tipY(mouseY));
        }
    }

    /** Text centred on {@code cx}, nudged in so it never runs past the page's edges. */
    private void centredOn(GuiGraphicsExtractor g, String text, int cx, int y, int color, boolean shadow) {
        int w = font.width(text);
        int x = clamp(cx - w / 2, innerX, innerX + innerW - w);
        g.text(font, text, x, y, color, shadow);
    }

    static void outline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** Starts loading the cards within a screen either side of where the strip is and is heading. */
    private void prefetchStrip(Row row, StripScroll ss, boolean compact) {
        int pitch = row.pitch();
        float lo = Math.min(ss.current, ss.target);
        float hi = Math.max(ss.current, ss.target) + innerW;
        int from = Math.max(0, (int) ((lo - innerW) / pitch));
        int to = Math.min(row.servers().size() - 1, (int) ((hi + innerW) / pitch));
        for (int i = from; i <= to; i++) {
            Artwork.prefetch(row.servers().get(i), row.cardW(), false, !compact);
        }
    }

    private boolean overNotice(double mx, double my) {
        return noticeShowing && !detail.active() && inside(mx, my, noticeX(), noticeY(), NOTICE_W, NOTICE_H);
    }

    private int noticeX() {
        return width - NOTICE_W - 8;
    }

    private int noticeY() {
        return screenBottom() - NOTICE_H - 8;
    }

    /** The first-open notice: what the mod shares and the three things one can do about it. */
    private void drawNotice(GuiGraphicsExtractor g) {
        if (!noticeShowing) {
            return;
        }
        int x = noticeX();
        int y = noticeY();
        Round.fill(g, x, y, NOTICE_W, NOTICE_H, RADIUS, 0xFF0C100E);
        int tx = x + NOTICE_PAD;
        g.text(font, Component.literal("Discovery shares play stats").withStyle(ChatFormatting.BOLD), tx, y + NOTICE_PAD, WHITE);
        // Two lines, wrapped to the card.
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(
                Component.literal("Which servers you join and for how long, under your username."), NOTICE_W - NOTICE_PAD * 2);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.text(font, lines.get(i), tx, y + NOTICE_PAD + 13 + i * 10, MUTED, false);
        }
    }

    // ---- cards ----------------------------------------------------------

    /** The short card: icon at the left, name over the count, Play at the right. Jump back in and Favourites use it. */
    private void drawCompactCard(GuiGraphicsExtractor g, Card c, int index, int mouseX, int mouseY) {
        TrackedServer s = c.server();
        ServerData ping = liveFor(s);
        boolean inGrid = inside(mouseX, mouseY, gridX, gridY, gridW, gridH);
        boolean hovered = inGrid && inside(mouseX, mouseY, c.x(), c.y(), c.w(), c.h());
        int x = c.x();
        int y = c.y();
        int w = c.w();
        int h = c.h();
        Round.fill(g, x, y, w, h, RADIUS, hovered ? PANEL_HOVER : PANEL);
        Round.outline(g, x, y, w, h, RADIUS, s == selected || hovered ? 0xCCFFFFFF : 0x14FFFFFF);
        int icon = h - 10;
        drawIcon(g, s, ping, x + 5, y + 5, icon, 1);
        int tx = x + 5 + icon + 6;
        int tw = c.joinX() - 4 - tx;
        drawNameAndFlag(g, s, tx, y + 6, tw, WHITE, 0xFFFFFFFF);
        drawOnline(g, s, ping, tx, y + 17, tw);
        boolean joinHover = hovered && inside(mouseX, mouseY, c.joinX(), c.joinY(), JOIN_W, JOIN_H);
        drawPlay(g, c.joinX(), c.joinY(), JOIN_W, JOIN_H, joinHover);
    }

    /** The green dot and "18,686 ᴏɴʟɪɴᴇ"; red when the server can't be reached. */
    private void drawOnline(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int room) {
        boolean down = unreachable(s, ping);
        boolean waiting = ping.state() == ServerData.State.INITIAL || ping.state() == ServerData.State.PINGING;
        Icons.PERSON.draw(g, x, y - 1, down ? 0xFFFF8080 : 0xFFD0D6D2);
        int tx = x + Icons.PERSON_ADVANCE;
        String text = onlineText(s, ping);
        if (font.width(text) > room - Icons.PERSON_ADVANCE) {
            text = text.replace(" " + tiny("online"), "");
        }
        g.text(font, truncate(text, room - Icons.PERSON_ADVANCE), tx, y, down ? RED : waiting ? MUTED_DIM : MUTED, false);
    }

    /**
     * Whether a card says "can't connect". A failed ping says so, except for a server its own
     * network lists as running: the network knows better than one refused ping, so the card
     * keeps the network's count.
     */
    static boolean unreachable(TrackedServer s, ServerData ping) {
        return ping.state() == ServerData.State.UNREACHABLE
                && !(s.online() && HostNetworks.forAddress(s.address()) != null);
    }

    /** "18,686 ᴏɴʟɪɴᴇ", live when the ping has a count, else the tracker's. */
    static String onlineText(TrackedServer s, ServerData ping) {
        if (unreachable(s, ping)) {
            return tiny("can't connect");
        }
        int n = ping.players != null && (ping.state() == ServerData.State.SUCCESSFUL || ping.state() == ServerData.State.INCOMPATIBLE)
                ? ping.players.online() : s.players();
        return fmt(n) + " " + tiny("online");
    }

    /**
     * A card: the server's art across the top, its icon, name and live count under it, and a
     * footer with its main tag and the hearts and comments when there are any. Pointing at it
     * rings it and brings up Play and the star over the art.
     *
     * <p>{@code onPage} is false for the cards on the server popup, which is drawn in screen
     * units and is hit-tested by itself.
     */
    void drawCard(GuiGraphicsExtractor g, Card c, int index, int mouseX, int mouseY, boolean onPage) {
        TrackedServer s = c.server();
        ServerData ping = liveFor(s);
        boolean inGrid = !onPage || inside(mouseX, mouseY, gridX, gridY, gridW, gridH);
        boolean hovered = inGrid && inside(mouseX, mouseY, c.x(), c.y(), c.w(), c.h());
        int x = c.x();
        int y = c.y();
        int w = c.w();
        int h = c.h();
        int artH = c.artH();

        Round.fill(g, x, y, w, h, RADIUS, hovered ? PANEL_HOVER : PANEL);
        RemoteTextures.Tex banner = Artwork.banner(s, w, false);
        if (banner != null) {
            blitCover(g, banner, x, y, w, artH, 0f, 1f, RADIUS, true, false);
        } else {
            int accent = Artwork.accent(s, ping);
            int tint = accent == 0 ? 0xFF1A201D : mix(0xFF1A201D, accent, 0.22f);
            Round.fill(g, x, y, w, artH, RADIUS, tint, true, false);
            RemoteTextures.Tex big = Artwork.icon(s, ping);
            int size = Math.min(artH - 8, 32);
            if (big != null && size >= 12) {
                g.blit(RenderPipelines.GUI_TEXTURED, big.id(), x + (w - size) / 2, y + (artH - size) / 2, 0f, 0f, size, size, size, size, 0x59FFFFFF);
            }
        }
        Round.outline(g, x, y, w, h, RADIUS, hovered || s == selected ? 0xCCFFFFFF : 0x14FFFFFF);

        boolean isSaved = isStarred(s);
        if (hovered || isSaved) {
            boolean starHover = hovered && inside(mouseX, mouseY, c.starX(), c.starY(), STAR_HIT, STAR_HIT);
            drawStar(g, c.starX() + (STAR_HIT - STAR) / 2, c.starY() + (STAR_HIT - STAR) / 2, isSaved ? GOLD : starHover ? WHITE : 0xFFD0D0D0);
            if (starHover) {
                g.setTooltipForNextFrame(font, Component.literal(isSaved ? "Remove from Favourites" : "Add to Favourites"), tip(mouseX, onPage, true), tip(mouseY, onPage, false));
            }
        }
        if (hovered) {
            boolean joinHover = inside(mouseX, mouseY, c.joinX(), c.joinY(), JOIN_W, JOIN_H);
            drawPlay(g, c.joinX(), c.joinY(), JOIN_W, JOIN_H, joinHover);
        }

        // Icon, then the name over the live count.
        int icon = 22;
        int ix = x + 5;
        int iy = y + artH + 4;
        drawIcon(g, s, ping, ix, iy, icon, 1);
        int tx = ix + icon + 6;
        int room = x + w - 5 - tx;
        // A flag after the name when it isn't played in English, so a Dutch SMP reads as one.
        Icons.Icon flag = flagFor(s);
        String name = truncate(s.name(), flag == null ? room : room - Icons.FLAG - 3);
        g.text(font, name, tx, iy + 1, WHITE, false);
        if (flag != null) {
            int fx = tx + font.width(name) + 3;
            flag.draw(g, fx, iy, 0xFFFFFFFF);
            if (inside(mouseX, mouseY, fx, iy, Icons.FLAG, Icons.FLAG)) {
                g.setTooltipForNextFrame(font, Component.literal("Played in " + cc.serverlist.featured.api.Languages.name(cc.serverlist.featured.api.Languages.of(s))),
                        tip(mouseX, onPage, true), tip(mouseY, onPage, false));
            }
        }
        drawOnline(g, s, ping, tx, iy + 13, room);

        // Footer: a hairline, then the tag (or on Rising, how much busier than this hour last
        // week), the hearts and the comments, all on one centred line.
        int footTop = y + h - CARD_FOOT_H;
        g.fill(x + 1, footTop, x + w - 1, footTop + 1, 0x12FFFFFF);
        int fy = footTop + 1 + (CARD_FOOT_H - 1 - 7) / 2;
        Social.Counts social = Social.of(s);
        int right = x + w - 6;
        String tag = footerTag(s, ping);
        String rise = null;
        if (c.row().equals("rising") && s.weekAgo() >= 25 && s.players() > s.weekAgo()) {
            rise = Math.round((s.players() - s.weekAgo()) * 100f / s.weekAgo()) + "%";
        }
        int tagW = rise != null ? 10 + font.width(rise) : tag == null ? 0 : font.width(tag);
        if (social != null) {
            String comments = compact(social.comments());
            String hearts = compact(social.hearts());
            int heartsW = Icons.HEART_ADVANCE + font.width(hearts);
            int commentsW = 10 + font.width(comments) + 6;
            // The tag comes first: without room for it whole, the comments make way.
            boolean withComments = tagW == 0 || tagW + 6 + heartsW + commentsW <= w - 11;
            int cx = right;
            if (withComments) {
                cx = right - font.width(comments);
                g.text(font, comments, cx, fy, 0xFFCFD6D1, false);
                drawBubble(g, cx - 10, fy, 0xFF8F9A93);
                cx -= 10;
            } else {
                cx += 6;
            }
            int hx = cx - 6 - font.width(hearts);
            g.text(font, hearts, hx, fy, 0xFFCFD6D1, false);
            Icons.HEART.draw(g, hx - Icons.HEART_ADVANCE, fy - 1);
            right = hx - Icons.HEART_ADVANCE - 6;
        }
        if (rise != null) {
            for (int i = 0; i < 4; i++) {
                g.fill(x + 6 + 3 - i, fy + 2 + i, x + 6 + 4 + i, fy + 3 + i, DOT_GREEN);
            }
            g.text(font, rise, x + 6 + 10, fy, DOT_GREEN, false);
        } else if (tag != null) {
            g.text(font, truncate(tag, right - (x + 6)), x + 6, tinyY(footTop + 1, CARD_FOOT_H - 1), s.cracked() && !browsing ? CRACKED_COLOR : MUTED_DIM, false);
        }
        if (hovered && inside(mouseX, mouseY, x, iy - 2, w, h - artH - 2 - CARD_FOOT_H)) {
            g.setComponentTooltipForNextFrame(font, tooltipFor(s, ping), tip(mouseX, onPage, true), tip(mouseY, onPage, false));
        }
    }

    /** The name cut to {@code room}, and its flag after it when there is one. */
    private void drawNameAndFlag(GuiGraphicsExtractor g, TrackedServer s, int x, int y, int room, int color, int flagColor) {
        Icons.Icon flag = flagFor(s);
        String name = truncate(s.name(), flag == null ? room : room - Icons.FLAG - 3);
        g.text(font, name, x, y, color, false);
        if (flag != null) {
            flag.draw(g, x + font.width(name) + 3, y - 1, flagColor);
        }
    }

    /** The flag to put by a server's name: none for English or an unknown language. */
    static Icons.Icon flagFor(TrackedServer s) {
        String lang = cc.serverlist.featured.api.Languages.of(s);
        return lang == null || "en".equals(lang) ? null : Icons.flag(lang);
    }

    /** A tooltip's position: page cards are drawn scaled, the popup's are not. */
    private static int tip(int v, boolean onPage, boolean x) {
        return !onPage ? v : x ? tipX(v) : tipY(v);
    }

    /** The footer's word: the version when browsing by it, Cracked, or the main tag. */
    private String footerTag(TrackedServer s, ServerData ping) {
        if (browsing && Browse.byVersion(Telemetry.config())) {
            String v = versionLabel(s, ping);
            if (v != null) {
                return Categories.clean(v);
            }
        }
        if (s.cracked()) {
            return tiny("Cracked");
        }
        List<String> tags = chipLabels(s);
        return tags.isEmpty() ? null : tiny(tags.get(0));
    }

    /** {@code a} moved {@code t} of the way towards {@code b}, opaque. */
    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t));
        int gr = Math.round(((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t));
        int bl = Math.round((a & 0xFF) + (((b & 0xFF) - (a & 0xFF)) * t));
        return 0xFF000000 | (r << 16) | (gr << 8) | bl;
    }

    // ---- small capitals and short numbers --------------------------------

    private static final String SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    /**
     * Small capitals, the page's label style: each Latin letter swapped for its small-capital
     * form, which vanilla's font has. Digits and everything else stay as they are. Server
     * names are never put through this; they stay as the server writes them.
     */
    static String tiny(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            char lower = Character.toLowerCase(ch);
            if (lower >= 'a' && lower <= 'z') {
                out.append(SMALL_CAPS.charAt(lower - 'a'));
            } else {
                out.append(ch);
            }
        }
        return out.toString();
    }

    /** 860, 2.4ᴋ, 51ᴋ, 1.2ᴍ: counts on cards. */
    static String compact(int n) {
        if (n < 1000) {
            return String.valueOf(n);
        }
        if (n < 10_000) {
            return String.format(Locale.US, "%.1f", n / 1000.0).replace(".0", "") + tiny("k");
        }
        if (n < 1_000_000) {
            return (n / 1000) + tiny("k");
        }
        return String.format(Locale.US, "%.1f", n / 1_000_000.0).replace(".0", "") + tiny("m");
    }

    void textScaled(GuiGraphicsExtractor g, Component text, int x, int y, float scale, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(font, text, 0, 0, color);
        g.pose().popMatrix();
    }

    /**
     * The join button: green, with a white play triangle, drawn in the same bevelled style as
     * vanilla's buttons â€” dark outline, light top edge, darker bottom edge â€” and a white outline
     * when pointed at, as a vanilla button gets.
     */
    static void drawPlay(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean hover) {
        // #3B8526, a shade lighter under the mouse, with a darker green along the bottom edge.
        Round.fill(g, x, y, w, h, 3, hover ? WHITE : 0xFF173610);
        Round.fill(g, x + 1, y + 1, w - 2, h - 2, 2, hover ? 0xFF4A9A33 : 0xFF3B8526);
        g.fill(x + 2, y + h - 2, x + w - 2, y + h - 1, hover ? 0xFF33701F : 0xFF2A5F1B);
        // A right-pointing triangle as wide as it is tall (9 by 9 on an 18-high button): each
        // row two pixels longer than the last, so both sides are even steps rather than a steep
        // 45 degrees. A shadow under it, like vanilla's text.
        int th = h / 2 | 1;
        int tw = th / 2 * 2 + 1;
        int tx = x + (w - tw) / 2 + 1;
        int ty = y + (h - th) / 2;
        for (int pass = 0; pass < 2; pass++) {
            int color = pass == 0 ? 0xFF1E4414 : WHITE;
            int d = pass == 0 ? 1 : 0;
            for (int i = 0; i < th; i++) {
                int len = Math.min(i, th - 1 - i) * 2 + 1;
                g.fill(tx + d, ty + i + d, tx + d + len, ty + i + d + 1, color);
            }
        }
    }

    static void drawStar(GuiGraphicsExtractor g, int x, int y, int color) {
        for (int pass = 0; pass < 2; pass++) {
            int dx = pass == 0 ? 1 : 0;
            int dy = pass == 0 ? 1 : 0;
            int c = pass == 0 ? 0xC0000000 : color;
            for (int row = 0; row < STAR_ROWS.length; row++) {
                String bits = STAR_ROWS[row];
                for (int col = 0; col < bits.length(); col++) {
                    if (bits.charAt(col) == '#') {
                        g.fill(x + col + dx, y + row + dy, x + col + dx + 1, y + row + dy + 1, c);
                    }
                }
            }
        }
    }

    /**
     * A genre chip: a pill tinted with the genre's colour, its text in a lighter shade of the
     * same â€” the label style every store front uses, drawn with square-cornered pixels so it
     * still belongs on a Minecraft screen.
     */
    void drawChip(GuiGraphicsExtractor g, int x, int y, int w, String label) {
        int color = chipColor(label);
        int fill = (shade(color, 0.32f) & 0x00FFFFFF) | 0xE8000000;
        int edge = shade(color, 0.62f);
        g.fill(x + 1, y, x + w - 1, y + CHIP_H, fill);
        g.fill(x, y + 1, x + w, y + CHIP_H - 1, fill);
        g.fill(x + 1, y, x + w - 1, y + 1, edge);
        g.fill(x + 1, y + CHIP_H - 1, x + w - 1, y + CHIP_H, edge);
        g.fill(x, y + 1, x + 1, y + CHIP_H - 1, edge);
        g.fill(x + w - 1, y + 1, x + w, y + CHIP_H - 1, edge);
        g.text(font, label, x + 5, y + 2, tint(color, 0.35f), false);
    }

    /** {@code color} moved {@code amount} of the way towards white. */
    private static int tint(int color, float amount) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        r += Math.round((255 - r) * amount);
        g += Math.round((255 - g) * amount);
        b += Math.round((255 - b) * amount);
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    static int chipColorOf(String label) {
        return chipColor(label);
    }

    private static int chipColor(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        if (l.equals("featured")) {
            return 0xFFFFAA00;
        }
        if (l.equals("cracked")) {
            return CRACKED_COLOR;
        }
        if (l.contains("minigame") || l.contains("parkour") || l.equals("uhc") || l.contains("casual")) {
            return YELLOW;
        }
        if (l.contains("skyblock") || l.contains("oneblock")) {
            return AQUA;
        }
        if (l.contains("prison") || l.contains("tycoon")) {
            return 0xFFFFAA00;
        }
        if (l.contains("pvp") || l.contains("practice") || l.contains("hcf") || l.contains("competitive") || l.contains("factions") || l.contains("lifesteal")) {
            return RED;
        }
        if (l.contains("surviv") || l.equals("smp") || l.contains("vanilla") || l.contains("towny") || l.contains("earth") || l.contains("hardcore")) {
            return GREEN;
        }
        if (l.contains("creative")) {
            return 0xFFFF55FF;
        }
        if (l.contains("anarchy")) {
            return 0xFF555555;
        }
        if (l.contains("roleplay") || l.contains("adventure") || l.contains("mmorpg") || l.contains("cobblemon") || l.contains("open world")) {
            return 0xFF5555FF;
        }
        return GRAY;
    }

    /**
     * Banner art cover-cropped into the slot; otherwise a block of the network's own colour â€”
     * its brand colour, or the one its icon is mostly made of â€” shaded so the star still reads.
     */
    /** The art, cover-cropped into the rectangle; {@code large} asks for the hero-size copy. */
    void drawBanner(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int w, int h, boolean large) {
        RemoteTextures.Tex banner = Artwork.banner(s, w, large);
        if (banner != null) {
            blitCover(g, banner, x, y, w, h, 0f, 1f);
            return;
        }
        int accent = Artwork.accent(s, ping);
        if (accent == 0) {
            g.fill(x, y, x + w, y + h, 0xFF1A1A1A);
            return;
        }
        g.fillGradient(x, y, x + w, y + h, shade(accent, 0.80f), shade(accent, 0.50f));
    }

    /** {@code color} with its RGB scaled by {@code factor}, alpha kept. */
    static int shade(int color, float factor) {
        int r = Math.round(((color >> 16) & 0xFF) * factor);
        int g = Math.round(((color >> 8) & 0xFF) * factor);
        int b = Math.round((color & 0xFF) * factor);
        return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    /** Draws a texture into a rectangle the way CSS {@code object-fit: cover} would. */
    static void blitCover(GuiGraphicsExtractor g, RemoteTextures.Tex tex, int x, int y, int w, int h, float vMin, float vMax) {
        blitCover(g, tex, x, y, w, h, vMin, vMax, 0, false, false);
    }

    /** As above, with the top corners, the bottom ones or all four rounded by {@code r}. */
    static void blitCover(GuiGraphicsExtractor g, RemoteTextures.Tex tex, int x, int y, int w, int h, float vMin, float vMax, int r, boolean top, boolean bottom) {
        float texAspect = tex.width() / (float) tex.height();
        float slotAspect = w / (float) h;
        float u0 = 0f;
        float u1 = 1f;
        float v0 = vMin;
        float v1 = vMax;
        if (texAspect > slotAspect) {
            float visible = slotAspect / texAspect;
            u0 = (1f - visible) / 2f;
            u1 = u0 + visible;
        } else {
            float visible = texAspect / slotAspect;
            v0 = (1f - visible) / 2f;
            v1 = v0 + visible;
        }
        Round.image(g, tex.id(), x, y, w, h, u0, u1, v0, v1, r, top, bottom);
    }

    void drawIcon(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int size) {
        drawIcon(g, s, ping, x, y, size, 0);
    }

    /** As above, with rounded corners when {@code bg}, the colour behind the icon, is given. */
    void drawIcon(GuiGraphicsExtractor g, TrackedServer s, ServerData ping, int x, int y, int size, int bg) {
        RemoteTextures.Tex icon = Artwork.icon(s, ping);
        if (icon != null) {
            // Any non-zero bg asks for rounded corners; they are cut, not painted, so the
            // colour itself no longer matters.
            Round.image(g, icon.id(), x, y, size, size, 0f, 1f, 0f, 1f, bg != 0 ? Round.forSize(size) : 0, true, true);
        } else {
            if (bg != 0) {
                Round.fill(g, x, y, size, size, Round.forSize(size), 0xFF2B2B2B);
            } else {
                g.fill(x, y, x + size, y + size, 0xFF2B2B2B);
            }
            String letter = s.name().isEmpty() ? "?" : s.name().substring(0, 1).toUpperCase(Locale.ROOT);
            g.text(font, letter, x + size / 2 - font.width(letter) / 2, y + size / 2 - 4, GRAY);
        }
    }

    void drawPingSprite(GuiGraphicsExtractor g, ServerData ping, int index, int x, int y) {
        Identifier sprite = switch (ping.state()) {
            case INITIAL, PINGING -> {
                int frame = (int) (Util.getMillis() / 100L + index * 2 & 7L);
                if (frame > 4) {
                    frame = 8 - frame;
                }
                yield PINGING_SPRITES[clamp(frame, 0, 4)];
            }
            case UNREACHABLE -> UNREACHABLE_SPRITE;
            case INCOMPATIBLE -> INCOMPATIBLE_SPRITE;
            case SUCCESSFUL -> PING_SPRITES[ping.ping < 150 ? 4 : ping.ping < 300 ? 3 : ping.ping < 600 ? 2 : ping.ping < 1000 ? 1 : 0];
        };
        g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, 10, 8);
    }

    // ------------------------------------------------------------------
    // Text helpers
    // ------------------------------------------------------------------

    /**
     * The hover card, laid out like an item tooltip: name, address, the server's own MOTD in its
     * own colours, then the numbers as grey label / white value pairs.
     */
    private List<Component> tooltipFor(TrackedServer s, ServerData ping) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(s.name()).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
        lines.add(Component.literal(s.address()).withStyle(ChatFormatting.DARK_GRAY));

        Component motd = liveMotd(ping);
        if (motd == null && !s.motd().isEmpty()) {
            motd = Component.literal(s.motd());
        }
        if (motd != null) {
            List<Component> motdLines = motdLines(motd);
            if (!motdLines.isEmpty()) {
                lines.add(Component.empty());
                lines.addAll(motdLines);
            }
        }

        lines.add(Component.empty());
        boolean pinged = ping.state() == ServerData.State.SUCCESSFUL || ping.state() == ServerData.State.INCOMPATIBLE;
        int online = pinged && ping.players != null ? ping.players.online() : s.players();
        int max = pinged && ping.players != null ? ping.players.max() : s.maxPlayers();
        lines.add(stat("Players", max > 0 ? fmt(online) + " / " + fmt(max) : fmt(online)));
        if (s.peakPlayers() > 0) {
            lines.add(stat("Peak", fmt(s.peakPlayers())));
        }
        if (pinged) {
            lines.add(stat("Ping", ping.ping + " ms"));
        } else if (ping.state() == ServerData.State.UNREACHABLE) {
            lines.add(stat("Ping", "can't connect"));
        }
        String version = versionLabel(s, ping);
        if (version != null) {
            lines.add(stat("Version", version));
        }
        if (s.cracked()) {
            lines.add(Component.literal("Cracked: no Mojang account needed").withStyle(ChatFormatting.GOLD));
        }
        return lines;
    }

    private static Component stat(String label, String value) {
        return Component.literal(label + ": ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(value).withStyle(ChatFormatting.WHITE));
    }

    /**
     * The version line, only when the server's version string actually names a version. Plenty
     * of networks put something else there â€” a player count, a slogan â€” and that is noise here.
     */
    static String versionLabel(TrackedServer s, ServerData ping) {
        String v = ping.version != null && (ping.state() == ServerData.State.SUCCESSFUL || ping.state() == ServerData.State.INCOMPATIBLE)
                ? Categories.clean(ping.version.getString()) : s.version();
        if (v == null || v.isEmpty() || !VERSION_LIKE.matcher(v).find()) {
            return null;
        }
        return v.length() > 40 ? v.substring(0, 40) + "..." : v;
    }

    /**
     * A server's MOTD as tooltip lines: split on its newlines, each line's leading padding
     * dropped and runs of spaces collapsed (servers pad with dozens of them to centre text in
     * the vanilla list), with the server's own colours and styles kept.
     */
    static List<Component> motdLines(Component motd) {
        List<Component> out = new ArrayList<>();
        MutableComponent[] line = {Component.empty()};
        boolean[] hasText = {false};
        Runnable flush = () -> {
            if (hasText[0]) {
                out.add(line[0]);
            }
            line[0] = Component.empty();
            hasText[0] = false;
        };
        motd.visit((style, text) -> {
            String[] parts = text.split("\n", -1);
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    flush.run();
                }
                String part = MANY_SPACES.matcher(parts[i]).replaceAll(" ");
                if (!hasText[0]) {
                    part = part.stripLeading();
                }
                if (!part.isEmpty()) {
                    line[0].append(Component.literal(part).withStyle(style));
                    hasText[0] = true;
                }
            }
            return Optional.empty();
        }, Style.EMPTY);
        flush.run();
        return out.size() > 4 ? out.subList(0, 4) : out;
    }

    static String playersText(TrackedServer s, ServerData ping) {
        if (ping.players != null && (ping.state() == ServerData.State.SUCCESSFUL || ping.state() == ServerData.State.INCOMPATIBLE)) {
            return fmt(ping.players.online()) + " online";
        }
        if (unreachable(s, ping)) {
            return "can't connect";
        }
        return fmt(s.players()) + " online";
    }

    static String latencyText(ServerData ping) {
        return switch (ping.state()) {
            case SUCCESSFUL, INCOMPATIBLE -> ping.ping + " ms";
            default -> "";
        };
    }

    static List<String> chipLabels(TrackedServer s) {
        List<String> tags = s.tags().isEmpty() ? Categories.keywordTags(s) : s.tags();
        if (!s.cracked()) {
            return tags;
        }
        List<String> out = new ArrayList<>(tags.size() + 1);
        out.add("Cracked");
        out.addAll(tags);
        return out;
    }

    static Component liveMotd(ServerData ping) {
        if (ping.state() == ServerData.State.SUCCESSFUL || ping.state() == ServerData.State.INCOMPATIBLE || ping.state() == ServerData.State.UNREACHABLE) {
            return ping.motd != null && !ping.motd.getString().isBlank() ? ping.motd : null;
        }
        return null;
    }

    Component truncateBold(String s, int maxWidth) {
        Component full = Component.literal(s).withStyle(ChatFormatting.BOLD);
        if (font.width(full) <= maxWidth) {
            return full;
        }
        String cut = s;
        while (!cut.isEmpty() && font.width(Component.literal(cut + "...").withStyle(ChatFormatting.BOLD)) > maxWidth) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return Component.literal(cut + "...").withStyle(ChatFormatting.BOLD);
    }

    String truncate(String s, int maxWidth) {
        if (s == null || maxWidth <= 0) {
            return "";
        }
        if (font.width(s) <= maxWidth) {
            return s;
        }
        int budget = Math.max(0, maxWidth - font.width("..."));
        return font.plainSubstrByWidth(s, budget) + "...";
    }

    static String fmt(int n) {
        return String.format(Locale.US, "%,d", n);
    }

    static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
