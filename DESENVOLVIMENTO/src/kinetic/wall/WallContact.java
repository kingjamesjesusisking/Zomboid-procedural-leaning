/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  me.zed_0xff.zombie_buddy.Exposer
 *  zombie.GameTime
 *  zombie.characters.IsoPlayer
 *  zombie.core.skinnedmodel.animation.AnimationPlayer
 *  zombie.inventory.InventoryItem
 *  zombie.iso.IsoCell
 *  zombie.iso.IsoGridSquare
 *  zombie.network.GameClient
 *  zombie.network.GameServer
 */
package kinetic.wall;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import kinetic.wall.WallApply;
import kinetic.wall.WallLogic;
import kinetic.wall.WallMath;
import me.zed_0xff.zombie_buddy.Exposer;
import zombie.GameTime;
import zombie.characters.IsoPlayer;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.inventory.InventoryItem;
import zombie.iso.IsoCell;
import zombie.iso.IsoGridSquare;
import zombie.network.GameClient;
import zombie.network.GameServer;

public final class WallContact {
    public static final String VERSION = "0.1.3";
    public static WallLogic logic = new WallLogic(); // v0.8.0: per character (kinetic.turn.Npc swaps it)
    private static WallLogic.In in = new WallLogic.In();
    private static List<WallMath.Edge> raw = new ArrayList<WallMath.Edge>();
    private static List<WallMath.Edge> merged = new ArrayList<WallMath.Edge>();
    private static WallMath.Hit hit = new WallMath.Hit();
    public static volatile boolean enabled = true;
    public static volatile AnimationPlayer anim;
    public static String reason;
    public static long scans;
    public static volatile Snap snap;
    private static int[] slotType;
    private static double[] slotDist;
    private static IsoPlayer player;
    private static boolean primed;
    private static double lastX;
    private static double lastY;
    private static double speed;
    private static long scanAt;
    private static IsoCell scanCell;
    private static int scanX,scanY,scanZ;

    private WallContact() {
    }

    /** v0.8.0 NPC support: fresh per-character state (kinetic.turn.Npc.fresh). enabled / scans stay global. */
    public static void resetPerCharacter() {
        logic = new WallLogic(); in = new WallLogic.In(); raw = new ArrayList<WallMath.Edge>(); merged = new ArrayList<WallMath.Edge>();
        hit = new WallMath.Hit(); anim = null; reason = "waiting for player"; snap = new Snap();
        slotType = new int[4]; slotDist = new double[4];
        player = null; primed = false; lastX = 0; lastY = 0; speed = 0; scanAt = 0; scanCell = null; scanX = 0; scanY = 0; scanZ = 0;
    }

    public static void main(String[] stringArray) {
        Exposer.exposeClass(WallContact.class, (String)"KineticWall");
        System.out.println("[KINETIC WALL] " + VERSION + " - edge flags + hand on wall (visual only)");
    }

    /** Lua (Mod Options): hand on wall, also while walking, also with items. */
    public static void configure(boolean hand, boolean walking, boolean items) {
        WallLogic.handEnabled = hand;
        WallLogic.handWhileWalking = walking;
        WallLogic.allowWithItems = items;
        System.out.println("[KINETIC WALL] options: hand " + hand + ", while walking " + walking + ", with items " + items);
    }

    public static boolean toggle() {
        boolean bl = enabled = !enabled;
        if (!enabled) {
            logic.reset();
            WallContact.publish();
        }
        return enabled;
    }

