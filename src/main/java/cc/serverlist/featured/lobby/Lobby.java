package cc.serverlist.featured.lobby;

import cc.serverlist.featured.FeaturedClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * The lobby: a small world the player can walk around in, served by a Minestom server that runs
 * inside their own game on loopback. Nothing is hosted anywhere, so it costs nothing to run.
 *
 * <p>Only the builds that bundle a matching Minestom have one. The implementation is looked up
 * by name so the shared source compiles without it; where it is missing {@link #available} is
 * false and the page shows no Lobby button.
 */
public final class Lobby {
    private static final LobbyHost HOST = find();

    private Lobby() {
    }

    private static LobbyHost find() {
        try {
            return (LobbyHost) Class.forName("cc.serverlist.featured.lobby.LobbyServer")
                    .getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException e) {
            return null; // this Minecraft version has no lobby
        } catch (Throwable t) {
            FeaturedClient.LOGGER.warn("Lobby unavailable", t);
            return null;
        }
    }

    public static boolean available() {
        return HOST != null;
    }

    public static void tick(Minecraft minecraft) {
        if (HOST != null) {
            HOST.tick(minecraft);
        }
    }

    public static void join(Minecraft minecraft, Screen parent) {
        if (HOST != null) {
            HOST.join(minecraft, parent);
        }
    }

    public static boolean inLobby(Minecraft minecraft) {
        return HOST != null && HOST.inLobby(minecraft);
    }
}
