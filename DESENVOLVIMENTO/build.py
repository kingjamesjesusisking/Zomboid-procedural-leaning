"""Build KINETIC Real Motion (motion + idles + wall contact in one jar).
Needs JDK 25 (JAVA_HOME) and PZ_JAR / ZB_JAR env vars pointing to projectzomboid.jar and ZombieBuddy.jar.
Also checks the generated AnimSet nodes and the idle clips."""
import os, subprocess, sys, tempfile, zipfile
from pathlib import Path
root = Path(__file__).resolve().parent
home = os.environ.get("JAVA_HOME")
javac = str(Path(home, "bin", "javac")) if home else "javac"
java = str(Path(home, "bin", "java")) if home else "java"
pz = str(Path(os.environ["PZ_JAR"]).resolve()); zb = str(Path(os.environ["ZB_JAR"]).resolve())
cp = os.pathsep.join([pz, zb])
VERSION = "0.8.3"
mod = root.parent / "Contents/mods/KINETIC_RealMotion"
subprocess.run([sys.executable, "-I", str(root / "tools/check_nodes.py"), str(mod / "42/media/AnimSets/player/ext")], check=True)
# Clip quality: feet planted, no pose pop entering/leaving, right clip per weapon (reads the game's own .x files).
subprocess.run([sys.executable, "-I", str(root / "tools/qc_clips.py"), str(Path(pz).parent / "media/anims_X/Bob")], check=True)
# v0.6.0 walk start/stop: every clip StartStop.java names must exist in the game.
import re
ss = (root / "src/kinetic/turn/StartStop.java").read_text(encoding="utf-8")
clips = sorted(set(re.findall(r'"(Bob_[A-Za-z0-9_]+)"', ss)))
missing = [c for c in clips if not (Path(pz).parent / "media/anims_X/Bob" / (c + ".x")).is_file()]
assert len(clips) == 10 and not missing, ("walk start/stop clips", clips, missing)
print("PASS walk start/stop clips exist in the game:", len(clips))
TESTS = ["TurnFadeTest", "TurnTest", "LeanTest", "StressTest", "InertiaTest", "ReversalTest", "TwistTest", "PostureTest", "StaleGuardTest",
         "IdleTest", "ReactionTest", "WallTest", "HeadLookTest", "TurnBendTest", "NetTest"]
with tempfile.TemporaryDirectory(prefix="kinetic-rm-") as tmp:
    srcs = [*map(str, (root / "src").rglob("*.java")), *map(str, (root / "tests").glob("*.java"))]
    subprocess.run([javac, "--release", "25", "-Xlint:-options", "-cp", cp, "-d", tmp, *srcs], check=True)
    for t in TESTS:
        subprocess.run([java, "-cp", tmp, t], check=True)
    subprocess.run([java, "-cp", os.pathsep.join([tmp, pz]), "StartStopTest"], check=True)
    # v0.8.0 NPC support: field list + context swap self check (needs the game classes)
    subprocess.run([java, "-cp", os.pathsep.join([tmp, pz, zb]), "NpcTest"], check=True)
    subprocess.run([java, "-cp", tmp + os.pathsep + zb, "WeaveTest", tmp, pz, zb], check=True)
    # KIN_JAR_OUT: build somewhere else (staging) while the game is running.
    jar = Path(os.environ["KIN_JAR_OUT"]) if os.environ.get("KIN_JAR_OUT") else mod / "42/media/java/KineticRealMotion.jar"
    jar.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\nImplementation-Version: {VERSION}\n\n")
        for p in sorted((Path(tmp) / "kinetic").rglob("*.class")):
            z.write(p, p.relative_to(tmp).as_posix())
    subprocess.run([java, "-cp", tmp + os.pathsep + zb, "PatchScanTest", str(jar)], check=True)
    subprocess.run([java, "-cp", os.pathsep.join([tmp, zb, pz]), "ZbCollectTest", str(jar)], check=True)
    print("built", jar)
