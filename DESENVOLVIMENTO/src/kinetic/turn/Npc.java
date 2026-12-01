package kinetic.turn;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import zombie.characters.IsoPlayer;
import zombie.characters.IsoZombie;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.iso.IsoCell;
import zombie.iso.LosUtil;
import zombie.network.GameClient;
import zombie.network.GameServer;

/**
 * v0.8.0 (author 2026-11-20: "kinetic ativado = NPC usa"): NPC survivors (other mods' IsoPlayer bodies, single
 * player) get the lean, upper-body lead, load posture, head look and hand on wall too. KINETIC does not know any
 * NPC mod: an NPC is any IsoPlayer that is not a local player, alive, within NEAR tiles of player 0.
 *
 * How: all of KINETIC's per-character state lives in statics (it was written for one player). Each NPC gets its own
 * copy of those statics (a context); around that NPC's update and its bone hooks the context is swapped in, the
 * normal code runs, and the player's context is put back. Swaps only happen on the game-update thread, and any
 * error turns the NPC support off without touching the player's motion.
 */
public final class Npc {
    private Npc() { }

    public static volatile boolean enabled = true;
    /** NPCs farther than this from you get nothing (and their context is dropped). */
    public static final float NEAR = 25f;
    /** The NPC whose context is loaded right now (WallContact.update lets it through). */
    public static volatile IsoPlayer current;
    /** The thread that runs the characters' updates (recorded on the player's update). */
    static volatile Thread game;
    static String status = "waiting";

    /** Every per-character static, by class (Main, LeanApply, WallContact, WallApply, Blackbox torso values). */
    public static final String[][] FIELDS = {
        { "kinetic.turn.Main", "posture", "look", "lookBuf", "lookSeen", "lookQuiet", "lookWhy", "nearestZombie", "player",
            "lean", "leanPlayer", "leanReason", "lead", "bodyTurning", "lastBodyAngle", "bodyRate", "recGap", "recState",
            "recTurnAround", "recValid", "motionDt", "twistGuard", "guardEligible", "leanNeutral", "savedTarget",
            "guardedTarget", "targetGuarded", "inertiaAllow", "inertiaSettle", "turnFade", "reverseFade" },
        { "kinetic.turn.LeanApply", "bound", "rejected", "leanIdx", "leadIdx", "lThigh", "rThigh", "lFoot", "lToe", "head",
            "pelvis", "spine1", "lArm", "rArm", "inertiaMask", "src", "out", "sign", "bodyInfoAt", "status", "inertia", "geom",
            "postureIdx", "postureGuard", "postureMat", "lastHipYaw" },
        { "kinetic.wall.WallContact", "logic", "in", "raw", "merged", "hit", "anim", "reason", "snap", "slotType", "slotDist",
            "player", "primed", "lastX", "lastY", "speed", "scanAt", "scanCell", "scanX", "scanY", "scanZ" },
        { "kinetic.wall.WallApply", "bound", "rejected", "bip01", "head", "lThigh", "rThigh", "lFoot", "rFoot", "lToe", "neck",
            "upper", "fore", "hand", "f0", "f1", "sign", "forwardSign", "palmSign", "status", "handStatus", "up", "right", "fwd" },
        { "kinetic.turn.Blackbox", "torsoSrc", "torsoOut" },
    };

    static Field[] fields;
    /** Per field: how to copy it without boxing (0 object, 1 double, 2 float, 3 long, 4 int, 5 boolean, 6 other primitive). */
    static byte[] kinds;
    static boolean broken;

    /**
     * v0.8.1: one character's copy of the statics. Reused: 0.8.0 made a new Object[] and boxed every number on each
     * swap (~6 swaps per NPC per frame); JFR in a city (2026-11-21) put KINETIC at the top of the garbage made.
     */
    static final class Ctx {
        final long[] bits;
        final Object[] refs;
        Ctx() { bits = new long[fields.length]; refs = new Object[fields.length]; }
        Object ref(int i) { return refs[i]; }
    }

    /** The player's statics while an NPC's are swapped in (game thread only, never nested). */
    static Ctx playerScratch;

