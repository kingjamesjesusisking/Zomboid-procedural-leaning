import kinetic.turn.Main;

/**
 * v0.8.2 (Steam reports, 2026-11-22): a fast 180 spun the torso "360" (reversal guard kept the long way) and turning in
 * place folded the upper body (load posture / head look kept bending mid-turn). Checks: the guard is off by default,
 * and the posture / look weight leaves fast when a turn starts and comes back smoothly after it.
 */
public class TurnFadeTest {
    static int n;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAIL " + what);
        n++;
    }

    public static void main(String[] a) {
        check(!Main.guardEnabled, "reversal guard off: 180 turns go the vanilla (shortest) way, never round the long way");
        double f = 1;
        for (int i = 0; i < 6; i++) f = Main.nextTurnFade(f, true, 1 / 60.0);
        check(f < 0.05, "posture / look gone within ~0.1 s of a turn starting (" + f + ")");
        double g = 0;
        g = Main.nextTurnFade(g, false, 1 / 60.0);
        check(g > 0 && g < 0.1, "they come back gently after the turn, not in one frame (" + g + ")");
        for (int i = 0; i < 30; i++) g = Main.nextTurnFade(g, false, 1 / 60.0);
        check(g >= 0.999, "back to full within ~0.5 s");
        check(Main.nextTurnFade(0.5, true, 0.5) == 0 && Main.nextTurnFade(0.5, false, -1) == 0.5, "a hitch while turning = off at once; a bad dt changes nothing");
        check(Main.nextTurnFade(1, false, 1 / 60.0) == 1 && Main.nextTurnFade(0, true, 1 / 60.0) == 0, "stays in 0..1");
        System.out.println("PASS TurnFadeTest: " + n + " checks");
    }
}
