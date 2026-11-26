import kinetic.turn.StartStop;
import zombie.core.skinnedmodel.advancedanimation.AnimCondition;
import zombie.core.skinnedmodel.advancedanimation.AnimNode;
import zombie.core.skinnedmodel.advancedanimation.AnimState;
import zombie.core.skinnedmodel.advancedanimation.AnimTransition;
import zombie.core.skinnedmodel.advancedanimation.AnimationSet;

/** v0.6.0 walk start/stop injection on the game's own AnimSet classes (no game running). */
public class StartStopTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }

    static AnimNode node(AnimState st, String name) {
        AnimNode n = new AnimNode();
        n.name = name;
        st.nodes.add(n);
        n.parentState = st;
        return n;
    }

    static AnimTransition tr(AnimNode from, String target, AnimCondition... c) {
        AnimTransition t = new AnimTransition();
        t.target = target; t.conditions = c;
        from.transitions.add(t);
        return t;
    }

    static AnimCondition c(String name, AnimCondition.Type type, String v) {
        AnimCondition x = new AnimCondition(); x.name = name; x.type = type; x.value = v; return x;
    }

    static boolean is(AnimCondition x, String name, AnimCondition.Type type, String v) {
        return name.equals(x.name) && x.type == type && v.equals(x.value);
    }

    public static void main(String[] a) {
        AnimationSet set = new AnimationSet();
        AnimState idle = new AnimState(), move = new AnimState(), other = new AnimState();
        idle.name = "idle"; move.name = "movement"; other.name = "sitonground";
        set.states.put("idle", idle); set.states.put("movement", move); set.states.put("sitonground", other);
        node(other, "Idle");                                  // same name in another state: must not be used
        for (String[] p : StartStop.PAIRS) {
            AnimState fromState = p[1].toLowerCase().contains("walk") ? idle : move;
            boolean exists = false;
            for (AnimNode n : fromState.nodes) if (n.name.equals(p[0])) exists = true;
            if (!exists) node(fromState, p[0]);
        }
        AnimNode idleN = null, walkN = null, rifleWalk = null;
        for (AnimNode n : idle.nodes) if (n.name.equals("Idle")) idleN = n;
        for (AnimNode n : move.nodes) if (n.name.equals("defaultWalk")) walkN = n;
        for (AnimNode n : move.nodes) if (n.name.equals("walkrifle")) rifleWalk = n;
        // Vanilla-like transitions: Idle -> walk needs isTurningAround false; one with OR groups.
        tr(idleN, "aim_default");
        tr(idleN, "defaultWalk", c("isTurningAround", AnimCondition.Type.BOOL, "false"));
        tr(walkN, "Idle");
        tr(rifleWalk, "IdleRifle", c("A", AnimCondition.Type.BOOL, "true"), c("", AnimCondition.Type.OR, ""), c("B", AnimCondition.Type.BOOL, "true"));
        int before = idleN.transitions.size();

        int n = StartStop.inject(set);
        check(n == StartStop.PAIRS.length, "all pairs injected: " + n);
        AnimTransition t0 = idleN.transitions.get(0);
        check("defaultWalk".equals(t0.target) && "Bob_IdleToWalk".equals(t0.animName), "idle -> walk start clip first");
        check(is(t0.conditions[0], StartStop.VAR, AnimCondition.Type.BOOL, "true"), "switch condition");
        check(is(t0.conditions[1], "walkinjury", AnimCondition.Type.EQU, "0"), "no limp condition");
        check(t0.conditions.length == 3 && is(t0.conditions[2], "isTurningAround", AnimCondition.Type.BOOL, "false"), "vanilla condition kept");
        check(t0.conditions[2] != idleN.transitions.get(2).conditions[0], "vanilla condition copied, not shared");
        check(idleN.transitions.size() == before + 1, "vanilla transitions kept");
        AnimTransition w0 = walkN.transitions.get(0);
        check("Idle".equals(w0.target) && "Bob_WalkToStop".equals(w0.animName) && w0.conditions.length == 2, "walk -> idle stop clip");
        check(w0.blendInTime > 0 && w0.blendInTime < 1 && w0.speedScale == 1f && t0.blendInTime < w0.blendInTime, "blend times set");
        AnimTransition r0 = rifleWalk.transitions.get(0);
        check("Bob_WalkToStop_Rifle".equals(r0.animName), "rifle stop clip");
        // [ours, A, OR, ours, B]: the switch holds in both OR groups.
        check(r0.conditions.length == 7 && is(r0.conditions[0], StartStop.VAR, AnimCondition.Type.BOOL, "true")
                && r0.conditions[3].type == AnimCondition.Type.OR && is(r0.conditions[4], StartStop.VAR, AnimCondition.Type.BOOL, "true")
                && is(r0.conditions[6], "B", AnimCondition.Type.BOOL, "true"), "ours in every OR group");
        for (AnimNode x : other.nodes) check(x.transitions.isEmpty(), "other state untouched");

        // Idempotent: a second pass (AnimSet reload with the same node objects) adds nothing.
        int sizeIdle = idleN.transitions.size(), sizeWalk = walkN.transitions.size();
        check(StartStop.inject(set) == StartStop.PAIRS.length, "second pass reports all");
        check(idleN.transitions.size() == sizeIdle && walkN.transitions.size() == sizeWalk, "second pass adds nothing");

        // Missing nodes (a mod removed one): skipped, nothing thrown.
        AnimationSet partial = new AnimationSet();
        AnimState pi = new AnimState(); pi.name = "idle"; partial.states.put("idle", pi);
        node(pi, "Idle");
        check(StartStop.inject(partial) == 0, "missing targets skipped");

        System.out.println("PASS " + checks + " walk start/stop checks: 12 pairs, clip names, conditions (switch, limp, vanilla, OR groups), idempotent, missing nodes");
    }
}
