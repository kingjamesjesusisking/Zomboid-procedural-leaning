package kinetic.idle;

import java.util.ArrayDeque;
import java.util.Random;

/**
 * Chooses WHEN and WHICH idle fidget to play: pure logic, no engine calls (unit-testable).
 *
 * Vanilla (IsoPlayer.updateExt) fires a moodle fidget roughly every couple of minutes.
 * KINETIC Idles adds a lively layer on top: after a random stretch of standing idle the
 * character scratches its head, shifts weight, looks around... weighted by context
 * (tired -> stretch / rub eyes, hot -> wipe brow / pull collar, heavy load -> shift weight)
 * and never the same one twice in a row.
 */
public final class IdleDirector {
    /** One playable idle. Ids must match the Ext value of an AnimSet node in player/ext. */
    public static final class Idle {
        public final String id;
        public final double weight;
        public final Tag[] boosts;
        /** v0.6.0 state idle: only when one of these tags is active (null = always possible). */
        public final Tag[] requires;
        Idle(String id, double weight, Tag... boosts) { this(id, weight, null, boosts); }
        private Idle(String id, double weight, Tag[] requires, Tag[] boosts) { this.id = id; this.weight = weight; this.requires = requires; this.boosts = boosts; }
        /** A state idle: a vanilla Ext fidget that only plays in that state. */
        static Idle when(String id, double weight, Tag... requires) { return new Idle(id, weight, requires, new Tag[0]); }
        public boolean isState() { return requires != null; }
    }

    /**
     * Context. HEAVY_WEAPON is not a mood: the vanilla Ext fidgets have no heavy-weapon clip
     * (their _heavy nodes are empty), so state idles are skipped while one is held.
     */
    public enum Tag { TIRED, HOT, COLD, STRESSED, HEAVY_LOAD, PAIN, WET, HUNGRY, SICK, BORED, PANIC, HEAVY_WEAPON }

    public static final Idle[] CATALOG = {
        new Idle("KIN_ScratchHead", 3.0, Tag.STRESSED),
        new Idle("KIN_ShiftWeight", 3.0, Tag.HEAVY_LOAD, Tag.BORED),
        new Idle("KIN_LookAround1", 2.5, Tag.PANIC),
        new Idle("KIN_LookAround2", 2.5, Tag.PANIC),
        new Idle("KIN_Stretch", 1.5, Tag.TIRED, Tag.BORED),
        new Idle("KIN_RubEyes", 1.0, Tag.TIRED, Tag.PAIN),
        new Idle("KIN_WipeBrow", 0.6, Tag.HOT),
        new Idle("KIN_Collar", 1.0, Tag.HOT, Tag.STRESSED),
        new Idle("KIN_ChewNails", 1.2, Tag.STRESSED, Tag.PANIC), // v0.1.1 (vanilla Ext05 fidget)
        new Idle("KIN_LookAround3", 2.0, Tag.PANIC),            // v0.1.1 (vanilla Ext03 fidget)
        new Idle("KIN_Mocap01", 2.0),                           // v0.3.0: first mocap take
        // v0.6.0 state idles: vanilla Ext fidgets (each has its own 2H / rifle variants), played
        // only in their state. Weight 6 against ~22 for everything else: when cold, about one
        // fidget in four is a shiver.
        Idle.when("Shiver", 6.0, Tag.COLD),                     // rub the arms, shiver
        Idle.when("Yawn", 5.0, Tag.TIRED),
        Idle.when("PainStomach2", 4.0, Tag.HUNGRY),             // hand on the belly
        Idle.when("PainStomach1", 4.0, Tag.SICK),
        Idle.when("WipeHead", 3.0, Tag.WET),                    // water off the head
        Idle.when("WipeTorso1", 2.5, Tag.WET),                  // brush the wet clothes
        Idle.when("WipeTorso2", 2.5, Tag.WET),
    };

    /** Mod Options (v0.6.0): state idles on/off. */
    public static volatile boolean stateIdles = true;

    // ---- tuning (real seconds) -----------------------------------------
    public static double firstMin = 12, firstMax = 30;   // standing still -> first fidget
    public static double nextMin = 18, nextMax = 45;     // between fidgets while still idle
    public static double boostFactor = 3.0;              // weight multiplier per matching tag
    public static int noRepeat = 2;                      // last N idles are excluded

    private final Random rng;
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private double idleTime, due = Double.NaN;
    private boolean playedThisStretch;
    public String last;
    public long played;

    public IdleDirector(long seed) { rng = new Random(seed); }

    /** Player moved / acted / was interrupted: the idle stretch starts again. */
    public void interrupt() { idleTime = 0; due = Double.NaN; playedThisStretch = false; }

    /** A state reaction just played: the next ordinary fidget waits at least `s` more. */
    public void postpone(double s) { if (!Double.isNaN(due)) due = Math.max(due, idleTime + s); playedThisStretch = true; }

    public double secondsUntilNext() { return Double.isNaN(due) ? Double.NaN : Math.max(0, due - idleTime); }

    /**
     * @param dt        real seconds since last call
     * @param eligible  standing idle, nothing dangerous around, idle node active
     * @param context   tags active right now (may be empty)
     * @return idle id to play now, or null
     */
    public String update(double dt, boolean eligible, java.util.Set<Tag> context) {
        if (!eligible || !(dt > 0) || dt > 1) { if (!eligible) interrupt(); return null; }
        idleTime += dt;
        if (Double.isNaN(due)) due = idleTime + (playedThisStretch ? range(nextMin, nextMax) : range(firstMin, firstMax));
        if (idleTime < due) return null;
        String id = pick(context);
        due = idleTime + range(nextMin, nextMax);
        playedThisStretch = true;
        if (id != null) {
            history.addLast(id);
            while (history.size() > noRepeat) history.removeFirst();
            last = id;
            played++;
        }
        return id;
    }

    /** Force one now (debug key). */
    public String pickNow(java.util.Set<Tag> context) {
        String id = pick(context);
        if (id != null) { history.addLast(id); while (history.size() > noRepeat) history.removeFirst(); last = id; played++; }
        due = idleTime + range(nextMin, nextMax);
        return id;
    }

    String pick(java.util.Set<Tag> context) {
        double total = 0;
        double[] w = new double[CATALOG.length];
        for (int i = 0; i < CATALOG.length; i++) {
            Idle idle = CATALOG[i];
            if (history.contains(idle.id)) continue;
            if (idle.isState() && (!stateIdles || context.contains(Tag.HEAVY_WEAPON) || !any(context, idle.requires))) continue;
            double weight = idle.weight;
            for (Tag t : idle.boosts) if (context.contains(t)) weight *= boostFactor;
            w[i] = weight;
            total += weight;
        }
        if (total <= 0) return null;
        double r = rng.nextDouble() * total;
        for (int i = 0; i < CATALOG.length; i++) {
            r -= w[i];
            if (w[i] > 0 && r < 0) return CATALOG[i].id;
        }
        for (int i = CATALOG.length - 1; i >= 0; i--) if (w[i] > 0) return CATALOG[i].id;
        return null;
    }

    private static boolean any(java.util.Set<Tag> context, Tag[] tags) {
        for (Tag t : tags) if (context.contains(t)) return true;
        return false;
    }

    private double range(double a, double b) { return a + rng.nextDouble() * (b - a); }
}
