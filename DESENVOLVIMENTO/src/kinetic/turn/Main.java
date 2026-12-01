package kinetic.turn;
import java.util.*;
import me.zed_0xff.zombie_buddy.Exposer;
import zombie.GameTime;
import zombie.characters.*;
import zombie.network.*;
public final class Main {
 public static final String VERSION="0.8.3";
 // ---- load posture (v0.4.0) ----
 public static Posture posture=new Posture(); // v0.8.0: per character (Npc swaps it)
 // ---- head look (v0.6.0) ----
 public static HeadLook look=new HeadLook(System.nanoTime());
 static HeadLook.Target[] lookBuf=new HeadLook.Target[48];
 public static int lookSeen;
 /** v0.6.1: seconds left before the head may look again after a turn. */
 static double lookQuiet;
 /** v0.6.2 black box: why the head is not looking, and the closest zombie in view (tiles, NaN = none). */
 static int lookWhy;
 static double nearestZombie=Double.NaN;
 static final double LOOK_QUIET=0.35;
 public static boolean enabled=true,owned,failed;
 public static IsoPlayer player;
 public static final TurnController controller=new TurnController();
 // ---- procedural lean (v0.2.0) ----
 public static Lean lean=new Lean();
 public static volatile zombie.core.skinnedmodel.animation.AnimationPlayer leanPlayer;
 public static volatile boolean leanEnabled=true;
 public static String leanReason="waiting";
 // ---- lead + inertia (v0.3.0) ----
 public static Lead lead=new Lead();
 public static volatile boolean leadEnabled=true,inertiaEnabled=true,inertiaAllow=true,inertiaSettle;
 /** v0.3.3: true while any native turn plays or the heading is far off: lead and inertia stand down. */
 public static volatile boolean bodyTurning;
 private static double lastBodyAngle=Double.NaN,bodyRate,recGap;
 private static String recState="";
 private static boolean recTurnAround,recValid;
 public static volatile double motionDt=1/60.0;
 public static int inertiaPreset=2;
 // ---- reversal guard (v0.3.2) ----
 public static TwistGuard twistGuard=new TwistGuard();
 // v0.8.2 (Steam reports: "turn around too quick ... from the waist up does a 360 rotate with their torso"): the
 // reversal guard kept a 180 turning the LONG way (body target and torso twist up to 172 deg past the real one), so a
 // quick back-and-forth spun the torso all the way round. Off: 180s turn the vanilla way (shortest side).
 public static volatile boolean guardEnabled=false,guardEligible,leanNeutral;
 // v0.8.2 (Steam: "folding in on themselves" / head down to the crotch when rotating in place, even with Turn in
 // place off): load posture + head look keep bending during a native turn, where the skeleton spins inside model space.
 // They fade out during any turn and back in after it. 1 = full, 0 = off.
 public static double turnFade=1;
 // v0.8.3 (Steam, homiemane: "folds into themselves when you do a 180", isometric only): a moving 180 (W -> S) plays
 // turn_*_180, which spins the skeleton inside model space; lean, lead and the body tilt bent along the locked frame,
 // so "forward" became backward / sideways mid-turn. They fade out on a REVERSAL only (180 clip, or the target over
 // REVERSAL_GAP away) and come back after it; ordinary curves and 8-way snaps keep their lean.
 public static double reverseFade=1;
 static final double REVERSAL_GAP=Math.toRadians(100);
 static final double TURN_FADE_OUT=0.10,TURN_FADE_IN=0.40;
 private static float savedTarget,guardedTarget;
 private static boolean targetGuarded,twistFieldsTried;
 private static java.lang.reflect.Field twistField,excessField;
 public static long twistRewrites;
 public static final Set<String> ALLOWED=Set.of("idle","turning","turning180","turningIdle180","slowidleblend");
 public static long hooks,frames,turnQueries,turnRequests;
 public static double camera,feet,error;
 public static String reason="waiting for player",failure="";
 public static void main(String[] args){Exposer.exposeClass(Main.class,"KineticTurn");System.out.println("[KINETIC] "+VERSION+" - idle camera turn + lean + upper-body lead + transition inertia + reversal guard + head look + walk start/stop + black box");}
 public static boolean toggle(){enabled=!enabled;release();return enabled;}
 /** Called from Mod Options (Lua). */
 public static void configure(int leanPreset,boolean leanOn,boolean turnOn){configureAll(leanPreset,leanOn,turnOn,inertiaPreset,leadEnabled);}
 /** @param inertia 1 = off, 2 = light, 3 = medium, 4 = strong (combo index) */
 public static void configureAll(int leanPreset,boolean leanOn,boolean turnOn,int inertia,boolean leadOn){
  inertiaPreset=Math.max(1,Math.min(4,inertia));
  Inertia.halfLife=new double[]{0,0.10,0.16,0.24}[inertiaPreset-1];
  inertiaEnabled=inertiaPreset>1;
  if(!inertiaEnabled)LeanApply.inertia.reset();
  leadEnabled=leadOn;if(!leadOn)lead.reset();
  Lean.applyPreset(leanPreset);
  if(leanEnabled!=leanOn){leanEnabled=leanOn;if(!leanOn)lean.reset();}
  if(enabled!=turnOn){enabled=turnOn;release();}
  System.out.println("[KINETIC] options: lean "+(leanOn?Lean.presetName():"OFF")+", turn "+(turnOn?"ON":"OFF")+", inertia "+new String[]{"OFF","LIGHT","MEDIUM","STRONG"}[inertiaPreset-1]+", lead "+(leadOn?"ON":"OFF"));
 }
 /** Lua (Mod Options). */
 public static void configurePosture(boolean on){Posture.enabled=on;System.out.println("[KINETIC] options: load posture "+(on?"ON":"OFF"));}
 /** Lua (Mod Options), v0.6.0. */
 public static void configureLook(boolean on){HeadLook.enabled=on;System.out.println("[KINETIC] options: head look "+(on?"ON":"OFF"));}
 /** Lua (Mod Options), v0.6.0: walk start/stop steps. */
 public static void configureStartStop(boolean on){StartStop.enabled=on;System.out.println("[KINETIC] options: walk start/stop "+(on?"ON":"OFF"));}
 /**
  * v0.6.0 head look targets: what the player can see this frame (the game's own spotted list,
  * filled by IsoPlayer.updateLOS). Zombies faking death are skipped: looking at them would give them away.
  */
 static void updateLook(IsoPlayer p,double dt,String blocked,boolean attacking,String state){
  boolean me=p==IsoPlayer.players[0];
  boolean firstPerson=false;
  // v0.8.0: the camera is the player's; an NPC is never "in first person"
  if(me)try{firstPerson=CameraBridge.enabled!=null&&CameraBridge.enabled.getBoolean(null)&&!CameraBridge.thirdPerson.getBoolean(null);}catch(Throwable ignored){}
  // Head-mounted first-person cameras would turn with the head: never in first person.
  boolean allowed=HeadLook.enabled&&blocked==null&&!p.isAiming()&&!attacking&&!firstPerson&&!"ext".equals(state);
  // v0.6.2 black box: why the head is not looking (see Blackbox HEADER).
  lookWhy=!HeadLook.enabled?7:"turning".equals(blocked)?6:blocked!=null?1:p.isAiming()?2:attacking?3:firstPerson?4:"ext".equals(state)?5:0;
  int n=0;
  nearestZombie=Double.NaN;
  // v0.8.0: an NPC has no spotted list of its own (Storytelling skips its LOS update): Npc.seen scans for it
  java.util.List<?> list=me?p.getSpottedList():Npc.seen(p);
  for(int i=0;i<list.size();i++){
   if(list.get(i) instanceof IsoZombie z&&!z.isDead()){
    double d=Math.hypot(z.getX()-p.getX(),z.getY()-p.getY());
    if(!(d>=nearestZombie))nearestZombie=d;
   }
  }
  if(me&&Double.isFinite(nearestZombie))Blackbox.zombieClose(nearestZombie);
  if(allowed){
   // v0.6.1: the vanilla twist (same sign as the turn gap, max ~15 deg) already turns the upper
   // body toward the target direction: aim from there, or the head overshoots by the twist.
   var ap=p.getAnimationPlayer();
   double tw=ap.getTwistAngle();if(!Double.isFinite(tw))tw=0;
   double px=p.getX(),py=p.getY(),pz=p.getZ(),body=ap.getAngle()+tw;
   for(int i=0;i<list.size()&&n<lookBuf.length;i++){
    Object o=list.get(i);
    if(!(o instanceof IsoGameCharacter c)||c==p||c.isDead())continue;
    boolean isZ=c instanceof IsoZombie,animal=c instanceof zombie.characters.animals.IsoAnimal;
    if(!isZ&&!animal)continue;
    if(isZ&&((IsoZombie)c).isFakeDead())continue;
    if(Math.abs(c.getZ()-pz)>0.9)continue;
    double dx=c.getX()-px,dy=c.getY()-py,d=Math.hypot(dx,dy);
    if(d<0.3||d>HeadLook.range)continue;
    HeadLook.Target t=lookBuf[n];if(t==null)lookBuf[n]=t=new HeadLook.Target();
    boolean chasing=isZ&&((IsoZombie)c).getTarget()==p;
    boolean floor=c.isOnFloor()||(isZ&&((IsoZombie)c).isCrawling());
    t.set(System.identityHashCode(c)+1L,TurnController.wrap(Math.atan2(dy,dx)-body),d,isZ,chasing,floor);
    n++;
   }
  }
  lookSeen=n;
  int speed=!p.isPlayerMoving()?0:(p.isRunning()||p.isSprinting())?2:1;
  look.update(dt,lookBuf,n,speed,allowed);
 }
 public static boolean toggleLean(){leanEnabled=!leanEnabled;if(!leanEnabled)lean.reset();return leanEnabled;}
 /**
  * v0.8.0 NPC support: fresh per-character state. Npc.fresh() calls this (with the player's state saved aside)
  * to build one context per NPC; the statics below are swapped in and out around that NPC's update and bones.
  */
 static void resetPerCharacter(){
  posture=new Posture();look=new HeadLook(System.nanoTime());lookBuf=new HeadLook.Target[48];lookSeen=0;lookQuiet=0;lookWhy=0;nearestZombie=Double.NaN;
  player=null;lean=new Lean();leanPlayer=null;leanReason="waiting";lead=new Lead();
  bodyTurning=false;lastBodyAngle=Double.NaN;bodyRate=0;recGap=0;recState="";recTurnAround=false;recValid=false;motionDt=1/60.0;
  twistGuard=new TwistGuard();guardEligible=false;leanNeutral=false;savedTarget=0;guardedTarget=0;targetGuarded=false;
  inertiaAllow=true;inertiaSettle=false;
 }
 /** v0.8.0: one NPC's motion layers (lean, lead, posture, head look), inside its own context (Npc.post). */
 static void npcUpdate(IsoPlayer p){
  if(player!=p){lean.reset();lead.reset();LeanApply.inertia.reset();twistGuard.release();leanNeutral=false;player=p;}
  try{p.setVariable(StartStop.VAR,StartStop.enabled);}catch(Throwable ignored){} // walk start/stop: the AnimSet is shared
  updateLean(p,GameTime.getInstance().getRealworldSecondsSinceLastUpdate());
 }
 /** Motion layer (lean, lead, inertia) runs every frame, also while moving. */
 static void updateLean(IsoPlayer p,double dt){
  motionDt=dt;
  if(!p.hasAnimationPlayer()){leanPlayer=null;return;}
  leanPlayer=p.getAnimationPlayer();
  var anim=p.getAnimationPlayer();
  // v0.7.0: local skeleton only, so it also runs on MP clients (never on a server).
  String blocked=Net.localBlock();
  if(blocked!=null){}
  else if(p.isDead()||p.isAsleep()||p.getVehicle()!=null)blocked="dead/sleep/vehicle";
  else if(p.isClimbing()||p.isFalling()||p.isOnFloor()||p.isRagdoll()||p.isGrappling()||p.isBeingGrappled()||p.isSitting())blocked="special movement";
  else if(!p.getCharacterActions().isEmpty())blocked="timed action";
  boolean attacking=p.isAttacking()||p.IsInMeleeAttack()||p.isPerformingAttackAnimation();
  guardEligible=guardEnabled&&Net.facingBlock()==null&&!p.isDead()&&p.getVehicle()==null&&!p.isClimbing()&&!p.isFalling()&&!p.isOnFloor()&&!p.isRagdoll()&&!p.isGrappling()&&!p.isBeingGrappled()&&!p.isSitting();
  if(!guardEligible)twistGuard.release();
  String state=String.valueOf(p.getCurrentActionContextStateName());
  // Native turn-around (turn_*_180L/R): the animation owns the upper body (maxTorsoTwist 5).
  boolean turningAround=p.isTurningAround()||state.contains("180");
  // Gap on the committed turn side: never flips sign when the target sits ~180 degrees behind.
  double gap=twistGuard.gap(anim.getAngle(),anim.getTargetAngle());
  // v0.3.3: any native turn (turn, turn_*_180, deferred root rotation), a far-off heading or a
  // fast body spin = the animation is rotating the body. Lead and inertia must not add to it.
  double bodyAngle=anim.getAngle();
  if(Double.isFinite(lastBodyAngle)&&dt>0&&dt<=0.25){double r=TurnController.difference(lastBodyAngle,bodyAngle)/dt;bodyRate+=(r-bodyRate)*(1-Math.exp(-dt/0.05));}
  lastBodyAngle=bodyAngle;
  recState=state;recTurnAround=turningAround;recGap=gap;recValid=true;
  double deferredW=anim.getDeferredRotationWeight();
  bodyTurning=turningAround||state.startsWith("turn")||deferredW>0.05||Math.abs(gap)>Math.toRadians(60)
   ||Math.abs(bodyRate)>Math.toRadians(150)||controller.turning;
  // Attacks are intentionally snappy: never smooth them, only the transitions around them.
  inertiaAllow=!attacking&&!p.isRagdoll();
  inertiaSettle=bodyTurning;
  // Lead: chest turns toward the new heading first. Off while aiming (vanilla aim twist owns it)
  // and while a native turn animation already turns the upper body.
  if(leadEnabled){
   // controller.turning: our idle camera turn requests the native turn this very tick.
   boolean nativeTurn=turningAround||state.startsWith("turn")||deferredW>0.05||controller.turning;
   boolean allowed=blocked==null&&!p.isAiming()&&!attacking;
   lead.update(dt,gap,anim.getTwistAngle(),allowed,nativeTurn);
  }else lead.reset();
  // v0.4.0 load posture: own option, independent of the lean. Off while the pose is owned by
  // something else (aim, attack, sneak crouch, climb, actions, vehicle...).
  boolean postureAllowed=blocked==null&&!p.isAiming()&&!attacking&&!p.isSneaking();
  posture.update(dt,p.getInventoryWeight(),p.getMaxWeight(),postureAllowed);
  // v0.6.1: a turn in place rotates the skeleton inside model space while the body angle lags
  // behind it, so "the zombie is 70 deg to the right" is wrong for the whole turn: the head swung
  // across the body (the "360") and pulled Spine1 with it. The head stands down during any native
  // turn and for a short calm after it, then looks again from the new facing.
  if(bodyTurning||turningAround)lookQuiet=LOOK_QUIET;else if(dt>0&&dt<=0.25)lookQuiet=Math.max(0,lookQuiet-dt);
  turnFade=nextTurnFade(turnFade,bodyTurning||turningAround,dt);
  reverseFade=nextTurnFade(reverseFade,isReversal(turningAround,state,gap),dt);
  try{updateLook(p,dt,blocked!=null?blocked:lookQuiet>0?"turning":null,attacking,state);}catch(Throwable e){HeadLook.enabled=false;look.reset();System.out.println("[KINETIC] head look disabled: "+e);e.printStackTrace();}
  // v0.6.0: the body frame (LeanApply.geom) is measured on a neutral standing pose. With the lean
  // off, the posture and the head look still need it, so "neutral" no longer depends on the lean.
  if(!leanEnabled){leanNeutral=blocked==null&&!p.isAiming()&&!p.isPlayerMoving()&&!turningAround&&"idle".equals(state);leanReason="OFF";return;}
  double scale=1;
  if(p.isAiming())scale=0.35; // keep a little weight while aiming, never fight the aim pose
  if(p==IsoPlayer.players[0])try{if(CameraBridge.enabled!=null&&CameraBridge.enabled.getBoolean(null)&&!CameraBridge.thirdPerson.getBoolean(null))scale*=Lean.firstPersonScale;}catch(Throwable ignored){}
  if(blocked!=null){lean.block(dt);leanNeutral=false;leanReason=blocked;return;}
  double turnAnim=Math.max(anim.getDeferredRotationWeight(),turningAround?1:0);
  lean.update(dt,p.getX(),p.getY(),anim.getAngle(),scale,gap,anim.getTwistAngle(),turnAnim);
  leanNeutral=lean.neutral&&!p.isAiming()&&!p.isPlayerMoving()&&!turningAround&&"idle".equals(state);
  leanReason=LeanApply.status;
 }
 /** One black-box row (degrees). Never throws into the motion layer. */
 private static void record(IsoPlayer p,double dt,String state,boolean turningAround,double gap){
  try{
   var a=p.getAnimationPlayer();
   Blackbox.record(dt,state,row(turningAround?1:0,a.getDeferredRotationWeight(),Math.toDegrees(a.getAngle()),Math.toDegrees(a.getTargetAngle()),
    Math.toDegrees(gap),Math.toDegrees(a.getTwistAngle()),Math.toDegrees(a.getTargetTwistAngle()),twistGuard.side,
    Math.toDegrees(lead.yaw),Math.toDegrees(lead.target),Math.toDegrees(lean.roll),Math.toDegrees(lean.pitch),lean.guard,
    LeanApply.inertia.active,LeanApply.inertia.triggers,inertiaAllow&&!inertiaSettle?1:0,Blackbox.torsoSrc,Blackbox.torsoOut,
    lean.speed,p.isPlayerMoving()?1:0,controller.turning?1:0,Math.toDegrees(posture.angle),posture.ratio*100,LeanApply.postureUndone(),
    Math.toDegrees(look.yaw),Math.toDegrees(look.targetYaw),lookSeen,lookWhy,nearestZombie,Math.toDegrees(LeanApply.lastHipYaw)));
  }catch(Throwable ignored){}
 }
 /** v0.8.1: the black-box row in one reused array (the varargs call made a new double[30] every tick). Game thread only. */
 private static final double[] ROW=new double[30];
 private static double[] row(double a0,double a1,double a2,double a3,double a4,double a5,double a6,double a7,double a8,double a9,
   double a10,double a11,double a12,double a13,double a14,double a15,double a16,double a17,double a18,double a19,double a20,
   double a21,double a22,double a23,double a24,double a25,double a26,double a27,double a28,double a29){
  double[] r=ROW;
  r[0]=a0;r[1]=a1;r[2]=a2;r[3]=a3;r[4]=a4;r[5]=a5;r[6]=a6;r[7]=a7;r[8]=a8;r[9]=a9;r[10]=a10;r[11]=a11;r[12]=a12;r[13]=a13;
  r[14]=a14;r[15]=a15;r[16]=a16;r[17]=a17;r[18]=a18;r[19]=a19;r[20]=a20;r[21]=a21;r[22]=a22;r[23]=a23;r[24]=a24;r[25]=a25;
  r[26]=a26;r[27]=a27;r[28]=a28;r[29]=a29;
  return r;
 }
 public static String blackboxInfo(){return String.format(Locale.ROOT,"CAIXA-PRETA | tronco x quadril: anim %+.0f deg, final %+.0f deg | turning %s | ultimo arquivo: %s",Blackbox.torsoSrc,Blackbox.torsoOut,bodyTurning?"SIM":"nao",Blackbox.last.isEmpty()?"-":Blackbox.last);}
 public static String dumpBlackbox(){String f=Blackbox.dumpNow();return f!=null?f:Blackbox.last;}
/** v0.8.3: pure: a reversal = a native 180 turn, or the body target more than REVERSAL_GAP away. */
 public static boolean isReversal(boolean turningAround,String state,double gap){
  return turningAround||(state!=null&&state.contains("180"))||(Double.isFinite(gap)&&Math.abs(gap)>REVERSAL_GAP);
 }
 /** v0.8.2: pure: the posture / look weight eases to 0 within TURN_FADE_OUT s of a turn starting, back in TURN_FADE_IN s. */
 public static double nextTurnFade(double fade,boolean turning,double dt){
  if(!(dt>0)||dt>0.25)return turning?0:fade;
  double v=turning?fade-dt/TURN_FADE_OUT:fade+dt/TURN_FADE_IN;
  return Math.max(0,Math.min(1,v));
 }
 /** OnEnter AnimationPlayer.DoAngles: vanilla turns the body and the twist toward the guarded target. */
 public static void beforeAngles(zombie.core.skinnedmodel.animation.AnimationPlayer a){
  if(a!=leanPlayer)return;
  afterAngles(a); // safety: undo a previous call whose exit advice did not run
  if(!guardEligible)return;
  try{
   float target=a.getTargetAngle();
   double guarded=twistGuard.guard(a.getAngle(),target);
   if(guarded!=target){savedTarget=target;guardedTarget=(float)guarded;a.setTargetAngle(guardedTarget);targetGuarded=true;}
  }catch(Throwable e){guardEnabled=false;System.out.println("[KINETIC] reversal guard disabled: "+e);e.printStackTrace();}
 }
 /** OnExit DoAngles: the real target is back, so nothing of ours persists between frames. */
 public static void afterAngles(zombie.core.skinnedmodel.animation.AnimationPlayer a){
  if(a!=leanPlayer||!targetGuarded)return;
  targetGuarded=false;
  if(a.getTargetAngle()==guardedTarget)a.setTargetAngle(savedTarget);
 }
 /**
  * OnExit AnimationPlayer.setTargetDirection: vanilla just wrote targetTwistAngle from the
  * shortest angle. The anim variable "targetTwist" picks turn_*_180L/R from its sign, and
  * the animator can read it before the next DoAngles, so it must already be on the committed side.
  */
 public static void afterTargetDirection(zombie.core.skinnedmodel.animation.AnimationPlayer a){
  if(a!=leanPlayer||!guardEligible||targetGuarded)return;
  try{
   float angle=a.getAngle(),target=a.getTargetAngle();
   double guarded=twistGuard.guard(angle,target);
   if(guarded==target)return;
   if(!twistFieldsTried){
    twistFieldsTried=true;
    twistField=zombie.core.skinnedmodel.animation.AnimationPlayer.class.getDeclaredField("targetTwistAngle");twistField.setAccessible(true);
    excessField=zombie.core.skinnedmodel.animation.AnimationPlayer.class.getDeclaredField("excessTwist");excessField.setAccessible(true);
   }
   if(twistField==null||excessField==null)return;
   // Same two lines as vanilla setTargetDirection, with the guarded target.
   float twist=zombie.core.math.PZMath.getClosestAngle(angle,(float)guarded);
   float max=a.getMaxTwistAngle();
   twistField.setFloat(a,twist);
   excessField.setFloat(a,zombie.core.math.PZMath.getClosestAngle(zombie.core.math.PZMath.clamp(twist,-max,max),twist));
   twistRewrites++;
  }catch(Throwable e){twistField=excessField=null;System.out.println("[KINETIC] twist guard unavailable (body guard still active): "+e);}
 }
 public static void release(){owned=false;controller.release();}
 public static String gate(IsoPlayer p){
  if(failed)return failure;if(!enabled)return "OFF";
  String mp=Net.facingBlock();if(mp!=null)return mp; // v0.7.0: writes the synced facing, SP only for now
  String cameraGate=CameraBridge.gate();if(cameraGate!=null)return cameraGate;
  if(p.isDead()||p.isAsleep()||p.getVehicle()!=null)return "dead/sleep/vehicle";
  if(p.isAiming()||p.isAttacking()||p.IsInMeleeAttack()||p.isPerformingAttackAnimation())return "aim/attack vanilla";
  if(p.isJustMoved()||p.isPlayerMoving()||p.pressedMovement(false))return "moving: vanilla";
  if(p.isClimbing()||p.isFalling()||p.isOnFloor()||p.isRagdoll()||p.isGrappling()||p.isBeingGrappled())return "special movement";
  if(p.getIgnoreMovement()||!p.getCharacterActions().isEmpty()||p.getPath2()!=null||p.isSitting())return "action/path/sit";
  String state=p.getCurrentActionContextStateName();if(!ALLOWED.contains(String.valueOf(state)))return "state: "+state;
  if(!p.hasAnimationPlayer()||!p.getAnimationPlayer().isReady())return "animation not ready";
  return null;
 }
 public static void beforePost(IsoPlayer p){
  if(p!=IsoPlayer.players[0]){Npc.post(p);return;} // v0.8.0: NPC survivors get the motion layers too
  Npc.game=Thread.currentThread();
  Npc.purge();
  try{
   if(player!=p){release();lean.reset();lead.reset();LeanApply.inertia.reset();twistGuard.release();leanNeutral=false;player=p;}
   hooks++;
   StartStop.tick(p);   // v0.6.0: never throws (disables itself)
   double leanDt=GameTime.getInstance().getRealworldSecondsSinceLastUpdate(); // real seconds: spring must not speed up with fast-forward
   recValid=false;
   updateLean(p,leanDt);
   if(recValid&&p.hasAnimationPlayer())record(p,leanDt,recState,recTurnAround,recGap);
   String blocked=gate(p);
   if(blocked!=null){release();reason=blocked;return;}
   double dt=GameTime.getInstance().getTimeDelta();feet=p.getAnimationPlayer().getAngle();camera=CameraBridge.yaw();
   controller.update(camera,feet,dt,true);owned=controller.initialized;frames++;
   error=TurnController.difference(feet,camera);
   // Set only desired heading, NEVER the animation's current angle or world position.
   double heading=controller.turning?controller.target:feet;
   p.setForwardDirection((float)Math.cos(heading),(float)Math.sin(heading));
   p.getAnimationPlayer().setTargetDirection((float)Math.cos(heading),(float)Math.sin(heading));
   reason=controller.turning?"TURN: requesting native foot turn":"LOOK: body within 40-degree dead zone";
   if(controller.turning)turnRequests++;
   if(controller.stallTime>2){failed=true;failure="VANILLA: native feet did not turn; send console.txt";release();reason=failure;System.out.println("[KINETIC TURN] stall; action="+p.getCurrentActionContextStateName()+" angle="+feet+" target="+heading+" queries="+turnQueries);}
  }catch(Throwable e){failed=true;failure="ERROR: "+e.getClass().getSimpleName();release();reason=failure;System.out.println("[KINETIC TURN] "+e);e.printStackTrace();}
 }
 public static boolean requestTurn(IsoGameCharacter c,boolean vanilla){
  if(c!=player||!owned||!enabled||failed)return vanilla;
  turnQueries++;
  // Never replace a native TRUE with false, and relinquish immediately on input/actions.
  if(!controller.turning||player.isAiming()||player.isJustMoved()||player.pressedMovement(false))return vanilla;
  return true;
 }
 public static String info(){return "KINETIC "+VERSION+" | TURN: "+reason+" | updates "+hooks;}
 public static String motionInfo(){return String.format(Locale.ROOT,"INERTIA %s | ativo %.1f deg | disparos %d   LEAD %s | %+.1f deg (alvo %+.1f)   GUARD %s lado %+d | %d/%d",inertiaEnabled?new String[]{"OFF","LIGHT","MEDIUM","STRONG"}[inertiaPreset-1]:"OFF",LeanApply.inertia.active,LeanApply.inertia.triggers,leadEnabled?"ON":"OFF",Math.toDegrees(lead.yaw),Math.toDegrees(lead.target),guardEligible?"ON":"--",twistGuard.side,twistGuard.hits,twistRewrites);}
 public static String leanInfo(){return String.format(Locale.ROOT,"LEAN %s %s | %s | roll %+.1f (alvo %+.1f) | pitch %+.1f (alvo %+.1f) | v %.2f m/s | guard x%.2f | aplicado %d | CARGA %s %.0f%% -> %.1f deg (alvo %.1f)",leanEnabled?"ON":"OFF",Lean.presetName(),leanReason,Math.toDegrees(lean.roll),Math.toDegrees(lean.targetRoll),Math.toDegrees(lean.pitch),Math.toDegrees(lean.targetPitch),lean.speed,lean.guard,LeanApply.applied,Posture.enabled?"ON":"OFF",posture.ratio*100,Math.toDegrees(posture.angle),Math.toDegrees(posture.target))+String.format(Locale.ROOT," | anti-acumulo %d",LeanApply.postureUndone());}
 public static String detail(){return String.format(Locale.ROOT,"Camera %.1f | Feet %.1f | gap %+.1f deg | native queries %d | turn requests %d",Math.toDegrees(camera),Math.toDegrees(feet),Math.toDegrees(error),turnQueries,turnRequests);}
}
