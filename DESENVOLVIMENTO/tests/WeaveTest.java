import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.pool.TypePool;
import net.bytebuddy.matcher.ElementMatchers;
import net.bytebuddy.jar.asm.*;
public class WeaveTest {
 public static void main(String[] args)throws Exception {
  ClassFileLocator base=new ClassFileLocator.Compound(new ClassFileLocator.ForFolder(new java.io.File(args[0])),ClassFileLocator.ForJarFile.of(new java.io.File(args[1])),ClassFileLocator.ForJarFile.of(new java.io.File(args[2])),ClassFileLocator.ForClassLoader.ofPlatformLoader());
  for(String[] pair:new String[][]{{"kinetic.TurnPatches$Post","zombie.characters.IsoPlayer","postupdate"},{"kinetic.TurnPatches$Turn","zombie.characters.IsoGameCharacter","shouldBeTurning"},{"kinetic.TurnPatches$LeanBones","zombie.core.skinnedmodel.animation.AnimationPlayer","applyBoneReParenting"},{"kinetic.TurnPatches$Angles","zombie.core.skinnedmodel.animation.AnimationPlayer","DoAngles"},{"kinetic.TurnPatches$TargetDir","zombie.core.skinnedmodel.animation.AnimationPlayer","setTargetDirection"},{"kinetic.IdlePatches$Ext","zombie.characters.IsoPlayer","updateExt"},{"kinetic.WallPatches$Pose","zombie.core.skinnedmodel.animation.AnimationPlayer","updateModelTransforms"}}) {
   byte[] raw=base.locate(pair[0]).resolve();ClassWriter w=new ClassWriter(0);
   new ClassReader(raw).accept(new ClassVisitor(Opcodes.ASM9,w){
    String rewrite(String s){return s.replace("me/zed_0xff/zombie_buddy/Patch$Return","net/bytebuddy/asm/Advice$Return").replace("me/zed_0xff/zombie_buddy/Patch$OnEnter","net/bytebuddy/asm/Advice$OnMethodEnter").replace("me/zed_0xff/zombie_buddy/Patch$OnExit","net/bytebuddy/asm/Advice$OnMethodExit").replace("me/zed_0xff/zombie_buddy/Patch$This","net/bytebuddy/asm/Advice$This").replace("me/zed_0xff/zombie_buddy/Patch$Argument","net/bytebuddy/asm/Advice$Argument");}
    public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){return new MethodVisitor(Opcodes.ASM9,super.visitMethod(a,n,d,s,e)){
     public AnnotationVisitor visitAnnotation(String d,boolean v){AnnotationVisitor av=super.visitAnnotation(rewrite(d),v);if(d.endsWith("Patch$OnEnter;"))return new AnnotationVisitor(Opcodes.ASM9,av){ public void visit(String n,Object value){if(n.equals("skipOn")){if(Boolean.TRUE.equals(value))super.visit(n,Type.getType("Lnet/bytebuddy/asm/Advice$OnNonDefaultValue;"));}else super.visit(n,value);}};return av;}
     public AnnotationVisitor visitParameterAnnotation(int p,String d,boolean v){return super.visitParameterAnnotation(p,rewrite(d),v);}
    };}
   },0);
   ClassFileLocator locator=new ClassFileLocator.Compound(ClassFileLocator.Simple.of(pair[0],w.toByteArray()),base);
   TypePool pool=TypePool.Default.of(locator);
   byte[] result=new ByteBuddy().redefine(pool.describe(pair[1]).resolve(),locator).visit(Advice.to(pool.describe(pair[0]).resolve(),locator).on(ElementMatchers.named(pair[2]))).make().getBytes();
   if(result.length==0)throw new AssertionError();
   System.out.println("PASS offline advice weaving: "+pair[1]+"."+pair[2]+" ("+result.length+" bytes)");
  }
 }
}
