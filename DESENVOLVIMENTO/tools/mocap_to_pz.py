"""KINETIC mocap -> Project Zomboid clip (.x) converter. Runs inside Blender (bpy + numpy).

  blender -b --factory-startup -P mocap_to_pz.py -- <mocap.fbx> <Bob_Idle.x> <out.x> <ClipName> [planted|walk] [from=S] [to=E]
  (selftest: ... <x> <Bob_Idle.x> <out.x> Selftest selftest)
  from/to (seconds of the take) cut a segment out of a long take. The reference pose stays the
  take's first (neutral) frame, so a segment that starts mid-gesture still blends in and out of
  Bob_Idle correctly (faded over FADE_IN / FADE_OUT).

Retarget method (rest-pose independent):
  1. The FIRST mocap frame is the performer's neutral pose. For every mapped bone, the world
     rotation relative to that frame, D(t) = R_src(t) R_src(0)^T, is the performer's motion.
  2. D is moved into PZ model space (C: performer left/up/forward -> Bob +X/+Y/-Z, a reflection,
     PZ models are mirrored) and applied on top of Bob_Idle's first pose:
     R_bob(t) = C D(t) C^T R_bobIdle. So frame 0 IS Bob_Idle, and the clip enters/leaves the
     idle with no pop (the motion is also faded in/out over the first/last moments).
  3. In place (PZ idles never move the character). Mode is picked from the take:
     - 'planted' (feet stay within FEET_PLANTED of where they started): the take is kept as
       it is, body turns and hips sway included (turning to look around with the feet pivoting
       in place is the motion itself); hips motion scaled to Bob.
     - 'walk' (the performer walked): whole-body yaw and horizontal hips motion are removed,
       vertical hips motion kept. The steps then slide; re-record in place.
  4. Light temporal smoothing removes video-mocap jitter.
  5. Turn distribution (v2, from the first in-game test: legs scissored when the performer
     turned to look around with the feet planted): the pelvis, legs and feet keep at most
     HIP_YAW_MAX of the body yaw; chest, neck and head keep all of it (they are retargeted in
     world space, so they still look around fully). The lower spine loses it all too: in PZ the
     thighs hang from Bip01_Spine.
     Horizontal hips sway is kept at HIPS_SWAY.
  6. Leg IK: Bob's feet follow the performer's feet (scaled), so a planted foot stays planted
     and a step is a step, whatever the leg proportions; the knee keeps the retargeted bend
     direction and the foot keeps its retargeted orientation.
Local rotations are written as .x quaternions with the convention of the game's own files
(checked with the selftest: Bob_Idle -> keys -> identical pose).
"""
import bpy, sys, re, math
import numpy as np

# Mocap (Rokoko / QuickMagic style *_JNT skeleton) -> Bob bone
MAP = {
    "hips_JNT": "Bip01_Pelvis", "spine_JNT": "Bip01_Spine", "spine2_JNT": "Bip01_Spine1",
    "neck_JNT": "Bip01_Neck", "head_JNT": "Bip01_Head",
    "l_shoulder_JNT": "Bip01_L_Clavicle", "l_arm_JNT": "Bip01_L_UpperArm", "l_forearm_JNT": "Bip01_L_Forearm",
    "l_hand_JNT": "Bip01_L_Hand", "l_handThumb1_JNT": "Bip01_L_Finger0", "l_handMiddle1_JNT": "Bip01_L_Finger1",
    "r_shoulder_JNT": "Bip01_R_Clavicle", "r_arm_JNT": "Bip01_R_UpperArm", "r_forearm_JNT": "Bip01_R_Forearm",
    "r_hand_JNT": "Bip01_R_Hand", "r_handThumb1_JNT": "Bip01_R_Finger0", "r_handMiddle1_JNT": "Bip01_R_Finger1",
    "l_upleg_JNT": "Bip01_L_Thigh", "l_leg_JNT": "Bip01_L_Calf", "l_foot_JNT": "Bip01_L_Foot", "l_toebase_JNT": "Bip01_L_Toe0",
    "r_upleg_JNT": "Bip01_R_Thigh", "r_leg_JNT": "Bip01_R_Calf", "r_foot_JNT": "Bip01_R_Foot", "r_toebase_JNT": "Bip01_R_Toe0",
}
TPS = 4800
FADE_IN, FADE_OUT, SMOOTH = 0.4, 0.8, 2          # seconds, seconds, frames each side
FEET_PLANTED = 0.25                              # metres a foot may drift for 'planted' mode
HIP_YAW_MAX = math.radians(30)                   # pelvis/legs turn at most this much; the rest stays in the chest
HIPS_SWAY = 0.6                                  # share of the performer's horizontal hips sway kept
FOOT_YAW_MAX = math.radians(25)                  # a foot never points further than this from the hips
LOWER = ("Bip01_Pelvis", "Bip01_L_Thigh", "Bip01_L_Calf", "Bip01_L_Foot", "Bip01_L_Toe0",
         "Bip01_R_Thigh", "Bip01_R_Calf", "Bip01_R_Foot", "Bip01_R_Toe0")

