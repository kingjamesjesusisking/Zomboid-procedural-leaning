package kinetic.turn;
import java.lang.reflect.*;
/** Read-only adapter: no settings or camera state are written. */
public final class CameraBridge {
 public static boolean resolved;
 public static Field enabled,thirdPerson,yaw,freeCam;
 public static Method freeLookHeld;
 public static String status="unresolved";
 public static void resolve(){
  if(resolved)return;resolved=true;
  try{
   ClassLoader loader=CameraBridge.class.getClassLoader();
   Class<?> view=Class.forName("viewpoint.core.View",false,loader),look=Class.forName("viewpoint.input.Look",false,loader);
   enabled=view.getField("enabled");thirdPerson=view.getField("thirdPerson");yaw=look.getField("yaw");
   freeCam=Class.forName("viewpoint.input.FreeCam",false,loader).getField("active");
   freeLookHeld=Class.forName("viewpoint.input.FreeLook",false,loader).getDeclaredMethod("held");freeLookHeld.setAccessible(true);
   if(enabled.getType()!=boolean.class||thirdPerson.getType()!=boolean.class||yaw.getType()!=float.class)throw new IllegalStateException("unsupported camera fields");
   status="Viewpoint adapter ready";
  }catch(Throwable e){status="Viewpoint adapter unavailable: "+e.getClass().getSimpleName();enabled=null;System.out.println("[KINETIC TURN] "+status);}
 }
 public static String gate(){
  resolve();if(enabled==null)return status;
  try{
   if(!enabled.getBoolean(null))return "Viewpoint disabled";
   if(!thirdPerson.getBoolean(null))return "switch Viewpoint to THIRD PERSON";
   if(freeCam.getBoolean(null))return "free camera";
   if((boolean)freeLookHeld.invoke(null))return "free-look key held";
   return null;
  }catch(Throwable e){return "camera read failed: "+e.getClass().getSimpleName();}
 }
 public static double yaw()throws IllegalAccessException{return yaw.getFloat(null);}
}
