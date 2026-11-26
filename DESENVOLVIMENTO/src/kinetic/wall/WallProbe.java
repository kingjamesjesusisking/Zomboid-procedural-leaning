package kinetic.wall;

import java.lang.reflect.*;
import java.util.*;
import zombie.iso.IsoGridSquare;

/** Edge-owned flags. Cached reflection supports PropertyContainer.has and older Is APIs. */
public final class WallProbe {
    private static final Map<Class<?>,Access> access=new HashMap<>();
    private static final class Access {
        Method properties, stringTest, flagTest;
        final Map<String,Object> flags=new HashMap<>();
        Access(Class<?> c) {
            try { properties=c.getMethod("getProperties"); } catch(ReflectiveOperationException e) {return;}
            Class<?> pc=properties.getReturnType();
            for(String name:new String[]{"has","Is"}) {
                for(Method m:pc.getMethods()) {
                    if(!m.getName().equals(name)||m.getParameterCount()!=1||m.getReturnType()!=boolean.class) continue;
                    Class<?> p=m.getParameterTypes()[0];
                    if(p==String.class && stringTest==null) stringTest=m;
                    if(p.getSimpleName().equals("IsoFlagType") && flagTest==null) {
                        flagTest=m;
                        for(Field f:p.getFields()) {
                            if(Modifier.isStatic(f.getModifiers())&&f.getType()==p) {
                                try { flags.put(f.getName(),f.get(null)); } catch(ReflectiveOperationException ignored) {}
                            }
                        }
                    }
                }
            }
        }
    }
    static boolean has(IsoGridSquare square,String name) {
        if(square==null) return false;
        Access a=access.computeIfAbsent(square.getClass(),Access::new);
        try {
            Object p=a.properties!=null?a.properties.invoke(square):null;
            if(p==null) return false;
            Object flag=a.flags.get(name);
            if(flag!=null && a.flagTest!=null && Boolean.TRUE.equals(a.flagTest.invoke(p,flag))) return true;
            return a.stringTest!=null && Boolean.TRUE.equals(a.stringTest.invoke(p,name));
        } catch(ReflectiveOperationException|IllegalArgumentException e) {return false;}
    }
    static int classify(IsoGridSquare owner,IsoGridSquare other,boolean north) {
        String side=north?"N":"W";
        if(has(owner,"Hoppable"+side)) return 0;
        if(other!=null) {
            if(owner.isWindowTo(other)) return owner.isWindowBlockedTo(other)?4:0;
            if(owner.isDoorBlockedTo(other)) return 2;
            if(owner.getDoorTo(other)!=null) return 0;
        }
        // A frame or empty window aperture is never a solid supporting wall.
        if(has(owner,"window"+side)||has(owner,"Window"+side)) return 0;
        if(has(owner,"DoorWall"+side)||has(owner,"door"+side)) return 0;
        if(has(owner,"Wall"+side)||has(owner,"WallNW")) return 1;
        if(has(owner,"collide"+side)&&has(owner,"cut"+side)) return 1;
        if(other!=null && !owner.isHoppableTo(other) && owner.isWallTo(other)) return 1;
        return 0;
    }
    static String flags(IsoGridSquare owner,boolean north) {
        String s=north?"N":"W";
        return "flags[Wall="+has(owner,"Wall"+s)+",collide="+has(owner,"collide"+s)+",cut="+has(owner,"cut"+s)+",hop="+has(owner,"Hoppable"+s)+"]";
    }
}
