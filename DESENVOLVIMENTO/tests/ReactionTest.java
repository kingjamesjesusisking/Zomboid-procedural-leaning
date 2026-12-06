import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import kinetic.idle.StateReactions;
import kinetic.idle.StateReactions.Action;
import kinetic.idle.StateReactions.Wound;

/** State reactions: hands on knees when exhausted (endurance moodle 3+, v0.8.6), holding wounds. */
public class ReactionTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }

    static StateReactions.In idle(double dt) {
        StateReactions.In in = new StateReactions.In();
        in.dt = dt; in.idleOk = true; in.leftFree = in.rightFree = true; in.endurance = 0.9; in.exhaustion = 3;
        return in;
    }

    /** Run for `run` s (sprinting or not), stop, then stand. Returns the actions seen per tick. */
    static List<Action> runThenStand(StateReactions r, int fps, double run, boolean sprint, double stand,
                                     double endurance, java.util.function.Consumer<StateReactions.In> tweak) {
        List<Action> seen = new ArrayList<>();
        double dt = 1.0 / fps;
        boolean inExt = false;
        for (int i = 0; i < (run + stand) * fps; i++) {
            double t = i * dt;
            StateReactions.In in = idle(dt);
            in.endurance = endurance;
            boolean running = t < run;
            in.moving = running; in.running = running && !sprint; in.sprinting = running && sprint;
            in.idleOk = !running && !inExt;
            in.inExt = inExt;
            if (tweak != null) tweak.accept(in);
            Action a = r.update(in);
            seen.add(a);
            if (a == Action.PLAY_RECOVER || a == Action.PLAY_WOUND) inExt = true;   // the engine enters ext
            if (a == Action.END_RECOVER) inExt = false;
        }
        return seen;
    }

    static int count(List<Action> l, Action a) { int n = 0; for (Action x : l) if (x == a) n++; return n; }
    static int first(List<Action> l, Action a) { return l.indexOf(a); }

    public static void main(String[] args) {
        for (int fps : new int[]{20, 30, 60, 144}) {
            double dt = 1.0 / fps;
            // 1) A real run, then stop: hands on knees once, shortly after stopping, then released.
            StateReactions r = new StateReactions(1);
            List<Action> s = runThenStand(r, fps, 8, false, 10, 0.8, null);
            check(count(s, Action.PLAY_RECOVER) == 1, "run 8 s -> exactly one recovery @" + fps);
            double start = first(s, Action.PLAY_RECOVER) * dt - 8;
            check(start >= StateReactions.stopMin - dt - 1e-9 && start <= StateReactions.stopMax, "starts right after stopping @" + fps + ": " + start);
            double hold = (first(s, Action.END_RECOVER) - first(s, Action.PLAY_RECOVER)) * dt;
            check(hold >= StateReactions.holdMin - 2 * dt && hold <= StateReactions.holdMax + 2 * dt, "hold 2-6 s @" + fps + ": " + hold);
            check(Math.abs(hold - r.lastHold) < 2.5 * dt, "ends when the hold time is over");
            // 2) v0.8.6: only the endurance moodle decides. Level 0-2 never, however long the run; 3 and 4 always.
            for (int lv = 0; lv <= 2; lv++) {
                final int L = lv;
                check(count(runThenStand(new StateReactions(2), fps, 20, true, 5, 0.3, in -> in.exhaustion = L), Action.PLAY_RECOVER) == 0, "moodle " + lv + ": no knees @" + fps);
            }
            check(count(runThenStand(new StateReactions(3), fps, 1, false, 5, 0.3, in -> in.exhaustion = 4), Action.PLAY_RECOVER) == 1, "Exhausted (4): knees @" + fps);
            // 3) Exhausted, walking then stopping counts too (at level 3 the player can barely run).
            StateReactions w3 = new StateReactions(4); int wp = 0;
            for (int i = 0; i < 8 * fps; i++) {
                double t = i * dt; StateReactions.In in = idle(dt);
                in.moving = t < 3; in.idleOk = !in.moving && wp == 0;
                if (w3.update(in) == Action.PLAY_RECOVER) wp++;
            }
            check(wp == 1, "exhausted walk then stop -> knees @" + fps);
            // 3b) Cooldown: stop, step, stop does not repeat it; after 20 s it may again.
            StateReactions cd = new StateReactions(17); int cp = 0; boolean ext = false;
            for (int i = 0; i < 40 * fps; i++) {
                double t = i * dt; StateReactions.In in = idle(dt);
                in.moving = t < 2 || (t > 9 && t < 10) || (t > 26 && t < 27); in.running = in.moving;
                in.inExt = ext; in.idleOk = !in.moving && !ext;
                Action x = cd.update(in);
                if (x == Action.PLAY_RECOVER) { cp++; ext = true; }
                if (x == Action.END_RECOVER || in.moving) ext = false;
            }
            check(cp == 2, "cooldown: knees at 2 s and 27 s, not at 10 s @" + fps + " (" + cp + ")");
            // 4) More tired = longer hold.
            StateReactions a = new StateReactions(5), b = new StateReactions(5);
            runThenStand(a, fps, 6, false, 8, 0.95, null); runThenStand(b, fps, 6, false, 8, 0.2, null);
            check(b.lastHold > a.lastHold + 1, "exhausted holds longer: " + a.lastHold + " vs " + b.lastHold);
            // 5) Never with a two-handed weapon / firearm, never with zombies around (gate closed).
            check(count(runThenStand(new StateReactions(6), fps, 8, true, 5, 0.5, in -> in.twoHanded = true), Action.PLAY_RECOVER) == 0, "2H: no recovery");
            check(count(runThenStand(new StateReactions(7), fps, 8, true, 5, 0.5, in -> { if (!in.moving) in.idleOk = false; }), Action.PLAY_RECOVER) == 0, "gate closed: no recovery");
            // 6) Zombies appear during the hold: released at once.
            r = new StateReactions(8);
            final double[] clock = {0};
            s = runThenStand(r, fps, 8, false, 6, 0.7, in -> { clock[0] += in.dt; if (clock[0] > 9.2) in.danger = true; });
            int play = first(s, Action.PLAY_RECOVER), end = first(s, Action.END_RECOVER);
            check(play >= 0 && end > play && end * dt <= 9.2 + 2 * dt, "danger releases the hold @" + fps);
            // 7) Vanilla leaves ext by itself (player moved): no END sent, state cleared, no second play.
            r = new StateReactions(9);
            s = runThenStand(r, fps, 8, false, 6, 0.7, in -> { clock[0] += 0; });
            r = new StateReactions(9);
            List<Action> s2 = new ArrayList<>();
            boolean inExt = false;
            for (int i = 0; i < 14 * fps; i++) {
                double t = i * dt; StateReactions.In in = idle(dt); in.endurance = 0.7;
                boolean running = t < 8; in.moving = running || (t > 9.5 && t < 10); in.running = running;
                in.idleOk = !in.moving && !inExt; in.inExt = inExt && !(t > 9.5);
                Action x = r.update(in); s2.add(x);
                if (x == Action.PLAY_RECOVER) inExt = true;
                if (t > 9.5) inExt = false;
            }
            check(count(s2, Action.PLAY_RECOVER) == 1 && !r.recovering, "interrupted by vanilla: cleared, played once @" + fps);
            // 8) Not exhausted: walking after the run (not stopping) never triggers, and a late stop is forgotten.
            r = new StateReactions(10);
            int plays = 0;
            for (int i = 0; i < 20 * fps; i++) {
                double t = i * dt; StateReactions.In in = idle(dt); in.exhaustion = 2;
                in.moving = t < 16; in.running = t < 6; in.idleOk = !in.moving;
                if (r.update(in) == Action.PLAY_RECOVER) plays++;
            }
            check(plays == 0, "walked it off: no recovery @" + fps + " (" + plays + ")");
        }

        // ---- wounds ----
        for (int fps : new int[]{20, 60, 144}) {
            double dt = 1.0 / fps;
            StateReactions r = new StateReactions(11);
            List<Wound> w = List.of(new Wound("UpperArm_R", 40), new Wound("Foot_L", 15));
            List<String> played = new ArrayList<>();
            for (int i = 0; i < 120 * fps; i++) {
                StateReactions.In in = idle(dt); in.wounds = w;
                if (r.update(in) == Action.PLAY_WOUND) played.add(r.woundExt);
            }
            check(!played.isEmpty() && played.stream().allMatch("PainArmR"::equals), "worst wound wins (right arm) @" + fps + ": " + played);
            check(played.size() >= 3 && played.size() <= 9, "every 15-35 s over 2 min: " + played.size());
            // Grabbing hand busy -> next worst whose hand is free.
            r = new StateReactions(12); played.clear();
            for (int i = 0; i < 60 * fps; i++) {
                StateReactions.In in = idle(dt); in.leftFree = false;   // PainArmR needs the LEFT hand
                in.wounds = List.of(new Wound("UpperArm_R", 40), new Wound("Foot_R", 15));
                if (r.update(in) == Action.PLAY_WOUND) played.add(r.woundExt);
            }
            check(!played.isEmpty() && played.stream().allMatch("PainLegR"::equals),
                    "left hand busy: the right leg (right hand) instead @" + fps + ": " + played);
            // Both hands busy / two-handed -> nothing.
            r = new StateReactions(13); int n = 0;
            for (int i = 0; i < 60 * fps; i++) {
                StateReactions.In in = idle(dt); in.wounds = w; in.twoHanded = true;
                if (r.update(in) == Action.PLAY_WOUND) n++;
            }
            check(n == 0, "two-handed: no grab");
            // Moving resets the wait; head alternates its two clips.
            r = new StateReactions(14); played.clear();
            for (int i = 0; i < 200 * fps; i++) {
                StateReactions.In in = idle(dt); in.wounds = List.of(new Wound("Head", 30));
                if (r.update(in) == Action.PLAY_WOUND) played.add(r.woundExt);
            }
            check(played.contains("PainHead1") && played.contains("PainHead2"), "head alternates both clips");
            for (int i = 1; i < played.size(); i++) check(!played.get(i).equals(played.get(i - 1)), "never the same head clip twice in a row");
            // Option off.
            StateReactions.woundEnabled = false; r = new StateReactions(15); n = 0;
            for (int i = 0; i < 60 * fps; i++) { StateReactions.In in = idle(dt); in.wounds = w; if (r.update(in) == Action.PLAY_WOUND) n++; }
            StateReactions.woundEnabled = true;
            check(n == 0, "option off: no grab");
        }
        // Mapping covers every body part, with the hand measured on the clips.
        String[][] expect = {{"Hand_L", "PainHandL", "L"}, {"Hand_R", "PainHandR", "R"}, {"ForeArm_L", "PainArmL", "R"}, {"ForeArm_R", "PainArmR", "L"},
                {"UpperArm_L", "PainArmL", "R"}, {"UpperArm_R", "PainArmR", "L"}, {"Torso_Upper", "PainTorso", "L"}, {"Torso_Lower", "PainStomach", "L"},
                {"Head", "PainHead", "L"}, {"Neck", "PainHead", "L"}, {"Groin", "PainStomach", "L"}, {"UpperLeg_L", "PainLegL", "L"},
                {"UpperLeg_R", "PainLegR", "R"}, {"LowerLeg_L", "PainLegL", "L"}, {"LowerLeg_R", "PainLegR", "R"}, {"Foot_L", "PainLegL", "L"}, {"Foot_R", "PainLegR", "R"}};
        for (String[] e : expect) {
            String[] m = StateReactions.map(e[0]);
            check(m != null && m[0].equals(e[1]) && m[1].equals(e[2]), "map " + e[0]);
        }
        check(StateReactions.map("MAX") == null && StateReactions.map(null) == null, "unknown part ignored");
        // Fuzz: never throws, recovery always ends, weights sane.
        Random rnd = new Random(5);
        StateReactions r = new StateReactions(16);
        for (int i = 0; i < 200000; i++) {
            StateReactions.In in = idle(rnd.nextDouble() < 0.01 ? (rnd.nextBoolean() ? 0 : 2) : 1.0 / (20 + rnd.nextInt(125)));
            in.moving = rnd.nextDouble() < 0.4; in.running = rnd.nextBoolean(); in.sprinting = rnd.nextDouble() < 0.2;
            in.idleOk = rnd.nextBoolean(); in.inExt = rnd.nextBoolean(); in.danger = rnd.nextDouble() < 0.05;
            in.endurance = rnd.nextDouble(); in.exhaustion = rnd.nextInt(5); in.twoHanded = rnd.nextDouble() < 0.2;
            in.leftFree = rnd.nextBoolean(); in.rightFree = rnd.nextBoolean();
            in.wounds = rnd.nextBoolean() ? List.of(new Wound("Foot_R", rnd.nextDouble() * 50)) : null;
            r.update(in);
            check(r.holdLeft <= StateReactions.holdMax + 1e-9 && r.exertion >= 0 && r.exertion <= 60, "state bounded");
        }
        System.out.println("PASS " + checks + " reaction checks: hands on knees (endurance moodle 3+ only, cooldown, hold 2-6 s, danger,"
                + " vanilla interrupt, walked off, 2H), wound grabs (worst first, grabbing hand free, timing, alternation, option), mapping, fuzz");
    }
}
