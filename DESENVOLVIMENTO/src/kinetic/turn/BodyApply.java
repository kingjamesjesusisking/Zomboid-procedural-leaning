package kinetic.turn;

import java.util.HashMap;
import org.lwjgl.util.vector.*;
import zombie.core.skinnedmodel.HelperFunctions;
import zombie.core.skinnedmodel.animation.*;
import zombie.core.skinnedmodel.model.*;

/** Tiny visual bank with two analytical leg solves; no world/collision changes. */
public final class BodyApply {
    private static SkinningData bound;
    private static int root=-1;
    private static final int[] thigh=new int[2], calf=new int[2], foot=new int[2];
    private static final Matrix4f[] feet={new Matrix4f(),new Matrix4f()};
    private static final Matrix4f parent=new Matrix4f(), inv=new Matrix4f(), model=new Matrix4f(), rot=new Matrix4f();
    private static final Vector3f pos=new Vector3f();
    private static final Quaternion q=new Quaternion();
    private static final double[][] hips=new double[2][], knees=new double[2][], ankles=new double[2][];
    private static final AnimatorsBoneTransform[] backup=new AnimatorsBoneTransform[7];
    public static double degrees;
    public static long applications, reductions;
    private static final LeanGeom tilt=new LeanGeom();
    static { for(int i=0;i<backup.length;i++) backup[i]=AnimatorsBoneTransform.alloc(); }