    public static void update(IsoPlayer isoPlayer) {
        try {
            double d;
            // v0.8.0: the player (Lua OnPlayerUpdate), or an NPC inside its own context (kinetic.turn.Npc.post)
            if (isoPlayer == null || (isoPlayer != IsoPlayer.players[0] && isoPlayer != kinetic.turn.Npc.current)) {
                return;
            }
            if (isoPlayer != player) {
                player = isoPlayer;
                primed = false;
                logic.reset();
            }
            anim = isoPlayer.hasAnimationPlayer() ? isoPlayer.getAnimationPlayer() : null;
            double d2 = GameTime.getInstance().getRealworldSecondsSinceLastUpdate();
            if (!enabled || anim == null) {
                logic.reset();
                WallContact.publish();
                reason = enabled ? "no animation" : "OFF";
                return;
            }
            double d3 = isoPlayer.getX();
            double d4 = isoPlayer.getY();
            if (!primed) {
                lastX = d3;
                lastY = d4;
                primed = true;
            }
            double d5 = d2 > 0.0 ? Math.hypot(d3 - lastX, d4 - lastY) / d2 : 0.0;
            lastX = d3;
            lastY = d4;
            if (d5 > 15.0) {
                d5 = speed;
            }
            speed += (d5 - speed) * (1.0 - Math.exp(-Math.max(d2, 1.0E-4) / 0.12));
            WallContact.in.dt = d2;
            WallContact.in.speed = speed;
            WallContact.in.moving = isoPlayer.isPlayerMoving() || isoPlayer.pressedMovement(false);
            WallContact.in.running = isoPlayer.isRunning() || isoPlayer.isSprinting();
            String string = WallContact.blockedReason(isoPlayer);
            WallContact.in.blocked = string != null;
            WallContact.in.danger = isoPlayer.getStats() != null && isoPlayer.getStats().getNumVisibleZombies() > 0;
            InventoryItem inventoryItem = isoPlayer.getPrimaryHandItem();
            InventoryItem inventoryItem2 = isoPlayer.getSecondaryHandItem();
            WallContact.in.rightBusy = inventoryItem != null;
            WallContact.in.leftBusy = inventoryItem2 != null;
            double d6 = anim.getAngle();
            double d7 = Math.cos(d6);
            double d8 = d = Math.sin(d6);
            double d9 = -d7;
            WallContact.scan(isoPlayer);
            WallContact.query(d3, d4, d8, d9, Math.cos(Math.toRadians(50.0)), 0.75, 0.15, 7, d7, d, d8, d9, 0);
            WallContact.query(d3, d4, -d8, -d9, Math.cos(Math.toRadians(50.0)), 0.75, 0.15, 7, d7, d, d8, d9, 1);
            WallContact.query(d3, d4, d7, d, Math.cos(Math.toRadians(35.0)), 0.75, 0.15, 7, d7, d, d8, d9, 2);
            logic.update(in);
            WallContact.publish();
            reason = string != null ? string : (WallContact.logic.wL > 0.01 || WallContact.logic.wR > 0.01 ? "HAND ON WALL" : "no wall in reach");
        }
        catch (Throwable throwable) {
            enabled = false;
            logic.reset();
            WallContact.publish();
            reason = "disabled: " + String.valueOf(throwable);
            System.out.println("[KINETIC WALL] " + reason);
            throwable.printStackTrace();
        }
    }

    private static String blockedReason(IsoPlayer isoPlayer) {
        // v0.7.0: hand IK on the local skeleton only, so MP clients get it too (never a server).
        String mp = kinetic.turn.Net.localBlock();
        if (mp != null) {
            return mp;
        }
        if (isoPlayer.isDead() || isoPlayer.isAsleep() || isoPlayer.getVehicle() != null) {
            return "dead/sleep/vehicle";
        }
        if (isoPlayer.isClimbing() || isoPlayer.isFalling() || isoPlayer.isOnFloor() || isoPlayer.isRagdoll() || isoPlayer.isGrappling() || isoPlayer.isBeingGrappled() || isoPlayer.isSitting()) {
            return "special movement";
        }
        if (isoPlayer.isAiming() || isoPlayer.isAttacking() || isoPlayer.IsInMeleeAttack() || isoPlayer.isPerformingAttackAnimation()) {
            return "aim/attack";
        }
        if (!isoPlayer.getCharacterActions().isEmpty()) {
            return "timed action";
        }
        String string = isoPlayer.getCurrentActionContextStateName();
        if ("ext".equals(string) || "emote".equals(string)) {
            return "idle fidget / emote";
        }
        if (isoPlayer.getCurrentSquare() == null) {
            return "no square";
        }
        return null;
    }

