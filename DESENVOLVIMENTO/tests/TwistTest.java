import java.util.Random;
import kinetic.turn.Blackbox;
import kinetic.turn.Inertia;
import kinetic.turn.Lead;
import kinetic.turn.Quat;
import kinetic.turn.TurnController;
import kinetic.turn.TwistGuard;

/**
 * v0.3.3 regression: the torso twisting on its own on reversals while walking/running
 * (W > S, Shift + W S W S) and on fast 180 turns in place.
 *
 * Model of one tick, as in Main.updateLean (B42.21 behaviour from bytecode):
 *  - vanilla twist = clamp(gap, +-15 deg) while walking/standing (AnimNode maxTorsoTwist
 *    default 15), +-5 in turn nodes; turn-around starts above 110 deg, ends below 45
 *  - during a native turn the root rotates (deferred rotation) at the native rate
 *  - lead gets nativeTurn = turning around || turn node || deferred rotation
 *  - inertia gets settle = native turn || |gap| > 60 || fast body spin
 */
public class TwistTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double rad(double d) { return Math.toRadians(d); }
    static double deg(double r) { return Math.toDegrees(r); }

    public static void main(String[] args) {
        leadUnit();
        walkReversals();
        runFlipFlop();
        turnInPlace();
        eightWaySnapsKeepLead();
        inertiaSettle();
        inertiaBoundedNoPop();
        blackboxGeometry();
        System.out.println("PASS " + checks + " twist checks: lead fades on reversals + shares the vanilla twist budget,"
                + " never stacks on native turns (W>S, Shift+WSWS, 180 in place, 20-144 FPS), 8-way snaps keep their lead,"
                + " inertia settles in turns + bounded without pops, black box geometry");
    }

    static void leadUnit() {
        check(Lead.targetFor(rad(180), 0) == 0 && Lead.targetFor(rad(-150), 0) == 0, "reversal gap: no lead");
        check(Math.abs(Lead.targetFor(rad(90), 0) - Lead.maxLead) < 1e-9, "90 deg: full lead");
        check(Math.abs(Lead.targetFor(rad(-45), 0) + Math.min(Lead.maxLead, Lead.gain * (rad(45) - Lead.deadZone))) < 1e-9, "45 left");
        check(Math.abs(Lead.targetFor(rad(90), rad(15))) <= Lead.budget - rad(15) + 1e-9, "budget shared with vanilla twist");
        check(Math.abs(Lead.targetFor(rad(90), rad(-15)) - Lead.maxLead) < 1e-9, "opposite twist does not eat the budget");
        check(Lead.targetFor(rad(90), rad(40)) == 0, "vanilla twist over budget: no lead");
        double prev = Lead.targetFor(0, 0);
        for (double d = 0; d <= 180; d += 0.25) {                 // continuous in the gap: no jumps
            double t = Lead.targetFor(rad(d), 0);
            check(Math.abs(t - prev) < rad(0.5), "targetFor continuous at " + d);
            prev = t;
        }
        // Slew limit and hold.
        Lead l = new Lead();
        for (int fps : new int[]{20, 60, 144}) {
            l.reset();
            double dt = 1.0 / fps, last = 0;
            for (int k = 0; k < fps; k++) {
                l.update(dt, rad(k % 10 < 5 ? 90 : -90), 0, true, false);
                check(Math.abs(l.yaw - last) <= Lead.maxRate * dt + 1e-9, "slew limited @" + fps);
                last = l.yaw;
            }
            l.reset();
            for (int k = 0; k < fps; k++) l.update(dt, rad(90), 0, true, k < fps / 4);  // native turn first 0.25 s
            check(Math.abs(l.yaw) > rad(10), "lead returns after the hold @" + fps);
            l.reset();
            for (int k = 0; k < fps * 0.3; k++) l.update(dt, rad(90), 0, true, k == 0);
            check(Math.abs(l.yaw) < 1e-9, "no lead during the hold after a native turn @" + fps);
        }
    }

    /** One walking/running reversal sequence; returns peak |lead| (deg) and peak |lead step| (deg/s). */
    static double[] reversals(int fps, double flipEvery, double nativeRateDeg, double seconds, long seed) {
        Random rnd = new Random(seed);
        TwistGuard g = new TwistGuard();
        Lead l = new Lead();
        double dt = 1.0 / fps, angle = 0, target = 0, peak = 0, step = 0, last = 0;
        boolean around = false;
        for (int i = 0; i < fps * seconds; i++) {
            double t = i * dt;
            target = ((int) (t / flipEvery)) % 2 == 0 ? 0 : Math.PI;
            double noisy = TurnController.wrap(target + rad(1.5) * rnd.nextGaussian());
            double use = g.guard(angle, noisy), gap = g.gap(angle, noisy);
            double twistTarget = TurnController.difference(angle, use);
            if (!around && Math.abs(twistTarget) > rad(110)) around = true;
            if (around && Math.abs(twistTarget) < rad(45)) around = false;
            double vanillaTwist = Math.max(-rad(around ? 5 : 15), Math.min(rad(around ? 5 : 15), twistTarget));
            l.update(dt, gap, vanillaTwist, true, around);
            peak = Math.max(peak, Math.abs(l.yaw));
            if (i > 0) step = Math.max(step, Math.abs(l.yaw - last) / dt);
            last = l.yaw;
            double rate = rad(around ? nativeRateDeg : 360);      // walking body interpolation after the turn
            angle = TurnController.wrap(angle + Math.signum(twistTarget) * Math.min(Math.abs(twistTarget), rate * dt));
        }
        return new double[]{deg(peak), deg(step)};
    }

    static void walkReversals() {
        for (int fps : new int[]{20, 30, 60, 144})
            for (long seed = 1; seed <= 20; seed++) {
                double[] r = reversals(fps, 1.2, 300, 6, seed);   // W > S > W ... at walking pace
                check(r[0] < 2.0, "W>S walking: chest never leads a reversal @" + fps + " seed " + seed + ": " + r[0]);
            }
    }

    static void runFlipFlop() {
        for (int fps : new int[]{20, 30, 60, 144})
            for (double every : new double[]{0.15, 0.25, 0.35, 0.5})
                for (long seed = 1; seed <= 10; seed++) {
                    double[] r = reversals(fps, every, 420, 5, seed);   // Shift + W S W S
                    check(r[0] < 2.0, "W S W S: no chest swing @" + fps + " every " + every + " seed " + seed + ": " + r[0]);
                    check(r[1] <= deg(Lead.maxRate) + 1e-6, "W S W S: slew bounded");
                }
    }

    /** Idle: fast mouse flick 180 behind in 0.15 s, TurnController drives the native turn. */
    static void turnInPlace() {
        for (int fps : new int[]{20, 30, 60, 144})
            for (double side : new double[]{1, -1}) {
                TurnController c = new TurnController();
                TwistGuard g = new TwistGuard();
                Lead l = new Lead();
                double dt = 1.0 / fps, feet = 0, camera = 0, peak = 0;
                boolean around = false;
                double nativeSince = -1;
                for (int i = 0; i < fps * 3; i++) {
                    double t = i * dt;
                    if (t > 0.5) camera = TurnController.wrap(side * Math.PI * Math.min(1, (t - 0.5) / 0.15) * 0.999);
                    c.update(camera, feet, dt, true);
                    double heading = c.turning ? c.target : feet;
                    double use = g.guard(feet, heading), gap = g.gap(feet, heading);
                    double tw = TurnController.difference(feet, use);
                    if (!around && Math.abs(tw) > rad(110)) around = true;
                    if (around && Math.abs(tw) < rad(45)) around = false;
                    if (c.turning && nativeSince < 0) nativeSince = t;
                    if (!c.turning) nativeSince = -1;
                    boolean nativeTurn = around || c.turning;   // Main: controller.turning counts as a native turn
                    boolean feetMove = around || (nativeSince >= 0 && t - nativeSince > 1.0 / 30);   // turn node within 2 frames
                    double vt = Math.max(-rad(nativeTurn ? 5 : 15), Math.min(rad(nativeTurn ? 5 : 15), tw));
                    l.update(dt, gap, vt, true, nativeTurn);
                    peak = Math.max(peak, Math.abs(l.yaw));
                    if (feetMove) feet = TurnController.wrap(feet + Math.signum(tw) * Math.min(Math.abs(tw), rad(330) * dt));
                }
                check(peak < rad(3), "fast 180 in place: lead stays out of the turn @" + fps + " side " + side + ": " + deg(peak));
                check(Math.abs(TurnController.difference(feet, camera)) < rad(10), "and the feet still arrive @" + fps);
            }
    }

    /** Walking with 8-way snaps (W -> W+D -> D -> W): ordinary turns still get their lead. */
    static void eightWaySnapsKeepLead() {
        for (int fps : new int[]{20, 60, 144}) {
            Lead l = new Lead();
            TwistGuard g = new TwistGuard();
            double dt = 1.0 / fps, angle = 0, peak45 = 0, peak90 = 0;
            double[] snaps = {0, rad(45), 0, rad(90), 0};
            for (int s = 0; s < snaps.length; s++)
                for (int k = 0; k < fps * 0.8; k++) {
                    double use = g.guard(angle, snaps[s]), gap = g.gap(angle, snaps[s]);
                    double tw = Math.max(-rad(15), Math.min(rad(15), TurnController.difference(angle, use)));
                    l.update(dt, gap, tw, true, false);
                    if (s == 1) peak45 = Math.max(peak45, Math.abs(l.yaw));
                    if (s == 3) peak90 = Math.max(peak90, Math.abs(l.yaw));
                    double d = TurnController.difference(angle, use);
                    angle = TurnController.wrap(angle + Math.signum(d) * Math.min(Math.abs(d), rad(240) * dt));
                }
            check(peak45 > rad(5), "45 deg snap still leads @" + fps + ": " + deg(peak45));
            check(peak90 > rad(5), "90 deg snap still leads @" + fps + ": " + deg(peak90));
            check(peak90 <= Lead.budget + 1e-9, "and stays inside the budget");
        }
    }

    static double[][] pose(double ang) {
        double[][] p = new double[4][];
        for (int i = 0; i < 4; i++) p[i] = Quat.axisAngle(new double[]{0, 0, 1}, ang * (i + 1) / 4);
        return p;
    }

    static boolean[] all(int n) { boolean[] m = new boolean[n]; java.util.Arrays.fill(m, true); return m; }

    static void inertiaSettle() {
        for (double hl : new double[]{0.10, 0.16, 0.24})
            for (int fps : new int[]{30, 60, 144}) {   // at 20 FPS a 30 deg step is below the pop trigger (vanilla tuning)
                Inertia.halfLife = hl;
                Inertia in = new Inertia();
                double dt = 1.0 / fps;
                double[][] out = new double[4][4];
                // Smooth motion, then a 30 deg pop: an offset is captured.
                for (int k = 0; k < fps; k++) in.update(dt, pose(rad(20) * Math.sin(k * dt * 3)), out, true, all(4), false);
                in.update(dt, pose(rad(20) * Math.sin(fps * dt * 3) + rad(30)), out, true, all(4), false);
                check(in.triggers == 1 && in.active > 5, "pop captured hl " + hl + " @" + fps);
                // A native turn starts: offsets leave fast and no new capture happens.
                long before = in.triggers;
                double tSettle = -1;
                for (int k = 0; k < fps; k++) {
                    double ang = rad(20) * Math.sin(k * dt * 3) + rad(30) + (k % 3 == 0 ? rad(40) : 0);   // popping source
                    in.update(dt, pose(ang), out, true, all(4), true);
                    if (tSettle < 0 && in.active < 1) tSettle = k * dt;
                }
                check(in.triggers == before, "settle: no capture during a native turn hl " + hl + " @" + fps);
                check(tSettle >= 0 && tSettle <= 0.30, "settle: offset under 1 deg within 0.3 s hl " + hl + " @" + fps + ": " + tSettle);
            }
        Inertia.halfLife = 0.10;
    }

    /** Fuzz: offsets never exceed the cap and the output never jumps because of the safety. */
    static void inertiaBoundedNoPop() {
        Random r = new Random(3);
        for (int run = 0; run < 200; run++) {
            Inertia.halfLife = new double[]{0.10, 0.16, 0.24}[run % 3];
            Inertia in = new Inertia();
            int fps = new int[]{20, 30, 60, 144}[run % 4];
            double dt = 1.0 / fps, ang = 0, vel = 0;
            double[][] out = new double[4][4], prevOut = null, prevSrc = null;
            for (int k = 0; k < fps * 4; k++) {
                vel += r.nextGaussian() * rad(400) * dt;                // fast, erratic bones (spins)
                vel = Math.max(-rad(900), Math.min(rad(900), vel));
                ang += vel * dt;
                if (r.nextDouble() < 0.04) ang += rad(r.nextDouble() * 80 - 40);   // pops
                double[][] src = pose(ang);
                in.update(dt, src, out, true, all(4), r.nextDouble() < 0.3);
                for (int i = 0; i < 4; i++) {
                    double off = deg(Quat.angle(src[i], out[i]));
                    check(off <= Inertia.maxOffsetDeg + 1e-6, "offset capped: " + off);
                    if (prevOut != null) {
                        // Output change never exceeds the source change by more than a bounded amount.
                        double srcStep = deg(Quat.angle(prevSrc[i], src[i])), outStep = deg(Quat.angle(prevOut[i], out[i]));
                        check(outStep <= srcStep + Inertia.maxOffsetDeg + 1e-6, "no runaway step: src " + srcStep + " out " + outStep + " hl " + Inertia.halfLife + " fps " + fps + " k " + k);
                    }
                }
                prevSrc = src;
                prevOut = new double[4][];
                for (int i = 0; i < 4; i++) prevOut[i] = out[i].clone();
            }
        }
        Inertia.halfLife = 0.10;
    }

    static void blackboxGeometry() {
        double[] up = {0, 1, 0};
        check(Math.abs(Blackbox.yawBetween(up, new double[]{1, 0, 0}, new double[]{1, 0, 0})) < 1e-9, "0 deg");
        double a = Blackbox.yawBetween(up, new double[]{1, 0, 0}, new double[]{Math.cos(rad(30)), 0.3, Math.sin(rad(30))});
        check(Math.abs(Math.abs(a) - 30) < 1e-6, "30 deg, height ignored: " + a);
        double b = Blackbox.yawBetween(up, new double[]{1, 0, 0}, new double[]{Math.cos(rad(-30)), 0, Math.sin(rad(-30))});
        check(Math.abs(a + b) < 1e-6, "sign flips with the side");
        check(Double.isNaN(Blackbox.yawBetween(up, new double[]{0, 1, 0}, new double[]{1, 0, 0})), "degenerate -> NaN");
        for (int i = 0; i < 500; i++) Blackbox.record(1 / 60.0, "idle", new double[24]);   // ring wraps, no dump (torsoOut NaN)
        check(true, "record");
    }
}
