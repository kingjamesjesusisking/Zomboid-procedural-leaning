import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;

/** Runs ZombieBuddy's OWN PatchEngine.collectPatches on the built jar (the code that printed
 *  "no patches in package kinetic" in game when the patches lived in sub-packages). */
public class ZbCollectTest {
    public static void main(String[] a) throws Exception {
        try (URLClassLoader cl = new URLClassLoader(new URL[]{new java.io.File(a[0]).toURI().toURL()}, ZbCollectTest.class.getClassLoader())) {
            Method m = Class.forName("me.zed_0xff.zombie_buddy.PatchEngine").getDeclaredMethod("collectPatches", String.class, ClassLoader.class);
            m.setAccessible(true);
            List<?> found = (List<?>) m.invoke(null, "kinetic", cl);
            if (found.size() != 7) throw new AssertionError("ZombieBuddy collects " + found.size() + " patch classes, want 7: " + found);
            System.out.println("PASS real ZombieBuddy collectPatches(kinetic): 7 patch classes");
        }
    }
}
