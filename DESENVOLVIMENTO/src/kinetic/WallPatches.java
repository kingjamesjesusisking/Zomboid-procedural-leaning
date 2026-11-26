package kinetic;
// ZombieBuddy only applies @Patch classes whose package is EXACTLY javaPkgName (kinetic), not sub-packages.

import me.zed_0xff.zombie_buddy.Patch;
import zombie.core.skinnedmodel.animation.AnimationPlayer;

public final class WallPatches {
    private WallPatches() { }

    /**
     * Entry of updateModelTransforms: local bone transforms are final for this frame
     * (vanilla twist + KINETIC Motion already applied); model/skin matrices not built yet.
     */
    @Patch(className = "zombie.core.skinnedmodel.animation.AnimationPlayer", methodName = "updateModelTransforms", strictMatch = true)
    public static final class Pose {
        @Patch.OnEnter
        public static void enter(@Patch.This AnimationPlayer a) { kinetic.turn.Npc.wallPose(a); } // v0.8.0: player, or an NPC in its own context
    }
}
