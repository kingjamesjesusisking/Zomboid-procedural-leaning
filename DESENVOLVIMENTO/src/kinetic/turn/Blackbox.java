package kinetic.turn;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Motion black box (v0.3.3): the last {@link #SECONDS} seconds of every input and output
 * of the motion layer, one row per game tick. Written as CSV to Zomboid/KINETIC_logs:
 *  - by hand: Shift+F7
 *  - automatically, once per 20 s (max 8 files per session), when the upper body twists
 *    more than {@link #autoTwistDeg} against the hips, or jumps more than
 *    {@link #autoJumpDeg} in one tick. The file is written 1.5 s after the event so it
 *    shows what happened next too.
 * Measuring costs a few vector operations per frame; nothing here changes the pose.
 */
public final class Blackbox {
    public static final double SECONDS = 6;
    public static double autoTwistDeg = 70, autoJumpDeg = 25;
    /** Release builds keep recording but never write files on their own; set true for dev builds. */
    public static boolean autoSave = false;
    private static final int COLS = 32, ROWS = 1024;   // t, dt + 30 values (state is stored apart)
    // v0.6.2: head look columns. lookWhy: 0 looking/free, 1 blocked (action, vehicle...), 2 aiming,
    // 3 attacking, 4 first person, 5 idle fidget, 6 turning, 7 option off.
    private static final String HEADER = "t,dt,state,turnAround,deferredW,angle,target,gap,twist,targetTwist,guardSide,"
            + "leadYaw,leadTarget,leanRoll,leanPitch,leanGuard,inertiaActive,inertiaTriggers,inertiaAllow,"
            + "torsoSrc,torsoOut,speed,moving,controllerTurning,postureDeg,loadPct,postureUndone,"
            + "lookYaw,lookTargetYaw,lookSeen,lookWhy,nearestZombie,hipYaw";
    private static double lastNear = -1e9;

    /**
     * v0.6.2: the head look has no visible debug, so save the black box once when a zombie comes
     * close (once a minute, shares the 8-file cap): the file shows whether and why the head looked.
     */
    public static void zombieClose(double dist) {
        if (autoSave && dist < 3 && pendingAt < 0 && time - lastNear > 60 && files < 8) {
            lastNear = time;
            pendingAt = time + 1.5;
            pendingWhy = String.format(Locale.ROOT, "zombie at %.1f tiles", dist);
        }
    }

    private static final double[][] rows = new double[ROWS][COLS];
    private static final String[] states = new String[ROWS];
    private static int head, count, files;
    private static double time, lastAuto = -1e9, pendingAt = -1;
    private static String pendingWhy;
    public static String last = "";

    /** Upper body twist measured on the skeleton by LeanApply (degrees, + = chest to the right). */
    public static volatile double torsoSrc = Double.NaN, torsoOut = Double.NaN;
    private static double lastOut = Double.NaN;

    private Blackbox() { }

    /** One tick. v holds the 30 values after "state" in HEADER order. */
    public static void record(double dt, String state, double... v) {
        time += Math.max(0, dt);
        double[] r = rows[head];
        r[0] = time; r[1] = dt;
        for (int i = 0; i < v.length && i + 2 < COLS; i++) r[i + 2] = v[i];
        states[head] = state;
        head = (head + 1) % ROWS;
        if (count < ROWS) count++;

        double out = torsoOut;
        if (autoSave && Double.isFinite(out)) {
            boolean twist = Math.abs(out) > autoTwistDeg;
            boolean jump = Double.isFinite(lastOut) && Math.abs(out - lastOut) > autoJumpDeg;
            if ((twist || jump) && pendingAt < 0 && time - lastAuto > 20 && files < 8) {
                pendingAt = time + 1.5;
                pendingWhy = twist ? String.format(Locale.ROOT, "twist %.0f deg", out)
                        : String.format(Locale.ROOT, "jump %.0f deg in one tick", out - lastOut);
                lastAuto = time;
            }
        }
        lastOut = out;
        if (pendingAt >= 0 && time >= pendingAt) { pendingAt = -1; dump("auto: " + pendingWhy); }
    }

    /** Shift+F7 from Lua. */
    public static String dumpNow() { return dump("manual"); }

    private static String dump(String why) {
        try {
            String base;
            try { base = zombie.ZomboidFileSystem.instance.getCacheDir(); }
            catch (Throwable t) { base = System.getProperty("user.home") + File.separator + "Zomboid"; }
            File dir = new File(base, "KINETIC_logs");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("cannot create " + dir);
            File f = new File(dir, "motion_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".csv");
            int n = 0;
            try (PrintWriter w = new PrintWriter(new FileWriter(f))) {
                w.println("# KINETIC Motion " + Main.VERSION + " black box (" + why + "), angles in degrees");
                w.println(HEADER);
                for (int k = 0; k < count; k++) {
                    int i = (head - count + k + ROWS) % ROWS;
                    double[] r = rows[i];
                    if (time - r[0] > SECONDS) continue;
                    StringBuilder b = new StringBuilder();
                    b.append(String.format(Locale.ROOT, "%.4f,%.4f,", r[0], r[1])).append(states[i]);
                    for (int c = 2; c < COLS; c++) b.append(',').append(fmt(r[c]));
                    w.println(b);
                    n++;
                }
            }
            files++;
            last = f.getName() + " (" + why + ")";
            System.out.println("[KINETIC] black box saved: " + f.getAbsolutePath() + " - " + n + " ticks, " + why);
            return f.getAbsolutePath();
        } catch (Throwable t) {
            last = "save failed: " + t;
            System.out.println("[KINETIC] black box " + last);
            return null;
        }
    }

    private static String fmt(double v) {
        if (!Double.isFinite(v)) return "";
        if (v == Math.rint(v) && Math.abs(v) < 1e9) return Long.toString((long) v);
        return String.format(Locale.ROOT, "%.3f", v);
    }

    /**
     * Signed angle (degrees) from line a to line b seen around `up`, both projected on the
     * plane normal to up. + = b rotated toward the right of a (same sense as LeanGeom
     * yawSignTowardRight when right x up . forward > 0 is handled by the caller's sign).
     * NaN if a line is (nearly) parallel to up.
     */
    public static double yawBetween(double[] up, double[] a, double[] b) {
        double[] u = LeanGeom.normalize(up.clone());
        if (u == null) return Double.NaN;
        double[] pa = flat(a, u), pb = flat(b, u);
        if (pa == null || pb == null) return Double.NaN;
        double s = LeanGeom.dot(LeanGeom.cross(pa, pb), u), c = LeanGeom.dot(pa, pb);
        return Math.toDegrees(Math.atan2(s, c));
    }

    private static double[] flat(double[] v, double[] u) {
        double d = LeanGeom.dot(v, u);
        return LeanGeom.normalize(new double[]{v[0] - u[0] * d, v[1] - u[1] * d, v[2] - u[2] * d});
    }
}
