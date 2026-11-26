package kinetic.turn;

/**
 * Reversal guard (pure math, unit-tested; no engine types).
 *
 * Vanilla picks the side of every turn from the SHORTEST angle to the target:
 *   interpolateBodyAngle: targetTwistAngle = getClosestAngle(angle, targetAngle)
 *   turn_run_180L / turn_walk_180L / turn_idle_180L / turn_aim_180L: targetTwist LESS 0
 * With the target ~180 degrees behind (W+D -> S+A, fast mouse flick backwards) that sign
 * flips on any jitter, so the turn-around animation swaps L <-> R mid-turn and the torso
 * twist jumps from one side to the other.
 *
 * Fix: once a turn has a side, keep it while the gap is beyond {@link #from}. The guarded
 * target is the real target seen "the long way round" (capped at {@link #hold}), so the
 * body keeps turning the way it already goes and reaches the real target anyway.
 * Below {@link #from} nothing is changed; when settled the side is forgotten.
 */
public final class TwistGuard {
    public static double from = Math.toRadians(150);
    public static double hold = Math.toRadians(172);
    public static double settle = Math.toRadians(3);

    /** +1 = turning toward a growing PZ angle (right), -1 = left, 0 = no turn in progress. */
    public int side;
    public long hits;

    public void release() { side = 0; }

    /** Updates the committed side and returns the target vanilla should use. */
    public double guard(double angle, double target) {
        if (!Double.isFinite(angle) || !Double.isFinite(target)) return target;
        double raw = TurnController.difference(angle, target), mag = Math.abs(raw);
        int s = raw >= 0 ? 1 : -1;
        if (mag <= from) { side = mag > settle ? s : 0; return target; }
        if (side == 0) side = s;
        if (s == side) return target;
        hits++;
        return TurnController.wrap(angle + side * Math.min(2 * Math.PI - mag, hold));
    }

    /** Signed gap on the committed side (read only, never capped): what is really left to turn. */
    public double gap(double angle, double target) {
        if (!Double.isFinite(angle) || !Double.isFinite(target)) return 0;
        double raw = TurnController.difference(angle, target), mag = Math.abs(raw);
        if (mag <= from || side == 0 || (raw >= 0 ? 1 : -1) == side) return raw;
        return side * (2 * Math.PI - mag);
    }
}
