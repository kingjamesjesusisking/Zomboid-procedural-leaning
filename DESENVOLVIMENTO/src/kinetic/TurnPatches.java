package kinetic;
// ZombieBuddy only applies @Patch classes whose package is EXACTLY javaPkgName (kinetic), not sub-packages.
import me.zed_0xff.zombie_buddy.Patch;
import zombie.characters.*;
public final class TurnPatches {
 @Patch(className="zombie.characters.IsoPlayer",methodName="postupdate",strictMatch=true)
 public static final class Post {
  @Patch.OnEnter public static void enter(@Patch.This IsoPlayer p){kinetic.turn.Main.beforePost(p);}
 }
 /** After vanilla twist bones, before model/skin transforms (Viewpoint HeadLook runs later). */
 @Patch(className="zombie.core.skinnedmodel.animation.AnimationPlayer",methodName="applyBoneReParenting",strictMatch=true)
 public static final class LeanBones {
  @Patch.OnEnter public static void enter(@Patch.This zombie.core.skinnedmodel.animation.AnimationPlayer a){kinetic.turn.Npc.leanBones(a);} // v0.8.0: player, or an NPC in its own context
 }
 /** v0.3.2 reversal guard: vanilla body turn + twist see the committed turn side (restored on exit). */
 @Patch(className="zombie.core.skinnedmodel.animation.AnimationPlayer",methodName="DoAngles",strictMatch=true)
 public static final class Angles {
  @Patch.OnEnter public static void enter(@Patch.This zombie.core.skinnedmodel.animation.AnimationPlayer a){kinetic.turn.Main.beforeAngles(a);}
  @Patch.OnExit public static void exit(@Patch.This zombie.core.skinnedmodel.animation.AnimationPlayer a){kinetic.turn.Main.afterAngles(a);}
 }
 /** v0.3.2: the targetTwist anim variable (picks turn_*_180L/R) must not flip sign mid-turn. */
 @Patch(className="zombie.core.skinnedmodel.animation.AnimationPlayer",methodName="setTargetDirection",strictMatch=true)
 public static final class TargetDir {
  @Patch.OnExit public static void exit(@Patch.This zombie.core.skinnedmodel.animation.AnimationPlayer a){kinetic.turn.Main.afterTargetDirection(a);}
 }
 @Patch(className="zombie.characters.IsoGameCharacter",methodName="shouldBeTurning",strictMatch=true)
 public static final class Turn {
  @Patch.OnExit public static void exit(@Patch.This IsoGameCharacter c,@Patch.Return(readOnly=false) boolean result){result=kinetic.turn.Main.requestTurn(c,result);}
 }
}
