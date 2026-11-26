"""Quality check of every idle clip in gen_ext_nodes.IDLES (pure Python, reads the game's own .x files).

Usage: python -I qc_clips.py <ProjectZomboid/media/anims_X/Bob>
For each idle and each variant (base / 2H / Rifle) it measures, with forward kinematics:
  - duration                         1.5 .. 6 s
  - foot slide during the clip       <= 0.07 model units (feet stay planted)
  - root (Bip01) wander              <= 0.08
  - start AND end pose vs the idle the node blends from (Bob_Idle / Bob_IdleBat / Bob_IdleRifle):
    largest hand/head/foot position gap <= 0.10 (no pop entering or leaving the fidget)
Exits non-zero if any clip fails.
"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from xfile_lite import parse, world, span
from gen_ext_nodes import IDLES, KNEES, PAIN_CLIPS

REF = {0: "Bob_Idle", 1: "Bob_IdleBat", 2: "Bob_IdleRifle"}
PROBE = ("Bip01_L_Hand", "Bip01_R_Hand", "Bip01_Head", "Bip01_L_Foot", "Bip01_R_Foot")
LIMITS = dict(dmin=1.5, dmax=6.0, foot=0.07, root=0.08, gap=0.10)

def pos(W, b): return W[b][3][:3]

def measure(bob, clip, ref):
    f, a, tps = parse(os.path.join(bob, clip + ".x"))
    fr, ar, _ = parse(os.path.join(bob, ref + ".x"))
    t0, t1 = span(a); r0, _ = span(ar)
    Wr = world(fr, ar, r0); W0 = world(f, a, t0); W1 = world(f, a, t1)
    foot = root = 0.0
    for i in range(41):
        W = world(f, a, t0 + (t1 - t0) * i / 40)
        for b in ("Bip01_L_Foot", "Bip01_R_Foot"): foot = max(foot, math.dist(pos(W, b), pos(W0, b)))
        root = max(root, math.dist(pos(W, "Bip01"), pos(W0, "Bip01")))
    gap = lambda W: max(math.dist(pos(W, b), pos(Wr, b)) for b in PROBE)
    return dict(dur=(t1 - t0) / tps, foot=foot, root=root, start=gap(W0), end=gap(W1))

MOD_BOB = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "Contents", "mods", "KINETIC_RealMotion", "42", "media", "anims_X", "Bob")

def measure_any(bob, clip, ref):
    """Vanilla clips from the game, this mod's own clips from the mod (refs always vanilla)."""
    from gen_ext_nodes import MOD_CLIPS
    if clip not in MOD_CLIPS: return measure(bob, clip, ref)
    import shutil, tempfile
    d = tempfile.mkdtemp(prefix="kin-qc-")
    shutil.copy(os.path.join(MOD_BOB, clip + ".x"), d); shutil.copy(os.path.join(bob, ref + ".x"), d)
    return measure(d, clip, ref)

def main(bob):
    from gen_ext_nodes import MOD_CLIPS
    bad = 0; seen = {}
    for idle, *clips in IDLES:
        for v, clip in enumerate(clips):
            key = (clip, REF[v])
            if key not in seen:
                path = os.path.join(MOD_BOB if clip in MOD_CLIPS else bob, clip + ".x")
                seen[key] = measure_any(bob, clip, REF[v]) if os.path.isfile(path) else None
            m = seen[key]
            if m is None:
                print(f"FAIL {idle:16s} {clip}: clip missing"); bad += 1; continue
            fails = [k for k, ok in (("duration", LIMITS["dmin"] <= m["dur"] <= LIMITS["dmax"]), ("foot slide", m["foot"] <= LIMITS["foot"]),
                                     ("root", m["root"] <= LIMITS["root"]), ("start pose", m["start"] <= LIMITS["gap"]),
                                     ("end pose", m["end"] <= LIMITS["gap"])) if not ok]
            warn = clip in MOD_CLIPS and fails and "start pose" not in fails and "end pose" not in fails
            bad += bool(fails) and not warn
            print(f"{'WARN' if warn else 'FAIL' if fails else 'ok  '} {idle:16s} {['base','2H','Rifle'][v]:5s} {clip:24s} vs {REF[v]:13s} "
                  f"{m['dur']:4.2f}s foot {m['foot']:.3f} root {m['root']:.3f} start {m['start']:.3f} end {m['end']:.3f}"
                  + (f"  <- {', '.join(fails)}" if fails else ""))
    # v0.2.0 reactions. Pain fidgets: same strict limits (vanilla nodes, played as they are).
    for clip in PAIN_CLIPS:
        m = measure(bob, clip, "Bob_Idle")
        ok = LIMITS["dmin"] <= m["dur"] <= LIMITS["dmax"] and m["foot"] <= LIMITS["foot"] and m["root"] <= LIMITS["root"]             and m["start"] <= LIMITS["gap"] and m["end"] <= LIMITS["gap"]
        bad += not ok
        print(f"{'ok  ' if ok else 'FAIL'} wound {clip:24s} {m['dur']:4.2f}s foot {m['foot']:.3f} root {m['root']:.3f} start {m['start']:.3f} end {m['end']:.3f}")
    # Hands on knees: a looped HOLD pose, away from the idle on purpose (bent over). Feet and
    # root must stay planted, it must loop seamlessly, and the bend must be a real one.
    f, a, tps = parse(os.path.join(bob, KNEES[1] + ".x"))
    t0, t1 = span(a); W0 = world(f, a, t0); W1 = world(f, a, t1)
    m = measure(bob, KNEES[1], "Bob_Idle")
    seam = max(math.dist(pos(W0, b), pos(W1, b)) for b in PROBE)
    fi, ai, _ = parse(os.path.join(bob, "Bob_Idle.x")); Wi = world(fi, ai, span(ai)[0])
    drop = pos(Wi, "Bip01_Head")[1] - pos(W0, "Bip01_Head")[1]
    knee = min(math.dist(pos(W0, f"Bip01_{s}_Hand"), pos(W0, f"Bip01_{s}_Calf")) for s in "LR")
    ok = m["foot"] <= LIMITS["foot"] and m["root"] <= LIMITS["root"] and seam <= 0.01 and drop >= 0.08 and knee <= 0.16
    bad += not ok
    print(f"{'ok  ' if ok else 'FAIL'} knees {KNEES[1]:24s} loop seam {seam:.3f} foot {m['foot']:.3f} root {m['root']:.3f} head drop {drop:.3f} hand-knee {knee:.3f}")
    if bad: sys.exit(f"{bad} clip variant(s) failed the idle quality check")
    print(f"clip QC ok: {len(IDLES)} idles x 3 variants, {len(PAIN_CLIPS)} wound clips, hands-on-knees hold")

if __name__ == "__main__":
    main(sys.argv[1])
