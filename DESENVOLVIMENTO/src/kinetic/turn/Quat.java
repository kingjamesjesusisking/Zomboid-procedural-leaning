package kinetic.turn;

/** Minimal quaternion math on double[4] = {x, y, z, w}; vectors are double[3]. */
public final class Quat {
    private Quat() { }

    public static double[] mul(double[] a, double[] b) {
        return new double[]{
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    public static double[] conj(double[] q) { return new double[]{-q[0], -q[1], -q[2], q[3]}; }

    public static double[] normalize(double[] q) {
        double l = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (!(l > 1e-12) || Double.isInfinite(l)) return new double[]{0, 0, 0, 1};
        return new double[]{q[0] / l, q[1] / l, q[2] / l, q[3] / l};
    }

    /** Rotation vector (axis * angle) of q, shortest path (handles q / -q). */
    public static double[] log(double[] q) {
        q = normalize(q);
        if (q[3] < 0) q = new double[]{-q[0], -q[1], -q[2], -q[3]};
        double s = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2]);
        if (s < 1e-12) return new double[]{2 * q[0], 2 * q[1], 2 * q[2]};
        double angle = 2 * Math.atan2(s, q[3]);
        double k = angle / s;
        return new double[]{q[0] * k, q[1] * k, q[2] * k};
    }

    public static double[] exp(double[] v) {
        double angle = len(v);
        if (angle < 1e-12) return new double[]{v[0] * 0.5, v[1] * 0.5, v[2] * 0.5, 1};
        double s = Math.sin(angle * 0.5) / angle;
        return normalize(new double[]{v[0] * s, v[1] * s, v[2] * s, Math.cos(angle * 0.5)});
    }

    public static double[] axisAngle(double[] axis, double angle) {
        double s = Math.sin(angle * 0.5);
        return new double[]{axis[0] * s, axis[1] * s, axis[2] * s, Math.cos(angle * 0.5)};
    }

    /** Angle between two rotations, radians (0..pi). */
    public static double angle(double[] a, double[] b) { return len(log(mul(conj(a), b))); }

    public static double[] scale4(double[] q, double s) { return new double[]{q[0] * s, q[1] * s, q[2] * s, q[3] * s}; }
    public static double len(double[] v) { return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); }
    public static double[] scale(double[] v, double s) { return new double[]{v[0] * s, v[1] * s, v[2] * s}; }
    public static double[] sub(double[] a, double[] b) { return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
}