# ------------------------------------------------------------------ .x reading
NUM = r'-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?'
def brace_end(s, i):
    d = 1; i += 1
    while d:
        c = s[i]
        if c == '{': d += 1
        elif c == '}': d -= 1
        i += 1
    return i

def parse_x(path):
    s = open(path, encoding='latin-1').read()
    frames, order, stack = {}, [], []
    for m in re.finditer(r'\bFrame\s+(\w+)\s*\{', s):
        st = m.end() - 1; en = brace_end(s, st)
        while stack and stack[-1][1] < st: stack.pop()
        par = stack[-1][0] if stack else None
        mm = re.match(r'\s*FrameTransformMatrix\s*\{([^}]+)', s[st + 1:])
        if mm:
            v = list(map(float, re.findall(NUM, mm[1])))
            frames[m[1]] = dict(parent=par, mat=np.array(v).reshape(4, 4))
            order.append(m[1]); stack.append((m[1], en))
    anims = {}
    for m in re.finditer(r'\bAnimation\s+\w*\s*\{\s*\{\s*(\w+)\s*\}', s):
        en = brace_end(s, s.index('{', m.start())); body = s[m.end():en]; ch = {}
        for k in re.finditer(r'AnimationKey\s*\w*\s*\{([^}]+)\}', body):
            typ, count, tail = k[1].split(';', 2)
            rows = re.findall(r'(\d+);\s*(\d+);([^;]+);;', tail)
            ch[int(typ)] = [(int(t), [float(x) for x in v.split(',')]) for t, _, v in rows]
        anims[m[1]] = ch
    return s, frames, order, anims

# Quaternion <-> the row-vector matrix the game's .x files use (verified on Bob_Idle in game data:
# feet static, L/R on +-x, head up): M_row = Rcol(q) where Rcol is the usual column rotation.
def rcol(w, x, y, z):
    n = math.sqrt(w*w + x*x + y*y + z*z) or 1; w, x, y, z = w/n, x/n, y/n, z/n
    return np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)],
                     [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)],
                     [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]])

