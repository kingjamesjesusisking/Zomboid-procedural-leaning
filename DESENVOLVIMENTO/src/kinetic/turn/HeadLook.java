package kinetic.turn;

import java.util.Random;

/**
 * v0.6.0 head look (pure logic, unit-tested; Main feeds it, LeanApply turns the bones).
 *
 * The survivor's head (and a little of the chest) turns toward what they can see: the most
 * threatening zombie in view (close, coming at you, in front), or an animal when nothing
 * dangerous is around. Like a person it reacts after a short delay, keeps its eyes on one
 * target for a moment instead of flicking between two, eases in and out, and looks down at a
 * zombie crawling or lying close by. Output: yaw (radians, positive = toward the character's
 * RIGHT, the same sense as a growing PZ angle) and pitch (radians, positive = down).
 */
public final class HeadLook {
    public static volatile boolean enabled = true;

    // ---- tuning ---------------------------------------------------------------------
    public static double range = 12;                         // tiles
    public static double cone = Math.toRadians(125);         // further behind: not looked at
    public static double maxStand = Math.toRadians(70), maxWalk = Math.toRadians(55), maxRun = Math.toRadians(30);
    public static double maxPitch = Math.toRadians(26), pitchFrom = 4.0, pitchFull = 1.2;   // tiles
    public static double frequencyHz = 2.4, damping = 1.0;   // critically damped: no overshoot
    public static double maxRate = Math.toRadians(260);      // rad/s: a quick glance, never a whip
    public static double reactMin = 0.12, reactMax = 0.30;   // s before the head goes to a new target
    public static double holdMin = 0.9;                      // s on one target before switching
    public static double switchRatio = 1.35;                 // a new target must be this much better

    /** One thing in view. rel = wrap(angle to it - body angle), radians. */
    public static final class Target {
        public long id;
        public double rel, dist;
        public boolean zombie, chasing, onFloor;
        public Target set(long id, double rel, double dist, boolean zombie, boolean chasing, boolean onFloor) {
            this.id = id; this.rel = rel; this.dist = dist; this.zombie = zombie; this.chasing = chasing; this.onFloor = onFloor;
            return this;
        }
    }

    public double yaw, pitch, targetYaw, targetPitch;
    private double velYaw, velPitch, held, react;
    public long current;                                     // 0 = none
    public String what = "-";
    private final Random rng;

    public HeadLook(long seed) { rng = new Random(seed); }

    public void reset() { yaw = pitch = targetYaw = targetPitch = velYaw = velPitch = held = react = 0; current = 0; what = "-"; }

    /** Something to put on the bones this frame. */
    public boolean active() { return Math.abs(yaw) > 1e-4 || Math.abs(pitch) > 1e-4; }

    /** How much a target is worth looking at (0 = never). */
    public static double score(Target t) {
        if (t == null || !(t.dist >= 0) || t.dist > range || !(Math.abs(t.rel) <= cone)) return 0;
        double s = (t.zombie ? 1.0 : 0.35) / (1 + t.dist);
        if (t.chasing) s *= 1.8;
        return s * (1 - 0.65 * Lean.smooth(0, cone, Math.abs(t.rel)));   // straight ahead counts most
    }

    /**
     * @param speed   0 standing, 1 walking, 2 running or sprinting (how far the head may turn)
     * @param allowed false eases the head back to neutral (aiming, attacking, actions, first person...)
     */
    public void update(double dt, Target[] targets, int n, int speed, boolean allowed) {
        if (!(dt > 0) || dt > 0.25) return;
        Target best = null, cur = null;
        double bestScore = 0, curScore = 0;
        if (allowed && enabled && targets != null) {
            for (int i = 0; i < Math.min(n, targets.length); i++) {
                double s = score(targets[i]);
                if (s <= 0) continue;
                if (s > bestScore) { bestScore = s; best = targets[i]; }
                if (targets[i].id == current) { cur = targets[i]; curScore = s; }
            }
        }
        held += dt;
        Target use = cur != null && (held < holdMin || curScore * switchRatio >= bestScore) ? cur : best;
        if (use == null) {
            current = 0; what = "-"; targetYaw = 0; targetPitch = 0; react = 0;
        } else {
            if (use.id != current) {
                current = use.id; held = 0;
                react = reactMin + rng.nextDouble() * (reactMax - reactMin);
                what = use.zombie ? (use.chasing ? "zombie vindo" : "zombie") : "animal";
            }
            if (react > 0) react -= dt;                       // still reacting: the head has not moved yet
            else {
                double lim = speed >= 2 ? maxRun : speed == 1 ? maxWalk : maxStand;
                targetYaw = Math.max(-lim, Math.min(lim, use.rel));
                targetPitch = use.onFloor ? maxPitch * Lean.smooth(pitchFrom, pitchFull, use.dist) : 0;
            }
        }
        double w = 2 * Math.PI * frequencyHz;
        int steps = Math.max(1, (int) Math.ceil(dt / (1.0 / 240)));
        double h = dt / steps, y0 = yaw, p0 = pitch;
        for (int i = 0; i < steps; i++) {
            velYaw += (w * w * (targetYaw - yaw) - 2 * damping * w * velYaw) * h;
            yaw += velYaw * h;
            velPitch += (w * w * (targetPitch - pitch) - 2 * damping * w * velPitch) * h;
            pitch += velPitch * h;
        }
        double step = maxRate * dt;
        if (Math.abs(yaw - y0) > step) { yaw = y0 + Math.signum(yaw - y0) * step; velYaw = Math.signum(velYaw) * Math.min(Math.abs(velYaw), maxRate); }
        if (Math.abs(pitch - p0) > step) { pitch = p0 + Math.signum(pitch - p0) * step; velPitch = Math.signum(velPitch) * Math.min(Math.abs(velPitch), maxRate); }
        yaw = Math.max(-maxStand, Math.min(maxStand, yaw));
        pitch = Math.max(0, Math.min(maxPitch, pitch));
        if (!Double.isFinite(yaw) || !Double.isFinite(pitch) || !Double.isFinite(velYaw) || !Double.isFinite(velPitch)) reset();
    }
}
