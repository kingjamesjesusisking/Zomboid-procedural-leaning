package kinetic.turn;

/**
 * Pure geometry for the lean (no engine types, fully unit-tested).
 *
 * Given the live model-space body frame, returns the rotation (axis + angle)
 * that tilts the upper body's "up" toward left (roll) and forward (pitch).
 * Hard guarantees, regardless of input:
 *   - never NaN/Infinity (returns angle 0 instead)
 *   - |angle| <= MAX_TOTAL (30 deg), so a 180-degree flip is impossible
 *   - degenerate frames (crouched/odd poses, missing bones) -> angle 0
 */
public final class LeanGeom {
    public static final double MAX_TOTAL = Math.toRadians(30);
    public static final double MAX_INPUT = Math.toRadians(25);

    /** +1/-1 once known: forward = sign * (up x right). Cached so it can't flicker. */
    public int forwardSign = 0;
    public final double[] axis = new double[3];
    public double angle;

    /** Orthonormal body frame of the last successful frame() call (model space). */
    public final double[] u = new double[3], r = new double[3], f = new double[3];

    /**
     * v0.3.2: once locked, the frame is fixed and frame() no longer re-measures it.
     * Model space is character-local (the body angle only rotates root motion), so a frame
     * measured once in a neutral standing pose is exact. Re-measuring every frame made the
     * lean follow the pelvis: during the plant step of a 180 pivot the pelvis yaws inside
     * model space and the lean (computed in the body-angle frame) went to the wrong side.
     */
    public boolean locked;

    public void lock() { locked = true; }
    public void unlock() { locked = false; }

    /**
     * Measure the frame from a neutral pose and lock it. Rejects (returns false, stays
     * unlocked) a torso that is not upright or feet that do not point along "forward".
     */
    public boolean lockFrom(double[] up, double[] right, double[] toe) {
        locked = false;
        double[] uu = normalize(up.clone()), rr = normalize(right.clone()), t = normalize(toe.clone());
        if (uu == null || rr == null || t == null) return false;
        if (Math.abs(dot(uu, rr)) > 0.35) return false;          // bent / lying: not a reference pose
        if (!frame(up, right, toe)) return false;
        double[] flat = t.clone();
        double d = dot(flat, u);
        for (int i = 0; i < 3; i++) flat[i] -= u[i] * d;
        flat = normalize(flat);
        if (flat == null || dot(flat, f) < 0.5) return false;   // feet not facing forward this frame
        locked = true;
        return true;
    }

    /** Build the body frame. False if degenerate or the forward sign is still unknown. */
    public boolean frame(double[] up, double[] right, double[] toe) {
        if (locked) return true;
        double[] uu = normalize(up.clone());
        if (uu == null) return false;
        double[] rr = right.clone();
        double d = dot(rr, uu);
        for (int i = 0; i < 3; i++) rr[i] -= uu[i] * d;
        rr = normalize(rr);
        if (rr == null) return false;               // right parallel to up: degenerate
        double[] ff = cross(uu, rr);
        if (forwardSign == 0) {
            double[] t = normalize(toe.clone());
            if (t == null) return false;
            double c = dot(ff, t);
            if (Math.abs(c) < 0.5) return false;    // toe ambiguous this frame: wait
            forwardSign = c > 0 ? 1 : -1;
        }
        for (int i = 0; i < 3; i++) { u[i] = uu[i]; r[i] = rr[i]; f[i] = ff[i] * forwardSign; }
        return true;
    }

    /**
     * @param up    head - pelvis (model space)
     * @param right rThigh - lThigh
     * @param toe   lToe - lFoot (only used to learn the forward sign once)
     * @return true if a usable rotation was produced
     */
    public boolean compute(double[] up, double[] right, double[] toe, double roll, double pitch) {
        angle = 0;
        if (!finite(roll) || !finite(pitch)) return false;
        if (!frame(up, right, toe)) return false;
        return tilt(roll, pitch);
    }

    /** Lean rotation from the current frame (call frame() first). */
    public boolean tilt(double roll, double pitch) {
        angle = 0;
        if (!finite(roll) || !finite(pitch)) return false;
        roll = clamp(roll, MAX_INPUT);
        pitch = clamp(pitch, MAX_INPUT);
        double tr = Math.tan(roll), tp = Math.tan(pitch);
        double[] want = new double[3];
        for (int i = 0; i < 3; i++) want[i] = u[i] - tr * r[i] + tp * f[i];   // left = -right
        want = normalize(want);
        if (want == null) return false;
        double[] ax = cross(u, want);
        double s = Math.sqrt(dot(ax, ax));
        if (s < 1e-9) return false;                // no lean requested
        double a = Math.atan2(s, dot(u, want));
        if (!finite(a)) return false;
        for (int i = 0; i < 3; i++) axis[i] = ax[i] / s;
        angle = Math.min(a, MAX_TOTAL);
        return true;
    }

    /**
     * Yaw about the body's up axis, signed so that a POSITIVE value turns the
     * chest toward the character's right (right-handed rotation convention).
     */
    public double yawSignTowardRight() {
        double[] uf = cross(u, f);
        return dot(uf, r) >= 0 ? 1 : -1;
    }

    /**
     * v0.6.1: signed yaw (radians, right-handed about up) that takes the locked right vector to the
     * current hip line projected on the horizontal plane: rotate(right, up, result) ~ hips.
     * 0 when the hips are degenerate (vertical, missing, NaN).
     */
    public static double hipYaw(double[] up, double[] right, double[] hips) {
        if (up == null || right == null || hips == null) return 0;
        double[] h = hips.clone();
        double d = dot(h, up);
        for (int i = 0; i < 3; i++) h[i] -= up[i] * d;
        h = normalize(h);
        if (h == null) return 0;
        double y = Math.atan2(dot(cross(right, h), up), dot(right, h));
        return finite(y) ? y : 0;
    }

    // ---- small vector helpers ------------------------------------------
    static boolean finite(double v) { return !Double.isNaN(v) && !Double.isInfinite(v); }
    static double clamp(double v, double m) { return Math.max(-m, Math.min(m, v)); }
    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
    static double[] normalize(double[] v) {
        double n = Math.sqrt(dot(v, v));
        if (!(n > 1e-9) || !finite(n)) return null;
        for (int i = 0; i < 3; i++) v[i] /= n;
        return v;
    }
    /** Rodrigues rotation of v about unit axis k by angle a (right-handed). */
    public static double[] rotate(double[] v, double[] k, double a) {
        double c = Math.cos(a), s = Math.sin(a), kd = dot(k, v);
        double[] kx = cross(k, v);
        return new double[]{v[0] * c + kx[0] * s + k[0] * kd * (1 - c),
                v[1] * c + kx[1] * s + k[1] * kd * (1 - c),
                v[2] * c + kx[2] * s + k[2] * kd * (1 - c)};
    }
}