    public static void apply(AnimationPlayer ap, LeanGeom frame, int sign) {
        degrees=0;
        if(sign==0 || Main.player==null || Main.player.isAiming() || Main.player.isAttacking()
           || Main.player.IsInMeleeAttack() || Main.player.isPerformingAttackAnimation()
           || !Main.player.isPlayerMoving() || Main.bodyTurning) return;
        String state=Main.player.getCurrentActionContextStateName();
        if ("ext".equals(state)||"emote".equals(state)) return;
        if(!bind(ap)) return;
        System.arraycopy(frame.u,0,tilt.u,0,3);
        System.arraycopy(frame.r,0,tilt.r,0,3);
        System.arraycopy(frame.f,0,tilt.f,0,3);
        // Existing spring contributes a little bank in curves; combined limit comes from the existing strength selector.
        double rf=Main.reverseFade; // v0.8.3: no body tilt during a reversal (see Main)
        if(!tilt.tilt((Main.lean.bodyRoll+Main.lean.roll*0.12)*rf,Main.lean.bodyPitch*rf)) return;
        double angle=Math.min(Lean.bodyMaxAngle(),tilt.angle);
        if(angle<1e-5) return;
        for(int s=0;s<2;s++) {
            hips[s]=point(ap,thigh[s]); knees[s]=point(ap,calf[s]); ankles[s]=point(ap,foot[s]);
            ap.getBoneModelTransform(foot[s],feet[s]);
        }
        double[] pivot=BodyMath.mul(BodyMath.add(ankles[0],ankles[1]),.5);
        // Preflight without modifying any bone. Back off in fully extended strides.
        boolean feasible=false;
        for(int attempt=0;attempt<9;attempt++) {
            feasible=true;
            for(int s=0;s<2;s++) {
                double[] hip=BodyMath.add(pivot,BodyMath.rotate(BodyMath.sub(hips[s],pivot),tilt.axis,angle));
                double reach=BodyMath.len(BodyMath.sub(hip,ankles[s]));
                double a=BodyMath.len(BodyMath.sub(hips[s],knees[s])), b=BodyMath.len(BodyMath.sub(knees[s],ankles[s]));
                if(reach>a+b-1e-6 || reach<Math.abs(a-b)+1e-5) feasible=false;
            }
            if(feasible) break;
            angle*=.5; reductions++;
        }
        if(!feasible || angle<1e-5) return;
        int[] ids={root,thigh[0],calf[0],foot[0],thigh[1],calf[1],foot[1]};
        for(int i=0;i<7;i++) backup[i].set(ap.boneTransforms[ids[i]]);
        boolean committed=false;
        try {
            if(!rotate(ap,root,tilt.axis,angle,pivot,sign)) return;
            for(int s=0;s<2;s++) {
                double[] h=point(ap,thigh[s]), k=point(ap,calf[s]), a=point(ap,foot[s]);
                double[] pole=BodyMath.sub(k,h);
                if(BodyMath.len(BodyMath.cross(pole,BodyMath.sub(a,h)))<1e-7) pole=frame.f;
                double[][] ik=BodyMath.twoBone(h,k,a,ankles[s],pole);
                if(ik==null || BodyMath.len(BodyMath.sub(ik[1],ankles[s]))>2e-5) return;
                if(!aim(ap,thigh[s],BodyMath.sub(k,h),BodyMath.sub(ik[0],h),h,sign)) return;
                k=point(ap,calf[s]); a=point(ap,foot[s]);
                if(!aim(ap,calf[s],BodyMath.sub(a,k),BodyMath.sub(ankles[s],k),k,sign)) return;
                if(BodyMath.len(BodyMath.sub(point(ap,foot[s]),ankles[s]))>5e-5) return;
                // Preserve vanilla ankle position AND orientation, keeping toes on their original plane.
                ap.getBoneModelTransform(bound.getBoneAt(foot[s]).parent.index,parent);
                if(Matrix4f.invert(parent,inv)==null) return;
                ap.boneTransforms[foot[s]].mul(feet[s],inv);
            }
            committed=true; degrees=Math.toDegrees(angle); applications++;
        } finally {
            if(!committed) for(int i=0;i<7;i++) ap.boneTransforms[ids[i]].set(backup[i]);
        }
    }
    private static boolean bind(AnimationPlayer ap) {
        SkinningData data=ap.getSkinningData();
        if(data==null) return false;
        if(data==bound) return root>=0;
        HashMap<String,Integer> names=ap.getSkinningBoneIndices();
        root=names.getOrDefault("Bip01",-1);
        for(int s=0;s<2;s++) {
            String side=s==0?"L":"R";
            thigh[s]=names.getOrDefault("Bip01_"+side+"_Thigh",-1);
            calf[s]=names.getOrDefault("Bip01_"+side+"_Calf",-1);
            foot[s]=names.getOrDefault("Bip01_"+side+"_Foot",-1);
            if(thigh[s]<0||calf[s]<0||foot[s]<0) {root=-1;break;}
            if(data.getBoneAt(calf[s]).parent!=data.getBoneAt(thigh[s]) || data.getBoneAt(foot[s]).parent!=data.getBoneAt(calf[s])) {root=-1;break;}
        }
        if(root>=0 && data.getBoneAt(root).parent==null) root=-1;
        bound=data; return root>=0;
    }
    private static boolean aim(AnimationPlayer ap,int bone,double[] from,double[] to,double[] pivot,int sign) {
        double[] aa=BodyMath.axisAngle(from,to);
        return aa!=null && (aa[3]<1e-7 || rotate(ap,bone,aa,aa[3],pivot,sign));
    }
    private static boolean rotate(AnimationPlayer ap,int bone,double[] axis,double angle,double[] pivot,int sign) {
        ap.getBoneModelTransform(bound.getBoneAt(bone).parent.index,parent);
        if(Matrix4f.invert(parent,inv)==null) return false;
        ap.getBoneModelTransform(bone,model);
        HelperFunctions.getPosition(model,pos);
        double[] moved=BodyMath.add(pivot,BodyMath.rotate(BodyMath.sub(new double[]{pos.x,pos.y,pos.z},pivot),axis,angle));
        HelperFunctions.setPosition(model,0,0,0);
        double h=angle*sign*.5, sine=Math.sin(h);
        q.set((float)(axis[0]*sine),(float)(axis[1]*sine),(float)(axis[2]*sine),(float)Math.cos(h));
        rot.setIdentity(); HelperFunctions.CreateFromQuaternion(q,rot);
        Matrix4f.mul(model,rot,model);
        HelperFunctions.setPosition(model,(float)moved[0],(float)moved[1],(float)moved[2]);
        ap.boneTransforms[bone].mul(model,inv); return true;
    }
    private static double[] point(AnimationPlayer ap,int bone) {
        ap.getBoneModelTransform(bone,model); HelperFunctions.getPosition(model,pos);
        return new double[]{pos.x,pos.y,pos.z};
    }
}