def quat_of(R):
    """Column rotation matrix -> (w,x,y,z), w >= 0 (Shepperd)."""
    t = R[0,0] + R[1,1] + R[2,2]
    if t > 0:
        s = math.sqrt(t + 1) * 2; w = .25*s; x = (R[2,1]-R[1,2])/s; y = (R[0,2]-R[2,0])/s; z = (R[1,0]-R[0,1])/s
    elif R[0,0] > R[1,1] and R[0,0] > R[2,2]:
        s = math.sqrt(1 + R[0,0] - R[1,1] - R[2,2]) * 2; w = (R[2,1]-R[1,2])/s; x = .25*s; y = (R[0,1]+R[1,0])/s; z = (R[0,2]+R[2,0])/s
    elif R[1,1] > R[2,2]:
        s = math.sqrt(1 + R[1,1] - R[0,0] - R[2,2]) * 2; w = (R[0,2]-R[2,0])/s; x = (R[0,1]+R[1,0])/s; y = .25*s; z = (R[1,2]+R[2,1])/s
    else:
        s = math.sqrt(1 + R[2,2] - R[0,0] - R[1,1]) * 2; w = (R[1,0]-R[0,1])/s; x = (R[0,2]+R[2,0])/s; y = (R[1,2]+R[2,1])/s; z = .25*s
    q = np.array([w, x, y, z]); q /= np.linalg.norm(q)
    return q if q[0] >= 0 else -q

def slerp(q0, q1, u):
    d = float(np.dot(q0, q1))
    if d < 0: q1 = -q1; d = -d
    if d > 0.9995: q = q0 + u*(q1-q0); return q/np.linalg.norm(q)
    th = math.acos(d); s = math.sin(th)
    return (math.sin((1-u)*th)*q0 + math.sin(u*th)*q1)/s

def first_key(ch, typ, default):
    return np.array(ch[typ][0][1]) if typ in ch else np.array(default)

def bob_rest(frames, order, anims):
    """Bob_Idle first-key local transforms in COLUMN convention: local[b] = 4x4, world[b] = 4x4."""
    local, world = {}, {}
    for b in order:
        M = frames[b]['mat'].T.copy()            # file rows -> column convention
        ch = anims.get(b, {})
        if 0 in ch: M[:3, :3] = rcol(*first_key(ch, 0, [1,0,0,0])).T   # row matrix Rcol(q) -> column = Rcol(q)^T
        if 2 in ch: M[:3, 3] = first_key(ch, 2, [0,0,0])
        local[b] = M
        p = frames[b]['parent']
        world[b] = world[p] @ M if p in world else M
    return local, world

# ------------------------------------------------------------------ .x writing
def write_x(template, order, name, n_frames, fps, local_rot, local_pos, rest_local, rest_scale, out):
    m = re.search(r'^AnimationSet\s+\w+\s*\{', template, re.M)   # the clip, not 'template AnimationSet'
    head = template[:m.start()]
    ticks = [round(i * TPS / fps) for i in range(n_frames)]
    L = [head, 'AnimationSet %s {\n' % name]
    for b in order:
        L.append(' Animation {\n  \n  { %s }\n\n' % b)
        if b in local_rot:
            qs = [local_rot[b][i] for i in range(n_frames)]; ps = [local_pos[b][i] for i in range(n_frames)]; tk = ticks
        else:
            q = quat_of(rest_local[b][:3, :3]); q = np.array([q[0], -q[1], -q[2], -q[3]])   # see the note below
            qs = [q, q]; ps = [rest_local[b][:3, 3]] * 2; tk = [0, ticks[-1]]
        L.append('  AnimationKey R {\n   0;\n   %d;\n' % len(tk))
        L.append(',\n'.join('   %d;4;%.6f,%.6f,%.6f,%.6f;;' % (t, *q) for t, q in zip(tk, qs)) + ';\n  }\n\n')
        sc = rest_scale.get(b, (1, 1, 1))
        L.append('  AnimationKey S {\n   1;\n   2;\n   0;3;%.6f,%.6f,%.6f;;,\n   %d;3;%.6f,%.6f,%.6f;;;\n  }\n\n' % (*sc, tk[-1], *sc))
        L.append('  AnimationKey T {\n   2;\n   %d;\n' % len(tk))
        L.append(',\n'.join('   %d;3;%.6f,%.6f,%.6f;;' % (t, *p) for t, p in zip(tk, ps)) + ';\n  }\n }\n\n')
    L.append('}\n')
    open(out, 'w', encoding='latin-1', newline='\n').write(''.join(L))

