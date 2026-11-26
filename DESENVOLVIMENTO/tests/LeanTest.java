import kinetic.turn.Lean;
/** Deterministic checks for the procedural lean (no game needed). */
public class LeanTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double deg(double r) { return Math.toDegrees(r); }

    /** Drive the lean with a simple kinematic path. */
    interface Path { double[] at(double t); } // x, y, angle

    static Lean run(Path path, double seconds, int fps, double[] peak) {
        Lean l = new Lean();
        double dt = 1.0 / fps;
        for (int i = 0; i <= seconds * fps; i++) {
            double[] s = path.at(i * dt);
            l.update(dt, s[0], s[1], s[2], 1);
            if (peak != null) { peak[0] = Math.max(peak[0], Math.abs(l.roll)); peak[1] = Math.max(peak[1], Math.abs(l.pitch)); }
        }
        return l;
    }

    public static void main(String[] a) {
        // Standing still: nothing.
        Lean l = run(t -> new double[]{5, 5, 0}, 2, 60, null);
        check(Math.abs(l.roll) < 1e-6 && Math.abs(l.pitch) < 1e-6, "idle stays neutral");

        // Straight line at run speed: no lean once settled.
        l = run(t -> new double[]{3.1 * t, 0, 0}, 3, 60, null);
        check(Math.abs(deg(l.roll)) < 0.3 && Math.abs(deg(l.pitch)) < 0.3, "constant straight run settles neutral");

        // Accelerating forward leans forward; braking leans back.
        l = run(t -> new double[]{0.5 * 4.0 * t * t, 0, 0}, 0.6, 60, null);
        check(l.pitch > Math.toRadians(2), "accelerating leans forward: " + deg(l.pitch));
        l = run(t -> { double u = t - 1; return new double[]{t < 1 ? 4 * t : 4 + 4 * u - 3 * u * u, 0, 0}; }, 1.3, 60, null);
        check(l.pitch < -Math.toRadians(2), "braking leans back: " + deg(l.pitch));

        // Curve to the LEFT while running east: east -> north means y decreasing.
        // Circle radius 3 m at 3 m/s, counter-clockwise on screen (angle decreasing).
        Path left = t -> { double w = 1.0, th = -w * t; return new double[]{3 * Math.sin(-th), -3 + 3 * Math.cos(th) , th}; };
        // Fix: position on circle centred at (0,-3): start (0,0) heading east, turning north.
        left = t -> { double th = t; return new double[]{3 * Math.sin(th), -3 + 3 * Math.cos(th), -th}; };
        l = run(left, 2, 60, null);
        check(l.roll > Math.toRadians(3), "left curve leans left: " + deg(l.roll));
        Path right = t -> { double th = t; return new double[]{3 * Math.sin(th), 3 - 3 * Math.cos(th), th}; };
        l = run(right, 2, 60, null);
        check(l.roll < -Math.toRadians(3), "right curve leans right: " + deg(l.roll));

        // v0.3.5: standing turns add no lean (the native turn owns the pose).
        l = run(t -> new double[]{0, 0, 2.0 * t}, 1, 60, null);
        check(Math.abs(deg(l.roll)) < 0.5, "idle turn: no lean " + deg(l.roll));

        // Frame-rate independence and limits: tight sprint curve.
        Path tight = t -> { double th = 2 * t; return new double[]{2 * Math.sin(th), -2 + 2 * Math.cos(th), -th}; };
        double ref = Double.NaN;
        for (int fps : new int[]{20, 30, 60, 144}) {
            double[] peak = new double[2];
            l = run(tight, 3, fps, peak);
            check(peak[0] <= Lean.maxRoll * 1.15 + 1e-9, "roll limited at " + fps + " fps");
            if (Double.isNaN(ref)) ref = l.roll;
            check(Math.abs(deg(l.roll - ref)) < 1.0, "same result at " + fps + " fps (" + deg(l.roll) + " vs " + deg(ref) + ")");
        }

        // Teleport (load / fast travel) must not produce a lean spike.
        l = run(t -> new double[]{t < 1 ? 0 : 500, 0, 0}, 1.5, 60, null);
        check(Math.abs(deg(l.roll)) < 0.5 && Math.abs(deg(l.pitch)) < 0.5, "teleport ignored");

        // Spring settles without oscillation after a curve ends.
        Path curveThenStraight = t -> t < 1 ? left_at(t) : new double[]{left_at(1)[0] + 3 * (t - 1) * Math.cos(-1), left_at(1)[1] + 3 * (t - 1) * Math.sin(-1), -1};
        double[] last = new double[1];
        l = run(curveThenStraight, 3, 60, null);
        check(Math.abs(deg(l.roll)) < 0.5, "returns to neutral after curve");

        // Mod Options presets: weak < medium < strong on the same curve.
        double[] peaks = new double[4];
        for (int p = 1; p <= 3; p++) {
            Lean.applyPreset(p);
            double[] peak = new double[2];
            run(left, 2, 60, peak);
            peaks[p] = peak[0];
        }
        Lean.applyPreset(2);
        check(peaks[1] < peaks[2] && peaks[2] < peaks[3], "presets ordered: " + deg(peaks[1]) + " < " + deg(peaks[2]) + " < " + deg(peaks[3]));
        System.out.println(String.format("  preset peaks on a 3 m curve @3 m/s: weak %.1f, medium %.1f, strong %.1f deg", deg(peaks[1]), deg(peaks[2]), deg(peaks[3])));
        System.out.println("PASS " + checks + " lean checks: neutral idle/straight, accel/brake, left/right curves, idle turn, FPS 20-144, limits, teleport, settle");
    }
    static double[] left_at(double t) { return new double[]{3 * Math.sin(t), -3 + 3 * Math.cos(t), -t}; }
}
