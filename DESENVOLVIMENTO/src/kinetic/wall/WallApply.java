package kinetic.wall;

import org.lwjgl.util.vector.Matrix4f;
import org.lwjgl.util.vector.Quaternion;
import org.lwjgl.util.vector.Vector3f;
import zombie.core.skinnedmodel.HelperFunctions;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.core.skinnedmodel.animation.AnimatorsBoneTransform;
import zombie.core.skinnedmodel.model.SkinningBone;
import zombie.core.skinnedmodel.model.SkinningData;

/**
 * Animation-thread side: hook at AnimationPlayer.updateModelTransforms (entry),
 * i.e. after vanilla twist and after KINETIC Motion's lean/inertia, right before
 * model/skin matrices are built. Viewpoint's HeadLook still runs afterwards.
 *
 * Units: PZ renders models with ModelCamera.scale(-1.5, 1.5, 1.5), so
 * 1 model unit = 1.5 world tiles. The model origin is the character position.
 * All directions are measured from the live skeleton (no handedness guess); the
 * quaternion convention is verified once against real bone motion.
 */
public final class WallApply {
    public static final double MODEL_PER_TILE = 1 / 1.5;

    private static SkinningData bound, rejected;
    private static int bip01, head, lThigh, rThigh, lFoot, rFoot, lToe, neck;
    private static int[] upper = new int[2], fore = new int[2], hand = new int[2], f0 = new int[2], f1 = new int[2]; // v0.8.0: per character
    private static int sign = 0, forwardSign = 0;
    private static int[] palmSign = new int[2];
    public static String status = "waiting";
    /** Per hand (0 = left, 1 = right): what the last frame did, for the Ctrl+F7 panel. */
    public static String[] handStatus = {"-", "-"};
    public static long applied;

    private static final Matrix4f parent = new Matrix4f(), parentInv = new Matrix4f(), model = new Matrix4f(),
            adjust = new Matrix4f(), tmp = new Matrix4f();
    private static final Vector3f pos = new Vector3f(), a = new Vector3f();
    private static final Quaternion q = new Quaternion();
    private static final AnimatorsBoneTransform saved = AnimatorsBoneTransform.alloc();

    // live model-space frame
    private static double[] up, right, fwd;

    private WallApply() { }

    /** v0.8.0 NPC support: fresh per-character state (kinetic.turn.Npc.fresh). applied stays a global counter. */
    public static void resetPerCharacter() {
        bound = null; rejected = null;
        bip01 = 0; head = 0; lThigh = 0; rThigh = 0; lFoot = 0; rFoot = 0; lToe = 0; neck = 0;
        upper = new int[2]; fore = new int[2]; hand = new int[2]; f0 = new int[2]; f1 = new int[2];
        sign = 0; forwardSign = 0; palmSign = new int[2]; status = "waiting"; handStatus = new String[] {"-", "-"};
        up = null; right = null; fwd = null;
    }

    public static void apply(AnimationPlayer player) {
        if (player != WallContact.anim) return;
        WallContact.Snap s = WallContact.snap;
        boolean active = s.wL > 1e-3 || s.wR > 1e-3;
        boolean needCalibration = sign == 0 || palmSign[0] == 0 || palmSign[1] == 0;
        if (!active && !needCalibration) return;
        if (player.getMultiTrack().getTrackCount() == 0 || player.isRagdolling()) return;
        try {
            if (!bind(player)) return;
            if (!frame()) return;
            if (sign == 0) { calibrate(player); return; }
            if (palmSign[0] == 0 || palmSign[1] == 0) learnPalms(s);
            if (!active) return;
            // Only the stronger hand may lean the body (a fading hand never adds a second tilt).
            boolean assistR = s.still && s.wR >= s.wL, assistL = s.still && s.wL > s.wR;
            handStatus[0] = handStatus[1] = "-";
            if (s.wR > 1e-3) handOnWall(player, 1, s.wR, s.modeR, s.distR, s.nRf, s.nRl, assistR);
            if (s.wL > 1e-3) handOnWall(player, 0, s.wL, s.modeL, s.distL, s.nLf, s.nLl, assistL);
            applied++;
        } catch (Throwable t) {
            WallContact.enabled = false;
            status = "disabled: " + t;
            System.out.println("[KINETIC WALL] " + status);
            t.printStackTrace();
        }
    }

