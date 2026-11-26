import java.util.Random;
import kinetic.turn.Lead;
import kinetic.turn.Lean;
import kinetic.turn.LeanGeom;
import kinetic.turn.TurnController;
import kinetic.turn.TwistGuard;

/**
 * v0.3.2 regression: direction reversals (W+D -> S+A) and fast mouse flicks backwards.
 *
 * Vanilla model (B42.21 bytecode):
 *   setTargetDirection: targetTwistAngle = getClosestAngle(angle, target)
 *   DoAngles/interpolateBodyAngle: angle += sign(gap) * rate * dt, then
 *                                  targetTwistAngle = getClosestAngle(newAngle, target)
 *   turn_*_180L is picked while targetTwist < 0, turn_*_180R otherwise; turning around
 *   starts above 110 degrees and continues while |targetTwist| > 45.
 * The test counts how often the picked side flips during one turn-around.
 */
public class ReversalTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double rad(double d) { return Math.toRadians(d); }
    static double deg(double r) { return Math.toDegrees(r); }

    public static void main(String[] args) {
        guardUnit();
        reversalSimulation();
        leadUnderJitter();
        leanReversal();
        leanYawJump();
        leanSpinAndNeutral();
        frameLock();
        System.out.println("PASS " + checks + " reversal checks: 180 side commit under jitter, no L/R anim swap,"
                + " lead never flips, lean guarded + continuous through yaw jumps, fixed body frame, 20-144 FPS");
    }

    // ------------------------------------------------------------------ guard
    static void guardUnit() {
        TwistGuard g = new TwistGuard();
        check(g.guard(0, rad(90)) == rad(90) && g.side == 1, "below 150: untouched, side right");
        check(g.guard(0, rad(1)) == rad(1) && g.side == 0, "settled: side forgotten");
        check(g.guard(0, rad(-170)) == rad(-170) && g.side == -1, "fresh 170 left keeps its own side");
        double held = g.guard(0, rad(175));                       // jitter to the other side
        check(TurnController.difference(0, held) < 0, "jitter across 180 stays left");
        check(Math.abs(TurnController.difference(0, held)) <= TwistGuard.hold + 1e-9, "held gap capped");
        check(Math.abs(g.gap(0, rad(175)) + rad(185)) < 1e-9, "gap reports the long way: -185");
        check(g.guard(0, rad(120)) == rad(120) && g.side == 1, "a real change of mind (<150) is obeyed");
        check(g.guard(Double.NaN, 1) == 1 && g.gap(0, Double.NaN) == 0, "non-finite passthrough");
        g.release();
        check(g.side == 0, "release");
    }

    /** One vanilla turn-around; returns {anim side flips, seconds to arrive (NaN = never), final error}. */
    static double[] turnAround(boolean guarded, int fps, long seed, double sweep, double jitterDeg, double rateRad, double sweepTime) {
        Random rnd = new Random(seed);
        TwistGuard g = new TwistGuard();
        double dt = 1.0 / fps, angle = 0, finalTarget = rad(sweep);
        int side = 0, flips = 0;
        boolean around = false;
        double arrived = Double.NaN;
        for (int i = 0; i < fps * 3; i++) {
            double t = i * dt;
            // Wanted heading: instant, or swept to its final value (Viewpoint smoothing), plus input noise.
            double base = sweepTime > 0 ? finalTarget * Math.min(1, t / sweepTime) : finalTarget;
            double target = TurnController.wrap(base + rad(jitterDeg) * rnd.nextGaussian());
            // setTargetDirection (+ our exit hook)
            double tt = TurnController.difference(angle, guarded ? g.guard(angle, target) : target);
            // animator reads targetTwist
            double mag = Math.abs(deg(tt));
            if (!around && mag > 110) { around = true; side = tt < 0 ? -1 : 1; }
            else if (around && mag <= 45) around = false;
            else if (around) { int s = tt < 0 ? -1 : 1; if (s != side) { flips++; side = s; } }
            // DoAngles
            double use = guarded ? g.guard(angle, target) : target;
            double gap = TurnController.difference(angle, use);
            double step = Math.signum(gap) * rateRad * dt;
            if (Math.abs(step) >= Math.abs(gap)) angle = use; else angle = TurnController.wrap(angle + step);
            if (Double.isNaN(arrived) && t > sweepTime && Math.abs(TurnController.difference(angle, finalTarget)) < rad(4)) arrived = t;
        }
        return new double[]{flips, arrived, Math.abs(deg(TurnController.difference(angle, finalTarget)))};
    }

    static void reversalSimulation() {
        int vanillaFlips = 0;
        for (int fps : new int[]{20, 30, 60, 144}) {
            for (long seed = 1; seed <= 40; seed++) {
                // W+D -> S+A: exactly behind, analog / smoothing noise
                for (double sweepTime : new double[]{0, 0.12}) {
                    double[] v = turnAround(false, fps, seed, 180, 2.0, rad(206), sweepTime);
                    double[] k = turnAround(true, fps, seed, 180, 2.0, rad(206), sweepTime);
                    vanillaFlips += (int) v[0];
                    check(k[0] == 0, "reversal: no L/R swap (fps " + fps + " seed " + seed + " sweep " + sweepTime + ")");
                    check(!Double.isNaN(k[1]) && k[1] < 1.4, "reversal arrives (fps " + fps + " seed " + seed + "): " + k[1]);
                }
                // fast mouse flick past 180 (to 200 degrees right) with hand jitter
                double[] f = turnAround(true, fps, seed, 200, 3.0, rad(206), 0.12);
                check(f[0] == 0, "flick 200: no L/R swap (fps " + fps + " seed " + seed + ")");
                check(!Double.isNaN(f[1]) && f[1] < 1.6, "flick 200: reaches the camera direction: " + f[1]);
                check(f[2] < 4 * 3.0, "flick 200: stays on target (within 4 sigma of the input noise)");
                // native turn animation speed (~6 rad/s)
                double[] n = turnAround(true, fps, seed, 180, 2.0, 6.0, 0);
                check(n[0] == 0 && !Double.isNaN(n[1]) && n[2] < 4 * 2.0, "fast native turn: no swap, arrives");
            }
        }
        // Proves the test reproduces the bug: unguarded vanilla swaps sides.
        check(vanillaFlips > 20, "vanilla model reproduces the L/R swap (" + vanillaFlips + ")");

        // Change of mind: target right 170, then 60 degrees left of the body -> guard lets go.
        TwistGuard g = new TwistGuard();
        double angle = 0;
        for (int i = 0; i < 6; i++) { g.guard(angle, rad(170)); angle += rad(206) / 60; }
        double use = g.guard(angle, rad(-60));
        check(use == rad(-60), "change of mind below 150 is not overridden");
    }

    static void leadUnderJitter() {
        Random rnd = new Random(7);
        TwistGuard g = new TwistGuard();
        Lead l = new Lead();
        double angle = 0, dt = 1 / 60.0;
        int sign = 0;
        boolean flipped = false;
        for (int i = 0; i < 60; i++) {
            double target = TurnController.wrap(Math.PI + rad(2) * rnd.nextGaussian());
            double use = g.guard(angle, target);
            l.update(dt, g.gap(angle, target), true);
            if (Math.abs(l.yaw) > rad(1)) { int s = l.yaw > 0 ? 1 : -1; if (sign != 0 && s != sign) flipped = true; sign = s; }
            double gap = TurnController.difference(angle, use);
            angle = TurnController.wrap(angle + Math.signum(gap) * Math.min(Math.abs(gap), rad(206) * dt));
        }
        check(!flipped, "lead never swaps side during a jittery 180");
        check(Math.abs(l.yaw) <= Lead.maxLead * 1.15 + 1e-9, "lead bounded");
    }

    // ------------------------------------------------------------------ lean
    /** Run east, reverse to west at t=1 s: the body turns 180 in 0.5 s through a native turn. */
    static double[] runReversal(int fps, boolean informed) {
        Lean l = new Lean();
        double dt = 1.0 / fps, x = 0, y = 0, peak = 0, maxStep = 0, lastR = 0, lastP = 0;
        for (int i = 0; i < fps * 3; i++) {
            double t = i * dt, speed, heading, angle, turnAnim = 0, gap = 0, twist = 0;
            if (t < 1) { speed = 4; heading = 0; angle = 0; }
            else if (t < 1.5) {
                double k = (t - 1) / 0.5;
                speed = 4 * Math.abs(1 - 2 * k); heading = k < 0.5 ? 0 : Math.PI;
                angle = Math.PI * k; turnAnim = 1; gap = Math.PI * (1 - k); twist = rad(5);
            } else { speed = 4; heading = Math.PI; angle = Math.PI; }
            x += Math.cos(heading) * speed * dt; y += Math.sin(heading) * speed * dt;
            if (informed) l.update(dt, x, y, angle, 1, gap, twist, turnAnim);
            else l.update(dt, x, y, angle, 1);
            if (t >= 1 && t < 1.8) peak = Math.max(peak, Math.hypot(l.roll, l.pitch));
            if (i > 0) maxStep = Math.max(maxStep, Math.max(Math.abs(l.roll - lastR), Math.abs(l.pitch - lastP)) / dt);
            lastR = l.roll; lastP = l.pitch;
        }
        return new double[]{peak, maxStep};
    }

    static void leanReversal() {
        for (int preset = 1; preset <= 3; preset++) {
            Lean.applyPreset(preset);
            for (int fps : new int[]{20, 30, 60, 144}) {
                double[] informed = runReversal(fps, true), blind = runReversal(fps, false);
                // v0.3.5 removed the standing yaw-rate lean, so the blind run is already small:
                // the guard must never make it worse and the informed peak stays small.
                check(informed[0] < blind[0] * 0.8, "reversal lean attenuated p" + preset + " " + fps + "fps: "
                        + deg(informed[0]) + " vs " + deg(blind[0]));
                check(informed[0] <= Math.max(Lean.maxRoll, Lean.maxPitch) * 1.15 + 1e-9, "reversal lean bounded");
                check(informed[1] <= Lean.maxSlew + 1e-6, "no frame jumps: " + deg(informed[1]) + " deg/s");
            }
        }
        Lean.applyPreset(2);
    }

    static void leanYawJump() {
        for (int fps : new int[]{20, 60, 144}) {
            Lean l = new Lean();
            double dt = 1.0 / fps, x = 0, y = 0;
            // curve left at speed: builds a solid roll
            for (int i = 0; i < fps * 2; i++) {
                double h = -i * dt * 1.5;
                x += Math.cos(h) * 4 * dt; y += Math.sin(h) * 4 * dt;
                l.update(dt, x, y, h, 1);
            }
            double h = -fps * 2 * dt * 1.5;
            check(Math.abs(l.roll) > rad(2), "setup: leaning in the curve");
            double[] before = world(l, h);
            // the body angle snaps 180 degrees in one frame (flip event / snapped facing)
            x += Math.cos(h) * 4 * dt; y += Math.sin(h) * 4 * dt;
            l.update(dt, x, y, TurnController.wrap(h + Math.PI), 1);
            double[] after = world(l, h + Math.PI);
            double jump = Math.hypot(after[0] - before[0], after[1] - before[1]);
            check(jump <= Lean.maxSlew * dt * 1.5 + rad(0.5), "world lean continuous through a 180 snap at " + fps + "fps: " + deg(jump));
        }
    }

    /** Lean as a world-space tilt vector (east, south). */
    static double[] world(Lean l, double a) {
        double fx = Math.cos(a), fy = Math.sin(a);
        return new double[]{l.pitch * fx + l.roll * fy, l.pitch * fy - l.roll * fx};
    }

    static void leanSpinAndNeutral() {
        Lean.applyPreset(3);
        Lean l = new Lean();
        double peak = 0, a = 0;
        for (int i = 0; i < 120; i++) {           // Viewpoint-style spin in place, 12 rad/s
            a = TurnController.wrap(a + 12 / 60.0);
            l.update(1 / 60.0, 5, 5, a, 1, 0, rad(60), 0);
            peak = Math.max(peak, Math.abs(l.roll));
        }
        check(peak < rad(5), "fast spin in place stays small: " + deg(peak));
        check(!l.neutral, "not neutral while spinning");
        for (int i = 0; i < 120; i++) l.update(1 / 60.0, 5, 5, a, 1, 0, 0, 0);
        check(l.neutral, "neutral when standing still");
        l.update(1 / 60.0, 5, 5, a, 1, rad(30), 0, 0);
        check(!l.neutral, "not neutral with a pending turn");
        Lean.applyPreset(2);
    }

    // ------------------------------------------------------------------ frame
    static void frameLock() {
        LeanGeom g = new LeanGeom();
        double[] up = {0, 0, 1}, right = {1, 0, 0}, toe = {0, -1, 0};    // forward = up x right = (0,1,0) -> sign -1
        check(!g.lockFrom(new double[]{1, 0, 0.3}, right, toe), "bent torso rejected");
        check(!g.locked, "still unlocked");
        check(g.lockFrom(up, right, toe) && g.locked, "neutral pose locks");
        double[] f0 = g.f.clone(), u0 = g.u.clone();
        // pelvis yawed 120 degrees inside model space (plant step of a pivot): frame must not follow
        double c = Math.cos(rad(120)), s = Math.sin(rad(120));
        check(g.frame(up, new double[]{c, s, 0}, new double[]{s, -c, 0}), "locked frame stays valid");
        check(dot(g.f, f0) > 0.9999 && dot(g.u, u0) > 0.9999, "locked frame ignores the pelvis yaw");
        LeanGeom h = new LeanGeom();
        h.lockFrom(up, right, toe);
        check(!h.lockFrom(up, right, new double[]{0, 1, 0}) && !h.locked, "feet facing backwards rejected");
    }

    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
}
