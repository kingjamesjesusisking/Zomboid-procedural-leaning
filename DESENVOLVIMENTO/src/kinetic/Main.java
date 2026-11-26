package kinetic;

/**
 * KINETIC Real Motion: ZombieBuddy entry point (javaPkgName=kinetic).
 * ZombieBuddy scans kinetic and its sub-packages for @Patch classes, but only calls kinetic.Main,
 * so this starts the three parts. Each part keeps its own Lua name (KineticTurn, KineticIdles,
 * KineticWall); one failing does not stop the others.
 */
public final class Main {
    public static final String VERSION = "0.8.2";
    private Main() { }

    public static void main(String[] args) {
        System.out.println("[KINETIC REAL MOTION] " + VERSION + " - motion + idles + wall contact + head look + walk start/stop");
        start("motion", () -> kinetic.turn.Main.main(args));
        start("idles", () -> kinetic.idle.Main.main(args));
        start("wall contact", () -> kinetic.wall.Main.main(args));
    }

    private static void start(String part, Runnable r) {
        try { r.run(); }
        catch (Throwable t) { System.out.println("[KINETIC REAL MOTION] " + part + " failed to start: " + t); }
    }
}
