package cc.serverlist.featured.lobby;

import cc.serverlist.featured.FeaturedClient;
import cc.serverlist.featured.api.ServerListApi;
import cc.serverlist.featured.telemetry.Telemetry;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The lobby's shared part: who else is in the lobby and what they say, over one WebSocket to
 * serverlist.cc. Everything else about the lobby is local; see {@link Lobby}.
 *
 * <pre>
 * wss://api.serverlist.cc/v1/lobby/ws      Authorization: Bearer &lt;play-stats identity token&gt;
 *
 * server -> client   welcome { you: {u,n}, players: [Person], recent: [Line] }
 *                    join { p: Person }   leave { u }   chat Line   notice { m }   ping
 * client -> server   chat { m }   report { n, why }   pong
 *
 * Person = { u: uuid, n: name, s?: { v, sig } }   (s: Mojang's signed textures property)
 * Line   = { u, n, m, at: epoch ms }
 * </pre>
 *
 * The other end is {@code data/lobby-relay.mjs} in serverlist-stats; the two are each other's
 * contract. It drops a client that has been silent for 70 s, so pings are answered.
 *
 * <p>While started it stays connected, reconnecting with back-off; callbacks arrive on the
 * HTTP client's threads.
 */
public final class LobbyRelay {
    /** Someone in the lobby. {@code skin} and {@code signature} are null when Mojang had none for us. */
    public record Person(UUID id, String name, String skin, String signature) {
    }

    /** One chat line, as the relay passed it on. */
    public record Line(UUID id, String name, String text, long at) {
    }

    /** What the lobby hears. Called off the client thread. */
    public interface Listener {
        /** Connected (again): the whole roster, including this player, and the last few lines. */
        void welcome(UUID you, List<Person> players, List<Line> recent);

        void joined(Person person);

        void left(UUID id);

        void chat(Line line);

        /** For this player only: why a line wasn't sent, a report's receipt, and the like. */
        void notice(String text);

        /** The connection dropped; it is being retried. {@code why} is for the player. */
        void lost(String why);
    }

    private static final URI URL = URI.create(ServerListApi.BASE.replaceFirst("^http", "ws") + "/v1/lobby/ws");
    private static final long MIN_RETRY_MS = 2_000;
    private static final long MAX_RETRY_MS = 30_000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Discovery-LobbyRelay");
        t.setDaemon(true);
        return t;
    });

    private final Object lock = new Object();
    private Listener listener;
    private WebSocket socket;
    /** Bumped on every start and stop, so a late callback from an old connection is ignored. */
    private int generation;
    private long retryMs = MIN_RETRY_MS;
    private boolean welcomed;

    /** Connects, and keeps connecting, until {@link #stop}. Calling it again while started does nothing. */
    public void start(Listener listener) {
        synchronized (lock) {
            if (this.listener != null) {
                return;
            }
            this.listener = listener;
            generation++;
            retryMs = MIN_RETRY_MS;
            int gen = generation;
            timer.execute(() -> connect(gen));
        }
    }

    public void stop() {
        WebSocket was;
        synchronized (lock) {
            listener = null;
            generation++;
            was = socket;
            socket = null;
            welcomed = false;
        }
        if (was != null) {
            was.sendClose(WebSocket.NORMAL_CLOSURE, "left").exceptionally(e -> null);
        }
    }

    /** Whether lines can be sent right now. */
    public boolean connected() {
        synchronized (lock) {
            return socket != null && welcomed;
        }
    }

    public boolean chat(String text) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "chat");
        o.addProperty("m", text);
        return send(o);
    }

    public boolean report(String name, String why) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "report");
        o.addProperty("n", name);
        o.addProperty("why", why);
        return send(o);
    }

    private boolean send(JsonObject o) {
        WebSocket ws;
        synchronized (lock) {
            ws = welcomed ? socket : null;
        }
        if (ws == null) {
            return false;
        }
        // One frame at a time: the JDK refuses a send while the previous one is still going.
        try {
            synchronized (ws) {
                ws.sendText(o.toString(), true).join();
            }
            return true;
        } catch (RuntimeException e) {
            return false; // closing under us; the reconnect is already on its way
        }
    }

    // ------------------------------------------------------------------

    private void connect(int gen) {
        if (!current(gen)) {
            return;
        }
        String token = FeaturedClient.devEnv("SERVERLIST_LOBBY_TOKEN"); // dev clients have no Mojang session
        if (token == null) {
            token = Telemetry.identityToken(); // blocks: proves identity with Mojang if it has to
        }
        if (token == null) {
            failed(gen, "Lobby chat needs you signed in with a Minecraft account.", MAX_RETRY_MS);
            return;
        }
        http.newWebSocketBuilder()
                .header("Authorization", "Bearer " + token)
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(URL, new Handler(gen))
                .whenComplete((ws, error) -> {
                    if (error == null) {
                        synchronized (lock) {
                            if (gen == generation) {
                                socket = ws;
                                return;
                            }
                        }
                        ws.sendClose(WebSocket.NORMAL_CLOSURE, "left").exceptionally(e -> null);
                        return;
                    }
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    int status = cause instanceof WebSocketHandshakeException h ? h.getResponse().statusCode() : 0;
                    if (status == 401) {
                        Telemetry.dropToken(); // proven again on the next try
                    }
                    FeaturedClient.LOGGER.debug("Lobby relay: {}", status != 0 ? "HTTP " + status : cause.toString());
                    failed(gen, switch (status) {
                        case 403 -> "You can't use lobby chat.";
                        case 503 -> "Lobby chat is full right now.";
                        default -> "Can't reach lobby chat. Retrying…";
                    }, status == 403 ? 10 * 60_000 : 0);
                });
    }

    private boolean current(int gen) {
        synchronized (lock) {
            return gen == generation && listener != null;
        }
    }

    /** Reports the drop once and schedules the next try. */
    private void failed(int gen, String why, long waitMs) {
        Listener l;
        long wait;
        synchronized (lock) {
            if (gen != generation || listener == null) {
                return;
            }
            boolean wasUp = welcomed || socket != null;
            socket = null;
            welcomed = false;
            l = wasUp || retryMs == MIN_RETRY_MS ? listener : null; // say it once per outage, not every retry
            wait = Math.max(waitMs, retryMs);
            retryMs = Math.min(retryMs * 2, MAX_RETRY_MS);
            generation++;
            int next = generation;
            timer.schedule(() -> connect(next), wait, TimeUnit.MILLISECONDS);
        }
        if (l != null) {
            l.lost(why);
        }
    }

    private final class Handler implements WebSocket.Listener {
        private final int gen;
        private final StringBuilder partial = new StringBuilder();

        Handler(int gen) {
            this.gen = gen;
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                String text = partial.toString();
                partial.setLength(0);
                try {
                    handle(ws, JsonParser.parseString(text).getAsJsonObject());
                } catch (Exception e) {
                    FeaturedClient.LOGGER.debug("Lobby relay: bad message", e);
                }
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            failed(gen, code == 4003 ? "You were removed from lobby chat." : "Lost lobby chat. Reconnecting…",
                    code == 4003 ? 10 * 60_000 : 0);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            FeaturedClient.LOGGER.debug("Lobby relay error: {}", error.toString());
            failed(gen, "Lost lobby chat. Reconnecting…", 0);
        }

        private void handle(WebSocket ws, JsonObject o) {
            Listener l;
            synchronized (lock) {
                if (gen != generation) {
                    return;
                }
                l = listener;
            }
            if (l == null) {
                return;
            }
            switch (str(o, "t")) {
                case "ping" -> CompletableFuture.runAsync(() -> {
                    try {
                        synchronized (ws) {
                            ws.sendText("{\"t\":\"pong\"}", true).join();
                        }
                    } catch (RuntimeException ignored) {
                        // Closing; onClose handles it.
                    }
                });
                case "welcome" -> {
                    synchronized (lock) {
                        welcomed = true;
                        retryMs = MIN_RETRY_MS;
                    }
                    List<Person> players = new ArrayList<>();
                    for (JsonElement e : array(o, "players")) {
                        players.add(person(e.getAsJsonObject()));
                    }
                    List<Line> recent = new ArrayList<>();
                    for (JsonElement e : array(o, "recent")) {
                        recent.add(line(e.getAsJsonObject()));
                    }
                    l.welcome(UUID.fromString(str(o.getAsJsonObject("you"), "u")), players, recent);
                }
                case "join" -> l.joined(person(o.getAsJsonObject("p")));
                case "leave" -> l.left(UUID.fromString(str(o, "u")));
                case "chat" -> l.chat(line(o));
                case "notice" -> l.notice(str(o, "m"));
                default -> {
                    // Something newer than this build: ignore it.
                }
            }
        }
    }

    private static Person person(JsonObject o) {
        JsonObject s = o.has("s") && o.get("s").isJsonObject() ? o.getAsJsonObject("s") : null;
        return new Person(UUID.fromString(str(o, "u")), str(o, "n"),
                s == null ? null : str(s, "v"), s == null ? null : str(s, "sig"));
    }

    private static Line line(JsonObject o) {
        return new Line(UUID.fromString(str(o, "u")), str(o, "n"), str(o, "m"), o.has("at") ? o.get("at").getAsLong() : System.currentTimeMillis());
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    private static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }
}
