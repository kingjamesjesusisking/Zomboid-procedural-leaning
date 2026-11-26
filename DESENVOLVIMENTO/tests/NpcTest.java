import kinetic.turn.Npc;

/** v0.8.0 NPC support: who counts as an NPC, and the per-character context swap (needs the game jar on the classpath). */
public class NpcTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        check(Npc.eligible(true, false, false, false, 10), "an NPC 10 tiles away gets the motion layers");
        check(!Npc.eligible(true, false, false, false, Npc.NEAR + 0.1), "too far: nothing (its context is dropped)");
        check(!Npc.eligible(true, true, false, false, 5), "multiplayer: never (other players are not NPCs)");
        check(!Npc.eligible(true, false, true, false, 0), "a local (split-screen) player is not an NPC");
        check(!Npc.eligible(true, false, false, true, 5), "dead: nothing");
        check(!Npc.eligible(false, false, false, false, 5), "NPC support off: nothing");
        String r = Npc.selfCheck();
        check(r.isEmpty(), "context swap self check: " + r);
        int n = 0;
        for (String[] c : Npc.FIELDS) n += c.length - 1;
        check(n >= 90, "every per-character static is in the list (" + n + ")");
        System.out.println("PASS NpcTest: " + checks + " checks, " + n + " per-character fields swap cleanly");
    }
}
