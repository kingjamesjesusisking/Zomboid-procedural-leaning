package kinetic.idle;

import java.util.List;
import java.util.Random;

/**
 * v0.2.0 state reactions (pure logic, unit-tested; Main feeds it from the engine).
 *
 * 1) RECOVER - stopping while the endurance moodle is at level 3 or worse (Excessive Exertion /
 *    Exhausted): hands on the knees (vanilla Bob_EmoteBentDouble, our looped node
 *    KIN_HandsOnKnees), held 2-6 s (longer the lower the endurance), then back to idle (Main
 *    reports ExtFinishing). v0.8.6: the moodle level is the only trigger (was: seconds of running);
 *    at most one every recoverCooldown seconds.
 * 2) WOUND   - standing still with an injury: the free hand holds the hurt spot, using the
 *    vanilla pain fidgets (ext PainArmR, PainLegL, ...). Only when the hand that grabs is
 *    empty. Repeats every 15-35 s while the injury lasts.
 * Priority: recover > wound > ordinary fidgets.
 */
public final class StateReactions {
    // ---- options ---------------------------------------------------------
    public static boolean recoverEnabled = true, woundEnabled = true;

    // ---- tuning (real seconds) ---------------------------------------------
    /** Endurance moodle level needed (vanilla: 3 Excessive Exertion, 4 Exhausted). */
    public static int exhaustionMin = 3;
    /** Real seconds between two recoveries (stop, step, stop does not repeat it). */
    public static double recoverCooldown = 20;
    /** Hold length scale: seconds of running (sprint counts double) that give the longest hold. */
    public static double exertionLow = 2.0;
    /** Window after stopping in which the recovery may start. */
    public static double stopMin = 0.25, stopMax = 2.5;
    public static double holdMin = 2.0, holdMax = 6.0;
    public static double woundFirstMin = 5, woundFirstMax = 10, woundNextMin = 15, woundNextMax = 35;

    public enum Action { NONE, PLAY_RECOVER, END_RECOVER, PLAY_WOUND }

    /** Per-tick inputs. */
    public static final class In {
        public double dt;
        public boolean moving, running, sprinting;
        /** Standing idle, nothing around, Main's gate open (false while our ext plays). */
        public boolean idleOk;
        /** Main's state is "ext" (a fidget, ours or vanilla, is playing). */
        public boolean inExt;
        public boolean danger;
        public double endurance = 1;           // 0..1, 1 = rested
        public int exhaustion;                 // endurance moodle level 0..4
        public boolean twoHanded;              // two-handed item / firearm in the hands
        public boolean leftFree, rightFree;
        public List<Wound> wounds;             // may be null
    }

    /** An injured body part. part = BodyPartType name (Hand_L, UpperLeg_R, ...). */
    public static final class Wound {
        public final String part; public final double score;
        public Wound(String part, double score) { this.part = part; this.score = score; }
    }

    // ---- state -----------------------------------------------------------------
    public double exertion, sinceStop = 99, holdLeft, recoverAge, sinceRecover = 99;
    public boolean recovering;
    private double woundIdle, woundDue = Double.NaN;
    private boolean headAlt, stomachAlt;
    public String woundExt;                    // what PLAY_WOUND plays
    public double lastHold;
    private final Random rng;

    public StateReactions(long seed) { rng = new Random(seed); }

    public void reset() {
        exertion = 0; sinceStop = 99; holdLeft = 0; recovering = false; recoverAge = 0; sinceRecover = 99;
        woundIdle = 0; woundDue = Double.NaN;
    }

