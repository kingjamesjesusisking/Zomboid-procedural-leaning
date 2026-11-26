import java.util.Random;
import kinetic.turn.Inertia;
import kinetic.turn.Lead;
import kinetic.turn.Quat;

/** Inertialization + upper-body lead: correctness and worst cases. */
public class InertiaTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double deg(double r) { return Math.toDegrees(r); }
    static final double[] X = {1, 0, 0}, Y = {0, 1, 0}, Z = {0, 0, 1};

    /** Smooth "animation" for bone i at time t. */
    static double[] smooth(int i, double t) {
        double[] a = Quat.axisAngle(i % 2 == 0 ? X : Z, Math.toRadians(35) * Math.sin(2 * Math.PI * 1.5 * t + i));
        return Quat.mul(a, Quat.axisAngle(Y, Math.toRadians(10) * Math.cos(2 * Math.PI * 0.7 * t + i)));
    }
    static boolean[] all(int n) { boolean[] m = new boolean[n]; java.util.Arrays.fill(m, true); return m; }

    public static void main(String[] args) {
        final int N = 6;
        double[] halfLives = {0.10, 0.16, 0.24};

        // 1) Normal animation (incl. fast sprint-like arm swings): zero interference.
        for (int fps : new int[]{20, 30, 60, 144}) {
            Inertia in = new Inertia();
            Inertia.halfLife = 0.16;
            double[][] src = new double[N][], out = new double[N][4];
            double maxErr = 0;
            for (int k = 0; k < fps * 5; k++) {
                for (int i = 0; i < N; i++) src[i] = smooth(i, k / (double) fps);
                if (k % 7 == 0) src[2] = Quat.scale4(src[2], -1);          // q and -q are the same rotation
                in.update(1.0 / fps, src, out, true, all(N));
                for (int i = 0; i < N; i++) maxErr = Math.max(maxErr, Quat.angle(src[i], out[i]));
            }
            check(in.triggers == 0, "no false triggers on smooth motion @" + fps + " (" + in.triggers + ")");
            check(deg(maxErr) < 1e-6, "output == source when nothing pops @" + fps);
        }

        // 2) A 30-degree pop on every bone: output stays continuous and converges.
        for (double hl : halfLives) {
            Inertia.halfLife = hl;
            for (int fps : new int[]{30, 60, 144}) {
                Inertia in = new Inertia();
                double[][] src = new double[N][], out = new double[N][4];
                double[][] prev = new double[N][4];
                double maxStep = 0, maxErr = 0, errAt5HL = 0, worstOver = 0;
                double popAt = 1.0;
                for (int k = 0; k < fps * 3; k++) {
                    double t = k / (double) fps;
                    for (int i = 0; i < N; i++) {
                        src[i] = smooth(i, t);
                        if (t >= popAt) src[i] = Quat.mul(src[i], Quat.axisAngle(X, Math.toRadians(30)));
                    }
                    in.update(1.0 / fps, src, out, true, all(N));
                    for (int i = 0; i < N; i++) {
                        double e = Quat.angle(src[i], out[i]);
                        maxErr = Math.max(maxErr, e);
                        if (t >= popAt && t < popAt + 0.05) maxStep = Math.max(maxStep, Quat.angle(prev[i], out[i]) * fps / 60.0);
                        if (Math.abs(t - (popAt + 5 * hl)) < 0.5 / fps) errAt5HL = Math.max(errAt5HL, e);
                        prev[i] = out[i].clone();
                    }
                }
                check(in.triggers >= 1, "pop detected hl=" + hl + " @" + fps);
                // Without inertia the frame after the pop moves 30 deg + normal motion (~5.5 deg/frame @60).
                check(deg(maxStep) < 0.5 * 30 + 6, "pop at least halved: max step " + deg(maxStep) + " deg/frame(60), hl=" + hl + " @" + fps);
                if (fps == 60) System.out.println(String.format("  half-life %.2fs @60fps: 30-deg pop -> biggest frame step %.1f deg, back on pose in %.2fs", hl, deg(maxStep), 5 * hl));
                check(deg(maxErr) <= 34, "offset never exceeds the pop (+4 deg carried momentum): " + deg(maxErr));
                check(deg(errAt5HL) < 1.5, "converged after 5 half-lives: " + deg(errAt5HL) + " hl=" + hl + " @" + fps);
            }
        }
        Inertia.halfLife = 0.16;

        // 3) Huge jump (animation reset / teleport) snaps instead of spinning.
        {
            Inertia in = new Inertia();
            double[][] src = new double[N][], out = new double[N][4];
            for (int k = 0; k < 120; k++) {
                for (int i = 0; i < N; i++) {
                    src[i] = smooth(i, k / 60.0);
                    if (k >= 60) src[i] = Quat.mul(src[i], Quat.axisAngle(Y, Math.toRadians(170)));
                }
                in.update(1 / 60.0, src, out, true, all(N));
                if (k == 60) for (int i = 0; i < N; i++) check(deg(Quat.angle(src[i], out[i])) < 1e-6, "170-degree jump snaps (no slow spin)");
            }
        }

        // 4) Attacks (allowTrigger=false) and masked bones pass through untouched.
        {
            Inertia in = new Inertia();
            double[][] src = new double[N][], out = new double[N][4];
            boolean[] mask = all(N); mask[0] = false;
            for (int k = 0; k < 120; k++) {
                for (int i = 0; i < N; i++) {
                    src[i] = smooth(i, k / 60.0);
                    if (k >= 60) src[i] = Quat.mul(src[i], Quat.axisAngle(X, Math.toRadians(40)));
                }
                in.update(1 / 60.0, src, out, false, mask);
                for (int i = 0; i < N; i++) check(deg(Quat.angle(src[i], out[i])) < 1e-6, "attack frames untouched");
            }
            in = new Inertia();
            for (int k = 0; k < 120; k++) {
                for (int i = 0; i < N; i++) {
                    src[i] = smooth(i, k / 60.0);
                    if (k >= 60) src[i] = Quat.mul(src[i], Quat.axisAngle(X, Math.toRadians(40)));
                }
                in.update(1 / 60.0, src, out, true, mask);
                check(deg(Quat.angle(src[0], out[0])) < 1e-6, "masked root bone never modified");
            }
        }

        // 5) Momentum: a bone spinning at 400 deg/s that suddenly freezes keeps moving a little, then settles.
        {
            Inertia in = new Inertia();
            double[][] src = new double[1][], out = new double[1][4];
            double carry = 0, frozen = 0;
            for (int k = 0; k < 120; k++) {
                double t = k / 60.0;
                double ang = Math.toRadians(400) * Math.min(t, 1.0);
                src[0] = Quat.axisAngle(Y, ang);
                in.update(1 / 60.0, src, out, true, new boolean[]{true});
                if (k == 64) carry = deg(Quat.angle(src[0], out[0]));
                frozen = deg(Quat.angle(src[0], out[0]));
            }
            check(in.triggers >= 1, "velocity stop counts as a pop");
            check(carry > 0.5 && carry < 20, "keeps a bit of momentum after the stop: " + carry);
            check(frozen < 0.2, "then settles exactly on the pose: " + frozen);
        }

        // 6) Fuzz: garbage timing, random pops, sign flips -> always finite, unit, bounded.
        {
            Random r = new Random(3);
            Inertia in = new Inertia();
            double[][] src = new double[N][], out = new double[N][4];
            for (int k = 0; k < 20000; k++) {
                double dt = r.nextDouble() < 0.02 ? (r.nextBoolean() ? 0 : 0.3) : 1.0 / (20 + r.nextInt(130));
                for (int i = 0; i < N; i++) {
                    src[i] = smooth(i, k / 60.0);
                    if (r.nextDouble() < 0.01) src[i] = Quat.mul(src[i], Quat.axisAngle(r.nextBoolean() ? X : Z, Math.toRadians(r.nextDouble() * 90)));
                    if (r.nextBoolean()) src[i] = Quat.scale4(src[i], -1);
                }
                in.update(dt, src, out, r.nextDouble() > 0.1, all(N));
                for (int i = 0; i < N; i++) {
                    double l = Math.sqrt(out[i][0] * out[i][0] + out[i][1] * out[i][1] + out[i][2] * out[i][2] + out[i][3] * out[i][3]);
                    check(Math.abs(l - 1) < 1e-6, "unit quaternion");
                    check(deg(Quat.angle(src[i], out[i])) <= Inertia.maxOffsetDeg + 5, "offset bounded");
                }
            }
        }

        // 7) Lead: turns chest toward the target side, bounded, settles, off while not allowed.
        for (int fps : new int[]{20, 60, 144}) {
            Lead l = new Lead();
            double peak = 0;
            for (int k = 0; k < fps; k++) { l.update(1.0 / fps, Math.toRadians(90), true); peak = Math.max(peak, Math.abs(l.yaw)); }
            check(l.yaw > Math.toRadians(15), "90 deg turn right: chest leads right @" + fps + " " + deg(l.yaw));
            check(peak <= Lead.maxLead * 1.15 + 1e-9, "lead bounded");
            for (int k = 0; k < fps; k++) l.update(1.0 / fps, Math.toRadians(-90), true);
            check(l.yaw < -Math.toRadians(15), "turn left: chest leads left");
            for (int k = 0; k < fps; k++) l.update(1.0 / fps, Math.toRadians(1), true);
            check(Math.abs(deg(l.yaw)) < 0.5, "settles when hips catch up: " + deg(l.yaw));
            for (int k = 0; k < fps; k++) l.update(1.0 / fps, Math.toRadians(90), false);
            check(Math.abs(deg(l.yaw)) < 0.5, "aiming/blocked: no lead");
            for (int k = 0; k < fps; k++) l.update(1.0 / fps, Math.toRadians(179.9 * (k % 2 == 0 ? 1 : -1)), true);
            check(Math.abs(l.yaw) <= Lead.maxLead * 1.15 + 1e-9, "180 flip-flop stays bounded");
            l.update(1.0 / fps, Double.NaN, true);
            check(!Double.isNaN(l.yaw), "NaN ignored");
        }

        System.out.println("PASS " + checks + " inertia/lead checks: smooth motion untouched (20-144 FPS), 30-deg pops smoothed for 3 presets,"
                + " huge jumps snap, attacks+root untouched, momentum, 20k-frame fuzz, lead direction/bounds/settle");
    }
}
