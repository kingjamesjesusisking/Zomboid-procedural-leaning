# KINETIC Real Motion 0.8.6

A visual animation mod for Project Zomboid Build 42. It changes how the player character moves and stands: the body leans into curves and braking, the upper body leads turns, the head follows threats, a heavy load bends the torso, and idle animations play when the character stands still. It does not change gameplay, speed, combat or saves.

This repository holds the complete mod as it is shipped on the Steam Workshop, plus its full Java source, tests and build tools.

## Requirements

| Item | Version |
|---|---|
| Project Zomboid | Build 42, 42.21 or later (tested on 42.22) |
| ZombieBuddy | 2.3.4 or later |

ZombieBuddy is the framework that loads the mod's Java part. On the first launch it asks the player to approve that Java part; if it is denied, the mod stays inactive.

## Features

| Feature | What it does |
|---|---|
| Transitions | Animation changes keep their momentum instead of snapping (inertialization of bone rotations, offsets capped at 45 degrees and decaying in about 0.16 s). |
| Walk start and stop | Plays the game's own start and stop steps (Bob_IdleToWalk / Bob_WalkToStop and their weapon variants), which vanilla only uses for the chainsaw. |
| Head look | The head turns toward the most relevant zombie in sight; the chest follows a little. Off while aiming, attacking or in first person. |
| Turning | The upper body leads a turn by up to 22 degrees. Standing still, the body turns on its feet to follow the camera after a small dead zone (option). |
| Lean | The torso tilts with curves, acceleration and braking. |
| Load posture | A heavy inventory bends the torso forward (up to 7 degrees). |
| Idles | Fidgets, state idles (cold, tired, hungry, wet, sick), hands on knees after stopping when exhausted (endurance moodle 3 or worse), a hand on an injured body part. Never with zombies in sight. |
| Wall contact | Next to a wall, a free hand rests on it and slides along while walking. |
| NPC support | Other mods' human NPCs (IsoPlayer bodies within 25 tiles) get lean, head look and wall contact. |

## Options

All options are in Options > Mods > KINETIC Real Motion.

| Option | Values | Default |
|---|---|---|
| Body motion | Off / Normal / Strong | Normal |
| Idle animations | Off / Rare / Normal / Frequent | Frequent |
| Turn in place | On / Off | On |

## Multiplayer

The skeleton layers (lean, head look, posture, inertia, idles, wall contact) run on each client for its own character; other players see the vanilla animation. Turn in place stays single player because it writes the synced facing direction. On a dedicated server the mod does nothing, but it must be in the server's mod list.

## What the Java code does

The Java part is `Contents/mods/KINETIC_RealMotion/42/media/java/KineticRealMotion.jar`, built from `DESENVOLVIMENTO/src`. ZombieBuddy applies 7 patches to the game's animation classes (`AnimationPlayer`, `IsoPlayer`, `IsoGameCharacter`), listed in `src/kinetic/TurnPatches.java`, `IdlePatches.java` and `WallPatches.java`.

- It reads and adjusts the game's animation data every frame: bone rotations, body angle, turn targets.
- It uses reflection only on the game's own classes, on its own classes, and on Viewpoint's camera classes (to read the 3D camera angle when Viewpoint is installed).
- It has no network code, starts no programs and loads no code from outside the mod.
- The only file it can write is an optional debug log (a CSV of animation values) in `Zomboid/KINETIC_logs`. Automatic saving of that log is off.

## Repository layout

| Path | Content |
|---|---|
| `Contents/mods/KINETIC_RealMotion` | The mod as shipped: Lua, animation XML, the mocap clip, the jar, mod.info |
| `DESENVOLVIMENTO/src` | Java source (packages `kinetic`, `kinetic.turn`, `kinetic.idle`, `kinetic.wall`) |
| `DESENVOLVIMENTO/tests` | Unit and integration tests run by the build |
| `DESENVOLVIMENTO/tools` | Python tools: idle node generator, clip QC, mocap retargeting (Blender) |
| `DESENVOLVIMENTO/build.py` | Build and test script |
| `workshop.txt`, `preview.png` | Steam Workshop page and thumbnail |

## Building

Needs JDK 25, Python 3, and the game and ZombieBuddy jars.

```
set JAVA_HOME=<path to JDK 25>
set PZ_JAR=<game folder>\projectzomboid.jar
set ZB_JAR=<game folder>\ZombieBuddy.jar
python -I DESENVOLVIMENTO/build.py
```

The build compiles the source, runs every test (motion math, reversal and twist cases, posture, idles, wall contact, NPC context swap, multiplayer policy), weaves the patches offline against the real game jar, checks that ZombieBuddy finds all 7 patch classes, and writes the jar into `Contents`. Set `KIN_JAR_OUT` to write the jar somewhere else.

## Known limits

- Turn in place is single player only.
- Other players in multiplayer see the vanilla animation of your character.
- Do not enable it together with the older KINETIC Orientation, KINETIC Idles or KINETIC Wall Contact mods, which it replaces.

## Bug reports

Discord: https://discord.gg/RMstmWzFZE

Include what you were doing, your mod list and the `console.txt` from the Zomboid folder.

## Author

King James. Developed with the assistance of Claude AI for coding; design, direction and testing by the author.