    private static void scan(IsoPlayer isoPlayer) {

        IsoGridSquare isoGridSquare = isoPlayer.getCurrentSquare();
        IsoCell isoCell = isoPlayer.getCell();
        if (isoGridSquare == null || isoCell == null) {
            return;
        }
        int n = isoGridSquare.getX();
        int n2 = isoGridSquare.getY();
        int n3 = isoGridSquare.getZ();
        long now=System.nanoTime();
        if(isoCell==scanCell && n==scanX && n2==scanY && n3==scanZ && now-scanAt<100_000_000L) return;
        scanCell=isoCell; scanX=n; scanY=n2; scanZ=n3; scanAt=now;
        raw.clear(); merged=raw;
        for (int i = n - 1; i <= n + 2; ++i) {
            for (int j = n2 - 1; j <= n2 + 2; ++j) {
                int n4;
                IsoGridSquare isoGridSquare2 = isoCell.getGridSquare(i, j, n3);
                if (isoGridSquare2 == null) continue;
                int n5 = WallProbe.classify(isoGridSquare2, isoCell.getGridSquare(i,j-1,n3),true);
                if (n5 != 0) {
                    raw.add(new WallMath.Edge(i, j, i + 1, j, n5));
                }
                if ((n4 = WallProbe.classify(isoGridSquare2, isoCell.getGridSquare(i-1,j,n3),false)) == 0) continue;
                raw.add(new WallMath.Edge(i, j, i, j + 1, n4));
            }
        }
        merged = WallMath.merge(raw);
        ++scans;
    }

    static int classify(IsoGridSquare owner, IsoGridSquare other) {
        if(owner==null || other==null) return 0;
        return WallProbe.classify(owner,other,owner.getY()!=other.getY());
    }

    private static void query(double d, double d2, double d3, double d4, double d5, double d6, double d7, int n, double d8, double d9, double d10, double d11, int n2) {
        WallMath.nearest(merged, d, d2, d6, d3, d4, d5, d7, n, hit);
        WallContact.slotType[n2] = WallContact.hit.found ? WallContact.hit.type : 0;
        WallContact.slotDist[n2] = WallContact.hit.found ? WallContact.hit.dist : Double.NaN;
        double d12 = WallContact.hit.nx * d8 + WallContact.hit.ny * d9;
        double d13 = WallContact.hit.nx * d10 + WallContact.hit.ny * d11;
        switch (n2) {
            case 0: {
                WallContact.in.leftWall = WallContact.hit.found;
                WallContact.in.leftDist = WallContact.hit.dist;
                WallContact.in.leftFwd = d12;
                WallContact.in.leftLeft = d13;
                break;
            }
            case 1: {
                WallContact.in.rightWall = WallContact.hit.found;
                WallContact.in.rightDist = WallContact.hit.dist;
                WallContact.in.rightFwd = d12;
                WallContact.in.rightLeft = d13;
                break;
            }
            case 2: {
                WallContact.in.frontWall = WallContact.hit.found;
                WallContact.in.frontDist = WallContact.hit.dist;
                WallContact.in.frontFwd = d12;
                WallContact.in.frontLeft = d13;
                break;
            }
        }
    }

    private static void publish() {
        Snap snap = new Snap();
        WallLogic wallLogic = logic;
        snap.wL = WallLogic.shaped(wallLogic.wL);
        snap.wR = WallLogic.shaped(wallLogic.wR);
        snap.modeL = wallLogic.modeL;
        snap.modeR = wallLogic.modeR;
        snap.distL = wallLogic.distL;
        snap.distR = wallLogic.distR;
        snap.nLf = wallLogic.nLf;
        snap.nLl = wallLogic.nLl;
        snap.nRf = wallLogic.nRf;
        snap.nRl = wallLogic.nRl;
        snap.still = wallLogic.still;
        WallContact.snap = snap;
    }

    private static String slot(int n) {
        int n2 = slotType[n];
        if (n2 == 0) {
            return "-";
        }
        return String.format(Locale.ROOT, "%s %.2f", n2 == 1 ? "PAREDE" : (n2 == 2 ? "PORTA" : "JANELA"), slotDist[n]);
    }

