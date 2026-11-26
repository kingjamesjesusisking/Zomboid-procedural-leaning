package kinetic.wall;

/**
 * Pure planning for the two poses (shared by the game code and the tests).
 * Model space, live skeleton points; w = horizontal unit vector toward the wall,
 * dm = distance (model units) from the character origin to the wall plane.
 */
public final class Plan {
    /** v0.1.1 reach assist (standing still only): the body leans toward the wall to reach it. */
    public static final double ASSIST_SIDE = Math.toRadians(8), ASSIST_FRONT = Math.toRadians(6);
    /** Share of the arm's reach used when the body has to lean: the arm stays bent, never locked. */
    public static final double COMFORT = 0.85;
    /** Why the last hand() returned null (diagnostics panel). */
    public static String why = "";

    private Plan() { }

    /** Result of planning a hand: new elbow/hand positions and the effective weight. */
    public static final class Hand {
        public double[] elbow, hand, target;
        public double weight;
    }

    /**
     * @param mode     WallLogic.SIDE or WallLogic.FRONT
     * @param sideSign +1 right hand, -1 left hand
     * @return null when no contact should be drawn this frame
     */
    public static Hand hand(double[] S, double[] E, double[] H, double[] up, double[] right, double[] fwd,
                            double[] w, double dm, int mode, double sideSign, double weight) {
        double la = V.len(V.sub(E, S)), lb = V.len(V.sub(H, E)), reach = la + lb;
        if (!(reach > 1e-6)) return null;
        double wrist = 0.12 * lb;                            // palm thickness off the wall
        double gapS = dm - V.dot(S, w);
        if (gapS - wrist < 0.05 * reach) { why = "shoulder at the wall"; return null; }
        double[] T = V.add(S, V.mul(w, gapS - wrist));
        if (mode == WallLogic.FRONT) {
            T = V.add(T, V.add(V.mul(up, -0.08 * reach), V.mul(right, -sideSign * 0.12 * reach)));
        } else {
            T = V.add(T, V.add(V.mul(up, -0.05 * reach), V.mul(fwd, 0.18 * reach)));
        }
        double dist = V.len(V.sub(T, S));
        // Fade out when the wall is at the edge of the reach (never a locked, straight arm).
        double near = smooth((gapS - wrist - 0.05 * reach) / (0.12 * reach));  // fade very close to the wall too
        double wgt = weight * smooth((0.99 * reach - dist) / (0.10 * reach)) * near;
        if (wgt < 1e-3) { why = String.format(java.util.Locale.ROOT, "out of reach (%.2f of the arm)", dist / reach); return null; }
        double[] target = V.add(H, V.mul(V.sub(T, H), wgt));
        // Elbow bends down; on a side wall slightly back and toward the body, never into the wall.
        double[] pole = mode == WallLogic.FRONT
                ? V.add(V.mul(up, -1), V.mul(right, sideSign * 0.6))
                : V.add(V.add(V.mul(up, -1), V.mul(fwd, -0.4)), V.mul(right, -sideSign * 0.2));
        double[][] sol = V.twoBone(S, E, H, target, pole);
        double margin = 0.02 * reach;
        if (sol != null && V.dot(sol[0], w) > dm - margin) {   // elbow would touch the wall: fold it away
            sol = V.twoBone(S, E, H, target, V.add(V.mul(up, -0.5), V.mul(w, -1)));
            if (sol != null && V.dot(sol[0], w) > dm - margin) { why = "elbow would enter the wall"; return null; }
        }
        if (sol == null) { why = "no arm solution"; return null; }
        why = "ok";
        Hand h = new Hand();
        h.elbow = sol[0]; h.hand = sol[1]; h.target = T; h.weight = wgt;
        return h;
    }

    /**
     * Body tilt toward the wall (radians, >= 0) so the shoulder gets within COMFORT x reach of
     * the wall: rotation about unit(up x w) through `pivot` (the feet). 0 when the arm already
     * reaches. Capped at `max`; continuous in the distance.
     */
    public static double assistTilt(double[] S, double[] up, double[] w, double dm, double reach, double wrist,
                                    double[] pivot, double max) {
        double gapS = dm - V.dot(S, w);
        double need = gapS - wrist - COMFORT * reach;
        if (!(need > 0)) return 0;
        double h = V.dot(V.sub(S, pivot), up);
        if (!(h > 1e-6)) return 0;
        return Math.min(max, Math.asin(Math.min(1, need / h)));
    }

    /** Desired finger direction for a palm resting on the wall. */
    public static double[] fingers(double[] up, double[] fwd, double[] w, int mode) {
        double[] want = mode == WallLogic.FRONT ? up : V.add(V.mul(up, 0.75), V.mul(fwd, 0.65));
        return V.unit(V.sub(want, V.mul(w, V.dot(want, w))));
    }

    static double smooth(double x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); }

    /** Axis-angle {x,y,z,angle} of the rotation taking basis (x0, y0) onto (x1, y1). */
    public static double[] basisRotation(double[] x0, double[] y0, double[] x1, double[] y1) {
        double[] y0o = V.unit(V.sub(y0, V.mul(x0, V.dot(y0, x0))));
        double[] y1o = V.unit(V.sub(y1, V.mul(x1, V.dot(y1, x1))));
        if (y0o == null || y1o == null) return null;
        double[] z0 = V.cross(x0, y0o), z1 = V.cross(x1, y1o);
        double[][] m = new double[3][3];                    // R = B1 * B0^T
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++)
                m[i][j] = x1[i] * x0[j] + y1o[i] * y0o[j] + z1[i] * z0[j];
        // Matrix -> quaternion (Shepperd): exact at every angle, including ~180 degrees.
        double tr = m[0][0] + m[1][1] + m[2][2], qw, qx, qy, qz;
        if (tr > 0) {
            double t = Math.sqrt(tr + 1) * 2;
            qw = 0.25 * t; qx = (m[2][1] - m[1][2]) / t; qy = (m[0][2] - m[2][0]) / t; qz = (m[1][0] - m[0][1]) / t;
        } else if (m[0][0] > m[1][1] && m[0][0] > m[2][2]) {
            double t = Math.sqrt(1 + m[0][0] - m[1][1] - m[2][2]) * 2;
            qw = (m[2][1] - m[1][2]) / t; qx = 0.25 * t; qy = (m[0][1] + m[1][0]) / t; qz = (m[0][2] + m[2][0]) / t;
        } else if (m[1][1] > m[2][2]) {
            double t = Math.sqrt(1 + m[1][1] - m[0][0] - m[2][2]) * 2;
            qw = (m[0][2] - m[2][0]) / t; qx = (m[0][1] + m[1][0]) / t; qy = 0.25 * t; qz = (m[1][2] + m[2][1]) / t;
        } else {
            double t = Math.sqrt(1 + m[2][2] - m[0][0] - m[1][1]) * 2;
            qw = (m[1][0] - m[0][1]) / t; qx = (m[0][2] + m[2][0]) / t; qy = (m[1][2] + m[2][1]) / t; qz = 0.25 * t;
        }
        if (qw < 0) { qw = -qw; qx = -qx; qy = -qy; qz = -qz; }
        double sn = Math.sqrt(qx * qx + qy * qy + qz * qz);
        if (sn < 1e-12) return new double[]{1, 0, 0, 0};
        double ang = 2 * Math.atan2(sn, qw);
        return new double[]{qx / sn, qy / sn, qz / sn, ang};
    }
}
