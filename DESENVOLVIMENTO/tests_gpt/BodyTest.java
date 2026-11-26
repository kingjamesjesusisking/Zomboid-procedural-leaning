package kinetic.turn;
import org.lwjgl.util.vector.*;
import zombie.core.skinnedmodel.*;
import zombie.core.skinnedmodel.animation.*;
import zombie.core.skinnedmodel.model.*;
import zombie.characters.IsoPlayer;
import java.util.*;
public class BodyTest {
 static int checks;
 static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static AnimationPlayer skeleton(double stride,double flex) {
  String[] names={"Translation_Data","Bip01","Bip01_Pelvis","Bip01_Spine","Bip01_L_Thigh","Bip01_L_Calf","Bip01_L_Foot","Bip01_R_Thigh","Bip01_R_Calf","Bip01_R_Foot"};
  int[] parents={-1,0,1,2,3,4,5,3,7,8};
  double[][] pts={{0,0,0},{0,.9,0},{0,.9,0},{0,.9,0},{-.1,.9,0},{-.1,.46,flex},{-.1,.03,stride},{.1,.9,0},{.1,.46,flex},{.1,.03,-stride}};
  AnimationPlayer ap=new AnimationPlayer();ap.data=new SkinningData();ap.data.bones=new SkinningBone[names.length];ap.boneTransforms=new AnimatorsBoneTransform[names.length];
  for(int i=0;i<names.length;i++){SkinningBone b=new SkinningBone();b.index=i;b.name=names[i];b.parent=parents[i]<0?null:ap.data.bones[parents[i]];ap.data.bones[i]=b;ap.names.put(names[i],i);ap.boneTransforms[i]=AnimatorsBoneTransform.alloc();double[] p=parents[i]<0?new double[3]:pts[parents[i]];HelperFunctions.setPosition(ap.boneTransforms[i].local,(float)(pts[i][0]-p[0]),(float)(pts[i][1]-p[1]),(float)(pts[i][2]-p[2]));}
  return ap;
 }
 static double error(Matrix4f a,Matrix4f b) {float[] av=new float[16],bv=new float[16];var ab=java.nio.FloatBuffer.wrap(av);var bb=java.nio.FloatBuffer.wrap(bv);a.store(ab);b.store(bb);double e=0;for(int i=0;i<16;i++)e=Math.max(e,Math.abs(av[i]-bv[i]));return e;}
 public static void main(String[] args) {
  Main.player=new IsoPlayer();Main.bodyTurning=false;
  LeanGeom frame=new LeanGeom();frame.u[1]=1;frame.r[0]=1;frame.f[2]=1;
  Random r=new Random(42);int applied=0;
  for(int preset=1;preset<=3;preset++) {Lean.applyPreset(preset);
  for(int convention:new int[]{1,-1}) {HelperFunctions.convention=convention;int sign=-convention;
   for(int n=0;n<1000;n++) {
    AnimationPlayer ap=skeleton(r.nextDouble()*.3,r.nextDouble()*.13+.01);
    Matrix4f l=new Matrix4f(), rr=new Matrix4f();ap.getBoneModelTransform(6,l);ap.getBoneModelTransform(9,rr);
    Main.lean.bodyPitch=Lean.bodyMaxAngle()*(r.nextDouble()*2-1);Main.lean.bodyRoll=Lean.bodyMaxAngle()*(r.nextDouble()*2-1);Main.lean.roll=0;
    BodyApply.apply(ap,frame,sign);
    check(error(l,ap.getBoneModelTransform(6,new Matrix4f()))<1e-5,"left foot moved");check(error(rr,ap.getBoneModelTransform(9,new Matrix4f()))<1e-5,"right foot moved");
    check(BodyApply.degrees<=Math.toDegrees(Lean.bodyMaxAngle())+0.00001,"angle cap");if(BodyApply.degrees>0)applied++;
   }
  }
  }
  check(applied>5400,"layer should actually engage: "+applied);
  AnimationPlayer ap=skeleton(.1,.1);Main.player.aiming=true;BodyApply.apply(ap,frame,-1);check(BodyApply.degrees==0,"aim guard");Main.player.aiming=false;Main.player.moving=false;BodyApply.apply(ap,frame,-1);check(BodyApply.degrees==0,"idle guard");Main.player.moving=true;Main.bodyTurning=true;BodyApply.apply(ap,frame,-1);check(BodyApply.degrees==0,"turn guard");Main.bodyTurning=false;
  for(int preset=1;preset<=3;preset++) {Lean.applyPreset(preset);
  check(Math.abs(Math.toDegrees(Lean.bodyMaxAngle())-2*preset)<1e-10,"preset angle mapping");
  for(int fps:new int[]{20,30,60,144})for(double speed:new double[]{.8,2,4.5})for(double heading:new double[]{0,Math.PI/2,Math.PI,-Math.PI/2}) {
   Lean lean=new Lean();double dt=1.0/fps;for(int i=0;i<fps*3;i++)lean.update(dt,Math.cos(heading)*speed*i*dt,Math.sin(heading)*speed*i*dt,0,1,0,0,0);
   check(Math.hypot(lean.bodyPitch,lean.bodyRoll)<=Lean.bodyMaxAngle()+1e-5,"drive cap");check(lean.bodyPitch*Math.cos(heading)+lean.bodyRoll*-Math.sin(heading)>0,"travel direction");
   for(int i=0;i<fps*3;i++)lean.update(dt,Math.cos(heading)*speed*(fps*3-1)*dt,Math.sin(heading)*speed*(fps*3-1)*dt,0,1,0,0,0);
   check(Math.hypot(lean.bodyPitch,lean.bodyRoll)<1e-5,"stop settles");
  }
  }
  for(int preset=1;preset<=3;preset++) {
   Lean.applyPreset(preset);Main.lean.bodyPitch=Lean.bodyMaxAngle();Main.lean.bodyRoll=Main.lean.roll=0;
   BodyApply.apply(skeleton(0,.25),frame,-HelperFunctions.convention);
   check(Math.abs(BodyApply.degrees-2*preset)<.001,"relaxed pose reaches preset cap");
  }
  System.out.println("PASS body/legs/drive: "+checks+" checks; applied "+applied+"/6000 poses; both matrix signs; no game runtime");
 }
}
