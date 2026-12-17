package cc.serverlist.featured.lobby;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * What the page needs from the lobby. The one implementation runs a Minestom server inside the
 * client and lives with the version-specific source (src/mc&lt;version&gt;/.../lobby), because a
 * Minestom build speaks a single protocol version; see {@link Lobby}.
 */
public interface LobbyHost {
    /** Once a client tick: starts the server while it is wanted and stops it when it is not. */
    void tick(Minecraft minecraft);

    /** Connects the player to the lobby, starting it first if it is not up yet. */
    void join(Minecraft minecraft, Screen parent);

    /** Whether the player is in the lobby right now. */
    boolean inLobby(Minecraft minecraft);
}
