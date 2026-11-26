package kinetic.turn;

import zombie.network.GameClient;
import zombie.network.GameServer;

/**
 * v0.7.0 multiplayer policy (phase 1: only the local player sees their own motion).
 *
 * LOCAL features change nothing the game sends over the network: lean, lead, inertia, load
 * posture, head look and wall contact only move bones of the local player's skeleton after the
 * animation is computed; idles and reactions play through the same "Ext" + EventDoExt path that
 * vanilla IsoPlayer.updateExt already uses for moodle fidgets on every client. They run on
 * clients, never on a dedicated server.
 *
 * FACING features write the body's direction, which the game syncs: the idle camera-follow turn
 * (setForwardDirection / setTargetDirection) and the reversal guard (rewrites the target angle and
 * twist inside DoAngles). They stay single player until tested with two clients.
 */
public final class Net {
    private Net() { }

    public static final String SERVER = "server", MP_OFF = "multiplayer: off";

    /** @return null when a local-only feature may run, else why not. */
    public static String localBlock(boolean client, boolean server) {
        return server ? SERVER : null;
    }

    /** @return null when a feature that writes the facing may run, else why not. */
    public static String facingBlock(boolean client, boolean server) {
        return server ? SERVER : client ? MP_OFF : null;
    }

    public static String localBlock() { return localBlock(GameClient.client, GameServer.server); }

    public static String facingBlock() { return facingBlock(GameClient.client, GameServer.server); }

    public static boolean multiplayer() { return GameClient.client || GameServer.server; }
}
