package kinetic.turn;

/**
 * Transition inertialization (pure math, unit-tested; no engine types).
 *
 * Vanilla PZ cross-fades between animation states. Short blends and phase
 * mismatches show up as a "pop": a bone suddenly changes angular velocity.
 * When that happens we capture, for every bone, the offset between what was on
 * screen (extrapolated with its own velocity) and the new source pose, then
 * decay that offset to zero with an exact critically damped spring. The body
 * keeps its momentum through the transition instead of snapping.
 *
 * Between transitions the output is EXACTLY the source pose (offset == 0), so
 * normal animation, feet and gameplay timing are untouched.
 *
 * Quaternions: double[4] = {x, y, z, w}, local (parent-relative) rotations.
 * Offset convention: out = src * exp(offset)   (offset in the bone's own frame).
 */
public final class Inertia {
    // ---- tuning -----------------------------------------------------------
    /** Offset half-life in seconds; <= 0 disables. Set by Mod Options. */
    public static double halfLife = 0.16;
    /** Angular acceleration (deg/s^2) on any bone that counts as a pop. */
    public static double triggerAccelDeg = 18000;
    /** Ignore tiny surprises even if their acceleration is high (deg off the predicted path, at 60 FPS). */
    public static double triggerMinStepDeg = 3.0;
    /** Never carry an offset larger than this (deg); bigger jumps snap (reset/teleport). */
    public static double maxOffsetDeg = 45;
    /** v0.3.3: carried angular velocity at capture is capped here (deg/s); was 1500. */
    public static double maxCarryDeg = 300;
    /** v0.3.3: half-life used while settling (native turn animations, reversals): offsets leave fast. */
    public static double settleHalfLife = 0.05;

    // ---- state ------------------------------------------------------------
    private int n = -1;
    private double[][] prevSrc, prevOut, offX, offV, srcVel, outVel;
    private boolean primed, velocityValid;
    private double sinceTrigger = 1;
    /** Minimum time between captures: re-capturing every frame would feed back on itself. */
    public static double cooldown = 0.08;
    public long triggers;
    public double active;     // largest current offset, degrees (HUD)

    public void reset() { primed = false; velocityValid = false; active = 0; }

    /**
     * @param src           source local rotations this frame (read-only)
     * @param out           result written here (may alias nothing)
     * @param allowTrigger  false while attacking etc.: no new capture (existing offsets still decay)
     * @param mask          per bone: true = inertialize, false = always pass through
     */
    public void update(double dt, double[][] src, double[][] out, boolean allowTrigger, boolean[] mask) {
        update(dt, src, out, allowTrigger, mask, false);
    }