    // ------------------------------------------------------------------ hand
    private static void handOnWall(AnimationPlayer player, int side, double weight, int mode, double distTiles,
                                   double nf, double nl, boolean assist) {
        double[] w = toModel(nf, nl);
        if (w == null) return;
        double sideSign = side == 1 ? 1 : -1;
        double dm = distTiles * MODEL_PER_TILE;
        double[] S = p(upper[side]), E = p(fore[side]), H = p(hand[side]);
        double tilt = 0;
        if (assist) {
            // v0.1.1 reach assist: lean the body toward the wall from the feet (eased by the
            // contact weight), head stays level, the free arm keeps hanging.
            double lb = V.len(V.sub(H, E)), reach = V.len(V.sub(E, S)) + lb;
            double[] pivot = V.mul(V.add(p(lFoot), p(rFoot)), 0.5);
            tilt = weight * Plan.assistTilt(S, up, w, dm, reach, 0.12 * lb, pivot,
                    mode == WallLogic.FRONT ? Plan.ASSIST_FRONT : Plan.ASSIST_SIDE);
            double[] axis = V.unit(V.cross(up, w));
            if (tilt > 1e-4 && axis != null) {
                rotateAbout(player, bip01, axis, tilt, pivot);
                rotateAbout(player, neck, axis, -0.40 * tilt, p(neck));
                int other = 1 - side;
                rotateAbout(player, upper[other], axis, -0.85 * tilt, p(upper[other]));
                S = p(upper[side]); E = p(fore[side]); H = p(hand[side]);
            } else tilt = 0;
        }
        Plan.Hand plan = Plan.hand(S, E, H, up, right, fwd, w, dm, mode, sideSign, weight);
        if (plan == null) { handStatus[side] = Plan.why; return; }
        handStatus[side] = String.format(java.util.Locale.ROOT, "%s w%.2f%s", mode == WallLogic.FRONT ? "frente" : "lado",
                plan.weight, tilt > 0 ? String.format(java.util.Locale.ROOT, " inclina %.1f", Math.toDegrees(tilt)) : "");
        double[] r1 = V.axisAngle(V.sub(E, S), V.sub(plan.elbow, S));
        if (r1 != null && r1[3] > 1e-5) rotateAbout(player, upper[side], r1, r1[3], S);
        double[] E2 = p(fore[side]), H2 = p(hand[side]);
        double[] r2 = V.axisAngle(V.sub(H2, E2), V.sub(plan.hand, E2));
        if (r2 != null && r2[3] > 1e-5) rotateAbout(player, fore[side], r2, r2[3], E2);
        // Palm flat on the wall, fingers up/forward.
        if (palmSign[side] == 0) return;
        double[] H3 = p(hand[side]);
        double[] fd = V.unit(V.sub(p(f1[side]), H3));
        if (fd == null) return;
        double[] pn = V.unit(V.mul(V.cross(fd, V.sub(p(f0[side]), H3)), palmSign[side]));
        double[] fdT = Plan.fingers(up, fwd, w, mode);
        if (pn == null || fdT == null) return;
        double[] rot = Plan.basisRotation(fd, pn, fdT, w);
        // A wrist can't twist ~180 deg: beyond 110 deg keep the animated hand orientation.
        if (rot != null && rot[3] > 1e-4 && rot[3] < Math.toRadians(110))
            rotateAbout(player, hand[side], rot, rot[3] * plan.weight, H3);
    }