def file_quat(R_local_col):
    """Column local rotation -> the quaternion the game expects in the file.
    file row matrix = Rcol(q_file); column local = row^T = Rcol(q_file)^T = Rcol(conj q_file)."""
    q = quat_of(R_local_col)                     # Rcol(q) = column local
    return np.array([q[0], -q[1], -q[2], -q[3]])

# ------------------------------------------------------------------ main
def main():
    args = sys.argv[sys.argv.index('--') + 1:]
    fbx, bob_path, out, name = args[:4]
    selftest = len(args) > 4 and args[4] == 'selftest'
    template, frames, order, anims = parse_x(bob_path)
    rest_local, rest_world = bob_rest(frames, order, anims)
    rest_scale = {b: tuple(first_key(anims.get(b, {}), 1, [1, 1, 1])) for b in order}

    if selftest:
        # Bob_Idle first pose -> write with our quaternion convention -> re-read -> same pose.
        lr = {b: [file_quat(rest_local[b][:3, :3])] * 2 for b in order}
        lp = {b: [rest_local[b][:3, 3]] * 2 for b in order}
        write_x(template, order, 'Selftest', 2, 30, lr, lp, rest_local, rest_scale, out)
        _, f2, o2, a2 = parse_x(out)
        l2, w2 = bob_rest(f2, o2, a2)
        err = max(np.abs(w2[b] - rest_world[b]).max() for b in order)
        print('SELFTEST max world matrix error %.2e' % err)
        assert err < 1e-5
        return

    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.fbx(filepath=fbx)
    sc = bpy.context.scene
    arm = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
    act = arm.animation_data.action
    f0, f1 = int(round(act.frame_range[0])), int(math.floor(act.frame_range[1]))
    fps = sc.render.fps / sc.render.fps_base
    pb = arm.pose.bones
    missing = [s for s in MAP if s not in pb]
    if missing: raise SystemExit('mocap bones missing: %s' % missing)

    # Sample world rotation (normalised) and hips position per frame.
    R, H, LEFT, FEET = {s: [] for s in MAP}, [], [], []
    for f in range(f0, f1 + 1):
        sc.frame_set(f)
        for s in MAP:
            M = np.array(arm.matrix_world @ pb[s].matrix)
            r = M[:3, :3]; r = r / np.linalg.norm(r, axis=0)
            u, _, vt = np.linalg.svd(r); R[s].append(u @ vt)
        H.append(np.array((arm.matrix_world @ pb['hips_JNT'].matrix).translation))
        LEFT.append(np.array((arm.matrix_world @ pb['l_upleg_JNT'].matrix).translation) - np.array((arm.matrix_world @ pb['r_upleg_JNT'].matrix).translation))
        FEET.append([np.array((arm.matrix_world @ pb[k].matrix).translation) for k in ('l_foot_JNT', 'r_foot_JNT')])
    n = len(H)

    # Performer frame at the neutral (first) pose: up = world Z (Blender), left = hips line.
    up = np.array([0., 0., 1.])
    def yaw_of(v): v = v - up * v.dot(up); return math.atan2(v[1], v[0])
    l0 = LEFT[0] - up * LEFT[0].dot(up); l0 /= np.linalg.norm(l0)
    fw0 = np.cross(up, l0)                       # the right-handed guess...
    sc.frame_set(f0)
    toe = np.array((arm.matrix_world @ pb['l_toebase_JNT'].matrix).translation) - np.array((arm.matrix_world @ pb['l_foot_JNT'].matrix).translation)
    if fw0.dot(toe) < 0: fw0 = -fw0              # ...fixed by where the toes point
    S = np.stack([l0, up, fw0], axis=1)          # columns: left, up, forward (performer)
    T = np.stack([[1, 0, 0], [0, 1, 0], [0, 0, -1]], axis=1).astype(float)  # Bob: left +X, up +Y, forward -Z
    C = T @ S.T                                  # performer -> Bob axes (a reflection: PZ models are mirrored)

    # Remove the whole-body yaw (in place): rotate every frame back about the vertical.
    yaw0 = yaw_of(LEFT[0])
    yaw = np.unwrap([yaw_of(v) for v in LEFT])
    def rz(a):
        c, s_ = math.cos(a), math.sin(a)
        return np.array([[c, -s_, 0], [s_, c, 0], [0, 0, 1]])
    drift = max(np.linalg.norm((FEET[i][k] - FEET[0][k])[:2]) for i in range(n) for k in (0, 1))
    mode = 'planted' if drift <= FEET_PLANTED else 'walk'
    if any(x in ('planted', 'walk') for x in args[4:]): mode = [x for x in args[4:] if x in ('planted', 'walk')][0]
    unturn = [rz(-(yaw[i] - yaw[0])) if mode == 'walk' else np.eye(3) for i in range(n)]

    # Segment (from=/to= seconds of the take); the reference stays frame 0.
    opt = dict(x.split('=', 1) for x in args[4:] if '=' in x)
    seg0 = max(0, int(round(float(opt.get('from', 0)) * fps)))
    seg1 = min(n - 1, int(round(float(opt['to']) * fps))) if 'to' in opt else n - 1
    if seg1 - seg0 < fps: raise SystemExit('segment shorter than 1 s')

    # Deltas in Bob space, as quaternions, smoothed and faded.
    def fade(i):
        t = (i - seg0) / fps; dur = (seg1 - seg0) / fps
        if i < seg0 or i > seg1: return 0.0
        a = min(1, t / FADE_IN) if FADE_IN > 0 else 1
        b = min(1, (dur - t) / FADE_OUT) if FADE_OUT > 0 else 1
        k = max(0, min(a, b)); return k * k * (3 - 2 * k)
    ident = np.array([1., 0, 0, 0])
    D = {}
    for s, b in MAP.items():
        qs = []
        for i in range(n):
            d = C @ (unturn[i] @ R[s][i] @ R[s][0].T) @ C.T
            q = quat_of(d)
            if qs and np.dot(q, qs[-1]) < 0: q = -q
            qs.append(q)
        qs = np.array(qs)
        sm = np.array([qs[max(0, i - SMOOTH):i + SMOOTH + 1].mean(axis=0) for i in range(n)])
        sm /= np.linalg.norm(sm, axis=1, keepdims=True)
        D[b] = [slerp(ident, sm[i], fade(i)) for i in range(n)]

    # Turn distribution: measure the pelvis yaw (about Bob's up, +Y) and take the excess over
    # HIP_YAW_MAX out of the pelvis, the legs and feet (all of it) and the lower spine (half).
    def ry(a):
        c, s_ = math.cos(a), math.sin(a)
        return np.array([[c, 0, s_], [0, 1, 0], [-s_, 0, c]])
    excess = []
    for i in range(n):
        v = rcol(*D['Bip01_Pelvis'][i]) @ np.array([0, 0, -1.0])
        psi = math.atan2(-v[0], -v[2])
        e = psi - max(-HIP_YAW_MAX, min(HIP_YAW_MAX, psi))
        excess.append(e)
        for b in LOWER:
            if b in D: D[b][i] = quat_of(ry(-e) @ rcol(*D[b][i]))
        # PZ: the thighs hang from Bip01_Spine, so the lower spine must lose ALL the excess too
        if 'Bip01_Spine' in D: D['Bip01_Spine'][i] = quat_of(ry(-e) @ rcol(*D['Bip01_Spine'][i]))
    for b in D:                                      # keep quaternion signs continuous
        for i in range(1, n):
            if np.dot(D[b][i], D[b][i - 1]) < 0: D[b][i] = -D[b][i]

    # Hips motion scaled to Bob: vertical always; horizontal only when the feet are planted.
    scale = rest_world['Bip01'][1, 3] / max(1e-6, H[0][2])
    hips = []
    for i in range(n):
        d = H[i] - H[seg0]                               # translations count from the segment start
        if mode == 'walk': d = up * d.dot(up)
        else: d = up * d.dot(up) + (d - up * d.dot(up)) * HIPS_SWAY
        hips.append(C @ d * scale * fade(i))

    LEGS = (('Bip01_L_Thigh', 'Bip01_L_Calf', 'Bip01_L_Foot', 0), ('Bip01_R_Thigh', 'Bip01_R_Calf', 'Bip01_R_Foot', 1))
    def align(u, v):
        u = u / np.linalg.norm(u); v = v / np.linalg.norm(v)
        c = float(np.dot(u, v)); ax = np.cross(u, v); sn = np.linalg.norm(ax)
        if sn < 1e-9: return np.eye(3)
        ax /= sn; K = np.array([[0, -ax[2], ax[1]], [ax[2], 0, -ax[0]], [-ax[1], ax[0], 0]])
        return np.eye(3) + sn * K + (1 - c) * (K @ K)
    ik_err = 0.0
    local_of, moved = {}, set()
    max_drop = [0.0]
    def leg_ik(world, i):
        nonlocal ik_err
        # Pelvis drop: when a planted foot is out of reach of the (scaled) hips sway, the body
        # lowers just enough for the leg to reach it, like a real body does.
        drop = 0.0
        for th, ca, fo, k in LEGS:
            Ph = world[th][:3, 3].copy()
            a = np.linalg.norm(local_of[ca][:3, 3]); b = np.linalg.norm(local_of[fo][:3, 3])
            target = rest_world[fo][:3, 3] + C @ (FEET[i][k] - FEET[seg0][k]) * scale * fade(i)
            d = target - Ph; hz = math.hypot(d[0], d[2]); R = (a + b) * 0.995
            if np.linalg.norm(d) > R and hz < R:
                drop = max(drop, (-math.sqrt(R * R - hz * hz)) - d[1])   # how much lower Ph must go (d[1] < 0)
        if drop > 0:
            drop = -drop if drop < 0 else drop
            for b in world:
                if b in ('Dummy01', 'Translation_Data', 'Body'): continue
                world[b][:3, 3] = world[b][:3, 3] - np.array([0, drop, 0])
            moved.add('Bip01')
            max_drop[0] = max(max_drop[0], drop)
        for th, ca, fo, k in LEGS:
            Ph, Pk, Pf = world[th][:3, 3].copy(), world[ca][:3, 3].copy(), world[fo][:3, 3].copy()   # copies, not views
            a, b = np.linalg.norm(Pk - Ph), np.linalg.norm(Pf - Pk)
            target = rest_world[fo][:3, 3] + C @ (FEET[i][k] - FEET[seg0][k]) * scale * fade(i)
            d = target - Ph; L = np.linalg.norm(d)
            L = min(max(L, abs(a - b) + 1e-4), a + b - 1e-4); dn = d / np.linalg.norm(d); target = Ph + dn * L
            # Foot yaw relative to the hips is limited (performers pivot their feet when they turn;
            # with the hips turn reduced that left a foot pointing sideways/backwards = twisted leg).
            def yaw_of_rot(Rw, Rrest):
                v = Rw @ (np.linalg.inv(Rrest) @ np.array([0, 0, -1.0])); return math.atan2(-v[0], -v[2])
            yp = yaw_of_rot(world['Bip01_Pelvis'][:3, :3], rest_world['Bip01_Pelvis'][:3, :3])
            yf = yaw_of_rot(world[fo][:3, :3], rest_world[fo][:3, :3])
            dyaw = math.atan2(math.sin(yf - yp), math.cos(yf - yp))
            world[fo][:3, :3] = ry(max(-FOOT_YAW_MAX, min(FOOT_YAW_MAX, dyaw)) - dyaw) @ world[fo][:3, :3]
            foot_rot = world[fo][:3, :3].copy()
            fwd = foot_rot @ (np.linalg.inv(rest_world[fo][:3, :3]) @ np.array([0, 0, -1.0]))   # foot forward now
            fwd = fwd - np.array([0, fwd[1], 0]); fwd = fwd / max(1e-9, np.linalg.norm(fwd))
            pole = fwd
            pole = pole - dn * pole.dot(dn)
            if np.linalg.norm(pole) < 1e-6: continue
            pole /= np.linalg.norm(pole)
            x = (a * a - b * b + L * L) / (2 * L); h = math.sqrt(max(0.0, a * a - x * x))
            knee = Ph + dn * x + pole * h
            A_th = align(Pk - Ph, knee - Ph)
            world[th][:3, :3] = A_th @ world[th][:3, :3]
            world[ca][:3, 3] = world[th][:3, :3] @ local_of[ca][:3, 3] + Ph
            A_ca = align(A_th @ (Pf - Pk), target - knee)
            world[ca][:3, :3] = A_ca @ A_th @ world[ca][:3, :3]
            world[fo][:3, 3] = world[ca][:3, :3] @ local_of[fo][:3, 3] + world[ca][:3, 3]
            world[fo][:3, :3] = foot_rot
            moved.update((th, ca, fo))
            ik_err = max(ik_err, float(np.linalg.norm(world[fo][:3, 3] - target)))

    # Build target world rotations top-down and local transforms.
    local_rot, local_pos = {}, {}
    for b in order: local_rot[b] = []; local_pos[b] = []
    for i in range(seg0, seg1 + 1):
        world = {}
        for b in order:
            p = frames[b]['parent']
            L = rest_local[b].copy()
            if b in D:
                Rw = rcol(*D[b][i]) @ rest_world[b][:3, :3]
                Rp = world[p][:3, :3] if p in world else np.eye(3)
                L[:3, :3] = Rp.T @ Rw
            if b == 'Bip01':
                # vertical hips offset in Bob model space (+Y), expressed in the parent's frame
                Wp = world[p] if p in world else np.eye(4)
                want = rest_world[b][:3, 3] + hips[i]
                L[:3, 3] = np.linalg.inv(Wp)[:3, :3] @ (want - Wp[:3, 3])
            world[b] = world[p] @ L if p in world else L
            local_of[b] = L
        moved.clear()
        leg_ik(world, i)
        for b in order:                                  # IK bones: new locals; their children follow
            p = frames[b]['parent']
            if b in moved:
                L = np.linalg.inv(world[p]) @ world[b] if p in world else world[b]
            else:
                L = local_of[b]
                world[b] = world[p] @ L if p in world else L
            local_rot[b].append(file_quat(L[:3, :3]))
            local_pos[b].append(L[:3, 3].copy())
    write_x(template, order, name, seg1 - seg0 + 1, fps, local_rot, local_pos, rest_local, rest_scale, out)
    print('SEGMENT %.2f s .. %.2f s of the take' % (seg0 / fps, seg1 / fps))
    turned = math.degrees(max(yaw) - min(yaw))
    walked = max(np.linalg.norm((h - H[0])[:2]) for h in H)
    print('LEG IK max foot error %.5f, max pelvis drop %.4f (Bob units) | hip yaw excess moved to the chest: max %.0f deg'
          % (ik_err, max_drop[0], math.degrees(max(abs(x) for x in excess))))
    print('CONVERTED %s: %d frames @ %.1f fps = %.2f s | mode %s (feet drift %.2f m) | body turning %.0f deg %s | hips moved %.2f m %s | scale %.5f'
          % (name, n, fps, (n - 1) / fps, mode, drift, turned, 'removed' if mode == 'walk' else 'kept',
             walked, 'locked' if mode == 'walk' else 'kept', scale))

main()