    static final IdentityHashMap<IsoPlayer, Ctx> ctx = new IdentityHashMap<>();
    static final IdentityHashMap<AnimationPlayer, IsoPlayer> byAnim = new IdentityHashMap<>();
    static final IdentityHashMap<IsoPlayer, Seen> seen = new IdentityHashMap<>();
    static long purgeAt;

    /** Resolves the field list once. Missing or final field = NPC support off (logged), the player is not affected. */
    public static boolean ready() {
        if (broken) return false;
        if (fields != null) return true;
        try {
            List<Field> l = new ArrayList<>();
            for (String[] c : FIELDS) {
                Class<?> k = Class.forName(c[0]);
                for (int i = 1; i < c.length; i++) {
                    Field f = k.getDeclaredField(c[i]);
                    int m = f.getModifiers();
                    if (!Modifier.isStatic(m) || Modifier.isFinal(m)) throw new IllegalStateException(c[0] + "." + c[i] + " must be static and not final");
                    f.setAccessible(true);
                    l.add(f);
                }
            }
            fields = l.toArray(new Field[0]);
            kinds = new byte[fields.length];
            for (int i = 0; i < fields.length; i++) {
                Class<?> t = fields[i].getType();
                kinds[i] = (byte) (!t.isPrimitive() ? 0 : t == double.class ? 1 : t == float.class ? 2 : t == long.class ? 3
                    : t == int.class ? 4 : t == boolean.class ? 5 : 6);
            }
            playerScratch = new Ctx();
            status = "ready (" + fields.length + " fields per NPC)";
            System.out.println("[KINETIC] NPC support " + status);
            return true;
        } catch (Throwable t) {
            off("field list: " + t);
            return false;
        }
    }

    static void off(String why) {
        if (broken) return;
        broken = true;
        status = "OFF: " + why;
        ctx.clear(); byAnim.clear(); seen.clear();
        System.out.println("[KINETIC] NPC support disabled (the player is not affected): " + why);
    }

    /** Copies the statics into c (no allocation, no boxing). */
    static void capture(Ctx c) throws IllegalAccessException {
        long[] b = c.bits;
        Object[] r = c.refs;
        for (int i = 0; i < fields.length; i++) {
            Field f = fields[i];
            switch (kinds[i]) {
                case 0 -> r[i] = f.get(null);
                case 1 -> b[i] = Double.doubleToRawLongBits(f.getDouble(null));
                case 2 -> b[i] = Float.floatToRawIntBits(f.getFloat(null));
                case 3 -> b[i] = f.getLong(null);
                case 4 -> b[i] = f.getInt(null);
                case 5 -> b[i] = f.getBoolean(null) ? 1 : 0;
                default -> r[i] = f.get(null); // short/byte/char: none today
            }
        }
    }

    static void load(Ctx c) throws IllegalAccessException {
        long[] b = c.bits;
        Object[] r = c.refs;
        for (int i = 0; i < fields.length; i++) {
            Field f = fields[i];
            switch (kinds[i]) {
                case 0 -> f.set(null, r[i]);
                case 1 -> f.setDouble(null, Double.longBitsToDouble(b[i]));
                case 2 -> f.setFloat(null, Float.intBitsToFloat((int) b[i]));
                case 3 -> f.setLong(null, b[i]);
                case 4 -> f.setInt(null, (int) b[i]);
                case 5 -> f.setBoolean(null, b[i] != 0);
                default -> f.set(null, r[i]);
            }
        }
    }

    /** A brand new context: the player's statics saved aside, every class reset, captured, the player's put back. */
    static Ctx fresh() throws IllegalAccessException {
        Ctx mine = new Ctx();
        capture(mine);
        try {
            Main.resetPerCharacter();
            LeanApply.resetPerCharacter();
            kinetic.wall.WallContact.resetPerCharacter();
            kinetic.wall.WallApply.resetPerCharacter();
            Blackbox.torsoSrc = Double.NaN;
            Blackbox.torsoOut = Double.NaN;
            Ctx npc = new Ctx();
            capture(npc);
            return npc;
        } finally {
            load(mine);
        }
    }

    // ------------------------------------------------------------------ who

    /** Pure rule (tested): an NPC near you in single player. */
    public static boolean eligible(boolean on, boolean multiplayer, boolean localPlayer, boolean dead, double dist) {
        return on && !multiplayer && !localPlayer && !dead && dist <= NEAR;
    }

