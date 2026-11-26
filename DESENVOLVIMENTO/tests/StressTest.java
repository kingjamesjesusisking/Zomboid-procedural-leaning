import java.util.Random;
import kinetic.turn.Lean;
import kinetic.turn.LeanGeom;

/**
 * Worst-case checks: "can the torso ever flip / go crazy?"
 * Physics under abrupt input, geometry under arbitrary frames, and a simulated
 * PZ skeleton (Spine > Thighs/Spine1 > Neck > Head) to prove the legs stay put
 * and the chest can never tilt more than 30 degrees.
 */
public class StressTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double deg(double r) { return Math.toDegrees(r); }
    static boolean finite(double v) { return !Double.isNaN(v) && !Double.isInfinite(v); }

    public static void main(String[] args) {
        physics();
        geometry();
        skeleton();
        System.out.println("PASS " + checks + " stress checks: abrupt reversals, zig-zag, jitter, warps, NaN, dt spikes,"
                + " 20-144 FPS x 3 presets, 20k random body frames, simulated PZ skeleton (legs fixed, chest <= 30 deg)");
    }

    // ------------------------------------------------------------------ physics
    static void physics() {
        Random rnd = new Random(42);
        int[] fpsList = {20, 30, 60, 144};
        for (int preset = 1; preset <= 3; preset++) {
            Lean.applyPreset(preset);
            for (int fps : fpsList) {
                Lean l = new Lean();
                double dt = 1.0 / fps, x = 0, y = 0, ang = 0, peakR = 0, peakP = 0;
                for (int i = 0; i < fps * 30; i++) {
                    double t = i * dt, sp = 5.0;
                    int phase = (int) (t / 3) % 6;
                    double h;
                    switch (phase) {
                        case 0: h = (int) (t / 0.4) % 2 == 0 ? 0 : Math.PI; break;        // instant 180 reversals
                        case 1: h = (int) (t / 0.2) % 2 == 0 ? 1.2 : -1.2; break;         // violent zig-zag
                        case 2: h = t * 6.0; sp = 6; break;                                // 1 m radius spin
                        case 3: h = 0; sp = (int) (t / 0.25) % 2 == 0 ? 6 : 0; break;     // sprint/stop/sprint
                        case 4: h = rnd.nextDouble() * 2 * Math.PI; break;                 // random heading each frame
                        default: h = 0; sp = 0; break;                                     // idle
                    }
                    double stepDt = dt;
                    if (rnd.nextDouble() < 0.01) stepDt = 0.3;                          // frame hitch
                    x += Math.cos(h) * sp * stepDt + (rnd.nextDouble() - 0.5) * 0.05;   // +-2.5 cm jitter
                    y += Math.sin(h) * sp * stepDt + (rnd.nextDouble() - 0.5) * 0.05;
                    if (rnd.nextDouble() < 0.002) { x += 300; }                         // teleport
                    ang = h + (rnd.nextDouble() < 0.01 ? 2 * Math.PI : 0);              // wrap jumps
                    double px = x, py = y;
                    if (rnd.nextDouble() < 0.002) px = Double.NaN;                      // garbage input
                    if (rnd.nextDouble() < 0.002) stepDt = 0;                           // zero dt
                    l.update(stepDt, px, py, ang, 1);
                    if (rnd.nextDouble() < 0.01) l.block(dt);                           // actions/climb
                    check(finite(l.roll) && finite(l.pitch), "finite output");
                    peakR = Math.max(peakR, Math.abs(l.roll));
                    peakP = Math.max(peakP, Math.abs(l.pitch));
                }
                check(peakR <= Lean.maxRoll * 1.15 + 1e-9, "roll bounded p" + preset + " " + fps + "fps: " + deg(peakR));
                check(peakP <= Lean.maxPitch * 1.15 + 1e-9, "pitch bounded p" + preset + " " + fps + "fps: " + deg(peakP));
                check(peakR <= Math.toRadians(21) && peakP <= Math.toRadians(13), "absolute caps");
            }
        }
        Lean.applyPreset(2);
        // block() eases out instead of popping
        Lean l = new Lean();
        for (int i = 0; i < 120; i++) { double t = i / 60.0; l.update(1 / 60.0, 3 * Math.sin(t), -3 + 3 * Math.cos(t), -t, 1); }
        double before = Math.abs(l.roll);
        l.block(1 / 60.0);
        check(Math.abs(l.roll) > before * 0.8, "block() does not pop to zero");
        for (int i = 0; i < 90; i++) l.block(1 / 60.0);
        check(Math.abs(deg(l.roll)) < 0.3, "block() reaches neutral within 1.5 s");
    }

    // ----------------------------------------------------------------- geometry
    static double[] randUnit(Random r) {
        double[] v = {r.nextGaussian(), r.nextGaussian(), r.nextGaussian()};
        double n = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
    }
    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static double[] cross(double[] a, double[] b) { return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
    static double[] scale(double[] a, double s) { return new double[]{a[0] * s, a[1] * s, a[2] * s}; }
    static double[] add(double[] a, double[] b) { return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }
    static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }

    static void geometry() {
        Random rnd = new Random(7);
        int produced = 0;
        for (int n = 0; n < 20000; n++) {
            double[] up = randUnit(rnd), tmp = randUnit(rnd);
            double[] right = cross(up, tmp);
            if (Math.sqrt(dot(right, right)) < 0.2) continue;
            right = scale(right, 1 / Math.sqrt(dot(right, right)));
            boolean mirrored = rnd.nextBoolean();              // either handedness of the engine
            double[] forward = mirrored ? cross(right, up) : cross(up, right);
            double[] toe = add(scale(forward, 0.08), scale(up, -0.03));
            // Noisy, non-orthogonal, non-unit inputs like real bone positions.
            double[] upIn = add(scale(up, 0.6), scale(randUnit(rnd), 0.02));
            double[] rightIn = add(scale(right, 0.2), scale(up, 0.05 * rnd.nextGaussian()));
            double roll = (rnd.nextDouble() - 0.5) * 3, pitch = (rnd.nextDouble() - 0.5) * 3; // up to +-86 deg asked
            LeanGeom g = new LeanGeom();
            boolean ok = g.compute(upIn, rightIn, toe, roll, pitch);
            check(finite(g.angle) && g.angle >= 0 && g.angle <= LeanGeom.MAX_TOTAL + 1e-12, "angle bounded");
            if (!ok) continue;
            produced++;
            double[] u = scale(upIn, 1 / Math.sqrt(dot(upIn, upIn)));
            double[] tilted = LeanGeom.rotate(u, g.axis, g.angle);
            check(dot(tilted, u) >= Math.cos(LeanGeom.MAX_TOTAL) - 1e-9, "never tilts beyond 30 deg (no flip)");
            double[] left = scale(right, -1);
            double rr = Math.max(-LeanGeom.MAX_INPUT, Math.min(LeanGeom.MAX_INPUT, roll));
            double pp = Math.max(-LeanGeom.MAX_INPUT, Math.min(LeanGeom.MAX_INPUT, pitch));
            if (Math.abs(rr) > 0.02) check(Math.signum(dot(sub(tilted, u), left)) == Math.signum(rr), "roll goes LEFT when positive");
            if (Math.abs(pp) > 0.02) check(Math.signum(dot(sub(tilted, u), forward)) == Math.signum(pp), "pitch goes FORWARD when positive");
        }
        check(produced > 15000, "most random frames usable: " + produced);
        // Degenerate inputs never produce a rotation.
        LeanGeom g = new LeanGeom();
        check(!g.compute(new double[]{0, 1, 0}, new double[]{0, 2, 0}, new double[]{0, 0, 1}, 0.2, 0), "right parallel to up");
        check(!g.compute(new double[]{0, 0, 0}, new double[]{1, 0, 0}, new double[]{0, 0, 1}, 0.2, 0), "zero up");
        check(!g.compute(new double[]{0, 1, 0}, new double[]{1, 0, 0}, new double[]{0, 0, 1}, Double.NaN, 0), "NaN roll");
        check(!g.compute(new double[]{Double.NaN, 1, 0}, new double[]{1, 0, 0}, new double[]{0, 0, 1}, 0.2, 0), "NaN bone");
        check(!g.compute(new double[]{0, 1, 0}, new double[]{1, 0, 0}, new double[]{1, 0, 0}, 0.2, 0), "toe sideways: wait");
        // Forward sign, once learned, ignores later toe flips (mid-stride feet).
        g = new LeanGeom();
        check(g.compute(new double[]{0, 1, 0}, new double[]{1, 0, 0}, new double[]{0, 0, -1}, 0, 0.1), "learn forward");
        int s = g.forwardSign;
        g.compute(new double[]{0, 1, 0}, new double[]{1, 0, 0}, new double[]{0, 0, 1}, 0, 0.1);
        check(g.forwardSign == s, "forward sign cached");
    }

    // ----------------------------------------------------------------- skeleton
    /** Bones as pivots in model space, PZ-like proportions (metres). */
    static void skeleton() {
        double[] spine = {0, 0.95, 0}, lThigh = {0.09, 0.92, 0}, rThigh = {-0.09, 0.92, 0},
                lFoot = {0.10, 0.08, 0}, rFoot = {-0.10, 0.08, 0}, spine1 = {0, 1.15, 0},
                neck = {0, 1.45, 0}, head = {0, 1.55, 0}, eye = {0, 1.62, -0.08};
        double[] up = sub(head, new double[]{0, 0.9, 0}), right = sub(rThigh, lThigh), toe = {0, -0.03, -0.08};
        for (int preset = 1; preset <= 3; preset++) {
            Lean.applyPreset(preset);
            for (double roll : new double[]{-Lean.maxRoll * 1.15, Lean.maxRoll * 1.15}) {
                for (double pitch : new double[]{-Lean.maxPitch * 1.15, 0, Lean.maxPitch * 1.15}) {
                    LeanGeom g = new LeanGeom();
                    check(g.compute(up, right, toe, roll, pitch), "frame ok");
                    double a = g.angle;
                    double[] k = g.axis;
                    // Spine +40%: rotates everything above + the thighs around the spine pivot.
                    double[][] pts = {lThigh, rThigh, lFoot, rFoot, spine1, neck, head, eye};
                    double[][] p = new double[pts.length][];
                    for (int i = 0; i < pts.length; i++) p[i] = add(spine, LeanGeom.rotate(sub(pts[i], spine), k, 0.40 * a));
                    // Thighs -40% about their own (moved) pivots: legs get back their original direction.
                    p[2] = add(p[0], LeanGeom.rotate(sub(p[2], p[0]), k, -0.40 * a));
                    p[3] = add(p[1], LeanGeom.rotate(sub(p[3], p[1]), k, -0.40 * a));
                    // Spine1 +60%.
                    for (int i = 5; i < 8; i++) p[i] = add(p[4], LeanGeom.rotate(sub(p[i], p[4]), k, 0.60 * a));
                    // Head -60%: eye direction back to level.
                    p[7] = add(p[6], LeanGeom.rotate(sub(p[7], p[6]), k, -0.60 * a));

                    double footShift = Math.max(Math.sqrt(dot(sub(p[2], lFoot), sub(p[2], lFoot))),
                            Math.sqrt(dot(sub(p[3], rFoot), sub(p[3], rFoot))));
                    check(footShift < 0.03, "feet stay planted (" + Math.round(footShift * 1000) + " mm) p" + preset);
                    double[] chest = sub(p[5], p[4]), chest0 = sub(neck, spine1);
                    double tilt = Math.acos(dot(chest, chest0) / Math.sqrt(dot(chest, chest) * dot(chest0, chest0)));
                    check(tilt <= Math.toRadians(30) + 1e-9, "chest tilt <= 30 deg: " + deg(tilt));
                    check(p[6][1] > neck[1] - 0.05, "head stays above the shoulders (no flip)");
                    double[] gaze = sub(p[7], p[6]), gaze0 = sub(eye, head);
                    double gazeErr = Math.acos(dot(gaze, gaze0) / Math.sqrt(dot(gaze, gaze) * dot(gaze0, gaze0)));
                    check(gazeErr <= 0.40 * a + 1e-6, "head keeps at most 40% of the lean (gaze mostly level): " + deg(gazeErr) + " of " + deg(a));
                }
            }
        }
        Lean.applyPreset(2);
        // Upper-body lead: yaw about "up". Spine +35% with thighs -35% keeps the feet planted.
        double[] axisUp = {0, 1, 0};
        for (double yaw : new double[]{-Math.toRadians(32), Math.toRadians(32)}) {
            double[][] pts = {lThigh, rThigh, lFoot, rFoot, spine1, neck, head};
            double[][] p = new double[pts.length][];
            for (int i = 0; i < pts.length; i++) p[i] = add(spine, LeanGeom.rotate(sub(pts[i], spine), axisUp, 0.35 * yaw));
            p[2] = add(p[0], LeanGeom.rotate(sub(p[2], p[0]), axisUp, -0.35 * yaw));
            p[3] = add(p[1], LeanGeom.rotate(sub(p[3], p[1]), axisUp, -0.35 * yaw));
            double shift = Math.max(Math.sqrt(dot(sub(p[2], lFoot), sub(p[2], lFoot))), Math.sqrt(dot(sub(p[3], rFoot), sub(p[3], rFoot))));
            check(shift < 0.07, "lead keeps feet near their spot (" + Math.round(shift * 1000) + " mm at max lead)");
            check(Math.abs(p[6][1] - head[1]) < 1e-9, "lead never changes head height (pure yaw)");
        }
    }
}
