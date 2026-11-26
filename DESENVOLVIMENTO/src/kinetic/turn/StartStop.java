package kinetic.turn;

import java.util.ArrayList;
import java.util.List;
import zombie.characters.IsoPlayer;
import zombie.core.skinnedmodel.advancedanimation.AdvancedAnimator;
import zombie.core.skinnedmodel.advancedanimation.AnimCondition;
import zombie.core.skinnedmodel.advancedanimation.AnimNode;
import zombie.core.skinnedmodel.advancedanimation.AnimState;
import zombie.core.skinnedmodel.advancedanimation.AnimTransition;
import zombie.core.skinnedmodel.advancedanimation.AnimationSet;

/**
 * v0.6.0 walk start / walk stop steps.
 *
 * The game ships start and stop clips for walking (Bob_IdleToWalk*, Bob_WalkToStop*, with
 * weapon variants) but only the chainsaw uses them: idle -> walk and walk -> idle are a plain
 * blend. Run and sprint already use their own start/stop clips. This adds the missing
 * transitions at runtime to the loaded player AnimSet, in front of the vanilla ones, so no
 * vanilla AnimSet file is overridden. Every added transition carries the condition
 * KIN_StartStop == true (the Mod Options switch: false = the vanilla transition wins again)
 * and walkinjury == 0 (a limping walk keeps the vanilla blend, like vanilla run/sprint).
 * The vanilla transition's own conditions are kept (Idle -> walk requires isTurningAround false).
 */
public final class StartStop {
    public static volatile boolean enabled = true;
    public static final String VAR = "KIN_StartStop";
    /** from node, to node, clip. Node names as in media/AnimSets/player (idle, movement). */
    public static final String[][] PAIRS = {
        {"Idle", "defaultWalk", "Bob_IdleToWalk"},
        {"defaultWalk", "Idle", "Bob_WalkToStop"},
        {"Idle2Handed", "walk2handed", "Bob_IdleToWalk_Bat"},
        {"walk2handed", "Idle2Handed", "Bob_WalkToStop_Bat"},
        {"IdleSpear", "walkSpear", "Bob_IdleToWalk_Bat"},
        {"walkSpear", "IdleSpear", "Bob_WalkToStop_Bat"},
        {"IdleHandgun", "walkhandgun", "Bob_IdleToWalk_Handgun"},
        {"walkhandgun", "IdleHandgun", "Bob_WalkToStop_Handgun"},
        {"IdleRifle", "walkrifle", "Bob_IdleToWalk_Rifle"},
        {"walkrifle", "IdleRifle", "Bob_WalkToStop_Rifle"},
        {"IdleHeavy", "walkHeavy", "Bob_IdleToWalk2H_Heavy"},
        {"walkHeavy", "IdleHeavy", "Bob_WalkToStop2H_Heavy"},
    };
    // Blend times: start = quick into the step (vanilla run start uses 0.1), stop = the clip
    // eases in over the last walk cycle (vanilla run stop uses 0.5).
    public static float startIn = 0.15f, startOut = 0.2f, stopIn = 0.4f, stopOut = 0.3f;

    public static String status = "waiting";
    public static int injected;
    private static AnimationSet doneFor;
    private static boolean failed;

    private StartStop() {}

    /** Every player-0 tick: sets the switch variable and (re)injects when the AnimSet object changed. */
    public static void tick(IsoPlayer p) {
        if (failed) return;
        try {
            p.setVariable(VAR, enabled);
            AdvancedAnimator aa = p.getAdvancedAnimator();
            AnimationSet set = aa == null ? null : aa.animSet;
            if (set == null || set == doneFor) return;
            doneFor = set;
            injected = inject(set);
            status = injected + "/" + PAIRS.length + " transitions";
            System.out.println("[KINETIC] walk start/stop: " + status + " in AnimSet " + set.name);
        } catch (Throwable t) {
            failed = true;
            status = "disabled: " + t;
            System.out.println("[KINETIC] walk start/stop " + status);
            t.printStackTrace();
        }
    }

    /** Adds the transitions (idempotent). @return pairs that are in place afterwards */
    public static int inject(AnimationSet set) {
        int count = 0;
        for (String[] pair : PAIRS) {
            boolean start = pair[1].toLowerCase().contains("walk");
            // Idle nodes live in state "idle", walk nodes in state "movement" (names may repeat elsewhere).
            AnimNode from = find(set, start ? "idle" : "movement", pair[0]);
            AnimNode to = find(set, start ? "movement" : "idle", pair[1]);
            if (from == null || to == null) continue;
            if (has(from, pair[2])) { count++; continue; }
            from.transitions.add(0, make(from, to, pair[2], start));
            count++;
        }
        return count;
    }

    static AnimTransition make(AnimNode from, AnimNode to, String clip, boolean start) {
        AnimTransition base = null;
        for (AnimTransition t : from.transitions)
            if (t.target != null && t.target.equalsIgnoreCase(to.name)) { base = t; break; }
        AnimTransition t = new AnimTransition();
        t.target = to.name;
        t.animName = clip;
        t.blendInTime = start ? startIn : stopIn;
        t.blendOutTime = start ? startOut : stopOut;
        t.speedScale = 1f;
        t.conditions = conditions(base == null ? new AnimCondition[0] : base.conditions);
        return t;
    }

    /**
     * Vanilla conditions with ours added to EVERY OR-group (AnimCondition.pass: groups split by OR,
     * any group passing wins), so the switch and the injury rule hold whichever group passes.
     */
    static AnimCondition[] conditions(AnimCondition[] vanilla) {
        List<AnimCondition> out = new ArrayList<>();
        addOurs(out);
        for (AnimCondition c : vanilla) {
            out.add(copy(c));
            if (c.type == AnimCondition.Type.OR) addOurs(out);
        }
        return out.toArray(new AnimCondition[0]);
    }

    private static void addOurs(List<AnimCondition> out) {
        out.add(cond(VAR, AnimCondition.Type.BOOL, "true"));
        out.add(cond("walkinjury", AnimCondition.Type.EQU, "0"));
    }

    static AnimCondition cond(String name, AnimCondition.Type type, String value) {
        AnimCondition c = new AnimCondition();
        c.name = name; c.type = type; c.value = value;
        return c;
    }

    private static AnimCondition copy(AnimCondition c) {
        AnimCondition n = cond(c.name, c.type, c.value);
        n.floatValue = c.floatValue; n.boolValue = c.boolValue; n.stringValue = c.stringValue;
        return n;
    }

    /** One of ours is already there (the node objects can outlive an AnimSet reload). */
    static boolean has(AnimNode from, String clip) {
        for (AnimTransition t : from.transitions) {
            if (!clip.equals(t.animName)) continue;
            for (AnimCondition c : t.conditions) if (VAR.equals(c.name)) return true;
        }
        return false;
    }

    static AnimNode find(AnimationSet set, String state, String name) {
        AnimState st = set.states.get(state);
        if (st == null) return null;
        for (AnimNode n : st.nodes)
            if (n.name != null && n.name.equalsIgnoreCase(name)) return n;
        return null;
    }
}
