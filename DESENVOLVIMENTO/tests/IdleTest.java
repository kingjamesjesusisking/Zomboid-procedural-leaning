import java.util.*;
import kinetic.idle.IdleDirector;
import kinetic.idle.IdleDirector.Tag;
/** Deterministic checks for the idle director (no game needed). */
public class IdleTest {
    static int checks;
    static void check(boolean ok, String what) { checks++; if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        Set<Tag> none = EnumSet.noneOf(Tag.class);
        // Nothing before firstMin, something by firstMax.
        IdleDirector d = new IdleDirector(1);
        double t = 0; String first = null;
        while (t < IdleDirector.firstMax + 1 && first == null) { first = d.update(1 / 60.0, true, none); t += 1 / 60.0; }
        check(first != null, "plays within firstMax");
        check(t >= IdleDirector.firstMin, "never before firstMin: " + t);

        // Moving resets the stretch.
        d = new IdleDirector(2);
        for (int i = 0; i < 60 * 10; i++) d.update(1 / 60.0, true, none);
        d.update(1 / 60.0, false, none);
        boolean early = false;
        for (int i = 0; i < 60 * (IdleDirector.firstMin - 0.5); i++) if (d.update(1 / 60.0, true, none) != null) early = true;
        check(!early, "interrupt restarts the wait");

        // No immediate repeats over a long session; every catalog entry eventually plays.
        d = new IdleDirector(3);
        List<String> seq = new ArrayList<>();
        for (int i = 0; i < 60 * 60 * 60; i++) { String id = d.update(1 / 60.0, true, none); if (id != null) seq.add(id); }
        for (int i = 1; i < seq.size(); i++) check(!seq.get(i).equals(seq.get(i - 1)), "no back-to-back repeat");
        for (int i = 2; i < seq.size(); i++) check(!seq.get(i).equals(seq.get(i - 2)), "no repeat within 2");
        Set<String> seen = new HashSet<>(seq);
        for (IdleDirector.Idle idle : IdleDirector.CATALOG) {
            if (idle.isState()) check(!seen.contains(idle.id), "state idle never without its state: " + idle.id);
            else check(seen.contains(idle.id), "plays " + idle.id);
        }
        check(seq.size() > 60 && seq.size() < 200, "about one per 18-45 s in an hour: " + seq.size());

        // Context boosts: tired -> stretch/rub eyes much more often.
        // No-repeat-2 caps any single idle at 1/3 of plays, so measure the themed SHARE.
        Map<String, Integer> plain = counts(none, 11), tired = counts(EnumSet.of(Tag.TIRED), 11), hot = counts(EnumSet.of(Tag.HOT), 12);
        double p0 = share(plain, "KIN_Stretch", "KIN_RubEyes"), p1 = share(tired, "KIN_Stretch", "KIN_RubEyes");
        check(p1 > p0 * 1.5, "tired: stretch+rub eyes share " + p0 + " -> " + p1);
        double h0 = share(plain, "KIN_WipeBrow", "KIN_Collar"), h1 = share(hot, "KIN_WipeBrow", "KIN_Collar");
        check(h1 > h0 * 1.5, "hot: wipe brow+collar share " + h0 + " -> " + h1);
        System.out.printf("  themed share: tired %.0f%% -> %.0f%%, hot %.0f%% -> %.0f%%%n", p0 * 100, p1 * 100, h0 * 100, h1 * 100);

        // v0.6.0 state idles: only in their state, often enough to be seen, never with a heavy
        // weapon (vanilla has no heavy clip for them), never with the option off.
        Map<String, Integer> cold = counts(EnumSet.of(Tag.COLD), 21), wet = counts(EnumSet.of(Tag.WET), 22);
        Map<String, Integer> hungry = counts(EnumSet.of(Tag.HUNGRY), 23), tiredS = counts(EnumSet.of(Tag.TIRED), 24);
        double sc = share(cold, "Shiver"), sw = share(wet, "WipeHead", "WipeTorso1", "WipeTorso2");
        double sh = share(hungry, "PainStomach2"), sy = share(tiredS, "Yawn");
        check(sc > 0.15 && sc < 0.34, "cold: shiver share " + sc);
        check(sw > 0.25, "wet: drying share " + sw);
        check(sh > 0.10 && sy > 0.10, "hungry belly " + sh + ", tired yawn " + sy);
        check(share(hungry, "PainStomach1") == 0 && share(cold, "Yawn") == 0, "a state idle only in its own state");
        check(share(counts(EnumSet.of(Tag.COLD, Tag.HEAVY_WEAPON), 25), "Shiver") == 0, "no state idle with a heavy weapon");
        IdleDirector.stateIdles = false;
        check(share(counts(EnumSet.of(Tag.COLD, Tag.WET, Tag.TIRED), 26), "Shiver", "WipeHead", "WipeTorso1", "WipeTorso2", "Yawn") == 0, "option off");
        IdleDirector.stateIdles = true;
        double pn0 = share(plain, "KIN_LookAround1", "KIN_LookAround2", "KIN_LookAround3", "KIN_ChewNails");
        double pn1 = share(counts(EnumSet.of(Tag.PANIC), 27), "KIN_LookAround1", "KIN_LookAround2", "KIN_LookAround3", "KIN_ChewNails");
        check(pn1 > pn0 * 1.4, "panic: looking around share " + pn0 + " -> " + pn1);
        System.out.printf("  state idles: cold shiver %.0f%%, wet drying %.0f%%, hungry belly %.0f%%, tired yawn %.0f%%, panic look %.0f%% -> %.0f%%%n",
                sc * 100, sw * 100, sh * 100, sy * 100, pn0 * 100, pn1 * 100);

        // Robustness: bad dt never plays, pickNow always returns a catalog id.
        d = new IdleDirector(4);
        check(d.update(Double.NaN, true, none) == null && d.update(5, true, none) == null, "bad dt ignored");
        Set<String> ids = new HashSet<>(); for (IdleDirector.Idle i : IdleDirector.CATALOG) ids.add(i.id);
        for (int i = 0; i < 50; i++) check(ids.contains(d.pickNow(none)), "pickNow returns a catalog id");

        System.out.println("PASS " + checks + " idle checks: timing, interrupt, no-repeat, coverage, rate, context boosts, state idles, robustness");
    }

    static double share(Map<String, Integer> c, String... ids) {
        double n = 0, total = 0;
        for (int v : c.values()) total += v;
        for (String id : ids) n += c.getOrDefault(id, 0);
        return n / total;
    }

    static Map<String, Integer> counts(Set<Tag> ctx, long seed) {
        IdleDirector d = new IdleDirector(seed);
        Map<String, Integer> c = new HashMap<>();
        for (int i = 0; i < 4000; i++) c.merge(d.pickNow(ctx), 1, Integer::sum);
        return c;
    }
}
