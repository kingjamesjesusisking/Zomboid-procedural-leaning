import kinetic.turn.TurnController;
public class TurnTest {
 static int checks;
 static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static double rad(double d){return Math.toRadians(d);}
 public static void main(String[] args){
  TurnController c=new TurnController();for(int i=0;i<120;i++)c.update(rad(30),0,1./60,true);check(!c.turning,"small look leaves feet still");
  for(int i=0;i<30;i++)c.update(rad(80),0,1./60,true);check(c.turning,"large look starts feet request");check(Math.abs(TurnController.difference(c.target,rad(80)))<.001,"target is camera heading");
  for(int i=0;i<30;i++)c.update(rad(80),rad(78),1./60,true);check(!c.turning,"hysteresis settles feet");
  c.update(rad(170),0,1./60,false);check(!c.turning&&!c.initialized,"walking/aim relinquishes immediately");
  check(Math.abs(Math.toDegrees(TurnController.difference(rad(179),rad(-179)))-2)<.001,"wrap chooses short path");
  for(int fps:new int[]{30,60,144}){
   c=new TurnController();double feet=0;
   for(int i=0;i<fps*3;i++){
    c.update(rad(110),feet,1./fps,true);
    if(c.turning){double gap=TurnController.difference(feet,c.target),step=rad(100)/fps;feet=TurnController.wrap(feet+Math.max(-step,Math.min(step,gap)));}
   }
   check(Math.abs(TurnController.difference(feet,rad(110)))<rad(7),"native-driver surrogate converges "+fps);check(!c.turning,"no continuous turn oscillation "+fps);
  }
  c=new TurnController();for(int i=0;i<180;i++)c.update(rad(90),0,1./60,true);check(c.stallTime>2,"stuck-foot detector");
  c.update(Double.NaN,0,.01,true);check(!c.initialized,"nonfinite camera relinquishes");
  // Abrupt opposite camera changes must not jump the target in one frame.
  c=new TurnController();for(int i=0;i<30;i++)c.update(rad(90),0,1./60,true);double previous=c.target;c.update(rad(-90),0,1./60,true);check(Math.abs(TurnController.difference(previous,c.target))<=rad(3.001),"bounded target retargeting");
  System.out.println("PASS "+checks+" orientation checks: deadzone/hysteresis, wrap, input release, FPS, retargeting and stalled feet");
 }
}