    // ------------------------------------------------------------------ frame & mapping
    /** Body-frame direction (fwd, left) -> model-space horizontal unit vector. */
    private static double[] toModel(double f, double l) {
        return V.unit(V.add(V.mul(fwd, f), V.mul(right, -l)));
    }

    private static boolean frame() {
        double[] feet = V.mul(V.add(p(lFoot), p(rFoot)), 0.5);
        double[] u0 = V.unit(V.sub(p(head), feet));
        if (u0 == null) return false;
        // Walls are vertical: snap "up" to the model axis closest to head-over-feet.
        int k = Math.abs(u0[0]) > Math.abs(u0[1]) ? (Math.abs(u0[0]) > Math.abs(u0[2]) ? 0 : 2) : (Math.abs(u0[1]) > Math.abs(u0[2]) ? 1 : 2);
        double[] u = new double[3];
        u[k] = Math.signum(u0[k]);
        double[] r = V.sub(p(rThigh), p(lThigh));
        r = V.unit(V.sub(r, V.mul(u, V.dot(r, u))));
        if (r == null) return false;
        double[] f = V.cross(u, r);
        if (forwardSign == 0) {
            double[] toe = V.unit(V.sub(p(lToe), p(lFoot)));
            if (toe == null) return false;
            double c = V.dot(f, toe);
            if (Math.abs(c) < 0.5) return false;
            forwardSign = c > 0 ? 1 : -1;
        }
        up = u; right = r; fwd = V.mul(f, forwardSign);
        return true;
    }

    // ------------------------------------------------------------------ calibration
    /** Rotate the right upper arm by a known angle, see where the hand went, undo. */
    private static void calibrate(AnimationPlayer player) {
        double[] S = p(upper[1]), before = p(hand[1]);
        saved.set(player.boneTransforms[upper[1]]);
        rawRotate(player, upper[1], fwd, 0.2f, S, false);
        double[] after = p(hand[1]);
        player.boneTransforms[upper[1]].set(saved);
        double[] predicted = V.add(S, V.rotate(V.sub(before, S), fwd, 0.2));
        double[] moved = V.sub(after, before), want = V.sub(predicted, before);
        if (!(V.len(moved) > 1e-6)) return;
        sign = V.dot(moved, want) > 0 ? 1 : -1;
        status = "ready";
        System.out.println("[KINETIC WALL] calibrated: rotation sign " + sign + ", forward sign " + forwardSign);
    }

    /** Arms hanging, hands empty: the palm faces the thigh, i.e. the body centre. */
    private static void learnPalms(WallContact.Snap s) {
        for (int side = 0; side < 2; side++) {
            if (palmSign[side] != 0) continue;
            double[] S = p(upper[side]), H = p(hand[side]);
            double[] arm = V.unit(V.sub(H, S));
            if (arm == null || V.dot(arm, up) > -0.9) continue;     // arm not hanging
            double[] fd = V.unit(V.sub(p(f1[side]), H));
            double[] th = V.sub(p(f0[side]), H);
            if (fd == null) continue;
            double[] n = V.unit(V.cross(fd, th));
            if (n == null) continue;
            double toCentre = V.dot(n, V.mul(right, side == 1 ? -1 : 1));
            if (Math.abs(toCentre) < 0.5) continue;                 // ambiguous pose
            palmSign[side] = toCentre > 0 ? 1 : -1;
            System.out.println("[KINETIC WALL] palm " + (side == 1 ? "right" : "left") + " sign " + palmSign[side]);
        }
    }

    // ------------------------------------------------------------------ bone writes
    /** Physically rotate a bone (and its subtree) about a model-space axis through `pivot`. */
    private static void rotateAbout(AnimationPlayer player, int bone, double[] axis, double angle, double[] pivot) {
        if (sign == 0 || !(Math.abs(angle) > 1e-6) || Double.isNaN(angle)) return;
        rawRotate(player, bone, axis, (float) angle, pivot, true);
    }

