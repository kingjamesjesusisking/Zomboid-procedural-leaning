import io.github.classgraph.ClassGraph;
import io.github.classgraph.ScanResult;
import java.util.TreeSet;

/** Scans the built jar the way ZombieBuddy does (ClassGraph, acceptPackages(javaPkgName)) and checks
 *  that every part's @Patch class is found under the single package, with no duplicate target. */
public class PatchScanTest {
    public static void main(String[] a) {
        String[] want = {"kinetic.TurnPatches$Post", "kinetic.TurnPatches$Turn", "kinetic.TurnPatches$LeanBones",
            "kinetic.TurnPatches$Angles", "kinetic.TurnPatches$TargetDir", "kinetic.IdlePatches$Ext", "kinetic.WallPatches$Pose"};
        TreeSet<String> found = new TreeSet<>();
        try (ScanResult r = new ClassGraph().enableAllInfo().acceptPackages("kinetic").overrideClasspath(a[0]).scan()) {
            // ZB 2.3.4 PatchEngine.collectPatches keeps a @Patch class only if its package EQUALS javaPkgName
            // (sub-packages are scanned but then skipped -> "no patches in package kinetic").
            r.getClassesWithAnnotation("me.zed_0xff.zombie_buddy.Patch").forEach(c -> {
                if (c.getPackageName().equals("kinetic")) found.add(c.getName());
                else throw new AssertionError("@Patch outside package kinetic, ZB would skip it: " + c.getName());
            });
            if (r.getClassInfo("kinetic.Main") == null) throw new AssertionError("kinetic.Main missing");
        }
        for (String w : want) if (!found.remove(w)) throw new AssertionError("patch not found by the ZB scan: " + w);
        if (!found.isEmpty()) throw new AssertionError("unexpected patches: " + found);
        System.out.println("PASS ZB scan of kinetic.*: all " + want.length + " patches + kinetic.Main");
    }
}