    public Action update(In in) {
        double dt = in.dt;
        if (!(dt > 0) || dt > 1) return Action.NONE;

        // ---- exertion bookkeeping ----
        sinceRecover = Math.min(sinceRecover + dt, 999);
        if (in.moving && (in.running || in.sprinting)) {
            exertion += dt * (in.sprinting ? 2 : 1);
            exertion = Math.min(exertion, 60);
            sinceStop = 0;
        } else if (in.moving && in.exhaustion >= exhaustionMin) {
            sinceStop = 0;                                              // exhausted: walking then stopping counts too
        } else {
            if (in.moving) exertion = Math.max(0, exertion - 0.3 * dt);   // walking it off
            sinceStop += dt;
            if (sinceStop > stopMax && !recovering) exertion = 0;      // missed the window: forget
        }

        // ---- a recovery in progress ----
        if (recovering) {
            holdLeft -= dt;
            recoverAge += dt;
            boolean left = recoverAge > 0.5 && !in.inExt;                 // vanilla left the ext state (moved, aimed, hit...)
            if (left) { recovering = false; return Action.NONE; }
            if (holdLeft <= 0 || in.danger || in.moving || !recoverEnabled) {
                recovering = false;
                return Action.END_RECOVER;
            }
            return Action.NONE;
        }

        // ---- start a recovery ----
        boolean tired = in.exhaustion >= exhaustionMin && sinceRecover >= recoverCooldown;
        if (recoverEnabled && in.idleOk && !in.twoHanded && tired && sinceStop >= stopMin && sinceStop <= stopMax) {
            double fatigue = Math.max(0, Math.min(1, 1 - in.endurance));
            double hold = holdMin + (holdMax - holdMin) * Math.max(fatigue * 1.6, Math.min(1, (exertion - exertionLow) / 25));
            holdLeft = lastHold = Math.max(holdMin, Math.min(holdMax, hold));
            recovering = true;
            recoverAge = 0;
            sinceRecover = 0;
            exertion = 0;
            woundIdle = 0; woundDue = Double.NaN;                          // the wound waits its turn
            return Action.PLAY_RECOVER;
        }

        // ---- hold a wound ----
        String ext = woundEnabled ? pickWound(in) : null;
        if (ext == null || !in.idleOk) {
            if (!in.inExt) { woundIdle = 0; woundDue = Double.NaN; }   // our own fidget is not an interruption
            return Action.NONE;
        }
        woundIdle += dt;
        if (Double.isNaN(woundDue)) woundDue = woundIdle + range(woundFirstMin, woundFirstMax);
        if (woundIdle < woundDue) return Action.NONE;
        woundDue = woundIdle + range(woundNextMin, woundNextMax);
        woundExt = alternate(ext);
        return Action.PLAY_WOUND;
    }

    /** Worst wound whose grabbing hand is free; null if none. */
    String pickWound(In in) {
        if (in.wounds == null || in.wounds.isEmpty()) return null;
        String best = null; double bestScore = 0;
        for (Wound w : in.wounds) {
            String[] m = map(w.part);
            if (m == null || !(w.score > 0)) continue;
            boolean free = "L".equals(m[1]) ? in.leftFree : in.rightFree;
            if (!free || (in.twoHanded)) continue;
            if (w.score > bestScore) { bestScore = w.score; best = m[0]; }
        }
        return best;
    }

    /**
     * Body part -> {vanilla ext value, hand that does the grabbing}. Measured on the clips
     * (hand-to-bone distance over the clip): PainRightArm = LEFT hand on the right upper arm,
     * PainRightHand = the hurt hand itself held to the chest, PainLegL = left hand on the left
     * thigh, PainHead / PainStomach / PainTorso = left hand.
     */
    public static String[] map(String part) {
        if (part == null) return null;
        switch (part) {
            case "UpperArm_R": case "ForeArm_R": return new String[]{"PainArmR", "L"};
            case "UpperArm_L": case "ForeArm_L": return new String[]{"PainArmL", "R"};
            case "Hand_R": return new String[]{"PainHandR", "R"};
            case "Hand_L": return new String[]{"PainHandL", "L"};
            case "UpperLeg_L": case "LowerLeg_L": case "Foot_L": return new String[]{"PainLegL", "L"};
            case "UpperLeg_R": case "LowerLeg_R": case "Foot_R": return new String[]{"PainLegR", "R"};
            case "Head": case "Neck": return new String[]{"PainHead", "L"};
            case "Torso_Lower": case "Groin": return new String[]{"PainStomach", "L"};
            case "Torso_Upper": return new String[]{"PainTorso", "L"};
            default: return null;
        }
    }

    /** Vanilla has two head and two stomach clips: alternate them. */
    private String alternate(String ext) {
        if ("PainHead".equals(ext)) { headAlt = !headAlt; return headAlt ? "PainHead1" : "PainHead2"; }
        if ("PainStomach".equals(ext)) { stomachAlt = !stomachAlt; return stomachAlt ? "PainStomach1" : "PainStomach2"; }
        return ext;
    }

    private double range(double a, double b) { return a + rng.nextDouble() * (b - a); }
}
