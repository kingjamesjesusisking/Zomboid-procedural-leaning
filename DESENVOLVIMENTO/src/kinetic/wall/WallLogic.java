package kinetic.wall;

/**
 * Decides, every game tick, what the body should do near walls (pure, unit-tested).
 *
 *  HAND  - standing (or walking, if enabled) next to a wall: the free hand on that
 *          side rests on it. Facing a wall up close: one hand braces on it.
 *  (v0.1.3: the "lean against the wall" pose was removed.)
 *          the body settles back/sideways onto it.
 *
 * Everything eases in/out with time constants, so contact never pops.
 * All distances are world tiles from the character centre.
 */
public final class WallLogic {
    // ---- settings (Mod Options) -------------------------------------------
    public static boolean handEnabled = true, handWhileWalking = false, allowWithItems = false;

    // ---- tuning ------------------------------------------------------------
    // Measured on the vanilla PZ skeleton: arm reach 0.274 model = 0.41 tiles,
    // shoulder half-width 0.146 tiles. Contact only where the hand truly reaches.
    public static final double SIDE_IN = 0.48, SIDE_OUT = 0.53, SIDE_MIN = 0.12;
    public static final double FRONT_IN = 0.32, FRONT_OUT = 0.345;
    // v0.1.1: standing still the body leans a little toward the wall (Plan.assistTilt, max
    // 8 deg sideways / 6 deg forward, pivot on the feet), so a wall you are standing NEXT to,
    // not only one you are pressed against, gets the hand. Vanilla collision keeps the body
    // centre >= 0.30 tiles from any wall (PolygonalMap2.RADIUS), so the old front band was
    // 0.30-0.32 only: practically just doors you walked into.
    public static final double SIDE_IN_STILL = 0.60, SIDE_OUT_STILL = 0.64;
    public static final double FRONT_IN_STILL = 0.40, FRONT_OUT_STILL = 0.43;
    public static final double HAND_IN_TAU = 0.13, HAND_OUT_TAU = 0.10;

    public static final int NONE = 0, SIDE = 1, FRONT = 2;

    /** Per-frame inputs. Hits: dist (tiles) and the wall direction in the BODY frame. */
    public static final class In {
        public double dt, speed;
        public boolean moving, running, blocked, danger, leftBusy, rightBusy;
        public boolean leftWall, rightWall, frontWall;
        public double leftDist, rightDist, frontDist;
        public double leftFwd, leftLeft, rightFwd, rightLeft;  // unit dir toward each side wall, body frame
        public double frontFwd, frontLeft;   // unit dir toward the front wall, body frame
    }

    // ---- outputs --------------------------------------------------------------
    public double wL, wR;                   // eased weights 0..1
    public int modeL = NONE, modeR = NONE;  // what each hand is doing (kept while fading out)
    public double distL, distR;             // wall distance per hand (tiles)
    public double nLf, nLl, nRf, nRl;       // wall direction per hand, body frame (fwd, left)
    public double frontFwd, frontLeft;      // front wall direction (body frame) for a bracing hand
    /** Standing still this tick: WallApply may lean the body toward the wall to reach it. */
    public boolean still;

    private boolean wantL, wantR;

    public void reset() {
        wL = wR = 0; wantL = wantR = false; modeL = modeR = NONE;
    }

    public void update(In in) {
        double dt = in.dt;
        if (!(dt > 0) || dt > 0.25) return;

        boolean still = !in.moving && in.speed < 0.08;

        // ---------------- hands ----------------
        boolean handState = handEnabled && !in.blocked && !in.running
                && (still || handWhileWalking || in.frontWall);
        boolean freeL = allowWithItems || !in.leftBusy, freeR = allowWithItems || !in.rightBusy;

        double sIn = still ? SIDE_IN_STILL : SIDE_IN, sOut = still ? SIDE_OUT_STILL : SIDE_OUT;
        double fIn = still ? FRONT_IN_STILL : FRONT_IN, fOut = still ? FRONT_OUT_STILL : FRONT_OUT;
        boolean sideL = in.leftWall && in.leftDist >= SIDE_MIN && in.leftDist <= (wantL && modeL == SIDE ? sOut : sIn);
        boolean sideR = in.rightWall && in.rightDist >= SIDE_MIN && in.rightDist <= (wantR && modeR == SIDE ? sOut : sIn);
        boolean holdingFront = (wantL && modeL == FRONT) || (wantR && modeR == FRONT);
        boolean front = in.frontWall && in.frontDist <= (holdingFront ? fOut : fIn);
        this.still = still;
        if (!still && !handWhileWalking) { sideL = sideR = false; }   // walking: only brace on a wall ahead

        boolean nL = false, nR = false;
        int mL = modeL, mR = modeR;
        if (handState) {
            if (sideR && freeR) { nR = true; mR = SIDE; }
            if (sideL && freeL) { nL = true; mL = SIDE; }
            if (nL && nR) {                                   // corridor: one hand only, the closer wall
                if (in.leftDist < in.rightDist) nR = false; else nL = false;
            }
            if (!nL && !nR && front) {                        // brace: prefer the right hand
                if (freeR) { nR = true; mR = FRONT; }
                else if (freeL) { nL = true; mL = FRONT; }
            }
        }
        // A hand only switches mode after it has faded out (never teleports to another wall).
        if (nL && modeL != NONE && mL != modeL && wL > 0.05) nL = false;
        if (nR && modeR != NONE && mR != modeR && wR > 0.05) nR = false;
        if (nL || wL <= 0.05) modeL = nL ? mL : (wL <= 0.001 ? NONE : modeL);
        if (nR || wR <= 0.05) modeR = nR ? mR : (wR <= 0.001 ? NONE : modeR);
        wantL = nL; wantR = nR;
        if (nL) {
            distL = modeL == FRONT ? in.frontDist : in.leftDist;
            nLf = modeL == FRONT ? in.frontFwd : in.leftFwd; nLl = modeL == FRONT ? in.frontLeft : in.leftLeft;
        }
        if (nR) {
            distR = modeR == FRONT ? in.frontDist : in.rightDist;
            nRf = modeR == FRONT ? in.frontFwd : in.rightFwd; nRl = modeR == FRONT ? in.frontLeft : in.rightLeft;
        }
        if (front) { frontFwd = in.frontFwd; frontLeft = in.frontLeft; }
        wL = ease(wL, nL ? 1 : 0, nL ? HAND_IN_TAU : HAND_OUT_TAU, dt);
        wR = ease(wR, nR ? 1 : 0, nR ? HAND_IN_TAU : HAND_OUT_TAU, dt);
    }

    /** Smooth 0..1 approach with a smoothstep-shaped weight (no velocity jump at the start). */
    static double ease(double w, double target, double tau, double dt) {
        double nw = w + (target - w) * (1 - Math.exp(-dt / tau));
        if (Math.abs(nw - target) < 1e-4) nw = target;
        return Math.max(0, Math.min(1, nw));
    }

    /** Weight as shown on the bones: smoothstep, so contact eases in and out. */
    public static double shaped(double w) { return w * w * (3 - 2 * w); }
}
