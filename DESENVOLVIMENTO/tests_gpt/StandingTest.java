package kinetic.turn;
import org.lwjgl.util.vector.*;
import zombie.core.skinnedmodel.*;
import zombie.core.skinnedmodel.animation.*;
import zombie.core.skinnedmodel.model.*;
import zombie.characters.IsoPlayer;

/** Regression: the render hook must not alter a stationary turn even with stored offsets. */
public class StandingTest {
 static int checks;
 static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static AnimationPlayer skeleton(){
  String[] names={"Translation_Data","Bip01","Bip01_Pelvis","Bip01_Spine","Bip01_L_Thigh","Bip01_L_Calf","Bip01_L_Foot","Bip01_R_Thigh","Bip01_R_Calf","Bip01_R_Foot","Bip01_Spine1","Bip01_Neck","Bip01_Head","Bip01_L_UpperArm","Bip01_R_UpperArm","Bip01_L_Toe0"};
  int[] parents={-1,0,1,2,3,4,5,3,7,8,3,10,11,10,10,6};
  double[][] pts={{0,0,0},{0,.9,0},{0,.9,0},{0,.9,0},{-.1,.9,0},{-.1,.46,.15},{-.1,.03,0},{.1,.9,0},{.1,.46,.15},{.1,.03,0},{0,1.15,0},{0,1.4,0},{0,1.65,0},{-.25,1.4,0},{.25,1.4,0},{-.1,.03,.12}};
  AnimationPlayer ap=new AnimationPlayer();ap.data=new SkinningData();ap.data.bones=new SkinningBone[names.length];ap.boneTransforms=new AnimatorsBoneTransform[names.length];
  for(int i=0;i<names.length;i++){SkinningBone b=new SkinningBone();b.index=i;b.name=names[i];b.parent=parents[i]<0?null:ap.data.bones[parents[i]];ap.data.bones[i]=b;ap.names.put(names[i],i);ap.boneTransforms[i]=AnimatorsBoneTransform.alloc();double[] p=parents[i]<0?new double[3]:pts[parents[i]];HelperFunctions.setPosition(ap.boneTransforms[i].local,(float)(pts[i][0]-p[0]),(float)(pts[i][1]-p[1]),(float)(pts[i][2]-p[2]));}
  return ap;
 }
 public static void main(String[] args){
  Main.player=new IsoPlayer();Main.player.moving=false;Main.leanNeutral=true;Main.bodyTurning=true;
  Main.leanEnabled=Main.leadEnabled=Main.inertiaEnabled=true;
  HelperFunctions.convention=1;
  AnimationPlayer ap=skeleton();Main.leanPlayer=ap;
  Matrix4f[] original=new Matrix4f[ap.boneTransforms.length];for(int i=0;i<original.length;i++)original[i]=new Matrix4f(ap.boneTransforms[i].local);
  for(int preset=1;preset<=3;preset++)for(int fps:new int[]{20,30,60,144}) {
   Lean.applyPreset(preset);Main.motionDt=1.0/fps;
   // Simulate repeated 180 turns in both directions with residual moving offsets.
   for(int n=0;n<fps*4;n++) {
    Main.lean.roll=Math.toRadians(18);Main.lean.pitch=Math.toRadians(10);
    Main.lean.bodyRoll=Main.lean.bodyPitch=Math.toRadians(6);
    Main.lead.yaw=Math.toRadians((n%2==0?1:-1)*22);Main.lead.vel=5;
    LeanApply.inertia.active=.8;
    LeanApply.apply(ap);
    check(!Main.failed&&Main.leanEnabled&&Main.leadEnabled&&Main.inertiaEnabled,"hook did not disable layers");
    check(Main.lean.roll==0&&Main.lean.pitch==0&&Main.lean.bodyRoll==0&&Main.lean.bodyPitch==0,"stationary tilt cleared");
    check(Main.lead.yaw==0&&Main.lead.vel==0&&LeanApply.inertia.active==0,"stationary lead/inertia cleared");
    for(int i=0;i<original.length;i++)check(BodyTest.error(original[i],ap.boneTransforms[i].local)<1e-6,"native standing pose changed: "+i);
   }
  }
  for(int preset=1;preset<=3;preset++)for(int fps:new int[]{20,30,60,144}) {
   Lean.applyPreset(preset);Lean lean=new Lean();double dt=1.0/fps;
   for(int n=0;n<fps*8;n++) {
    // Angular changes without any positional movement cannot generate bank.
    lean.update(dt,0,0,Math.sin(n*dt*2)*Math.PI,1,Math.PI,0,1);
    check(lean.roll==0&&lean.pitch==0&&lean.bodyRoll==0&&lean.bodyPitch==0,"pure yaw created tilt");
   }
  }
  // Stop from movement clears stored spring momentum; resumed travel remains live.
  Lean lean=new Lean();for(int i=0;i<180;i++)lean.update(1.0/60,i*3.0/60,0,0,1,0,0,0);
  lean.roll=.25;lean.pitch=.15;lean.clearTilt();check(lean.roll==0&&lean.pitch==0&&lean.bodyPitch==0,"stop clears carry");
  for(int i=180;i<360;i++)lean.update(1.0/60,i*3.0/60,0,0,1,0,0,0);
  check(lean.bodyPitch>0,"travel resumes after standing gate");
  System.out.println("PASS stationary turn/stop/resume: "+checks+" checks; no game runtime");
 }
}
