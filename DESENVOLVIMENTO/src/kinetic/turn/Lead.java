package kinetic.turn;

/**
 * Upper-body lead (pure math, unit-tested).
 *
 * When the body is about to turn toward a new heading (keyboard 8-way snaps, idle
 * camera turns), the chest and head rotate toward the new heading first and the
 * hips follow, like a real person. Output: yaw offset for the chest, radians,
 * positive = toward the character's RIGHT (same sense as a growing PZ angle).
 *
 * v0.3.3 limits (torso twisting wildly on reversals and fast 180 turns in place):
 *  - the lead is an ANTICIPATION for ordinary turns: it fades out between
 *    {@link #gapFadeFrom} and {@link #gapFadeTo}. A reversal (W -> S, flick behind)
 *    has no meaningful side to lead toward.
 *  - the vanilla twist (max 15 deg standing/walking) and the lead share one budget,
 *    {@link #budget}: their sum never exceeds it.
 *  - never while a native turn animation plays (it already turns the upper body), and
 *    not for {@link #holdAfterTurn} s after one or after a reversal-sized gap: the tail of
 *    a reversal (vanilla ends turn_*_180 with 45 deg still to go) is not a new turn.
 *    W S W S therefore never makes the chest swing.
 *  - the output is slew limited ({@link #maxRate}): it can never whip.
 */
public final class Lead {
    public static double gain = 0.55;                  // share of the remaining turn the chest leads by
    public static double maxLead = Math.toRadians(22);
    public static double deadZone = Math.toRadians(4);
    public static double frequencyHz = 3.2;            // fast enough to lead, damped to not wobble
    public static double damping = 1.0;                // critically damped: no overshoot
    public static double gapFadeFrom = Math.toRadians(95), gapFadeTo = Math.toRadians(135);
    public static double budget = Math.toRadians(30);  // |vanilla twist + lead| on the same side
    public static double maxRate = Math.toRadians(160); // output rad/s
    public static double holdAfterTurn = 0.4;            // s

    public double yaw, vel, target, hold;

    public void reset() { yaw = vel = target = hold = 0; }

    public void update(double dt, double remaining, boolean allowed) { update(dt, remaining, 0, allowed, false); }

    public void update(double dt, double remaining, double twist, boolean allowed) { update(dt, remaining, twist, allowed, false); }

    /**
     * @param remaining wrap(targetAngle - bodyAngle) on the committed side, radians
     * @param twist     native upper-body twist (AnimationPlayer.getTwistAngle), radians, same sign convention
     * @param allowed   false eases out
     * @param nativeTurn a native turn animation is playing (turn, turn_*_180, deferred rotation)
     */
    public void update(double dt, double remaining, double twist, boolean allowed, boolean nativeTurn) {
        if (!(dt > 0) || dt > 0.25 || !Double.isFinite(remaining)) return;
        if (!Double.isFinite(twist)) twist = 0;
        if (nativeTurn || Math.abs(TurnController.wrap(remaining)) >= gapFadeTo) hold = holdAfterTurn;
        else hold = Math.max(0, hold - dt);
        target = allowed && hold <= 0 ? targetFor(remaining, twist) : 0;
        double w = 2 * Math.PI * frequencyHz;
        int steps = Math.max(1, (int) Math.ceil(dt / (1.0 / 240)));
        double h = dt / steps, before = yaw;
        for (int i = 0; i < steps; i++) {
            vel += (w * w * (target - yaw) - 2 * damping * w * vel) * h;
            yaw += vel * h;
        }
        double step = maxRate * dt;
        if (Math.abs(yaw - before) > step) {               // slew limit: the chest never whips
            yaw = before + Math.signum(yaw - before) * step;
            vel = Math.signum(vel) * Math.min(Math.abs(vel), maxRate);
        }
        yaw = Math.max(-maxLead, Math.min(maxLead, yaw));
        if (Double.isNaN(yaw) || Double.isNaN(vel)) reset();
    }

    /** Wanted lead for a remaining turn, after the reversal fade and the shared twist budget. */
    public static double targetFor(double remaining, double twist) {
        double r = TurnController.wrap(remaining), mag = Math.abs(r);
        double t = Math.signum(r) * Math.min(maxLead, gain * Math.max(0, mag - deadZone));
        t *= 1 - Lean.smooth(gapFadeFrom, gapFadeTo, mag);
        if (t * twist > 0) {                                // vanilla already twists that way
            double room = Math.max(0, budget - Math.abs(twist));
            t = Math.signum(t) * Math.min(Math.abs(t), room);
        }
        return t;
    }
}
