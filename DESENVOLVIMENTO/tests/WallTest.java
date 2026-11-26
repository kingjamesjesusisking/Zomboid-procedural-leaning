import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import kinetic.wall.Plan;
import kinetic.wall.V;
import kinetic.wall.WallLogic;
import kinetic.wall.WallMath;

/** KINETIC Wall Contact: geometry, decisions, IK and lean on a simulated PZ skeleton. */
public class WallTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }
    static double deg(double r) { return Math.toDegrees(r); }

    public static void main(String[] args) {
        wallMath();
        logic();
        ik();
        handOnSkeleton();
        reachAssist();
        System.out.println("PASS " + checks + " wall checks: edges/merge/doorways/corners, hand decisions (timing,"
                + " hysteresis, items, corridor, danger, 20-144 FPS, fuzz), 2-bone IK, palm-on-wall and reach assist on a PZ-like skeleton");
    }

    // ---------------------------------------------------------------- geometry
    static void wallMath() {
        List<WallMath.Edge> e = new ArrayList<>();
        // North wall of tiles x=5..7 at y=10 (three tile edges).
        for (int x = 5; x <= 7; x++) e.add(new WallMath.Edge(x, 10, x + 1, 10, WallMath.WALL));
        List<WallMath.Edge> m = WallMath.merge(e);
        check(m.size() == 1 && m.get(0).x1 == 5 && m.get(0).x2 == 8, "three edges merge into one run");
        WallMath.Hit h = new WallMath.Hit();
        // Facing east at (6.0, 10.4): left is north (0,-1) -> the wall, right on the seam between tiles.
        WallMath.nearest(m, 6.0, 10.4, 0.8, 0, -1, 0.64, 0.15, WallMath.WALL, h);
        check(h.found && Math.abs(h.dist - 0.4) < 1e-9 && h.ny == -1, "wall found on the seam, normal toward wall");
        WallMath.nearest(m, 6.0, 10.4, 0.8, 0, 1, 0.64, 0.15, WallMath.WALL, h);
        check(!h.found, "nothing on the other side");
        // Doorway: wall 5..6 and 7..8, gap 6..7.
        List<WallMath.Edge> d = WallMath.merge(List.of(new WallMath.Edge(5, 10, 6, 10, WallMath.WALL), new WallMath.Edge(7, 10, 8, 10, WallMath.WALL)));
        WallMath.nearest(d, 6.5, 10.3, 0.8, 0, -1, 0.64, 0.15, WallMath.WALL, h);
        check(!h.found, "no hand in the middle of a doorway");
        WallMath.nearest(d, 5.95, 10.3, 0.8, 0, -1, 0.64, 0.15, WallMath.WALL, h);
        check(!h.found, "no hand on the very edge of a door frame");
        WallMath.nearest(d, 5.5, 10.3, 0.8, 0, -1, 0.64, 0.15, WallMath.WALL, h);
        check(h.found, "hand on the wall beside the door");
        // Corner: north wall + west wall; cone picks the right one.
        List<WallMath.Edge> c = WallMath.merge(List.of(new WallMath.Edge(5, 10, 8, 10, WallMath.WALL), new WallMath.Edge(5, 10, 5, 13, WallMath.WALL)));
        WallMath.nearest(c, 5.3, 10.5, 0.8, -1, 0, 0.64, 0.15, WallMath.WALL, h);
        check(h.found && h.nx == -1 && Math.abs(h.dist - 0.3) < 1e-9, "corner: west wall in the west cone");
        WallMath.nearest(c, 5.3, 10.5, 0.8, 0, -1, 0.64, 0.15, WallMath.WALL, h);
        check(h.found && h.ny == -1 && Math.abs(h.dist - 0.5) < 1e-9, "corner: north wall in the north cone");
        // Type mask: a window does not count for leaning.
        List<WallMath.Edge> w = List.of(new WallMath.Edge(5, 10, 8, 10, WallMath.WINDOW));
        WallMath.nearest(w, 6.5, 10.3, 0.8, 0, -1, 0.0, 0.25, WallMath.WALL, h);
        check(!h.found, "windows excluded from lean");
        WallMath.nearest(w, 6.5, 10.3, 0.8, 0, -1, 0.0, 0.25, WallMath.WALL | WallMath.WINDOW, h);
        check(h.found, "windows allowed for a hand");
        // Different types never merge (door stays a door).
        check(WallMath.merge(List.of(new WallMath.Edge(5, 10, 6, 10, WallMath.WALL), new WallMath.Edge(6, 10, 7, 10, WallMath.DOOR))).size() == 2, "wall and door stay separate");
    }

    // ---------------------------------------------------------------- decisions
    static WallLogic.In idle(double dt) {
        WallLogic.In in = new WallLogic.In();
        in.dt = dt;
        return in;
    }
    static void side(WallLogic.In in, boolean left, double dist) {
        if (left) { in.leftWall = true; in.leftDist = dist; in.leftFwd = 0; in.leftLeft = 1; }
        else { in.rightWall = true; in.rightDist = dist; in.rightFwd = 0; in.rightLeft = -1; }
    }
    static void run(WallLogic g, WallLogic.In in, double seconds) {
        int n = (int) Math.round(seconds / in.dt);
        for (int i = 0; i < n; i++) g.update(in);
    }

    static void logic() {
        WallLogic.handEnabled = true; WallLogic.handWhileWalking = false;
        WallLogic.allowWithItems = false;
        for (int fps : new int[]{20, 60, 144}) {
            double dt = 1.0 / fps;
            // Standing next to a wall on the left: left hand rests on it.
            WallLogic g = new WallLogic(); WallLogic.In in = idle(dt); side(in, true, 0.42);
            run(g, in, 0.8);
            check(g.wL > 0.98 && g.wR < 1e-6 && g.modeL == WallLogic.SIDE, "left wall -> left hand @" + fps);
            // Weight never jumps.
            g = new WallLogic(); double prev = 0, maxStep = 0;
            for (int i = 0; i < fps; i++) { g.update(in); double s = WallLogic.shaped(g.wL); maxStep = Math.max(maxStep, Math.abs(s - prev)); prev = s; }
            check(maxStep < 0.25 * Math.max(1, 60.0 / fps), "contact eases in, no pop @" + fps + " (" + maxStep + ")");
            // Hand busy: no touch (unless allowed).
            g = new WallLogic(); in = idle(dt); side(in, false, 0.42); in.rightBusy = true;
            run(g, in, 0.8);
            check(g.wR < 1e-6, "busy right hand stays off the wall");
            WallLogic.allowWithItems = true; run(g, in, 0.8); WallLogic.allowWithItems = false;
            check(g.wR > 0.98, "allowed with items when the option is on");
            // Corridor: only the closer wall.
            g = new WallLogic(); in = idle(dt); side(in, true, 0.50); side(in, false, 0.35);
            run(g, in, 0.8);
            check(g.wR > 0.98 && g.wL < 1e-6, "corridor: one hand, the closer wall");
            // Walking along a wall (option off): no hand; wall ahead: brace with the right hand.
            g = new WallLogic(); in = idle(dt); side(in, true, 0.42); in.moving = true; in.speed = 1.4;
            run(g, in, 0.8);
            check(g.wL < 1e-6, "walking along a wall: no hand by default");
            in.frontWall = true; in.frontDist = 0.30; in.frontFwd = 1; in.frontLeft = 0;
            run(g, in, 0.8);
            check(g.wR > 0.98 && g.modeR == WallLogic.FRONT, "wall ahead: right hand braces");
            // Running: never.
            in.running = true; in.speed = 4; run(g, in, 0.8);
            check(g.wR < 1e-3 && g.wL < 1e-3, "running releases the hands");
            // Blocked (aim/action): fades out fast.
            g = new WallLogic(); in = idle(dt); side(in, true, 0.42); run(g, in, 0.8);
            in.blocked = true; run(g, in, 0.5);
            check(g.wL < 0.02, "aim/action releases within 0.5 s");
            // Hysteresis: a wall hovering around the threshold does not flicker.
            g = new WallLogic(); in = idle(dt); int flips = 0; boolean was = false;
            for (int i = 0; i < fps * 4; i++) {
                double dd = 0.62 + 0.018 * Math.sin(i * dt * 9);   // hovering inside the (standing) hysteresis band
                in.rightWall = true; in.rightDist = i < fps ? 0.55 : dd; in.rightFwd = 0; in.rightLeft = -1;
                g.update(in);
                boolean now = g.wR > 0.5;
                if (i > fps && now != was) flips++;
                was = now;
            }
            check(flips == 0, "no flicker at the threshold @" + fps + " (" + flips + " flips)");

            // v0.1.1 bands: standing still reaches farther (body leans), walking only hugs.
            g = new WallLogic(); in = idle(dt); side(in, true, 0.58); run(g, in, 0.8);
            check(g.wL > 0.98 && g.still, "standing 0.58 from a side wall: hand on it @" + fps);
            g = new WallLogic(); in = idle(dt); side(in, true, 0.58); in.moving = true; in.speed = 1.4; run(g, in, 0.8);
            check(g.wL < 1e-6 && !g.still, "walking 0.58 from it: no hand (only hugging) @" + fps);
            g = new WallLogic(); in = idle(dt); in.frontWall = true; in.frontDist = 0.39; in.frontFwd = 1; in.frontLeft = 0; run(g, in, 0.8);
            check(g.wR > 0.98 && g.modeR == WallLogic.FRONT, "standing 0.39 from a wall ahead: brace @" + fps);
            in.frontDist = 0.50; run(g, in, 0.8);
            check(g.wR < 1e-3, "0.50 ahead: too far, released @" + fps);

        }
        // Fuzz: random inputs never produce invalid weights.
        Random r = new Random(5);
        WallLogic g = new WallLogic();
        for (int i = 0; i < 50000; i++) {
            WallLogic.In in = new WallLogic.In();
            in.dt = r.nextDouble() < 0.02 ? (r.nextBoolean() ? 0 : 0.5) : 1.0 / (20 + r.nextInt(130));
            in.moving = r.nextDouble() < 0.3; in.running = r.nextDouble() < 0.1; in.blocked = r.nextDouble() < 0.1;
            in.leftWall = r.nextBoolean(); in.rightWall = r.nextBoolean(); in.frontWall = r.nextBoolean();
            in.leftDist = r.nextDouble(); in.rightDist = r.nextDouble(); in.frontDist = r.nextDouble();
            in.leftBusy = r.nextBoolean(); in.rightBusy = r.nextBoolean(); in.speed = r.nextDouble() * 5;
            g.update(in);
            check(g.wL >= 0 && g.wL <= 1 && g.wR >= 0 && g.wR <= 1, "weights in [0,1]");
            check(!(g.wL > 0.9 && g.wR > 0.9), "never both hands fully on walls");
        }
    }

    // ---------------------------------------------------------------- IK
    static double[] rnd(Random r, double s) { return V.v((r.nextDouble() - .5) * s, (r.nextDouble() - .5) * s, (r.nextDouble() - .5) * s); }

    static void ik() {
        Random r = new Random(9);
        int solved = 0;
        for (int n = 0; n < 20000; n++) {
            double[] S = rnd(r, 1), E = V.add(S, rnd(r, 0.4)), H = V.add(E, rnd(r, 0.4));
            double a = V.len(V.sub(E, S)), b = V.len(V.sub(H, E));
            if (a < 0.05 || b < 0.05) continue;
            double[] T = V.add(S, rnd(r, 0.9)), pole = rnd(r, 1);
            double[][] sol = V.twoBone(S, E, H, T, pole);
            if (sol == null) continue;
            solved++;
            check(V.finite(sol[0]) && V.finite(sol[1]), "finite");
            check(Math.abs(V.len(V.sub(sol[0], S)) - a) < 1e-9 && Math.abs(V.len(V.sub(sol[1], sol[0])) - b) < 1e-9, "bone lengths preserved");
            double d = V.len(V.sub(T, S));
            if (d < (a + b) * 0.998 && d > Math.abs(a - b) + 1e-4)
                check(V.len(V.sub(sol[1], T)) < 1e-9, "reachable target hit exactly");
            else check(V.len(V.sub(sol[1], S)) <= (a + b) + 1e-9, "unreachable: stays within reach (no stretch)");
        }
        check(solved > 15000, "IK solved most random cases: " + solved);
        check(V.twoBone(V.v(0, 0, 0), V.v(0, 0, 0), V.v(0, 1, 0), V.v(1, 0, 0), V.v(0, 1, 0)) == null, "zero-length bone -> null");
        // basisRotation maps (x0, y0) onto (x1, y1)
        for (int n = 0; n < 5000; n++) {
            double[] x0 = V.unit(rnd(r, 1)), y0 = rnd(r, 1), x1 = V.unit(rnd(r, 1)), y1 = rnd(r, 1);
            if (x0 == null || x1 == null) continue;
            double[] y0o = V.unit(V.sub(y0, V.mul(x0, V.dot(y0, x0)))), y1o = V.unit(V.sub(y1, V.mul(x1, V.dot(y1, x1))));
            if (y0o == null || y1o == null) continue;
            double[] rot = Plan.basisRotation(x0, y0, x1, y1);
            check(rot != null, "rotation found");
            double[] k = V.v(rot[0], rot[1], rot[2]);
            check(V.len(V.sub(V.rotate(x0, k, rot[3]), x1)) < 1e-6 && V.len(V.sub(V.rotate(y0o, k, rot[3]), y1o)) < 1e-6, "basis mapped exactly");
        }
    }

    // ---------------------------------------------------------------- simulated skeleton
    // Model units (1 = 1.5 tiles). up = +Y, right = +X, forward = cross(up, right) = -Z.
    static final double[] UP = {0, 1, 0}, RIGHT = {1, 0, 0}, FWD = V.cross(UP, RIGHT);

    static void handOnSkeleton() {
        for (int side : new int[]{1, -1}) {
            // Vanilla Bob_Idle (model units): upper arm 0.137, forearm 0.137, shoulders 0.195 apart.
            double[] S = {0.098 * side, 0.738, 0.033};
            double[] E = V.add(S, V.mul(V.unit(V.v(0.03 * side, -1, 0.01)), 0.1371));
            double[] H = V.add(E, V.mul(V.unit(V.v(0.02 * side, -1, 0.0)), 0.1371));
            double la = V.len(V.sub(E, S)), lb = V.len(V.sub(H, E));
            double[] w = V.mul(RIGHT, side);
            int contacts = 0; double prevW = -1, maxJump = 0;
            for (double dmTiles = 0.10; dmTiles <= 0.75; dmTiles += 0.001) {
                double dm = dmTiles / 1.5;
                Plan.Hand p = Plan.hand(S, E, H, UP, RIGHT, FWD, w, dm, WallLogic.SIDE, side, 1.0);
                double wgt = p == null ? 0 : p.weight;
                if (prevW >= 0) maxJump = Math.max(maxJump, Math.abs(wgt - prevW));
                prevW = wgt;
                if (p == null) continue;
                contacts++;
                check(Math.abs(V.len(V.sub(p.elbow, S)) - la) < 1e-9 && Math.abs(V.len(V.sub(p.hand, p.elbow)) - lb) < 1e-9, "arm lengths kept");
                check(V.dot(p.elbow, w) < dm, "elbow never inside the wall");
                check(p.elbow[1] < S[1], "elbow below the shoulder (natural)");
                if (p.weight > 0.999) {
                    double gap = dm - V.dot(p.hand, w);
                    check(gap > 0 && gap < 0.03, "palm resting on the wall surface (" + gap + ")");
                    check(Math.abs(p.hand[1] - (S[1] - 0.05 * (la + lb))) < 1e-3, "hand near shoulder height");
                }
            }
            check(contacts > 100, "a usable band of distances (" + contacts + " mm)");
            // Every distance the LOGIC accepts gives a full, real contact (no half-reaching hand).
            for (double dt2 = 0.25; dt2 <= WallLogic.SIDE_OUT; dt2 += 0.01) {
                Plan.Hand q = Plan.hand(S, E, H, UP, RIGHT, FWD, w, dt2 / 1.5, WallLogic.SIDE, side, 1.0);
                check(q != null && q.weight > 0.9, "side contact is real at " + Math.round(dt2 * 100) / 100.0 + " tiles (w=" + (q == null ? 0 : q.weight) + ")");
            }
            check(maxJump < 0.05, "weight fades with distance, no jump (" + maxJump + ")");
            // Front brace.
            double dm = 0.30 / 1.5;
            Plan.Hand p = Plan.hand(S, E, H, UP, RIGHT, FWD, FWD, dm, WallLogic.FRONT, side, 1.0);
            check(p != null && p.weight > 0.99 && dm - V.dot(p.hand, FWD) < 0.03 && dm - V.dot(p.hand, FWD) > 0, "front brace touches the wall");
            for (double dt2 = 0.22; dt2 <= WallLogic.FRONT_OUT; dt2 += 0.01) {
                Plan.Hand q = Plan.hand(S, E, H, UP, RIGHT, FWD, FWD, dt2 / 1.5, WallLogic.FRONT, side, 1.0);
                check(q != null && q.weight > 0.9, "front contact is real at " + Math.round(dt2 * 100) / 100.0 + " tiles (w=" + (q == null ? 0 : q.weight) + ")");
            }
            check(V.dot(p.elbow, RIGHT) * side > V.dot(p.hand, RIGHT) * side - 1e-9, "front brace: elbow out to the side");
            // Fingers lie on the wall plane.
            double[] fd = Plan.fingers(UP, FWD, w, WallLogic.SIDE);
            check(Math.abs(V.dot(fd, w)) < 1e-9 && fd[1] > 0, "fingers along the wall, pointing up");
        }
    }

    /** Standing: across the whole accepted band the hand really reaches, with a small, capped lean. */
    static void reachAssist() {
        double[] lFoot = {-0.072, 0.065, 0.044}, rFoot = {0.072, 0.065, 0.044};
        double[] pivot = V.mul(V.add(lFoot, rFoot), 0.5);
        for (int side : new int[]{1, -1}) {
            double[] S = {0.098 * side, 0.738, 0.033};
            double[] E = V.add(S, V.mul(V.unit(V.v(0.03 * side, -1, 0.01)), 0.1371));
            double[] H = V.add(E, V.mul(V.unit(V.v(0.02 * side, -1, 0.0)), 0.1371));
            double lb = V.len(V.sub(H, E)), reach = V.len(V.sub(E, S)) + lb;
            for (int mode : new int[]{WallLogic.SIDE, WallLogic.FRONT}) {
                double[] w = mode == WallLogic.SIDE ? V.mul(RIGHT, side) : FWD;
                double max = mode == WallLogic.SIDE ? Plan.ASSIST_SIDE : Plan.ASSIST_FRONT;
                double out = mode == WallLogic.SIDE ? WallLogic.SIDE_OUT_STILL : WallLogic.FRONT_OUT_STILL;
                double natural = mode == WallLogic.SIDE ? WallLogic.SIDE_IN : WallLogic.FRONT_IN;
                double prev = -1;
                for (double d = 0.25; d <= out + 1e-9; d += 0.005) {
                    double dm = d / 1.5;
                    double tilt = Plan.assistTilt(S, UP, w, dm, reach, 0.12 * lb, pivot, max);
                    check(tilt >= 0 && tilt <= max + 1e-12, "tilt capped");
                    if (prev >= 0) check(Math.abs(tilt - prev) < Math.toRadians(0.6), "tilt continuous in the distance");
                    prev = tilt;
                    if (d <= natural - 0.04) check(tilt == 0, "no lean while the arm reaches on its own at " + d);
                    double[] axis = V.unit(V.cross(UP, w));
                    double[] S2 = S, E2 = E, H2 = H;
                    if (tilt > 0) {
                        S2 = V.add(pivot, V.rotate(V.sub(S, pivot), axis, tilt));
                        E2 = V.add(pivot, V.rotate(V.sub(E, pivot), axis, tilt));
                        H2 = V.add(pivot, V.rotate(V.sub(H, pivot), axis, tilt));
                        check(V.dot(S2, w) > V.dot(S, w), "leans TOWARD the wall");
                        double[] f2 = V.add(pivot, V.rotate(V.sub(lFoot, pivot), axis, tilt));
                        check(V.len(V.sub(f2, lFoot)) < 0.012, "feet stay planted");
                    }
                    Plan.Hand q = Plan.hand(S2, E2, H2, UP, RIGHT, FWD, w, dm, mode, side, 1.0);
                    check(q != null && q.weight > 0.9, (mode == WallLogic.SIDE ? "side" : "front") + " contact real at "
                            + Math.round(d * 1000) / 1000.0 + " tiles standing (tilt " + Math.toDegrees(tilt) + ", " + Plan.why + ")");
                    double gap = dm - V.dot(q.hand, w);
                    check(gap > -1e-9, "palm never inside the wall");
                }
            }
        }
    }

}
