package kinetic;
// ZombieBuddy only applies @Patch classes whose package is EXACTLY javaPkgName (kinetic), not sub-packages.

import me.zed_0xff.zombie_buddy.Patch;
import zombie.characters.IsoPlayer;

public final class IdlePatches {
    /** After vanilla's own fidget timer, once per player update. */
    @Patch(className = "zombie.characters.IsoPlayer", methodName = "updateExt", strictMatch = true)
    public static final class Ext {
        @Patch.OnExit public static void exit(@Patch.This IsoPlayer p) { kinetic.idle.Main.afterUpdateExt(p); }
    }
}
