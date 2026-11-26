import kinetic.turn.LeanGeom;

/**
 * v0.6.1: during a turn clip the skeleton yaws inside model space. The load-posture / head-pitch
 * bend must follow the hips, or a forward bend becomes a sideways (90 deg) or backward (180 deg) lean.
 */
public class TurnBendTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }

    public static void main(String[] args) {
        // Locked frame from a neutral pose: a tilted model space so nothing depends on axis order.
        double[] up = LeanGeom.rotate(new double[]{0, 0, 1}, new double[]{1, 0, 0}, 0.3);
        double[] right = {1, 0, 0}, toe = LeanGeom.rotate(new double[]{0, 1, 0}, new double[]{1, 0, 0}, 0.3);
        LeanGeom g = new LeanGeom();
        check(g.lockFrom(up, right, toe), "frame locks");
        double bend = Math.toRadians(7);

        for (double deg = -180; deg <= 180; deg += 7.5) {
            double phi = Math.toRadians(deg);
            // Hips yawed by phi, with a little vertical tilt (a step) that must not matter.
            double[] hips = LeanGeom.rotate(g.r, g.u, phi);
            for (int i = 0; i < 3; i++) hips[i] = hips[i] * 0.9 + g.u[i] * 0.2;
            double y = LeanGeom.hipYaw(g.u, g.r, hips);
            double err = Math.atan2(Math.sin(y - phi), Math.cos(y - phi));
            check(Math.abs(err) < 1e-9, "hip yaw " + deg + ": " + Math.toDegrees(y));

            check(g.tilt(0, bend), "tilt");
            double[] ax = LeanGeom.rotate(g.axis, g.u, y);
            double[] bent = LeanGeom.rotate(g.u, ax, g.angle);
            double[] fNow = LeanGeom.rotate(g.f, g.u, phi), rNow = LeanGeom.rotate(g.r, g.u, phi);
            double fwd = dot(bent, fNow), side = dot(bent, rNow);
            check(fwd > Math.sin(bend) * 0.99 && Math.abs(side) < 1e-9, "bends toward where the body faces now @" + deg + ": fwd " + fwd + " side " + side);
        }
        // The bug it fixes: with the locked axis, a body turned 180 deg in model space bends backward.
        g.tilt(0, bend);
        double[] stale = LeanGeom.rotate(g.u, g.axis, g.angle);
        check(dot(stale, LeanGeom.rotate(g.f, g.u, Math.PI)) < 0, "locked axis at 180 = backward lean (old glitch)");
        // Degenerate hips: no yaw, never NaN.
        check(LeanGeom.hipYaw(g.u, g.r, g.u.clone()) == 0, "vertical hip line -> 0");
        check(LeanGeom.hipYaw(g.u, g.r, new double[]{Double.NaN, 0, 0}) == 0, "NaN -> 0");
        check(LeanGeom.hipYaw(g.u, g.r, null) == 0, "null -> 0");
        System.out.println("PASS " + checks + " turn bend checks: hip yaw -180..180 (step-tilt proof), bend follows the hips, old backward-lean case, degenerate input");
    }
}
