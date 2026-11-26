import kinetic.turn.Net;

/** v0.7.0 multiplayer policy: local features on SP + MP clients, facing features SP only, nothing on a server. */
public class NetTest {
    static int checks;
    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // single player
        check(Net.localBlock(false, false) == null, "SP: local features on");
        check(Net.facingBlock(false, false) == null, "SP: turn in place + guard on");
        // MP client (also the host's own game when hosting from the menu)
        check(Net.localBlock(true, false) == null, "MP client: lean/look/idles/wall on");
        check(Net.MP_OFF.equals(Net.facingBlock(true, false)), "MP client: turn in place + guard off");
        // dedicated server: never touch players there
        check(Net.SERVER.equals(Net.localBlock(false, true)), "server: local off");
        check(Net.SERVER.equals(Net.facingBlock(false, true)), "server: facing off");
        check(Net.SERVER.equals(Net.localBlock(true, true)), "both flags: server wins (local)");
        check(Net.SERVER.equals(Net.facingBlock(true, true)), "both flags: server wins (facing)");
        System.out.println("PASS " + checks + " multiplayer policy checks: local motion on SP + MP clients, turn in place + reversal guard SP only, nothing on a server");
    }
}