    /**
     * @param settle true while the body turns (native turn animations, reversals): no new
     *               capture and existing offsets decay with {@link #settleHalfLife}. Turn
     *               animations rotate the root by up to 180 degrees; carrying a pre-turn pose
     *               into them is what made the torso twist on its own.
     */
    public void update(double dt, double[][] src, double[][] out, boolean allowTrigger, boolean[] mask, boolean settle) {
        if (settle) allowTrigger = false;
        int count = src.length;
        if (count != n) allocate(count);
        if (!(dt > 0) || dt > 0.1 || !(halfLife > 0)) {        // hitch / disabled: snap safely
            copy(src, out);
            remember(src, out, dt, false);
            primed = dt > 0 && dt <= 0.1 && halfLife > 0;
            velocityValid = false;
            active = 0;
            return;
        }
        if (!primed) {
            copy(src, out);
            for (int i = 0; i < n; i++) { zero(offX[i]); zero(offV[i]); zero(srcVel[i]); zero(outVel[i]); }
            remember(src, out, dt, false);
            primed = true;
            velocityValid = false;
            return;
        }
        // 1) source angular velocity and pop detection
        double accelLimit = Math.toRadians(triggerAccelDeg);
        double minStep = Math.toRadians(triggerMinStepDeg) * (dt * 60);
        boolean pop = false;
        double[][] newVel = new double[n][];
        for (int i = 0; i < n; i++) {
            double[] w = Quat.log(Quat.mul(Quat.conj(prevSrc[i]), src[i]));   // rotation this frame (body frame)
            newVel[i] = Quat.scale(w, 1 / dt);
            if (!mask[i]) continue;
            double dv = Quat.len(Quat.sub(newVel[i], srcVel[i]));
            double accel = dv / dt;
            double deviation = dv * dt;   // how far this frame left the predicted path (rad)
            if (allowTrigger && velocityValid && sinceTrigger >= cooldown && deviation > minStep && accel > accelLimit) pop = true;
        }
        sinceTrigger += dt;
        // 2) capture offsets for the whole body at once (keeps the pose coherent)
        if (pop) {
            triggers++;
            sinceTrigger = 0;
            double maxOff = Math.toRadians(maxOffsetDeg);
            boolean tooBig = false;
            double[][] cap = new double[n][], capV = new double[n][];
            for (int i = 0; i < n; i++) {
                if (!mask[i]) { cap[i] = new double[3]; capV[i] = new double[3]; continue; }
                // v0.3.3: extrapolate with at most maxCarryDeg/s. The last output velocity can contain
                // an earlier source jump; extrapolating it made the capture frame itself jump.
                double[] ov = outVel[i];
                double ovl = Quat.len(ov), ovMax = Math.toRadians(maxCarryDeg);
                if (ovl > ovMax) ov = Quat.scale(ov, ovMax / ovl);
                double[] predicted = Quat.mul(prevOut[i], Quat.exp(Quat.scale(ov, dt)));
                cap[i] = Quat.log(Quat.mul(Quat.conj(src[i]), predicted));
                // The frame of a pop has a FAKE source velocity (the jump itself). Use the
                // smaller of before/after: a pose jump keeps the old speed, a sudden stop keeps 0.
                double[] vSrc = Quat.len(newVel[i]) < Quat.len(srcVel[i]) ? newVel[i] : srcVel[i];
                newVel[i] = vSrc;
                capV[i] = Quat.sub(ov, vSrc);
                if (Quat.len(cap[i]) > maxOff) tooBig = true;
                double vl = Quat.len(capV[i]), vmax = Math.toRadians(maxCarryDeg);
                if (vl > vmax) capV[i] = Quat.scale(capV[i], vmax / vl);
            }
            // v0.3.3: a jump too big to carry (reset/teleport) keeps the offsets that are already
            // decaying. Zeroing them here made the OUTPUT pop by up to the old offset on a frame
            // where the source barely moved; now the output can never jump more than the source.
            if (!tooBig) { offX = cap; offV = capV; }
        }
        // 3) decay offsets: exact critically damped step (stable at any dt)
        double hl = settle ? Math.min(halfLife, settleHalfLife) : halfLife;
        double w = 1.6783469900166605 / hl;         // critically damped half-life constant
        double e = Math.exp(-w * dt);
        active = 0;
        for (int i = 0; i < n; i++) {
            if (!mask[i]) { set(out[i], src[i]); zero(offX[i]); zero(offV[i]); continue; }
            double[] x = offX[i], v = offV[i];
            for (int k = 0; k < 3; k++) {
                double j = v[k] + w * x[k];
                x[k] = (x[k] + j * dt) * e;
                v[k] = (v[k] - w * j * dt) * e;
            }
            double len = Quat.len(x), lim = Math.toRadians(maxOffsetDeg);
            if (len < 1e-5 || !Double.isFinite(len)) { zero(x); zero(v); len = 0; }
            else if (len > lim) {                       // hard safety, without a pop: hold at the limit
                for (int k = 0; k < 3; k++) x[k] *= lim / len;
                double radial = (v[0] * x[0] + v[1] * x[1] + v[2] * x[2]) / (lim * lim);
                if (radial > 0) for (int k = 0; k < 3; k++) v[k] -= radial * x[k];   // stop growing outward
                len = lim;
            }
            active = Math.max(active, Math.toDegrees(len));
            set(out[i], Quat.normalize(Quat.mul(src[i], Quat.exp(x))));
        }
        srcVel = newVel;
        remember(src, out, dt, true);
        // After a capture the source velocity estimate is unreliable for one frame.
        velocityValid = !pop;
    }

    private void remember(double[][] src, double[][] out, double dt, boolean velocities) {
        for (int i = 0; i < n; i++) {
            if (velocities && dt > 0) outVel[i] = Quat.scale(Quat.log(Quat.mul(Quat.conj(prevOut[i]), out[i])), 1 / dt);
            else zero(outVel[i]);
            set(prevSrc[i], src[i]);
            set(prevOut[i], out[i]);
        }
        if (!velocities) for (int i = 0; i < n; i++) zero(srcVel[i]);
    }

    private void allocate(int count) {
        n = count;
        prevSrc = new double[n][4]; prevOut = new double[n][4];
        offX = new double[n][3]; offV = new double[n][3];
        srcVel = new double[n][3]; outVel = new double[n][3];
        primed = false;
    }

    private static void copy(double[][] a, double[][] b) { for (int i = 0; i < a.length; i++) set(b[i], a[i]); }
    private static void set(double[] dst, double[] s) { System.arraycopy(s, 0, dst, 0, s.length); }
    private static void zero(double[] v) { java.util.Arrays.fill(v, 0); }
}
