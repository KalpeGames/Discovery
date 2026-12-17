package cc.serverlist.featured.api;

import cc.serverlist.featured.FeaturedClient;
import cc.serverlist.featured.telemetry.Telemetry;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Hearts and comments, against the API's routes/social.mjs, whose header is the contract.
 *
 * <p>Reads carry the player's play-stats token when there is one, so the answer says what this
 * player may do: whether they have hearted the server and how long they have played on it. Only
 * players with enough playtime there (the API decides how much) may heart or comment. Every call
 * runs off the client thread and never throws; a failure comes back as an {@link Result} with an
 * error code.
 */
public final class SocialApi {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "serverlist-social");
        t.setDaemon(true);
        return t;
    });

    private SocialApi() {
    }

    /** What this player may do on a server, from a signed-in read. */
    public static final class Me {
        public final String uuid;
        public boolean hearted;
        public final int played;
        public final int need;
        public final boolean banned;

        Me(String uuid, boolean hearted, int played, int need, boolean banned) {
            this.uuid = uuid;
            this.hearted = hearted;
            this.played = played;
            this.need = need;
            this.banned = banned;
        }

        public boolean eligible() {
            return !banned && played >= need;
        }
    }

    /** One comment. {@code played} is the author's seconds on the server when they wrote it. */
    public record Comment(String id, String uuid, String name, String text, Instant at, int played) {
    }

    /** A server's hearts and comments as loaded so far; changed in place as the player acts. */
    public static final class Page {
        public int hearts;
        public int count;
        public final List<Comment> comments = new ArrayList<>();
        public boolean more;
        /** Null when the read was not signed in: no Mojang session, or the API was unreachable for it. */
        public Me me;
        public boolean loadingMore;
    }

    /** A write's outcome: ok, or an error code from the API (play, banned, filtered, link, length, slow, ...). */
    public record Result(boolean ok, String error, JsonObject body) {
    }

    /** The first page, signed in when the player can be. */
    public static CompletableFuture<Page> load(String slug) {
        return CompletableFuture.supplyAsync(() -> {
            String token = Telemetry.identityToken();
            String url = ServerListApi.BASE + "/v1/servers/" + enc(slug) + "/social" + (token != null ? "?me=1" : "");
            try {
                ServerListApi.Response r = ServerListApi.send("GET", url, null, false, token, TIMEOUT);
                if (r.status() == 401 && token != null) {
                    Telemetry.dropToken();
                }
                if (r.status() != 200) {
                    return null;
                }
                Page page = new Page();
                JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
                fill(page, o);
                if (o.has("me") && o.get("me").isJsonObject()) {
                    JsonObject m = o.getAsJsonObject("me");
                    page.me = new Me(str(m, "uuid"), bool(m, "hearted"), num(m, "played"), num(m, "need"), bool(m, "banned"));
                }
                Social.put(slug, page.hearts, page.count);
                return page;
            } catch (Exception e) {
                FeaturedClient.LOGGER.debug("Social read failed for {}: {}", slug, e.toString());
                return null;
            }
        }, POOL);
    }

    /** The next page of comments, appended to {@code page}. */
    public static CompletableFuture<Void> more(String slug, Page page) {
        if (page.comments.isEmpty() || page.loadingMore) {
            return CompletableFuture.completedFuture(null);
        }
        page.loadingMore = true;
        String before = page.comments.get(page.comments.size() - 1).id();
        return CompletableFuture.runAsync(() -> {
            try {
                ServerListApi.Response r = ServerListApi.send("GET",
                        ServerListApi.BASE + "/v1/servers/" + enc(slug) + "/social?before=" + enc(before), null, false, null, TIMEOUT);
                if (r.status() == 200) {
                    JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
                    Page next = new Page();
                    fill(next, o);
                    synchronized (page) {
                        page.comments.addAll(next.comments);
                        page.more = next.more;
                    }
                }
            } catch (Exception e) {
                FeaturedClient.LOGGER.debug("Social page failed for {}: {}", slug, e.toString());
            } finally {
                page.loadingMore = false;
            }
        }, POOL);
    }

    public static CompletableFuture<Result> heart(String slug, boolean on) {
        JsonObject body = new JsonObject();
        body.addProperty("slug", slug);
        body.addProperty("on", on);
        return write("/v1/social/heart", body);
    }

    public static CompletableFuture<Result> comment(String slug, String text) {
        JsonObject body = new JsonObject();
        body.addProperty("slug", slug);
        body.addProperty("text", text);
        return write("/v1/social/comments", body);
    }

    public static CompletableFuture<Result> delete(String id) {
        return write("/v1/social/comments/" + enc(id) + "/delete", new JsonObject());
    }

    public static CompletableFuture<Result> report(String id) {
        return write("/v1/social/comments/" + enc(id) + "/report", new JsonObject());
    }

    /** A comment as the API shapes it, for one just posted. */
    public static Comment comment(JsonObject c) {
        return new Comment(str(c, "id"), str(c, "uuid"), str(c, "name"), str(c, "text"), instant(c, "at"), num(c, "played"));
    }

    private static CompletableFuture<Result> write(String path, JsonObject body) {
        return CompletableFuture.supplyAsync(() -> {
            String token = Telemetry.identityToken();
            if (token == null) {
                return new Result(false, "signin", null);
            }
            try {
                ServerListApi.Response r = ServerListApi.post(ServerListApi.BASE + path,
                        body.toString().getBytes(StandardCharsets.UTF_8), false, token, TIMEOUT);
                if (r.status() == 401) {
                    Telemetry.dropToken();
                    return new Result(false, "signin", null);
                }
                JsonObject o = r.body() == null || r.body().isBlank() ? new JsonObject()
                        : JsonParser.parseString(r.body()).getAsJsonObject();
                if (r.status() / 100 == 2) {
                    return new Result(true, null, o);
                }
                return new Result(false, o.has("error") ? o.get("error").getAsString() : "http" + r.status(), o);
            } catch (Exception e) {
                FeaturedClient.LOGGER.debug("Social write {} failed: {}", path, e.toString());
                return new Result(false, "offline", null);
            }
        }, POOL);
    }

    private static void fill(Page page, JsonObject o) {
        page.hearts = num(o, "hearts");
        page.count = num(o, "count");
        page.more = bool(o, "more");
        JsonElement list = o.get("comments");
        if (list != null && list.isJsonArray()) {
            for (JsonElement e : (JsonArray) list) {
                if (e.isJsonObject()) {
                    page.comments.add(comment(e.getAsJsonObject()));
                }
            }
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : 0;
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static Instant instant(JsonObject o, String k) {
        try {
            return Instant.parse(str(o, k));
        } catch (Exception e) {
            return Instant.now();
        }
    }
}