    public static boolean eligible(IsoPlayer p) {
        IsoPlayer me = IsoPlayer.players[0];
        if (p == null || me == null) return false;
        boolean local = false;
        for (IsoPlayer q : IsoPlayer.players) if (q == p) { local = true; break; }
        return eligible(enabled && !broken, GameClient.client || GameServer.server, local, p.isDead(),
            Math.hypot(p.getX() - me.getX(), p.getY() - me.getY()));
    }

    // ------------------------------------------------------------------ hooks

    /** IsoPlayer.postupdate of a non-player character (Main.beforePost). */
    public static void post(IsoPlayer p) {
        if (!eligible(p)) { drop(p); return; }
        if (!ready() || Thread.currentThread() != game) return;
        Ctx player = null;
        Snapshot cfg = new Snapshot();
        try {
            Ctx mine = ctx.get(p);
            if (mine == null) {
                mine = fresh();
                ctx.put(p, mine);
                System.out.println("[KINETIC] NPC " + p.getUsername() + " gets the motion layers (" + ctx.size() + " near you)");
            }
            capture(playerScratch);
            player = playerScratch;
            load(mine);
            current = p;
            Main.npcUpdate(p);
            kinetic.wall.WallContact.update(p);
            capture(mine);
            if (p.hasAnimationPlayer()) byAnim.put(p.getAnimationPlayer(), p);
        } catch (Throwable t) {
            off("update of " + p.getUsername() + ": " + t);
            t.printStackTrace();
        } finally {
            current = null;
            restore(player);
            cfg.check("update");
        }
    }

    /** AnimationPlayer.applyBoneReParenting (TurnPatches.LeanBones): lean, lead, posture, head look on the bones. */
    public static void leanBones(AnimationPlayer a) {
        if (a == Main.leanPlayer) { LeanApply.apply(a); return; }
        runFor(a, true);
    }

    /** AnimationPlayer.updateModelTransforms (WallPatches.Pose): hand on wall. */
    public static void wallPose(AnimationPlayer a) {
        if (a == kinetic.wall.WallContact.anim) { kinetic.wall.WallApply.apply(a); return; }
        runFor(a, false);
    }

    static void runFor(AnimationPlayer a, boolean lean) {
        if (broken || fields == null || a == null || Thread.currentThread() != game) return;
        IsoPlayer p = byAnim.get(a);
        if (p == null) return;
        Ctx mine = ctx.get(p);
        if (mine == null) { byAnim.remove(a); return; }
        Ctx player = null;
        Snapshot cfg = new Snapshot();
        try {
            capture(playerScratch);
            player = playerScratch;
            load(mine);
            current = p;
            if (lean) LeanApply.apply(a); else kinetic.wall.WallApply.apply(a);
            capture(mine);
        } catch (Throwable t) {
            off((lean ? "bones" : "wall") + " of " + p.getUsername() + ": " + t);
            t.printStackTrace();
        } finally {
            current = null;
            restore(player);
            cfg.check(lean ? "bones" : "wall");
        }
    }

    static void restore(Ctx player) {
        if (player == null) return;
        try { load(player); } catch (Throwable t) { off("restore: " + t); }
    }

    /**
     * KINETIC's own error handling switches a whole layer off (lean / lead / inertia / head look / wall) for everyone.
     * If that happened inside an NPC, the player's switches come back on and only the NPC support goes off.
     */
    static final class Snapshot {
        final boolean inertia = Main.inertiaEnabled, lead = Main.leadEnabled, lean = Main.leanEnabled, look = HeadLook.enabled,
            wall = kinetic.wall.WallContact.enabled;

        void check(String where) {
            boolean lost = (inertia && !Main.inertiaEnabled) || (lead && !Main.leadEnabled) || (lean && !Main.leanEnabled)
                || (look && !HeadLook.enabled) || (wall && !kinetic.wall.WallContact.enabled);
            if (!lost) return;
            Main.inertiaEnabled = inertia; Main.leadEnabled = lead; Main.leanEnabled = lean; HeadLook.enabled = look;
            kinetic.wall.WallContact.enabled = wall;
            off("a layer failed on an NPC (" + where + "), the player's switches restored");
        }
    }

    // ------------------------------------------------------------------ housekeeping

