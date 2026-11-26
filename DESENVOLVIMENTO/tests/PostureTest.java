import kinetic.turn.Posture;

/** v0.4.0 load posture: target curve, smoothing, gating, robustness. */
public class PostureTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double deg(double r) { return Math.toDegrees(r); }

    public static void main(String[] args) {
        // Target curve: upright to half capacity, 3 deg at capacity, 7 deg cap, monotone + continuous.
        check(Posture.targetFor(0) == 0 && Posture.targetFor(0.5) == 0, "upright up to half capacity");
        check(Math.abs(deg(Posture.targetFor(1.0)) - 3) < 1e-9, "3 deg at capacity");
        check(Math.abs(deg(Posture.targetFor(1.6)) - 7) < 1e-9 && Math.abs(deg(Posture.targetFor(5)) - 7) < 1e-9, "7 deg cap");
        double prev = 0;
        for (double r = 0; r <= 3; r += 0.001) {
            double t = Posture.targetFor(r);
            check(t >= prev - 1e-12, "monotone at " + r);
            check(t - prev < Math.toRadians(0.05), "continuous at " + r);
            prev = t;
        }
        check(Posture.targetFor(Double.NaN) == 0 && Posture.targetFor(-1) == 0, "bad ratio -> upright");
        for (int fps : new int[]{20, 30, 60, 144}) {
            double dt = 1.0 / fps;
            Posture p = new Posture();
            double peak = 0, maxStep = 0, last = 0, t95 = -1;
            for (int i = 0; i < 4 * fps; i++) {
                p.update(dt, 30, 20, true);                       // 150% load
                peak = Math.max(peak, p.angle);
                maxStep = Math.max(maxStep, Math.abs(p.angle - last) / dt); last = p.angle;
                if (t95 < 0 && p.angle >= 0.95 * p.target) t95 = (i + 1) * dt;
            }
            double want = Posture.targetFor(1.5);
            check(Math.abs(p.angle - want) < Math.toRadians(0.01), "settles on the target @" + fps);
            check(peak <= want + 1e-9, "no overshoot @" + fps);
            check(t95 > 0.7 && t95 < 1.3, "about 1 s to settle @" + fps + ": " + t95);
            check(deg(maxStep) < 20, "slow and smooth @" + fps + ": " + deg(maxStep) + " deg/s");
            // Blocked (aiming...): back upright, smoothly.
            for (int i = 0; i < 2 * fps; i++) p.update(dt, 30, 20, false);
            check(p.angle < Math.toRadians(0.05), "blocked -> upright @" + fps);
            // Option off.
            Posture.enabled = false; Posture q = new Posture();
            for (int i = 0; i < 2 * fps; i++) q.update(dt, 30, 20, true);
            Posture.enabled = true;
            check(q.angle == 0, "option off -> never bends");
            // Light load: nothing.
            Posture l = new Posture();
            for (int i = 0; i < 2 * fps; i++) l.update(dt, 8, 20, true);
            check(l.angle == 0, "40% load: upright");
        }
        // Robustness: unknown capacity, NaN, dt spikes, random loads.
        Posture p = new Posture();
        p.update(1 / 60.0, 10, 0, true); check(p.angle == 0, "capacity 0 -> upright");
        p.update(1 / 60.0, Double.NaN, 10, true); check(Double.isFinite(p.angle), "NaN weight safe");
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 200000; i++) {
            double dt = r.nextDouble() < 0.01 ? (r.nextBoolean() ? 0 : 0.5) : 1.0 / (20 + r.nextInt(125));
            p.update(dt, r.nextDouble() * 60, 5 + r.nextDouble() * 30, r.nextDouble() < 0.8);
            check(p.angle >= 0 && p.angle <= Math.toRadians(Posture.degAtMax) + 1e-12, "bounded");
        }
        System.out.println("PASS " + checks + " posture checks: load curve (0 to 50%, 3 deg at 100%, 7 deg cap, monotone, continuous),"
                + " ~1 s critically damped settle, no overshoot, blocked/option off/light load upright, 20-144 FPS, fuzz");
    }
}
