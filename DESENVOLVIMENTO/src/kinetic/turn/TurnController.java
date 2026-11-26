package kinetic.turn;
/** Idle-only orientation state. Native animation remains responsible for rotating feet. */
public final class TurnController {
 public double target,settled,idleTime,stallTime,lastFeet,lastCamera,cameraRate;
 public boolean initialized,turning;
 public static final double START=Math.toRadians(40),STOP=Math.toRadians(7);
 /** Fast mouse flicks start the turn earlier (down to 25 deg) and with a shorter hold. */
 public static final double FAST_START=Math.toRadians(25),FAST_RATE=Math.toRadians(220),SLOW_RATE=Math.toRadians(60);
 public double startThreshold(){double k=Math.max(0,Math.min(1,(Math.abs(cameraRate)-SLOW_RATE)/(FAST_RATE-SLOW_RATE)));return START+(FAST_START-START)*k;}
 public static double wrap(double angle){return Math.atan2(Math.sin(angle),Math.cos(angle));}
 public static double difference(double from,double to){return wrap(to-from);}
 public void release(){initialized=turning=false;idleTime=settled=stallTime=0;}
 public void update(double camera,double feet,double dt,boolean eligible){
  if(!eligible||!Double.isFinite(camera)||!Double.isFinite(feet)||!Double.isFinite(dt)||dt<=0||dt>.1){release();return;}
  if(!initialized){target=feet;lastFeet=feet;lastCamera=camera;cameraRate=0;initialized=true;}
  double rate=difference(lastCamera,camera)/dt;lastCamera=camera;
  cameraRate+=(rate-cameraRate)*(1-Math.exp(-dt/.08));
  idleTime+=dt;
  double delta=difference(feet,camera);
  if(!turning){
   target=feet;
   double hold=Math.abs(cameraRate)>FAST_RATE*.7?.04:.08;
   if(idleTime>=.15 && Math.abs(delta)>startThreshold()){settled+=dt;if(settled>=hold){turning=true;target=wrap(camera);settled=0;}}
   else settled=0;
  }else{
   // Preserve a meaningful angle for native step selection while following camera changes.
   double change=difference(target,camera),step=Math.toRadians(180)*dt;
   target=wrap(target+Math.max(-step,Math.min(step,change)));
   if(Math.abs(delta)<STOP){settled+=dt;if(settled>=.10){turning=false;target=feet;settled=0;}}
   else settled=0;
  }
  if(turning&&Math.abs(difference(lastFeet,feet))<Math.toRadians(.02))stallTime+=dt;else stallTime=0;
  lastFeet=feet;
 }
}
