import java.util.Random;
import kinetic.turn.StaleGuard;

/**
 * v0.4.1 regression: the load posture bent forward without end while turning in place,
 * because the engine does not rebuild the bones on every hook call.
 * Engine model: each frame the bones are either rebuilt from the animation (source) or left
 * as they were; then the layer writes "source x offset". With the guard the result must
 * always be exactly ONE offset on top of the current source, never two.
 */
public class StaleGuardTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }

    /** Toy "rotation": composing offsets = adding angles in element 0; other elements carry data. */
    static void write(float[] m, float off) { m[0] += off; }

    public static void main(String[] args) {
        Random r = new Random(1);
        for (int run = 0; run < 2000; run++) {
            int n = 1 + r.nextInt(6);
            StaleGuard g = new StaleGuard(n);
            float[][] bones = new float[n][16], source = new float[n][16];
            double rebuildChance = new double[]{0, 0.1, 0.5, 0.9, 1}[run % 5];
            float off = 0;
            for (int frame = 0; frame < 300; frame++) {
                // Animation advances the source a little every frame.
                for (int i = 0; i < n; i++) for (int k = 0; k < 16; k++) source[i][k] = (float) Math.sin(frame * 0.05 + i + k);
                if (frame == 0 || r.nextDouble() < rebuildChance)
                    for (int i = 0; i < n; i++) System.arraycopy(source[i], 0, bones[i], 0, 16);
                boolean rebuilt = true;
                for (int i = 0; i < n && rebuilt; i++) for (int k = 0; k < 16; k++) if (bones[i][k] != source[i][k]) { rebuilt = false; break; }
                float[][] base = new float[n][16];
                g.undoIfStale(bones);
                for (int i = 0; i < n; i++) System.arraycopy(bones[i], 0, base[i], 0, 16);
                // The layer is on most frames, off some frames (angle 0).
                boolean on = r.nextDouble() < 0.85;
                off = on ? 0.02f + 0.1f * r.nextFloat() : 0;
                if (on) {
                    g.rememberBefore(bones);
                    for (int i = 0; i < n; i++) write(bones[i], off);
                    g.rememberAfter(bones);
                }
                // Invariant: bones = (what the engine left, minus our old offset) + this frame's offset only.
                for (int i = 0; i < n; i++) {
                    check(Math.abs(bones[i][0] - base[i][0] - off) < 1e-6, "exactly one offset on top");
                    for (int k = 1; k < 16; k++) check(bones[i][k] == base[i][k], "other data untouched");
                }
                if (!rebuilt) {
                    // Not rebuilt: what is under our offset must be a real source pose (no stacking).
                    boolean stacked = Math.abs(base[0][0]) > 2;   // sin() never exceeds 1; stacking drifts past it
                    check(!stacked, "never stacks on itself (run " + run + ", frame " + frame + ")");
                }
            }
            // Worst case: never rebuilt for 300 frames with a constant offset -> still one offset.
        }
        StaleGuard g = new StaleGuard(2);
        float[][] b = {new float[16], new float[16]};
        for (int f = 0; f < 1000; f++) { g.undoIfStale(b); g.rememberBefore(b); write(b[0], 0.07f); write(b[1], 0.07f); g.rememberAfter(b); }
        check(Math.abs(b[0][0] - 0.07f) < 1e-6 && Math.abs(b[1][0] - 0.07f) < 1e-6 && g.undone == 999, "1000 frames, never rebuilt: one offset, 999 undos");
        // A bone changed by someone else (or rebuilt) is never "undone".
        g = new StaleGuard(2); b = new float[][]{new float[16], new float[16]};
        g.rememberBefore(b); write(b[0], 0.1f); write(b[1], 0.1f); g.rememberAfter(b);
        b[1][5] = 3;   // another layer / the animation wrote bone 1
        check(!g.undoIfStale(b) && b[0][0] == 0.1f, "partial change = rebuilt: nothing undone");
        // Missing bones are skipped.
        g = new StaleGuard(2); b = new float[][]{new float[16], null};
        g.rememberBefore(b); write(b[0], 0.3f); g.rememberAfter(b);
        check(g.undoIfStale(b) && b[0][0] == 0, "missing bone skipped, the other restored");
        System.out.println("PASS " + checks + " stale-guard checks: one offset only whether the engine rebuilds the pose every frame,"
                + " sometimes or never (2000 runs x 300 frames), layer on/off, foreign writes, missing bones");
    }
}