    public static String detail() {
        return "esq " + WallContact.slot(0) + " | dir " + WallContact.slot(1) + " | frente " + WallContact.slot(2) + " | bordas " + merged.size() + " | mao E: " + WallApply.handStatus[0] + " | mao D: " + WallApply.handStatus[1] + (WallContact.logic.still ? " | parado" : " | andando");
    }

    public static String dumpScan() {
        IsoPlayer isoPlayer = player;
        if (isoPlayer == null || isoPlayer.getCurrentSquare() == null || isoPlayer.getCell() == null) {
            return "no player";
        }
        IsoGridSquare isoGridSquare = isoPlayer.getCurrentSquare();
        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append(String.format(Locale.ROOT, "[KINETIC WALL] scan at %.3f, %.3f, %d angle %.1f deg | %s%n", Float.valueOf(isoPlayer.getX()), Float.valueOf(isoPlayer.getY()), isoGridSquare.getZ(), anim != null ? Math.toDegrees(anim.getAngle()) : Double.NaN, WallContact.detail()));
        for (int i = isoGridSquare.getX() - 1; i <= isoGridSquare.getX() + 2; ++i) {
            for (int j = isoGridSquare.getY() - 1; j <= isoGridSquare.getY() + 2; ++j) {
                IsoGridSquare isoGridSquare2 = isoPlayer.getCell().getGridSquare(i, j, isoGridSquare.getZ());
                if (isoGridSquare2 == null) {
                    stringBuilder.append(String.format(Locale.ROOT, "  %d,%d: no square%n", i, j));
                    continue;
                }
                stringBuilder.append(String.format(Locale.ROOT, "  %d,%d N:%s W:%s%n", i, j, WallContact.explain(isoGridSquare2, isoPlayer.getCell().getGridSquare(i,j-1,isoGridSquare.getZ()),true), WallContact.explain(isoGridSquare2, isoPlayer.getCell().getGridSquare(i-1,j,isoGridSquare.getZ()),false)));
            }
        }
        for (WallMath.Edge edge : merged) {
            stringBuilder.append(String.format(Locale.ROOT, "  run %s (%.0f,%.0f)-(%.0f,%.0f)%n", edge.type == 1 ? "WALL" : (edge.type == 2 ? "DOOR" : "WINDOW"), edge.x1, edge.y1, edge.x2, edge.y2));
        }
        System.out.print(stringBuilder);
        return "scan printed to console.txt (" + merged.size() + " runs)";
    }

    private static String explain(IsoGridSquare isoGridSquare, IsoGridSquare isoGridSquare2, boolean north) {
        if (isoGridSquare2 == null) {
            return "no neighbour "+WallProbe.flags(isoGridSquare,north)+" -> "+WallProbe.classify(isoGridSquare,null,north);
        }
        try {
            return WallProbe.flags(isoGridSquare,north)+" wall=" + isoGridSquare.isWallTo(isoGridSquare2) + " door=" + isoGridSquare.isDoorBlockedTo(isoGridSquare2) + " doorTo=" + (isoGridSquare.getDoorTo(isoGridSquare2) != null) + " window=" + isoGridSquare.isWindowTo(isoGridSquare2) + " hop=" + isoGridSquare.isHoppableTo(isoGridSquare2) + " -> " + WallProbe.classify(isoGridSquare, isoGridSquare2,north);
        }
        catch (Throwable throwable) {
            return "error " + String.valueOf(throwable);
        }
    }

    public static String info() {
        Snap snap = WallContact.snap;
        return String.format(Locale.ROOT, "KINETIC WALL %s | %s | mao E %.2f D %.2f | %s", VERSION, reason, snap.wL, snap.wR, WallApply.status);
    }

    static {
        reason = "waiting for player";
        snap = new Snap();
        slotType = new int[4];
        slotDist = new double[4];
    }

    public static final class Snap {
        public double wL;
        public double wR;
        public int modeL;
        public int modeR;
        public double distL;
        public double distR;
        public double nLf;
        public double nLl;
        public double nRf;
        public double nRl;
        public boolean still;
    }
}

