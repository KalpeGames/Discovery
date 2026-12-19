package cc.serverlist.featured.api;

import cc.serverlist.featured.FeaturedClient;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Hosting networks whose servers the page can list on their own: while the player is
 * connected to one of a network's addresses, the page opens with a strip of the network's
 * other servers and a link to its full list. Each network publishes its own listing feed;
 * the page reads it directly, so these servers need not be in the tracker at all.
 *
 * <p>Which networks these are comes from the API ({@code /v1/featured/partners}), so one is
 * added, paused or dropped without a release; see {@link #refresh}. SwiftServers is the first,
 * and the one built in for a game that has never reached the API. Its Discover API is public,
 * keyless, rate limited to 60 a minute, and its servers all live under
 * {@code swiftservers.org}, with the lobby at {@code play.swiftservers.org}.
 */
public final class HostNetworks {
    private HostNetworks() {
    }

    /**
     * One network: the domain its servers share, and where its feed and full list are.
     * {@code channel} is whether the mod announces {@code serverlist:open} to it (see
     * PartnerChannel); the API can turn that off for a network on its own.
     */
    public record Network(String id, String name, String domain, String feedUrl, String fullListUrl, String directoryUrl,
                          boolean channel) {
        /** True for the domain itself and anything under it. */
        boolean owns(String host) {
            return host.equals(domain) || host.endsWith("." + domain);
        }
    }

    public static final Network SWIFT = new Network("swift", "SwiftServers", "swiftservers.org",
            "https://auth.swiftservers.org/api/swift/v1/discover/servers?sort=players&per_page=100",
            "https://swiftservers.org/discover",
            "https://panel.swiftservers.org/api/swift/v1/servers/online", true);

    /** The feed layouts this build can read; a network in any other is left alone. */
    private static final java.util.Set<String> FORMATS = java.util.Set.of("swift");

    /** The list is asked for again this often while the game runs. */
    private static final long PARTNERS_TTL_MS = 10 * 60_000;
    private static final java.nio.file.Path PARTNERS_FILE = net.fabricmc.loader.api.FabricLoader.getInstance()
            .getGameDir().resolve("serverlist-cache").resolve("partners.json");

    /** The networks in force: the API's last answer (kept on disk between runs), else the built-in one. */
    private static volatile List<Network> all = loadSaved();
    private static volatile long partnersAt;
    private static final java.util.concurrent.atomic.AtomicBoolean PARTNERS_BUSY = new java.util.concurrent.atomic.AtomicBoolean();

    private static List<Network> loadSaved() {
        try {
            if (java.nio.file.Files.isRegularFile(PARTNERS_FILE)) {
                return parsePartners(java.nio.file.Files.readString(PARTNERS_FILE, StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            FeaturedClient.LOGGER.debug("Saved partner list not read: {}", e.toString());
        }
        return List.of(SWIFT);
    }

    /**
     * Asks the API which networks are partners, at most every ten minutes, off-thread. The
     * answer replaces the list whole, so a network the API no longer names stops being one;
     * a failed request leaves the list as it was.
     */
    public static void refresh() {
        long now = System.currentTimeMillis();
        if (now - partnersAt < PARTNERS_TTL_MS || !PARTNERS_BUSY.compareAndSet(false, true)) {
            return;
        }
        partnersAt = now;
        CompletableFuture.runAsync(() -> {
            try {
                String body = getJson(ServerListApi.BASE + "/v1/featured/partners", null);
                all = parsePartners(body);
                java.nio.file.Files.createDirectories(PARTNERS_FILE.getParent());
                java.nio.file.Files.writeString(PARTNERS_FILE, body, StandardCharsets.UTF_8);
            } catch (Exception e) {
                FeaturedClient.LOGGER.debug("Partner list not fetched: {}", e.toString());
            } finally {
                PARTNERS_BUSY.set(false);
            }
        });
    }

    /** {"partners": [{id, name, domain, format, feed, fullList, channel}]}; throws on anything else. */
    private static List<Network> parsePartners(String json) {
        List<Network> out = new ArrayList<>();
        for (JsonElement el : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("partners")) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject o = el.getAsJsonObject();
            String id = str(o, "id");
            String domain = str(o, "domain");
            String feed = str(o, "feed");
            String full = str(o, "fullList");
            if (id == null || !id.matches("[a-z0-9]{2,24}") || domain == null || !domain.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+")
                    || feed == null || !feed.startsWith("https://") || !FORMATS.contains(str(o, "format"))) {
                continue;
            }
            String name = str(o, "name");
            out.add(new Network(id, name == null || name.isBlank() ? id : name, domain, feed,
                    full != null && full.startsWith("https://") ? full : null,
                    // The testing-only directory (see localKey) is not the API's to hand out.
                    id.equals(SWIFT.id()) && domain.equals(SWIFT.domain()) ? SWIFT.directoryUrl() : null,
                    !o.has("channel") || bool(o, "channel")));
        }
        return List.copyOf(out);
    }

    /** The feed is re-read at most this often; the strip's counts are a minute stale at worst. */
    private static final long TTL_MS = 60_000;
    private static final long RETRY_MS = 30_000;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final Object LOCK = new Object();
    private static Network cachedFor;
    private static List<TrackedServer> cached;
    private static long cachedAt;
    private static long failedAt;
    private static CompletableFuture<List<TrackedServer>> inFlight;
    private static final java.util.Map<String, Info> INFO = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * What a network's listing says beyond the page record: its category id ({@code smp},
     * {@code pvp}...), the network's own picks, and a running or coming event ({@code null}
     * when there is none).
     */
    public record Info(String category, String categoryLabel, boolean trending, boolean gem, String event, int followers,
                       List<String> screenshots) {
    }

    /** The listing details for a server from a network's feed, or null for any other server. */
    public static Info info(TrackedServer s) {
        return INFO.get(s.slug());
    }

    /**
     * The player can leave a network's page for the whole list; that holds until they join
     * somewhere else. Remembered as the address they were on when they left it.
     */
    private static String dismissedOn;

    /** The network whose own page Discovery should show now: connected to it, not dismissed. */
    public static Network pageFor() {
        Network n = current();
        return n != null && !here().equals(dismissedOn) ? n : null;
    }

    /** Leaves the network's page for the whole list (false), or goes back to it (true). */
    public static void showPage(boolean show) {
        dismissedOn = show ? null : here();
    }

    /** The host the player is connected to, lower-cased, or "". */
    public static String here() {
        Minecraft mc = Minecraft.getInstance();
        ServerData sd = mc.getConnection() == null ? null : mc.getCurrentServer();
        return sd == null ? "" : hostOf(sd.ip);
    }

    /** How the network's lobby joins a server, from its last serverlist:open: "/join {id}". */
    private static final java.util.Map<String, String> JOIN_COMMANDS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void setJoinCommand(Network n, String template) {
        String t = template.trim();
        // A command line only: one line, no section signs, a sane length.
        if (t.isEmpty() || t.length() > 100 || t.contains("\n") || t.contains("\u00a7")) {
            return;
        }
        JOIN_COMMANDS.put(n.id(), t);
    }

    /**
     * The command that joins {@code s} through the lobby the player is on, or null to connect
     * the usual way: only for a server of the network the player is connected to, once its
     * lobby has said how.
     */
    public static String joinCommandFor(TrackedServer s) {
        Network n = current();
        if (n == null || !n.equals(forAddress(s.address()))) {
            return null;
        }
        String template = JOIN_COMMANDS.get(n.id());
        if (template == null) {
            return null;
        }
        String host = hostOf(s.address());
        String id = host.endsWith("." + n.domain()) ? host.substring(0, host.length() - n.domain().length() - 1) : host;
        String name = s.name().replaceAll("[^A-Za-z0-9_.-]", "");
        return template.replace("{id}", id).replace("{name}", name.isEmpty() ? id : name);
    }

    /** The network the player is connected to right now, or null (single player, other servers). */
    public static Network current() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.isLocalServer()) {
            return null;
        }
        ServerData sd = mc.getCurrentServer();
        return sd == null ? null : forAddress(sd.ip);
    }

    /** The network an address belongs to, or null. */
    public static Network forAddress(String address) {
        String host = hostOf(address);
        if (host.isEmpty()) {
            return null;
        }
        // Testing only (a development run): treat this host as the first network's, so the
        // partner channel can be tried against a local server.
        String test = FeaturedClient.devEnv("SERVERLIST_NETWORK_HOST");
        refresh();
        List<Network> list = all;
        if (test != null && test.equalsIgnoreCase(host) && !list.isEmpty()) {
            return list.get(0);
        }
        for (Network n : list) {
            if (n.owns(host)) {
                return n;
            }
        }
        return null;
    }

    /** A network's proxy answers about seven status pings a second from one address. */
    private static final long PING_SPACING_MS = 150;
    private static long nextPingAt;

    /**
     * Waits for the next turn to ping a network's server. Every server of a network is behind
     * one proxy, which takes a limited number of connections from an address at a time and
     * refuses the rest, so a page of cards pings them one after another, not all at once.
     */
    public static void awaitPingSlot() throws InterruptedException {
        long wait;
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            long slot = Math.max(now, nextPingAt);
            nextPingAt = slot + PING_SPACING_MS;
            wait = slot - now;
        }
        if (wait > 0) {
            Thread.sleep(wait);
        }
    }

    /** Lower-cased host, without the port or a trailing dot. */
    public static String hostOf(String address) {
        if (address == null) {
            return "";
        }
        String host = address.trim().toLowerCase(Locale.ROOT);
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(':') == colon) {
            host = host.substring(0, colon);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return host;
    }

    /**
     * The network's servers, busiest first, if a recent copy is in hand; otherwise null, and a
     * fetch is started whose result {@code onLoad} is told about (on the render thread).
     */
    public static List<TrackedServer> servers(Network n, Runnable onLoad) {
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            boolean fresh = n.equals(cachedFor) && cached != null && now - cachedAt < TTL_MS;
            if (fresh) {
                return cached;
            }
            List<TrackedServer> stale = n.equals(cachedFor) ? cached : null;
            if (inFlight == null && now - failedAt > RETRY_MS) {
                // The cache is filled inside the chain, so anyone waiting on inFlight hears
                // only after the copy is in hand.
                inFlight = CompletableFuture.supplyAsync(() -> fetch(n)).whenComplete((list, err) -> {
                    synchronized (LOCK) {
                        inFlight = null;
                        if (err != null) {
                            failedAt = System.currentTimeMillis();
                            Throwable cause = err.getCause() != null ? err.getCause() : err;
                            FeaturedClient.LOGGER.warn("{} listings not fetched: {}", n.name(), cause.toString());
                            return;
                        }
                        cachedFor = n;
                        cached = list;
                        cachedAt = System.currentTimeMillis();
                    }
                });
                if (inFlight.isDone()) {
                    inFlight = null; // finished before it was even stored: nothing in flight
                }
            }
            if (inFlight != null && onLoad != null) {
                // Whoever asks while a fetch is on its way (the join's early fetch, then the
                // page) is told when it lands, failed or not.
                inFlight.whenComplete((list, err) -> Minecraft.getInstance().execute(onLoad));
            }
            return stale;
        }
    }

    /**
     * TESTING ONLY. The network's directory of every online server needs an account key, which
     * must never ship in the jar: for now it is read from config/serverlist-hosts.json
     * ({"swift": "<key>"}) when that file exists. The release reads the directory through the
     * serverlist.cc API instead, which keeps the key on the server.
     */
    private static String localKey(Network n) {
        try {
            java.nio.file.Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("serverlist-hosts.json");
            if (!java.nio.file.Files.isRegularFile(file)) {
                return null;
            }
            JsonObject o = JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            return str(o, n.id());
        } catch (Exception e) {
            return null;
        }
    }

    private static String getJson(String url, String bearer) throws Exception {
        for (int attempt = 0; ; attempt++) {
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "serverlist-discovery")
                    .header("Accept", "application/json")
                    .GET();
            if (bearer != null) {
                req.header("Authorization", "Bearer " + bearer);
            }
            HttpResponse<String> res = HTTP.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // The directory answers 503 "warming up" for a few seconds after a quiet spell.
            if (res.statusCode() == 503 && attempt < 3) {
                Thread.sleep(3000);
                continue;
            }
            if (res.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + res.statusCode() + " from " + url);
            }
            return res.body();
        }
    }

    /** True when the last fetch for {@code n} failed and nothing is in hand: the page gives up waiting. */
    public static boolean failed(Network n) {
        synchronized (LOCK) {
            boolean have = n.equals(cachedFor) && cached != null;
            return !have && inFlight == null && System.currentTimeMillis() - failedAt < RETRY_MS;
        }
    }

    private static List<TrackedServer> fetch(Network n) {
        try {
            List<TrackedServer> listed = fetchListings(n);
            String key = localKey(n);
            if (key == null || n.directoryUrl() == null) {
                return listed;
            }
            try {
                return merge(n, listed, JsonParser.parseString(getJson(n.directoryUrl(), key)).getAsJsonObject());
            } catch (Exception e) {
                FeaturedClient.LOGGER.warn("{} directory not fetched: {}", n.name(), e.toString());
                return listed;
            }
        } catch (RuntimeException e) {
            throw e;
        }
    }

    /**
     * The listings with every joinable online server from the directory added: the directory's
     * live count wins for a listed server, and an unlisted one gets a plain record (no art, its
     * MOTD as text). Whitelisted servers are left out, since nobody from the page can get in.
     */
    private static List<TrackedServer> merge(Network n, List<TrackedServer> listed, JsonObject dir) {
        java.util.Map<String, TrackedServer> byHost = new java.util.LinkedHashMap<>();
        for (TrackedServer s : listed) {
            byHost.put(s.host(), s);
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (JsonElement el : dir.getAsJsonArray("servers")) {
            JsonObject o = el.getAsJsonObject();
            String address = str(o, "join_address");
            if (address == null || bool(o, "whitelist_enabled") || !n.equals(forAddress(address))) {
                continue;
            }
            String host = hostOf(address);
            seen.add(host);
            JsonObject p = o.has("players") && o.get("players").isJsonObject() ? o.getAsJsonObject("players") : new JsonObject();
            int players = p.has("current") && !p.get("current").isJsonNull() ? p.get("current").getAsInt() : 0;
            int max = p.has("max") && !p.get("max").isJsonNull() ? p.get("max").getAsInt() : 0;
            TrackedServer known = byHost.get(host);
            if (known != null) {
                byHost.put(host, new TrackedServer(known.slug(), known.name(), known.host(), known.port(), known.address(),
                        true, players, max, known.version(), known.motd(), known.icon(), known.peakPlayers(), -1, -1, 0,
                        known.tags(), known.color(), known.bannerCard(), known.bannerWide(), known.bannerHero(), known.website(),
                        null, null, known.description(), false, List.of()));
                continue;
            }
            String slug = n.id() + ":" + host.substring(0, host.length() - n.domain().length()).replaceAll("\\.$", "");
            String name = str(o, "name");
            String motd = str(o, "motd");
            motd = motd == null ? "" : motd.replaceAll("<[^>]{1,40}>", "").replaceAll("\\s+", " ").trim();
            String[] cat = guessCategory((name != null ? name : host) + " " + motd);
            INFO.put(slug, new Info(cat[0], cat[1], false, false, null, 0, List.of()));
            byHost.put(host, new TrackedServer(slug, name != null ? name : host, host, 25565, address,
                    true, players, max, null, motd, null, 0, -1, -1, 0, List.of(cat[1]), 0,
                    null, null, null, null, null, null, null, false, List.of()));
        }
        List<TrackedServer> out = new ArrayList<>(byHost.values());
        out.sort((a, b) -> a.players() != b.players() ? Integer.compare(b.players(), a.players())
                : a.online() != b.online() ? (a.online() ? -1 : 1) : a.name().compareToIgnoreCase(b.name()));
        return List.copyOf(out);
    }

    /**
     * A category for a server the network never filed, from its name and MOTD, in the
     * network's own six (as its lobby suggests one when the owner hasn't picked).
     */
    static String[] guessCategory(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        if (t.matches(".*(modded|modpack|fabric|forge|create mod|cobblemon|pixelmon).*")) {
            return new String[]{"modded", "Modded"};
        }
        if (t.matches(".*(bedwars|skywars|minigame|mini-game|parkour|hide and seek|manhunt|\\bhunt\\b|party|games).*")) {
            return new String[]{"minigames", "Minigames"};
        }
        if (t.matches(".*(pvp|kit|practice|duel|mace|spear|combat|factions|arena|ffa|lifesteal).*")) {
            return new String[]{"pvp", "PvP"};
        }
        if (t.matches(".*(creative|plots?\\b|build).*")) {
            return new String[]{"creative", "Creative"};
        }
        if (t.matches(".*(smp|survival|season|vanilla|semi-vanilla|towny|earth).*")) {
            return new String[]{"smp", "SMP"};
        }
        return new String[]{"other", "Other"};
    }

    private static List<TrackedServer> fetchListings(Network n) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(n.feedUrl()))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "serverlist-discovery")
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + res.statusCode());
            }
            JsonObject root = JsonParser.parseString(res.body()).getAsJsonObject();
            List<TrackedServer> out = new ArrayList<>();
            for (JsonElement el : root.getAsJsonArray("data")) {
                TrackedServer s = swiftServer(n, el.getAsJsonObject());
                if (s != null) {
                    out.add(s);
                }
            }
            // Busiest first, running before offline at equal counts; the feed's own order is an
            // hourly rotation.
            out.sort((a, b) -> a.players() != b.players() ? Integer.compare(b.players(), a.players())
                    : a.online() != b.online() ? (a.online() ? -1 : 1) : a.name().compareToIgnoreCase(b.name()));
            return List.copyOf(out);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException(e.toString(), e);
        }
    }

    /** One SwiftServers listing as a page record; null for one with no usable address. */
    private static TrackedServer swiftServer(Network n, JsonObject o) {
        String slug = str(o, "slug");
        String address = str(o, "address");
        if (slug == null || address == null || !n.equals(forAddress(address))) {
            return null;
        }
        String name = str(o, "name");
        String status = str(o, "status");
        int players = o.has("players") && !o.get("players").isJsonNull() ? o.get("players").getAsInt() : 0;
        String thumb = str(o, "thumbnail_url");
        String category = str(o, "category_label");
        String description = str(o, "description");
        String url = str(o, "url");
        String event = null;
        JsonElement ev = o.get("event");
        if (ev != null && ev.isJsonObject()) {
            event = str(ev.getAsJsonObject(), "activity");
        }
        List<String> shots = new ArrayList<>();
        JsonElement sh = o.get("screenshots");
        if (sh != null && sh.isJsonArray()) {
            for (JsonElement e : sh.getAsJsonArray()) {
                if (e.isJsonPrimitive() && e.getAsString().startsWith("https://") && shots.size() < 6) {
                    shots.add(e.getAsString());
                }
            }
        }
        INFO.put(n.id() + ":" + slug, new Info(str(o, "category"), category,
                bool(o, "trending"), bool(o, "hidden_gem"), event,
                o.has("followers") && !o.get("followers").isJsonNull() ? o.get("followers").getAsInt() : 0,
                List.copyOf(shots)));
        return new TrackedServer(n.id() + ":" + slug, name != null ? name : slug, hostOf(address), 25565, address,
                "running".equals(status), Math.max(0, players), 0, null, "", null, 0, -1, -1, 0,
                category != null ? List.of(category) : List.of(), 0,
                thumb, null, null, url, null, null, description, false, List.of());
    }

    private static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && !e.isJsonNull() && e.getAsBoolean();
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }
}
