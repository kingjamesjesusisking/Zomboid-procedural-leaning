package kinetic.turn;

/**
 * v0.4.0 load posture (pure math, unit-tested; no engine types).
 *
 * The heavier the inventory, the more the upper body bends forward under it:
 *   load ratio r = inventory weight / capacity
 *   r <= 0.5          : upright (no change)
 *   0.5 .. 1.0        : 0 .. 3 deg  (getting heavy)
 *   1.0 .. 1.6        : 3 .. 7 deg  (over capacity: the Heavy Load moodle)
 * The angle is a spine pitch, applied by LeanApply on Spine/Spine1 with the head and neck
 * counter-rotated (gaze stays level) and the thighs undone (legs keep their pose).
 * It eases in and out slowly (critically damped, ~1 s to settle), standing and moving, and goes to
 * zero while blocked (aiming, attacking, climbing, sneaking, actions, vehicle...).
 */
public final class Posture {
    public static boolean enabled = true;
    public static double startRatio = 0.5, fullRatio = 1.0, maxRatio = 1.6;
    public static double degAtFull = 3.0, degAtMax = 7.0;
    public static double settleSeconds = 1.0;   // time to ~95% of a change (critically damped)

    /** Output (radians, >= 0 forward) and its target. */
    public double angle, target, vel, ratio;

    public void reset() { angle = target = vel = 0; }

    /** Wanted forward bend (radians) for a load ratio. Monotone and continuous, capped. */
    public static double targetFor(double ratio) {
        if (!Double.isFinite(ratio) || ratio <= startRatio) return 0;
        double d;
        if (ratio <= fullRatio) d = degAtFull * smooth((ratio - startRatio) / (fullRatio - startRatio));
        else d = degAtFull + (degAtMax - degAtFull) * smooth((ratio - fullRatio) / (maxRatio - fullRatio));
        return Math.toRadians(Math.min(degAtMax, d));
    }

    /**
     * @param weight   inventory weight; @param capacity max weight (<= 0: unknown -> upright)
     * @param allowed  false eases back to upright
     */
    public void update(double dt, double weight, double capacity, boolean allowed) {
        if (!(dt > 0) || dt > 0.25) return;
        ratio = capacity > 0 && Double.isFinite(weight) ? weight / capacity : 0;
        target = enabled && allowed ? targetFor(ratio) : 0;
        // Critically damped spring: no overshoot, frame-rate independent (sub-stepped).
        double w = 4.744 / settleSeconds;   // (1 + wt) e^-wt = 0.05 at wt = 4.744
        int steps = Math.max(1, (int) Math.ceil(dt / (1.0 / 240)));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            vel += (w * w * (target - angle) - 2 * w * vel) * h;
            angle += vel * h;
        }
        double cap = Math.toRadians(degAtMax);
        if (angle < 0) { angle = 0; if (vel < 0) vel = 0; }
        if (angle > cap) { angle = cap; if (vel > 0) vel = 0; }
        if (!Double.isFinite(angle) || !Double.isFinite(vel)) reset();
    }

    static double smooth(double x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); }
}
