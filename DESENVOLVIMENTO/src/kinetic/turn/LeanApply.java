/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.lwjgl.util.vector.Matrix4f
 *  org.lwjgl.util.vector.Quaternion
 *  org.lwjgl.util.vector.Vector3f
 *  zombie.core.skinnedmodel.HelperFunctions
 *  zombie.core.skinnedmodel.animation.AnimationPlayer
 *  zombie.core.skinnedmodel.animation.AnimatorsBoneTransform
 *  zombie.core.skinnedmodel.animation.BoneTransform
 *  zombie.core.skinnedmodel.model.SkinningBone
 *  zombie.core.skinnedmodel.model.SkinningData
 */
package kinetic.turn;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Set;
import kinetic.turn.Blackbox;
import kinetic.turn.Inertia;
import kinetic.turn.LeanGeom;
import kinetic.turn.Main;
import org.lwjgl.util.vector.Matrix4f;
import org.lwjgl.util.vector.Quaternion;
import org.lwjgl.util.vector.Vector3f;
import zombie.core.skinnedmodel.HelperFunctions;
import zombie.core.skinnedmodel.animation.AnimationPlayer;
import zombie.core.skinnedmodel.animation.AnimatorsBoneTransform;
import zombie.core.skinnedmodel.animation.BoneTransform;
import zombie.core.skinnedmodel.model.SkinningBone;
import zombie.core.skinnedmodel.model.SkinningData;

public final class LeanApply {
    private static final String[] LEAN_BONES = new String[]{"Bip01_Spine", "Bip01_L_Thigh", "Bip01_R_Thigh", "Bip01_Spine1", "Bip01_Head"};
    private static final float[] LEAN_SHARE = new float[]{0.4f, -0.4f, -0.4f, 0.6f, -0.6f};
    // v0.4.0 load posture: the chest bends forward (Spine + Spine1 = 100%), the thighs undo the
    // Spine part (legs untouched), neck + head take back 70% so the gaze stays almost level.
    private static final String[] POSTURE_BONES = new String[]{"Bip01_Spine", "Bip01_L_Thigh", "Bip01_R_Thigh", "Bip01_Spine1", "Bip01_Neck", "Bip01_Head"};
    private static final float[] POSTURE_SHARE = new float[]{0.35f, -0.35f, -0.35f, 0.65f, -0.35f, -0.35f};
    private static int[] postureIdx;
    // v0.6.0 head look: slots in POSTURE_BONES (0 = Spine, 1/2 = thighs, 3 = Spine1, 4 = Neck, 5 = Head).
    // v0.6.2: the torso turns a little too (Spine + Spine1 = 25%, ~17 deg at a 70 deg look); the
    // thighs undo the Spine part so the legs and feet stay planted. Chain total = 100%.
    private static final int[] LOOK_YAW_SLOT = {0, 1, 2, 3, 4, 5};
    private static final double[] LOOK_YAW_SHARE = {0.10, -0.10, -0.10, 0.15, 0.30, 0.45};
    private static final int[] LOOK_PITCH_SLOT = {4, 5};
    private static final double[] LOOK_PITCH_SHARE = {0.45, 0.55};
    /** v0.4.1: the posture never stacks on itself when the engine does not rebuild the pose. */
    private static StaleGuard postureGuard = new StaleGuard(POSTURE_BONES.length); // v0.8.0: per character
    private static float[][] postureMat = new float[POSTURE_BONES.length][];
    private static final Matrix4f guardTmp = new Matrix4f();
    private static final String[] LEAD_BONES = new String[]{"Bip01_Spine", "Bip01_L_Thigh", "Bip01_R_Thigh", "Bip01_Spine1", "Bip01_Neck"};
    private static final float[] LEAD_SHARE = new float[]{0.35f, -0.35f, -0.35f, 0.4f, 0.25f};
    private static final Set<String> NO_INERTIA = Set.of("Bip01", "Translation_Data", "Dummy01");
    private static SkinningData bound;
    private static SkinningData rejected;
    private static int[] leanIdx;
    private static int[] leadIdx;
    private static int lThigh;
    private static int rThigh;
    private static int lFoot;
    private static int lToe;
    private static int head;
    private static int pelvis;
    private static int spine1;
    private static int lArm;
    private static int rArm;
    private static boolean[] inertiaMask;
    private static double[][] src;
    private static double[][] out;
    private static int sign;
    private static long bodyInfoAt;
    public static String status;
    public static long applied;
    public static long skipped;
    public static Inertia inertia;
    private static LeanGeom geom;
    private static final Matrix4f parent;
    private static final Matrix4f parentInv;
    private static final Matrix4f model;
    private static final Matrix4f adjust;
    private static final Matrix4f tmp;
    private static final Vector3f pos;
    private static final Vector3f a;
    private static final Vector3f scl;
    private static final Quaternion q;
    private static final AnimatorsBoneTransform saved;