    static void drop(IsoPlayer p) {
        if (ctx.remove(p) == null) return;
        seen.remove(p);
        byAnim.values().removeIf(q -> q == p);
    }

    /** From the player's update, every 2 s: contexts of NPCs that died, left or walked away. */
    static void purge() {
        long now = System.currentTimeMillis();
        if (now < purgeAt || ctx.isEmpty()) return;
        purgeAt = now + 2000;
        Iterator<IsoPlayer> it = ctx.keySet().iterator();
        while (it.hasNext()) {
            IsoPlayer p = it.next();
            if (!eligible(p) || p.getCurrentSquare() == null) {
                it.remove();
                seen.remove(p);
                byAnim.values().removeIf(q -> q == p);
            }
        }
    }

    // ------------------------------------------------------------------ what an NPC sees (head look targets)

    static final class Seen { long at; final ArrayList<IsoZombie> list = new ArrayList<>(); }

    /** The NPC's own "spotted list": zombies within HeadLook.range on its floor with a clear line, every 250 ms. */
    static List<IsoZombie> seen(IsoPlayer p) {
        Seen s = seen.computeIfAbsent(p, k -> new Seen());
        long now = System.currentTimeMillis();
        if (now - s.at < 250) return s.list;
        s.at = now;
        s.list.clear();
        IsoCell cell = p.getCell();
        if (cell == null) return s.list;
        double r = HeadLook.range;
        ArrayList<IsoZombie> zs = cell.getZombieList();
        for (int i = 0; i < zs.size() && s.list.size() < 24; i++) {
            IsoZombie z = zs.get(i);
            if (z == null || z.isDead() || Math.abs(z.getZ() - p.getZ()) > 0.9) continue;
            double d = Math.hypot(z.getX() - p.getX(), z.getY() - p.getY());
            if (d > r) continue;
            LosUtil.TestResults t = LosUtil.lineClear(cell, (int) p.getX(), (int) p.getY(), (int) p.getZ(), (int) z.getX(), (int) z.getY(), (int) z.getZ(), false);
            if (t == LosUtil.TestResults.Clear || t == LosUtil.TestResults.ClearThroughOpenDoor || t == LosUtil.TestResults.ClearThroughWindow) s.list.add(z);
        }
        return s.list;
    }

    public static String info() { return "KINETIC NPC " + status + " | " + ctx.size() + " NPC(s) near you"; }

    /**
     * Build-time self check (NpcTest): every field resolves, a fresh NPC context leaves the player's objects in
     * place, has its own objects, and swapping it in and out gives the player's state back. "" = OK.
     */
    public static String selfCheck() {
        try {
            if (!ready()) return "not ready: " + status;
            Lean playerLean = Main.lean;
            LeanGeom playerGeom = (LeanGeom) fieldOf("kinetic.turn.LeanApply", "geom").get(null);
            Ctx npc = fresh();
            if (Main.lean != playerLean) return "fresh() replaced the player's lean";
            int iLean = indexOf("kinetic.turn.Main", "lean"), iGeom = indexOf("kinetic.turn.LeanApply", "geom");
            if (npc.ref(iLean) == playerLean || npc.ref(iGeom) == playerGeom) return "the NPC context shares the player's objects";
            // v0.8.1: primitives (doubles, ints, booleans) must survive the swap exactly, without boxing
            double torso = Blackbox.torsoSrc;
            Blackbox.torsoSrc = 12.5;
            Ctx player = new Ctx();
            capture(player);
            load(npc);
            if (Main.lean != npc.ref(iLean)) return "load() did not swap the NPC in";
            if (!Double.isNaN(Blackbox.torsoSrc)) return "the NPC's double did not swap in (" + Blackbox.torsoSrc + ")";
            load(player);
            if (Main.lean != playerLean) return "the player's state did not come back";
            if (Blackbox.torsoSrc != 12.5) return "the player's double did not come back (" + Blackbox.torsoSrc + ")";
            Blackbox.torsoSrc = torso;
            return "";
        } catch (Throwable t) {
            return "error: " + t;
        }
    }

    static Field fieldOf(String cls, String name) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static int indexOf(String cls, String name) {
        for (int i = 0; i < fields.length; i++)
            if (fields[i].getName().equals(name) && fields[i].getDeclaringClass().getName().equals(cls)) return i;
        return -1;
    }
}