    private static void rawRotate(AnimationPlayer player, int bone, double[] axis, float angle, double[] pivot, boolean calibrated) {
        SkinningBone sb = bound.getBoneAt(bone);
        if (sb == null || sb.parent == null) return;
        player.getBoneModelTransform(sb.parent.index, parent);
        if (Matrix4f.invert(parent, parentInv) == null) return;
        player.getBoneModelTransform(bone, model);
        HelperFunctions.getPosition(model, pos);
        HelperFunctions.setPosition(model, 0, 0, 0);
        float qa = calibrated ? sign * angle : angle;
        float h = qa * 0.5f, sh = (float) Math.sin(h);
        q.set((float) axis[0] * sh, (float) axis[1] * sh, (float) axis[2] * sh, (float) Math.cos(h));
        adjust.setIdentity();
        HelperFunctions.CreateFromQuaternion(q, adjust);
        Matrix4f.mul(model, adjust, model);
        // New pivot-relative position (right-handed physical rotation by `angle`).
        double[] rel = V.sub(new double[]{pos.x, pos.y, pos.z}, pivot);
        double[] np = calibrated ? V.add(pivot, V.rotate(rel, axis, angle)) : new double[]{pos.x, pos.y, pos.z};
        pos.set((float) np[0], (float) np[1], (float) np[2]);
        HelperFunctions.setPosition(model, pos);
        player.boneTransforms[bone].mul(model, parentInv);
    }

    private static double[] p(int bone) {
        WallContact.anim.getBoneModelTransform(bone, tmp);
        HelperFunctions.getPosition(tmp, a);
        return new double[]{a.x, a.y, a.z};
    }

    private static boolean bind(AnimationPlayer player) {
        SkinningData data = player.getSkinningData();
        if (data == null) return false;
        if (data == bound) return true;
        if (data == rejected) return false;
        var m = player.getSkinningBoneIndices();
        bip01 = m.getOrDefault("Bip01", -1);
        head = m.getOrDefault("Bip01_Head", -1);
        neck = m.getOrDefault("Bip01_Neck", -1);
        lThigh = m.getOrDefault("Bip01_L_Thigh", -1);
        rThigh = m.getOrDefault("Bip01_R_Thigh", -1);
        lFoot = m.getOrDefault("Bip01_L_Foot", -1);
        rFoot = m.getOrDefault("Bip01_R_Foot", -1);
        lToe = m.getOrDefault("Bip01_L_Toe0", -1);
        String[] sides = {"L", "R"};
        for (int i = 0; i < 2; i++) {
            upper[i] = m.getOrDefault("Bip01_" + sides[i] + "_UpperArm", -1);
            fore[i] = m.getOrDefault("Bip01_" + sides[i] + "_Forearm", -1);
            hand[i] = m.getOrDefault("Bip01_" + sides[i] + "_Hand", -1);
            f0[i] = m.getOrDefault("Bip01_" + sides[i] + "_Finger0", -1);
            f1[i] = m.getOrDefault("Bip01_" + sides[i] + "_Finger1", -1);
        }
        int[] all = {bip01, head, neck, lThigh, rThigh, lFoot, rFoot, lToe, upper[0], upper[1], fore[0], fore[1],
                hand[0], hand[1], f0[0], f0[1], f1[0], f1[1]};
        for (int i : all) if (i < 0) { reject(data, "skeleton bones missing"); return false; }
        for (int i = 0; i < 2; i++) {
            if (data.getBoneAt(fore[i]).parent != data.getBoneAt(upper[i])
                    || data.getBoneAt(hand[i]).parent != data.getBoneAt(fore[i])) {
                reject(data, "unexpected arm hierarchy"); return false;
            }
        }
        if (data.getBoneAt(bip01).parent == null) { reject(data, "Bip01 has no parent"); return false; }
        bound = data;
        status = "bound";
        return true;
    }

    private static void reject(SkinningData data, String why) {
        rejected = data;
        status = why;
        System.out.println("[KINETIC WALL] " + why + " - disabled for this model");
    }
}