    private LeanApply() {
    }

    /** v0.8.0 NPC support: fresh per-character state (Npc.fresh). applied / skipped stay global counters. */
    static void resetPerCharacter() {
        bound = null; rejected = null; leanIdx = null; leadIdx = null;
        lThigh = 0; rThigh = 0; lFoot = 0; lToe = 0; head = 0; pelvis = 0; spine1 = 0; lArm = -1; rArm = -1;
        inertiaMask = null; src = null; out = null; sign = 0; bodyInfoAt = 0; status = "waiting for skeleton";
        inertia = new Inertia(); geom = new LeanGeom();
        postureIdx = null; postureGuard = new StaleGuard(POSTURE_BONES.length); postureMat = new float[POSTURE_BONES.length][];
        lastHipYaw = 0;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static void apply(AnimationPlayer animationPlayer) {
        if (animationPlayer != Main.leanPlayer) {
            return;
        }
        Blackbox.torsoOut = Double.NaN;
        Blackbox.torsoSrc = Double.NaN;
        boolean bl = Main.inertiaEnabled && Inertia.halfLife > 0.0;
        boolean bl2 = Main.leadEnabled;
        boolean bl3 = Main.leanEnabled;
        if (!(bl || bl2 || bl3 || Main.posture.angle > 1e-5 || Main.look.active())) {
            inertia.reset();
            return;
        }
        if (animationPlayer.getMultiTrack().getTrackCount() == 0 || animationPlayer.isRagdolling()) {
            inertia.reset();
            return;
        }
        try {
            if (!LeanApply.bind(animationPlayer)) {
                return;
            }
            Blackbox.torsoSrc = Blackbox.torsoOut = LeanApply.torso();
            try {
                LeanApply.layers(animationPlayer, bl, bl2, bl3);
            }
            finally {
                Blackbox.torsoOut = LeanApply.torso();
            }
        }
        catch (Throwable throwable) {
            Main.inertiaEnabled = false;
            Main.leadEnabled = false;
            Main.leanEnabled = false;
            status = "motion layer disabled: " + String.valueOf(throwable);
            System.out.println("[KINETIC] " + status);
            throwable.printStackTrace();
        }
    }

    private static void layers(AnimationPlayer animationPlayer, boolean bl, boolean bl2, boolean bl3) {
        undoStalePosture(animationPlayer);   // first: before any layer touches the bones this frame
        boolean bl4;
        boolean moving = Main.player != null && Main.player.isPlayerMoving();
        if (!moving) {
            // Native idle turns own the whole pose. Never carry lean, lead or
            // inertial offsets into a stationary 180-degree turn.
            Main.lean.clearTilt();
            Main.lead.reset();
            BodyApply.degrees = 0.0;
        }
        if (bl && moving) {
            LeanApply.inertialize(animationPlayer);
        } else {
            inertia.reset();
        }
        if (!LeanApply.geom.locked) {
            if (!Main.leanNeutral) {
                status = "waiting for a neutral standing pose";
                return;
            }
            if (!geom.lockFrom(LeanApply.vec(head, pelvis), LeanApply.vec(rThigh, lThigh), LeanApply.vec(lToe, lFoot))) {
                ++skipped;
                status = "neutral pose rejected, retrying";
                return;
            }
            System.out.println("[KINETIC] body frame locked: up " + Arrays.toString(LeanApply.geom.u) + " forward " + Arrays.toString(LeanApply.geom.f));
            status = sign != 0 ? "ready" : "frame locked";
        }
        // v0.4.0 load posture + v0.6.0 head look: standing AND moving (before the standing early-out below).
        if (sign == 0 && (Main.posture.angle > 1e-5 || Main.look.active())) LeanApply.calibrate(animationPlayer);
        if (sign != 0) applyPosture(animationPlayer);
        if (!moving && sign != 0) {
            status = "ready | standing: motion layers off";
            return;
        }
        // v0.8.3: lean and lead fade out during a reversal (Main.reverseFade), see Main
        double rf = Main.reverseFade;
        double d = Main.lean.roll * rf;
        double d2 = Main.lean.pitch * rf;
        double d3 = Main.lead.yaw * rf;
        boolean bl5 = bl3 && (Math.abs(d) > 1.0E-4 || Math.abs(d2) > 1.0E-4);
        boolean bl6 = bl4 = bl2 && Math.abs(d3) > 1.0E-4;
        if (!bl5 && !bl4 && Math.hypot(Main.lean.bodyRoll, Main.lean.bodyPitch) < 1e-5 && sign != 0) {
            return;
        }
        if (sign == 0) {
            LeanApply.calibrate(animationPlayer);
        }
        if (sign == 0) {
            return;
        }
        if (bl4) {
            double d4 = (double)sign * geom.yawSignTowardRight() * d3;
            for (int i = 0; i < LEAD_BONES.length; ++i) {
                if (leadIdx[i] < 0) continue;
                LeanApply.rotateBone(animationPlayer, leadIdx[i], LeanApply.geom.u, (float)(d4 * (double)LEAD_SHARE[i]));
            }
        }
        if (bl5 && geom.tilt(d, d2)) {
            float f = (float)((double)sign * LeanApply.geom.angle);
            for (int i = 0; i < LEAN_BONES.length; ++i) {
                if (leanIdx[i] < 0) continue;
                LeanApply.rotateBone(animationPlayer, leanIdx[i], LeanApply.geom.axis, f * LEAN_SHARE[i]);
            }
        }
        if (bl3) {
            BodyApply.apply(animationPlayer, geom, sign);
            long now=System.nanoTime();
            if(now-bodyInfoAt>250_000_000L) {
                bodyInfoAt=now;
                status=String.format(java.util.Locale.ROOT,"ready | body %.2f deg | feet anchored",BodyApply.degrees);
            }
        }
        ++applied;
    }

    /**
     * Load posture (v0.4.0) and head look (v0.6.0) share one stale guard: both run while standing,
     * when the engine may not rebuild the pose, and the look bones (Spine1, Neck, Head) are posture
     * bones, so one before/after snapshot covers everything we put on them this frame.
     */
    private static void applyPosture(AnimationPlayer animationPlayer) {
        // v0.8.2: faded out during any native turn (Main.turnFade), where the bend axis cannot be trusted
        double fade = Main.turnFade;
        double a = Main.posture.angle * fade, ly = Main.look.yaw * fade, lp = Main.look.pitch * fade;
        boolean bend = a > 1e-5, look = Math.abs(ly) > 1e-4 || Math.abs(lp) > 1e-4;
        if (!(bend || look) || postureIdx == null) return;
        readPosture(animationPlayer);
        postureGuard.rememberBefore(postureMat);
        // v0.6.1: the frame was locked facing forward, but a turn clip (turn in place, 180 pivot)
        // yaws the whole skeleton inside model space: halfway through a 180 the locked "forward"
        // bend is a sideways lean, at the end a backward one (the torso glitch). Bend about the
        // axis turned by the same yaw the hips have right now.
        double phi = hipYaw();
        if (bend && geom.tilt(0, a)) {                                      // tilt: pitch > 0 = forward
            float f = (float) ((double) sign * geom.angle);
            double[] ax = followHips(geom.axis, phi);
            for (int i = 0; i < POSTURE_BONES.length; ++i) {
                if (postureIdx[i] < 0) continue;
                LeanApply.rotateBone(animationPlayer, postureIdx[i], ax, f * POSTURE_SHARE[i]);
            }
        }
        if (look) {
            // Yaw about the body's up axis, same sense as the upper-body lead.
            double yaw = (double) sign * geom.yawSignTowardRight() * ly;
            for (int i = 0; i < LOOK_YAW_SLOT.length; ++i) {
                int b = postureIdx[LOOK_YAW_SLOT[i]];
                if (b >= 0) LeanApply.rotateBone(animationPlayer, b, geom.u, (float) (yaw * LOOK_YAW_SHARE[i]));
            }
            if (lp > 1e-4 && geom.tilt(0, lp)) {                            // looking down = a forward tilt
                float f = (float) ((double) sign * geom.angle);
                double[] ax = followHips(geom.axis, phi);
                for (int i = 0; i < LOOK_PITCH_SLOT.length; ++i) {
                    int b = postureIdx[LOOK_PITCH_SLOT[i]];
                    if (b >= 0) LeanApply.rotateBone(animationPlayer, b, ax, (float) (f * LOOK_PITCH_SHARE[i]));
                }
            }
        }
        readPosture(animationPlayer);
        postureGuard.rememberAfter(postureMat);
    }

    /** v0.6.1: yaw (radians, about geom.u) of the hip line now versus the locked frame; 0 if unknown. */
    private static double hipYaw() {
        if (lThigh < 0 || rThigh < 0) return 0;
        double y = LeanGeom.hipYaw(geom.u, geom.r, LeanApply.vec(rThigh, lThigh));
        lastHipYaw = y;
        return y;
    }

    /** The locked axis turned about up by the hips' yaw (identity when the hips face forward). */
    private static double[] followHips(double[] axis, double phi) {
        return Math.abs(phi) < 1e-6 ? axis : LeanGeom.rotate(axis, geom.u, phi);
    }

    /** Last measured hip yaw (radians), for the info line. */
    public static double lastHipYaw;

    /** If the bones still hold exactly last frame's posture, the pose was not rebuilt: take it out. */
    private static void undoStalePosture(AnimationPlayer animationPlayer) {
        if (postureIdx == null) { postureGuard.forget(); return; }
        readPosture(animationPlayer);
        if (!postureGuard.undoIfStale(postureMat)) return;
        for (int i = 0; i < POSTURE_BONES.length; ++i) {
            if (postureIdx[i] < 0 || postureMat[i] == null) continue;
            guardTmp.load(java.nio.FloatBuffer.wrap(postureMat[i]));
            animationPlayer.boneTransforms[postureIdx[i]].set(guardTmp);
        }
    }

    private static void readPosture(AnimationPlayer animationPlayer) {
        for (int i = 0; i < POSTURE_BONES.length; ++i) {
            int b = postureIdx[i];
            if (b < 0 || b >= animationPlayer.boneTransforms.length) { postureMat[i] = null; continue; }
            if (postureMat[i] == null) postureMat[i] = new float[16];
            animationPlayer.boneTransforms[b].getMatrix(guardTmp);
            guardTmp.store(java.nio.FloatBuffer.wrap(postureMat[i]));
        }
    }

    public static long postureUndone() { return postureGuard.undone; }

    private static double torso() {
        if (lArm < 0 || rArm < 0) {
            return Double.NaN;
        }
        double[] dArray = LeanApply.geom.locked ? LeanApply.geom.u : LeanApply.vec(head, pelvis);
        return Blackbox.yawBetween(dArray, LeanApply.vec(rThigh, lThigh), LeanApply.vec(rArm, lArm));
    }

    private static void inertialize(AnimationPlayer animationPlayer) {
        int n;
        AnimatorsBoneTransform[] animatorsBoneTransformArray = animationPlayer.boneTransforms;
        int n2 = animatorsBoneTransformArray.length;
        if (src == null || src.length != n2) {
            src = new double[n2][4];
            out = new double[n2][4];
        }
        for (n = 0; n < n2; ++n) {
            animatorsBoneTransformArray[n].getRotation(q);
            LeanApply.src[n][0] = LeanApply.q.x;
            LeanApply.src[n][1] = LeanApply.q.y;
            LeanApply.src[n][2] = LeanApply.q.z;
            LeanApply.src[n][3] = LeanApply.q.w;
        }
        inertia.update(Main.motionDt, src, out, Main.inertiaAllow, inertiaMask, Main.inertiaSettle);
        if (LeanApply.inertia.active < 1.0E-4) {
            return;
        }
        for (n = 0; n < n2; ++n) {
            double[] dArray;
            double[] dArray2;
            if (!inertiaMask[n] || (dArray2 = out[n])[0] == (dArray = src[n])[0] && dArray2[1] == dArray[1] && dArray2[2] == dArray[2] && dArray2[3] == dArray[3]) continue;
            animatorsBoneTransformArray[n].getPRS(pos, q, scl);
            q.set((float)dArray2[0], (float)dArray2[1], (float)dArray2[2], (float)dArray2[3]);
            animatorsBoneTransformArray[n].set(pos, q, scl);
        }
    }

    private static void rotateBone(AnimationPlayer animationPlayer, int n, double[] dArray, float f) {
        SkinningBone skinningBone = bound.getBoneAt(n);
        if (skinningBone == null || skinningBone.parent == null) {
            return;
        }
        animationPlayer.getBoneModelTransform(skinningBone.parent.index, parent);
        if (Matrix4f.invert((Matrix4f)parent, (Matrix4f)parentInv) == null) {
            return;
        }
        animationPlayer.getBoneModelTransform(n, model);
        HelperFunctions.getPosition((Matrix4f)model, (Vector3f)pos);
        HelperFunctions.setPosition((Matrix4f)model, (float)0.0f, (float)0.0f, (float)0.0f);
        float f2 = f * 0.5f;
        float f3 = (float)Math.sin(f2);
        q.set((float)dArray[0] * f3, (float)dArray[1] * f3, (float)dArray[2] * f3, (float)Math.cos(f2));
        adjust.setIdentity();
        HelperFunctions.CreateFromQuaternion((Quaternion)q, (Matrix4f)adjust);
        Matrix4f.mul((Matrix4f)model, (Matrix4f)adjust, (Matrix4f)model);
        HelperFunctions.setPosition((Matrix4f)model, (Vector3f)pos);
        animationPlayer.boneTransforms[n].mul(model, parentInv);
    }

    private static void calibrate(AnimationPlayer animationPlayer) {
        if (spine1 < 0) {
            return;
        }
        double[] dArray = LeanApply.point(head);
        saved.set((BoneTransform)animationPlayer.boneTransforms[spine1]);
        LeanApply.rotateBone(animationPlayer, spine1, LeanApply.geom.r, 0.2f);
        double[] dArray2 = LeanApply.point(head);
        animationPlayer.boneTransforms[spine1].set((BoneTransform)saved);
        double[] dArray3 = LeanGeom.rotate(LeanApply.geom.u, LeanApply.geom.r, 0.2);
        double d = 0.0;
        double d2 = 0.0;
        for (int i = 0; i < 3; ++i) {
            double d3 = dArray2[i] - dArray[i];
            d += d3 * (dArray3[i] - LeanApply.geom.u[i]);
            d2 += d3 * d3;
        }
        if (!(d2 > 1.0E-12)) {
            return;
        }
        sign = d > 0.0 ? 1 : -1;
        status = "ready";
        System.out.println("[KINETIC] calibrated: rotation sign " + sign + ", forward sign " + LeanApply.geom.forwardSign);
    }

    private static boolean bind(AnimationPlayer animationPlayer) {
        int n;
        SkinningData skinningData = animationPlayer.getSkinningData();
        if (skinningData == null) {
            return false;
        }
        if (skinningData == bound) {
            return true;
        }
        if (skinningData == rejected) {
            return false;
        }
        HashMap<String, Integer> hashMap = animationPlayer.getSkinningBoneIndices();
        postureGuard.forget();
        postureIdx = new int[POSTURE_BONES.length];
        for (int k = 0; k < POSTURE_BONES.length; ++k) postureIdx[k] = hashMap.getOrDefault(POSTURE_BONES[k], -1);
        leanIdx = new int[LEAN_BONES.length];
        leadIdx = new int[LEAD_BONES.length];
        for (n = 0; n < LEAN_BONES.length; ++n) {
            LeanApply.leanIdx[n] = hashMap.getOrDefault(LEAN_BONES[n], -1);
        }
        for (n = 0; n < LEAD_BONES.length; ++n) {
            LeanApply.leadIdx[n] = hashMap.getOrDefault(LEAD_BONES[n], -1);
        }
        lThigh = hashMap.getOrDefault("Bip01_L_Thigh", -1);
        rThigh = hashMap.getOrDefault("Bip01_R_Thigh", -1);
        lFoot = hashMap.getOrDefault("Bip01_L_Foot", -1);
        lToe = hashMap.getOrDefault("Bip01_L_Toe0", -1);
        head = hashMap.getOrDefault("Bip01_Head", -1);
        pelvis = hashMap.getOrDefault("Bip01_Pelvis", -1);
        spine1 = hashMap.getOrDefault("Bip01_Spine1", -1);
        lArm = hashMap.getOrDefault("Bip01_L_UpperArm", -1);
        rArm = hashMap.getOrDefault("Bip01_R_UpperArm", -1);
        n = hashMap.getOrDefault("Bip01_Spine", -1);
        for (int skinningBone : new int[]{lThigh, rThigh, lFoot, lToe, head, pelvis, n, spine1}) {
            if (skinningBone >= 0) continue;
            status = "skeleton bones missing";
            rejected = skinningData;
            return false;
        }
        SkinningBone skinningBone = skinningData.getBoneAt(n);
        if (skinningData.getBoneAt((int)LeanApply.lThigh).parent != skinningBone || skinningData.getBoneAt((int)LeanApply.rThigh).parent != skinningBone || skinningData.getBoneAt((int)LeanApply.spine1).parent != skinningBone) {
            status = "unexpected skeleton hierarchy";
            rejected = skinningData;
            System.out.println("[KINETIC] " + status + " - motion layer disabled for this model");
            return false;
        }
        int n2 = animationPlayer.boneTransforms.length;
        inertiaMask = new boolean[n2];
        for (int i = 0; i < n2; ++i) {
            SkinningBone skinningBone2 = i < skinningData.numBones() ? skinningData.getBoneAt(i) : null;
            LeanApply.inertiaMask[i] = skinningBone2 != null && skinningBone2.parent != null && !NO_INERTIA.contains(skinningBone2.name);
        }
        inertia.reset();
        geom.unlock();
        bound = skinningData;
        status = "bound";
        return true;
    }

    private static double[] point(int n) {
        Main.leanPlayer.getBoneModelTransform(n, tmp);
        HelperFunctions.getPosition((Matrix4f)tmp, (Vector3f)a);
        return new double[]{LeanApply.a.x, LeanApply.a.y, LeanApply.a.z};
    }

    private static double[] vec(int n, int n2) {
        double[] dArray = LeanApply.point(n);
        double[] dArray2 = LeanApply.point(n2);
        return new double[]{dArray[0] - dArray2[0], dArray[1] - dArray2[1], dArray[2] - dArray2[2]};
    }

    static {
        lArm = -1;
        rArm = -1;
        sign = 0;
        status = "waiting for skeleton";
        inertia = new Inertia();
        geom = new LeanGeom();
        parent = new Matrix4f();
        parentInv = new Matrix4f();
        model = new Matrix4f();
        adjust = new Matrix4f();
        tmp = new Matrix4f();
        pos = new Vector3f();
        a = new Vector3f();
        scl = new Vector3f();
        q = new Quaternion();
        saved = AnimatorsBoneTransform.alloc();
    }
}

