package kinetic.wall;

/** Tiny double[3] vector math + the pure solvers used by the addon. */
public final class V {
    private V() { }

    public static double[] v(double x, double y, double z) { return new double[]{x, y, z}; }
    public static double[] add(double[] a, double[] b) { return v(a[0] + b[0], a[1] + b[1], a[2] + b[2]); }
    public static double[] sub(double[] a, double[] b) { return v(a[0] - b[0], a[1] - b[1], a[2] - b[2]); }
    public static double[] mul(double[] a, double s) { return v(a[0] * s, a[1] * s, a[2] * s); }
    public static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    public static double len(double[] a) { return Math.sqrt(dot(a, a)); }
    public static double[] cross(double[] a, double[] b) {
        return v(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]);
    }
    public static boolean finite(double[] a) {
        for (double x : a) if (Double.isNaN(x) || Double.isInfinite(x)) return false;
        return true;
    }
    /** Unit vector or null if degenerate. */
    public static double[] unit(double[] a) {
        double l = len(a);
        if (!(l > 1e-9) || Double.isInfinite(l)) return null;
        return mul(a, 1 / l);
    }
    /** Rodrigues rotation of v about unit axis k by angle a (right-handed). */
    public static double[] rotate(double[] v, double[] k, double a) {
        double c = Math.cos(a), s = Math.sin(a), kd = dot(k, v);
        double[] kx = cross(k, v);
        return v(v[0] * c + kx[0] * s + k[0] * kd * (1 - c),
                v[1] * c + kx[1] * s + k[1] * kd * (1 - c),
                v[2] * c + kx[2] * s + k[2] * kd * (1 - c));
    }

    /** Axis (unit) + angle of the shortest rotation taking a onto b; null if undefined. */
    public static double[] axisAngle(double[] a, double[] b) {
        double[] ua = unit(a), ub = unit(b);
        if (ua == null || ub == null) return null;
        double[] ax = cross(ua, ub);
        double s = len(ax), c = Math.max(-1, Math.min(1, dot(ua, ub)));
        if (s < 1e-9) return c > 0 ? new double[]{1, 0, 0, 0} : null;   // identical / opposite
        return new double[]{ax[0] / s, ax[1] / s, ax[2] / s, Math.atan2(s, c)};
    }

    /**
     * Two-bone IK (shoulder S, elbow E, hand H) toward target T, elbow bending toward pole.
     * Bone lengths are preserved exactly; unreachable targets are approached along the
     * same line at full-but-not-locked extension. Returns {E', H'} or null if degenerate.
     */
    public static double[][] twoBone(double[] S, double[] E, double[] H, double[] T, double[] pole) {
        double a = len(sub(E, S)), b = len(sub(H, E));
        double[] st = sub(T, S);
        double d0 = len(st);
        if (!(a > 1e-6) || !(b > 1e-6) || !(d0 > 1e-6) || !finite(T)) return null;
        double[] dir = mul(st, 1 / d0);
        double d = Math.max(Math.abs(a - b) + 1e-5, Math.min(d0, (a + b) * 0.999));
        double along = (a * a - b * b + d * d) / (2 * d);
        double h = Math.sqrt(Math.max(0, a * a - along * along));
        double[] p = sub(pole, mul(dir, dot(pole, dir)));
        double[] pn = unit(p);
        if (pn == null) {                                   // pole along the reach: keep current bend
            pn = unit(sub(sub(E, S), mul(dir, dot(sub(E, S), dir))));
            if (pn == null) return null;
        }
        double[] e2 = add(add(S, mul(dir, along)), mul(pn, h));
        double[] h2 = add(S, mul(dir, d));
        return new double[][]{e2, h2};
    }

}
