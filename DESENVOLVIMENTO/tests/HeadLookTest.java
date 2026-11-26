import kinetic.turn.HeadLook;
import kinetic.turn.HeadLook.Target;

/** v0.6.0 head look: target choice, human timing, limits, no whipping (no game needed). */
public class HeadLookTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double deg(double r) { return Math.toDegrees(r); }
    static Target z(long id, double relDeg, double dist) { return new Target().set(id, Math.toRadians(relDeg), dist, true, false, false); }

    /** Runs `seconds` at `fps`; returns the largest per-frame yaw change (deg). */
    static double run(HeadLook h, Target[] t, int speed, boolean allowed, double seconds, int fps) {
        double dt = 1.0 / fps, worst = 0;
        for (int i = 0; i < Math.round(seconds * fps); i++) {
            double y0 = h.yaw;
            h.update(dt, t, t.length, speed, allowed);
            worst = Math.max(worst, Math.abs(deg(h.yaw - y0)));
        }
        return worst;
    }

    public static void main(String[] a) {
        for (int fps : new int[]{20, 30, 60, 144}) {
            // Nothing in view: the head stays put.
            HeadLook h = new HeadLook(1);
            run(h, new Target[0], 0, true, 2, fps);
            check(h.yaw == 0 && h.pitch == 0 && !h.active(), "idle without targets @" + fps);

            // A zombie 40 deg to the right: a short human delay, then the head gets there, no overshoot.
            h = new HeadLook(2);
            Target[] one = {z(7, 40, 3)};
            run(h, one, 0, true, 0.1, fps);
            check(Math.abs(deg(h.yaw)) < 1.5, "reaction delay @" + fps + ": " + deg(h.yaw));
            double peak = 0;
            for (int i = 0; i < fps * 2; i++) { h.update(1.0 / fps, one, 1, 0, true); peak = Math.max(peak, deg(h.yaw)); }
            check(Math.abs(deg(h.yaw) - 40) < 1, "looks at it @" + fps + ": " + deg(h.yaw));
            check(peak < 41, "no overshoot @" + fps + ": " + peak);
            check(h.what.startsWith("zombie"), "label");

            // Limits by speed; nothing behind the cone.
            h = new HeadLook(3); run(h, new Target[]{z(1, 100, 3)}, 0, true, 3, fps);
            check(Math.abs(deg(h.yaw) - 70) < 1, "standing limit 70 @" + fps + ": " + deg(h.yaw));
            h = new HeadLook(3); run(h, new Target[]{z(1, -100, 3)}, 1, true, 3, fps);
            check(Math.abs(deg(h.yaw) + 55) < 1, "walking limit 55 (left) @" + fps + ": " + deg(h.yaw));
            h = new HeadLook(3); run(h, new Target[]{z(1, 100, 3)}, 2, true, 3, fps);
            check(Math.abs(deg(h.yaw) - 30) < 1, "running limit 30 @" + fps + ": " + deg(h.yaw));
            h = new HeadLook(3); run(h, new Target[]{z(1, 150, 2)}, 0, true, 3, fps);
            check(Math.abs(h.yaw) < 1e-9, "behind: ignored @" + fps);
            h = new HeadLook(3); run(h, new Target[]{z(1, 20, 15)}, 0, true, 3, fps);
            check(Math.abs(h.yaw) < 1e-9, "out of range: ignored @" + fps);

            // Never whips: worst frame step within the rate limit, even for a far flick.
            h = new HeadLook(4);
            double worst = run(h, new Target[]{z(1, -70, 2)}, 0, true, 1, fps);
            worst = Math.max(worst, run(h, new Target[]{z(2, 70, 1)}, 0, true, 2, fps));
            check(worst <= deg(HeadLook.maxRate) / fps + 1e-6, "rate limit @" + fps + ": " + worst);

            // Disallowed (aim, attack, first person): eases back to neutral.
            run(h, new Target[]{z(2, 70, 1)}, 0, false, 2, fps);
            check(Math.abs(deg(h.yaw)) < 0.5, "back to neutral when blocked @" + fps + ": " + deg(h.yaw));
        }

        // Keeps its eyes on one target: a slightly better one does not steal it...
        HeadLook h = new HeadLook(5);
        Target A = z(1, -30, 4), B = z(2, 30, 4.2);
        Target[] two = {A, B};
        run(h, two, 0, true, 2, 60);
        check(h.current == 1 && deg(h.yaw) < -25, "picks the closer one");
        B.dist = 3.7;
        run(h, two, 0, true, 2, 60);
        check(h.current == 1, "hysteresis: a slightly better target does not steal");
        // ...but a zombie coming at you close by does, after the minimum hold.
        B.dist = 2; B.chasing = true;
        run(h, two, 0, true, 2, 60);
        check(h.current == 2 && deg(h.yaw) > 25, "a close chasing zombie wins");
        // Zombies beat animals; an animal gets a look when nothing else is there.
        h = new HeadLook(6);
        Target cow = new Target().set(9, Math.toRadians(-20), 2, false, false, false);
        run(h, new Target[]{cow, z(3, 25, 6)}, 0, true, 2, 60);
        check(h.current == 3, "zombie over animal");
        run(h, new Target[]{cow}, 0, true, 2, 60);
        check(h.current == 9 && h.what.equals("animal") && Math.abs(deg(h.yaw) + 20) < 1, "animal when calm");

        // Looks down at a crawler close by, not at a standing zombie.
        h = new HeadLook(7);
        run(h, new Target[]{new Target().set(4, 0, 1.4, true, false, true)}, 0, true, 2, 60);
        check(deg(h.pitch) > 18, "looks down at a close crawler: " + deg(h.pitch));
        run(h, new Target[]{z(5, 0, 1.4)}, 0, true, 3, 60);
        check(deg(h.pitch) < 0.5, "level for a standing zombie: " + deg(h.pitch));

        // Robustness.
        h = new HeadLook(8);
        h.update(Double.NaN, new Target[]{z(1, 10, 2)}, 1, 0, true);
        h.update(1, new Target[]{z(1, 10, 2)}, 1, 0, true);
        check(h.yaw == 0, "bad dt ignored");
        run(h, new Target[]{new Target().set(1, Double.NaN, 2, true, false, false), null}, 0, true, 1, 60);
        check(h.yaw == 0 && Double.isFinite(h.yaw), "NaN / null targets ignored");
        HeadLook.enabled = false;
        run(h, new Target[]{z(1, 30, 2)}, 0, true, 2, 60);
        check(h.yaw == 0, "option off");
        HeadLook.enabled = true;

        System.out.println("PASS " + checks + " head look checks: delay, convergence, limits, cone, range, rate limit (20-144 FPS), hysteresis, threat priority, crawler pitch, robustness");
    }
}
