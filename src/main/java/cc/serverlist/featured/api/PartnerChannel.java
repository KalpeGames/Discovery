package cc.serverlist.featured.api;

import cc.serverlist.featured.FeaturedClient;
import cc.serverlist.featured.compat.Compat;
import cc.serverlist.featured.telemetry.Telemetry;
import cc.serverlist.featured.ui.FeaturedScreen;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;

/**
 * The channel a partner network's lobby uses to open Discovery in place of its own menu.
 *
 * <p>On joining one of a partner network's addresses (see {@link HostNetworks}), the mod
 * registers {@code serverlist:open} the standard way, with a {@code minecraft:register}
 * message, so the server can see the mod is there (on Paper,
 * {@code player.getListeningPluginChannels().contains("serverlist:open")}). When the player
 * uses the lobby's menu item, the server sends a plugin message on {@code serverlist:open}
 * with a small UTF-8 JSON body instead of opening its own menu:
 *
 * <pre>
 * {"page": "network"}                          the network's page (also the default)
 * {"page": "server", "id": "snow"}             one server's card, by its address name
 * {"page": "search", "query": "lifesteal"}     the network's page, searching
 * "join": "/join {id}"                         optional, on any of them: how a Join from
 *                                              the page goes through the lobby instead of
 *                                              reconnecting. {id} is the address name
 *                                              (snow for snow.swiftservers.org), {name}
 *                                              the server's name.
 * </pre>
 *
 * <p>One channel for every partner: which network's page opens follows from the address the
 * player is connected to, and the body says what to open on it. A message from any other
 * server is ignored, as is one while another screen is open, more than one a second, or any
 * at all with the setting off.
 *
 * <p>There is no Fabric API here, and vanilla reads an unknown channel's body into nothing
 * ({@link DiscardedPayload}); {@code DiscardedPayloadMixin} hands these two channels to
 * {@link #codec} instead, which keeps the body.
 */
public final class PartnerChannel {
    private PartnerChannel() {
    }

    public static final Identifier OPEN = Identifier.parse("serverlist:open");
    private static final Identifier REGISTER = Identifier.parse("minecraft:register");
    /** The body is a few hundred bytes; anything far bigger isn't ours to read. */
    private static final int MAX_BODY = 64 * 1024;

    private static long lastOpenAt;

    /** Whether {@code id} is one of the channels this class reads or writes. */
    public static boolean handles(Identifier id) {
        return OPEN.equals(id) || REGISTER.equals(id);
    }

    /**
     * For {@code minecraft:register}: writes our channel when the mod sends it, and skips a
     * server's own list, as vanilla does. For {@code serverlist:open}: reads the body and acts on
     * it on the render thread.
     */
    public static <B extends FriendlyByteBuf> StreamCodec<B, DiscardedPayload> codec(Identifier id, int max) {
        return StreamCodec.of((buf, payload) -> {
            if (REGISTER.equals(payload.id())) {
                buf.writeBytes(OPEN.toString().getBytes(StandardCharsets.UTF_8));
            }
        }, buf -> {
            int n = buf.readableBytes();
            if (n > Math.min(max, MAX_BODY) && OPEN.equals(id)) {
                throw new IllegalArgumentException("serverlist:open body of " + n + " bytes");
            }
            byte[] body = new byte[n];
            buf.readBytes(body);
            if (OPEN.equals(id)) {
                String text = new String(body, StandardCharsets.UTF_8);
                Minecraft.getInstance().execute(() -> open(text));
            }
            return new DiscardedPayload(id);
        });
    }

    /** ClientPacketListener.handleLogin, after it ran: on a partner network, say we listen. */
    public static void joined() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener conn = mc.getConnection();
        HostNetworks.Network network = HostNetworks.current();
        if (conn == null || network == null) {
            return;
        }
        // Fetch the network's servers now, so its page is ready by the time it is opened.
        HostNetworks.servers(network, null);
        if (!network.channel()) {
            return; // the API has the channel off for this network: its page only
        }
        ServerboundCustomPayloadPacket hello = registerPacket(conn);
        if (hello != null) {
            conn.send(hello);
        }
    }

    /**
     * The {@code minecraft:register} message naming our channel, or null when it can't be built.
     *
     * <p>It is read out of its own bytes by the game's codec, not constructed here, because
     * whose payload class {@code minecraft:register} is depends on what is installed. Alone,
     * the channel is unknown to the game and ours to write (see {@link #codec}). With Fabric
     * API it is Fabric's own registered type, and a DiscardedPayload sent on it fails to encode
     * (a ClassCastException in Fabric's codec), which disconnects the player. Decoding gives
     * whichever class the codec in charge writes, so the packet always encodes.
     *
     * <p>Both buffers are the kind the play connection itself uses, since a mod that swaps the
     * codec may choose by that. And the packet is written once here before it is sent: one that
     * fails to encode on the connection ends the session, so one that fails here is not sent.
     */
    private static ServerboundCustomPayloadPacket registerPacket(ClientPacketListener conn) {
        FriendlyByteBuf buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), conn.registryAccess());
        FriendlyByteBuf trial = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), conn.registryAccess());
        try {
            buf.writeUtf(REGISTER.toString());
            buf.writeBytes(OPEN.toString().getBytes(StandardCharsets.UTF_8));
            ServerboundCustomPayloadPacket packet = ServerboundCustomPayloadPacket.STREAM_CODEC.decode(buf);
            ServerboundCustomPayloadPacket.STREAM_CODEC.encode(trial, packet);
            if (!trial.toString(StandardCharsets.UTF_8).contains(OPEN.toString())) {
                FeaturedClient.LOGGER.warn("Partner channel not announced: the register message came out without it");
                return null;
            }
            return packet;
        } catch (RuntimeException e) {
            FeaturedClient.LOGGER.warn("Partner channel not announced: {}", e.toString());
            return null;
        } finally {
            buf.release();
            trial.release();
        }
    }

    private static void open(String body) {
        Minecraft mc = Minecraft.getInstance();
        HostNetworks.Network network = HostNetworks.current();
        if (network == null) {
            FeaturedClient.LOGGER.debug("serverlist:open from a server that isn't a partner, ignored");
            return;
        }
        if (!Telemetry.config().partnerOpen || !network.channel()) {
            return;
        }
        if (Compat.screen(mc) != null || mc.player == null) {
            return; // only straight from the game, as the lobby's item is used
        }
        long now = System.currentTimeMillis();
        if (now - lastOpenAt < 1000) {
            return;
        }
        lastOpenAt = now;
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(body.isBlank() ? "{}" : body);
            o = e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            FeaturedClient.LOGGER.warn("serverlist:open with a body that isn't JSON: {}", e.toString());
            o = new JsonObject();
        }
        String page = str(o, "page");
        String join = str(o, "join");
        if (join != null) {
            HostNetworks.setJoinCommand(network, join);
        }
        HostNetworks.showPage(true);
        FeaturedScreen screen = new FeaturedScreen(null);
        if ("server".equals(page) && str(o, "id") != null) {
            screen.openingServer(network.id() + ":" + str(o, "id").toLowerCase(java.util.Locale.ROOT));
        } else if ("search".equals(page) && str(o, "query") != null) {
            screen.searching(str(o, "query"));
        }
        Telemetry.event("partner_open", "network", network.id(), "page", page == null ? "network" : page);
        Compat.setScreen(mc, screen);
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? null : e.getAsString();
    }
}
