# Animates the four Be The Monster kills in Blender, bakes them to plain keyframes, saves kills.blend.
# python anim.py [kill ...]   (default: all four, laid one after another on the timeline)
import bpy, math, random, json, sys
from mathutils import Vector, Matrix, Quaternion, Euler

DIR = '/tmp/claude-0/s/232548558242/scratchpad/blend/'
bpy.ops.wm.open_mainfile(filepath=DIR + 'kills_base.blend')
scn = bpy.context.scene; vl = bpy.context.view_layer
OB = bpy.data.objects
V, MA, VR, MR, CAM = OB['Victim'], OB['Monster'], OB['VictimRoot'], OB['MonsterRoot'], OB['KillCam']
R = math.radians
D = 0.85                     # how far in front of the monster the survivor stands
HEAD_REST = Vector((0, -0.005, 1.675))

# ---------------------------------------------------------------- easing and channels
def ease(k, t):
    t = max(0.0, min(1.0, t))
    if k == 'lin': return t
    if k == 'in': return t * t * t
    if k == 'out': return 1 - (1 - t) ** 3
    if k == 'snap': return 1 - (1 - t) ** 5
    if k == 'back':   # overshoot, then settle
        c = 2.2; return 1 + (c + 1) * (t - 1) ** 3 + c * (t - 1) ** 2
    if k == 'step': return 1.0 if t >= 1 else 0.0
    return t * t * (3 - 2 * t)  # 'io'
def lerp(a, b, t):
    if isinstance(a, (int, float)): return a + (b - a) * t
    return tuple(x + (y - x) * t for x, y in zip(a, b))
class Ch:
    """keys: (frame, value[, ease into this key])"""
    def __init__(self, keys): self.k = sorted([k if len(k) == 3 else (k[0], k[1], 'io') for k in keys], key=lambda k: k[0])
    def at(self, f):
        k = self.k
        if f <= k[0][0]: return k[0][1]
        for a, b in zip(k, k[1:]):
            if f <= b[0]: return lerp(a[1], b[1], ease(b[2], (f - a[0]) / max(1e-6, b[0] - a[0])))
        return k[-1][1]
def noise(f, seed, freq=1.0):
    r = random.Random(seed); s = 0; n = 0
    for o in range(3):
        a, p, w = r.uniform(0.6, 1.4) * freq * (1.9 ** o), r.uniform(0, 6.28), 0.55 ** o
        s += math.sin(f * a * 0.21 + p) * w; n += w
    return s / n
def nz3(f, seed, freq=1.0): return Vector((noise(f, seed, freq), noise(f, seed + 11, freq), noise(f, seed + 23, freq)))

# ---------------------------------------------------------------- the rigs
VB, MB = V.pose.bones, MA.pose.bones
def rest_q(arm, b): return arm.data.bones[b].matrix_local.to_quaternion()
def set_rot(arm, b, deg):
    """rotate a bone by an euler (degrees) given in the armature's rest axes, relative to its parent"""
    Dq = Euler([R(x) for x in deg]).to_quaternion(); Bq = rest_q(arm, b)
    arm.pose.bones[b].rotation_quaternion = Bq.inverted() @ Dq @ Bq
def set_loc(arm, b, d):
    arm.pose.bones[b].location = rest_q(arm, b).inverted() @ Vector(d)
def set_scale(arm, b, s): arm.pose.bones[b].scale = s
def reset_pose():
    for arm in (V, MA):
        for pb in arm.pose.bones: pb.rotation_quaternion = (1, 0, 0, 0); pb.location = (0, 0, 0); pb.scale = (1, 1, 1)
VBONES = [b.name for b in V.data.bones]; MBONES = [b.name for b in MA.data.bones]
GORE = [o.name for o in OB if o.name.startswith(('VSocket', 'VTear', 'VHeadStump', 'VNeckStump', 'VMouthBlood', 'VStrand'))]
EYES = [o.name for o in OB if o.name.startswith(('VEye', 'VPupil'))]
SCALED = GORE + EYES + ['VMouth', 'VJaw']
ANIM_OBJS = ['VictimRoot', 'MonsterRoot', 'KillCam'] + SCALED
for n in GORE: OB[n].scale = (1e-4,) * 3

def curl(side, amts, spread=0.0, thumb=None):
    """monster fingers: curl in degrees for each finger (thumb first), and a splay"""
    for f in range(4):
        a = amts[f] if isinstance(amts, (list, tuple)) else amts
        sp = (f - 1.5) * spread * (-1 if side == 'L' else 1) if f else 0
        MB[f'm_f{f}a.{side}'].rotation_quaternion = Euler((R(-a * 0.8), 0, R(-sp))).to_quaternion()
        MB[f'm_f{f}b.{side}'].rotation_quaternion = Euler((R(-a), 0, 0)).to_quaternion()

def world_bone(arm, b):   # evaluated world matrix of a bone
    return arm.matrix_world @ arm.pose.bones[b].matrix
def mat_lerp(a, b, t):
    la, ra, sa = a.decompose(); lb, rb, sb = b.decompose()
    return Matrix.LocRotScale(la.lerp(lb, t), ra.slerp(rb, t), sa.lerp(sb, t))
def ik(side, M):   # place the IK target for a monster hand from a world matrix
    o = OB[f'ik_hand.{side}']; o.matrix_world = M
def hand_M(pos, deg): return Matrix.LocRotScale(Vector(pos), Euler([R(x) for x in deg]).to_quaternion(), Vector((1, 1, 1)))
def fwd_point(arm, b, t):   # a point t of the way along a bone, in world space
    pb = arm.pose.bones[b]; return arm.matrix_world @ pb.head.lerp(pb.tail, t)

# ---------------------------------------------------------------- the spine that comes out with the head
class Rope:
    """13 vertebrae. Inside the body they lie along the spine; outside they hang from the skull as a chain."""
    N = 13; SEG = 0.05
    def __init__(self): self.p = None; self.prev = None
    def body_line(self):
        """the spine's path inside the body, from the neck hole downward (world)"""
        pts = [fwd_point(V, 'neck', 0.55), fwd_point(V, 'chest', 1.0), fwd_point(V, 'chest', 0.0), fwd_point(V, 'spine', 0.0), fwd_point(V, 'hips', 0.0) + (fwd_point(V, 'hips', 0.0) - fwd_point(V, 'spine', 0.0)) * 3]
        Dq = VB['chest'].matrix.to_quaternion() @ V.data.bones['chest'].matrix_local.to_quaternion().inverted()
        back = V.matrix_world.to_quaternion() @ Dq @ Vector((0, 1, 0))      # the survivor's back
        return [q + back * 0.035 for q in pts]
    @staticmethod
    def along(line, s):
        for a, b in zip(line, line[1:]):
            L = (b - a).length
            if s <= L: return a.lerp(b, s / L)
            s -= L
        return line[-1]
    def step(self, skull, out_len, dt=1 / 30):
        line = self.body_line(); n = self.N
        if self.p is None or out_len <= 0:
            self.p = [self.along(line, max(0, k * self.SEG - out_len)) for k in range(n + 1)]
            if out_len <= 0: self.p[0] = skull.copy()
            self.prev = [q.copy() for q in self.p]; return self.p
        k_in = int(out_len / self.SEG)
        new = []
        for k in range(n + 1):
            s = k * self.SEG
            if k == 0: new.append(skull.copy())
            elif s > out_len: new.append(self.along(line, s - out_len))
            else:
                v = (self.p[k] - self.prev[k]) * 0.985
                new.append(self.p[k] + v + Vector((0, 0, -9.8)) * dt * dt)
        pin = [k == 0 or k * self.SEG >= out_len for k in range(n + 1)]
        for it in range(16):
            for k in range(n):
                if pin[k] and pin[k + 1]: continue
                a, b = new[k], new[k + 1]; d = b - a; L = d.length or 1e-6
                corr = d * ((L - self.SEG) / L)
                if pin[k]: new[k + 1] = b - corr
                elif pin[k + 1]: new[k] = a + corr
                else: new[k] = a + corr * 0.5; new[k + 1] = b - corr * 0.5
        self.prev, self.p = self.p, new
        return new

# ---------------------------------------------------------------- per-frame state shared by the kills
def neck_to(head_pos_world):
    """the neck stretches to wherever the head base is (returns the neck's armature-space matrix)"""
    pb = VB['neck']; M = pb.matrix.copy(); h = M.to_translation()
    tgt = V.matrix_world.inverted() @ head_pos_world
    d = tgt - h; L0 = pb.bone.length; L = d.length
    cur = M.to_quaternion() @ Vector((0, 1, 0))
    q = cur.rotation_difference(d.normalized()) @ M.to_quaternion()
    return Matrix.LocRotScale(h, q, Vector((1, max(0.5, L / L0), 1)))

def vert_mats(pts):
    """armature-space matrices for the vertebra bones from chain points (world)"""
    inv = V.matrix_world.inverted(); out = {}
    for k in range(Rope.N):
        a, b = inv @ pts[k], inv @ pts[k + 1]
        Bq = V.data.bones[f'vert{k}'].matrix_local.to_quaternion()
        rest_dir = Bq @ Vector((0, 1, 0)); d = (b - a)
        if d.length < 1e-6: d = rest_dir
        q = rest_dir.rotation_difference(d.normalized()) @ Bq
        out[f'vert{k}'] = Matrix.LocRotScale(a, q, Vector((1, 1, 1)))
    return out

def skull_pt(Hw): return Hw @ (V.data.bones['head'].matrix_local.inverted() @ Vector((0, 0.035, 1.56)))
def spine_inside(Hw): return vert_mats(Rope().step(skull_pt(Hw), 0))
def victim_ik(side, target_world, inf):
    c = VB[f'forearm.{side}'].constraints['IK']; c.influence = inf
    OB[f'v_ik.{side}'].location = target_world
    X = 1 if side == 'L' else -1
    OB[f'v_pole.{side}'].location = VR.matrix_world @ Vector((X * 0.7, 0.15, 0.9))

# ---------------------------------------------------------------- the kills. Each returns (length in frames, pose(f) function, events)
def startle(f, f0=0, f1=7, k=1.0):
    """the survivor sees it coming: recoils, hands up"""
    e = ease('out', (f - f0) / (f1 - f0)) * k
    set_rot(V, 'chest', (-10 * e, 0, 0)); set_rot(V, 'spine', (-6 * e, 0, 0)); set_rot(V, 'head', (-14 * e, 0, 0))
    for s, X in (('L', 1), ('R', -1)):
        set_rot(V, f'upperarm.{s}', (-70 * e, -X * 22 * e, 0)); set_rot(V, f'forearm.{s}', (-75 * e, 0, X * 10 * e)); set_rot(V, f'hand.{s}', (-20 * e, 0, 0))
    set_rot(V, 'thigh.R', (-8 * e, 0, 0)); set_rot(V, 'shin.R', (14 * e, 0, 0))
def kicking(f, amt, seed=1):
    for s, sd in (('L', seed), ('R', seed + 50)):
        n = noise(f, sd, 2.6)
        set_rot(V, f'thigh.{s}', (-12 * amt + 24 * n * amt, noise(f, sd + 3, 1.5) * 6 * amt, 0))
        set_rot(V, f'shin.{s}', (max(0, 30 + 40 * noise(f, sd + 7, 2.9)) * amt, 0, 0))
        set_rot(V, f'foot.{s}', (20 * amt * noise(f, sd + 9, 2), 0, 0))
def limp_arms(f, amt, out=18, seed=5):
    for s, X in (('L', 1), ('R', -1)):
        set_rot(V, f'upperarm.{s}', (-8 * amt + noise(f, seed + X, 0.8) * 4, -X * out * amt, 0)); set_rot(V, f'forearm.{s}', (-15 * amt, 0, 0)); set_rot(V, f'hand.{s}', (-10, 0, 0))
def fall_back(f, f0, f1, y0=D, dy=0.35, side=0.0, land_bounce=True):
    """falls backward from the feet; lands on their back at f1"""
    t = (f - f0) / (f1 - f0)
    a = ease('in', t) * 90
    if land_bounce and f > f1:
        u = (f - f1); a = 90 - 7 * math.exp(-u / 3) * abs(math.sin(u * 0.75))
    VR.rotation_euler = (R(-a), R(side * ease('io', t)), 0)
    VR.location = (0, y0 + dy * ease('out', t), 0.11 * ease('in', t))
def crumple(f, f0, f1, k=1.0):
    """knees go: hips drop, knees bend forward"""
    e = ease('io', (f - f0) / (f1 - f0)) * k
    set_loc(V, 'hips', (0, 0, -0.38 * e))
    for s in 'LR': set_rot(V, f'thigh.{s}', (-70 * e, 0, 0)); set_rot(V, f'shin.{s}', (110 * e, 0, 0)); set_rot(V, f'foot.{s}', (-30 * e, 0, 0))
    set_rot(V, 'spine', (15 * e, 0, 0)); set_rot(V, 'chest', (10 * e, 0, 0))
def cam(f, pitch, yaw=0.0, shake=0.0, roll=0.0, seed=9):
    n = nz3(f, seed, 4.0) * shake
    CAM.rotation_euler = (R(90 + pitch + n.x * 2.2), R(roll + n.z * 1.4), R(yaw + n.y * 2.2))
    CAM.location = (n.y * 0.008, n.x * 0.008, 1.95 + n.z * 0.006)
def shake_env(f, hits):
    """camera shake: a list of (frame, strength, decay frames)"""
    s = 0
    for h, k, d in hits:
        if f >= h: s += k * math.exp(-(f - h) / d)
    return s

# --- 1. Spine Rip
def k_spine():
    L = 170
    rope = Rope()
    st = {}
    lungeL = hand_M((-0.38, 0.25, 1.15), (40, 0, -20)); lungeR = hand_M((0.38, 0.25, 1.15), (40, 0, 20))
    # glued poses, relative to the head at rest
    HR = Matrix.Translation((0, D, 0)) @ V.data.bones['head'].matrix_local
    gripR = HR.inverted() @ hand_M((0.03, D - 0.17, 1.8), (-12, 0, 6))       # over the top of the skull
    gripL = hand_M((-0.13, D - 0.22, 1.38), (55, -20, -10))                  # on the collarbone, pushing down
    headpull = Ch([(10, (0, 0, 0)), (16, (0, -0.02, 0.03)), (40, (0, -0.06, 0.11), 'in'), (45, (0, -0.07, 0.13))])
    headrot = Ch([(0, (0, 0, 0)), (10, (8, 0, 0)), (20, (-12, 0, -6)), (32, (-20, 6, 8)), (44, (-28, 0, 0))])
    lift = Ch([(10, 0.0), (24, 0.05), (44, 0.09, 'in'), (47, 0.11)])
    # after the rip: where the head goes, relative to the head where it tore off
    hpost = Ch([(46, (0, 0, 0)), (50, (0.02, -0.06, 0.3), 'snap'), (64, (0.07, -0.1, 0.2), 'io'), (80, (0.1, -0.12, 0.17)),
                (90, (-0.05, -0.12, 0.2)), (100, (0.12, -0.13, 0.18)), (112, (0.06, -0.14, 0.17)), (170, (0.07, -0.16, 0.16))])
    hpost_r = Ch([(46, (-28, 0, 0)), (52, (-40, 0, 10), 'snap'), (66, (8, 0, 0)), (90, (6, -10, 20)), (100, (6, 10, -22)), (115, (10, 0, 6)), (170, (8, 0, -3))])
    ev = [dict(f=1, type='sound', s='scream'), dict(f=8, type='sound', s='grab'), dict(f=30, type='sound', s='strain'),
          dict(f=46, type='sound', s='rip'), dict(f=46, type='blood', at='fx_neck', n=60, v=(0, 3.2, 0), spread=1.4), dict(f=46, type='hurt', k=0.7),
          dict(f=49, type='spurt', at='fx_neck', dur=1.6, rate=40, v=(0, 2.4, 0)), dict(f=50, type='blood', at='fx_spine', n=20, v=(0, -1, 0), spread=1),
          dict(f=72, type='thud'), dict(f=60, type='drip', at='fx_spine', dur=3.5, rate=10), dict(f=50, type='drip', at='fx_head', dur=3.8, rate=8),
          dict(f=112, type='sound', s='roar'), dict(f=72, type='pool', at='fx_neck', r=0.6, grow=2.5)]
    def pose(f):
        reset_pose()
        VR.location = (0, D, 0); VR.rotation_euler = (0, 0, 0); MR.location = (0, 0, 0)
        startle(f, 0, 7)
        ripped = f >= 46
        if not ripped:
            g = ease('io', (f - 10) / 6)
            kicking(f, ease('io', (f - 12) / 8) * (1 - ease('io', (f - 44) / 3)))
            set_rot(V, 'head', headrot.at(f)); set_loc(V, 'head', headpull.at(f))
            VR.location = (noise(f, 3, 1.2) * 0.02 * g, D - 0.03 * g, lift.at(f))
            set_rot(V, 'chest', (-10 + noise(f, 4, 2) * 6 * g, noise(f, 5, 2) * 5 * g, noise(f, 6, 1.6) * 8 * g)); set_rot(V, 'spine', (-6 - 8 * g, 0, noise(f, 7, 1.3) * 5 * g))
        else:
            crumple(f, 47, 60)
            kicking(f, 0.35 * (1 - ease('io', (f - 47) / 30)), seed=9)
            limp_arms(f, 1)
            if f >= 56:
                fall_back(f, 56, 72, y0=D - 0.03, dy=0.15, side=0.25)
            else: VR.location = (0, D - 0.03, lift.at(f) * (1 - ease('in', (f - 46) / 6)))
            set_loc(V, 'hips', (0, 0, -0.38 * ease('io', (f - 47) / 13)))
        # the survivor's hands claw at the arm holding their head
        claw = ease('io', (f - 9) / 6) * (1 - ease('io', (f - 46) / 2))
        for s, X in (('L', 1), ('R', -1)):
            victim_ik(s, Vector((0, 0, 0)), 0)
        vl.update()
        # the survivor's head this frame
        Hw = V.matrix_world @ VB['head'].matrix
        if ripped:
            if 'H0' not in st: st['H0'] = st.get('Hlast', Hw).copy()
            H0 = st['H0']; p = H0.to_translation() + Vector(hpost.at(f))
            q = Euler([R(x) for x in hpost_r.at(f)]).to_quaternion() @ Quaternion((1, 0, 0), R(0))
            Hw = Matrix.LocRotScale(p, q @ Euler((R(28), 0, 0)).to_quaternion() @ H0.to_quaternion(), Vector((1, 1, 1)))
        st['Hlast'] = Hw.copy()
        # the right hand rides on the head once it has it
        rg = ease('io', (f - 2) / 6)
        ik('R', mat_lerp(lungeR, Hw @ gripR, rg) if f < 8 else Hw @ gripR)
        if not ripped: ik('L', mat_lerp(lungeL, gripL @ Matrix.Translation((0, 0.03 * noise(f, 8, 2), 0)), ease('io', (f - 3) / 6)))
        else: ik('L', mat_lerp(gripL, hand_M((-0.6, -0.05, 0.75), (30, 0, -25)), ease('io', (f - 46) / 10)))
        curl('R', [40, 35, 38, 35] if f > 7 else [10, 5, 5, 5])
        curl('L', [30, 55, 60, 55] if 8 < f < 47 else [10, 15, 15, 15], 4)
        vl.update()
        for s, X in (('L', 1), ('R', -1)):
            tgt = fwd_point(MA, 'm_fore.R', 0.65 if s == 'L' else 0.85) + Vector((X * 0.03, 0, -0.02))
            victim_ik(s, tgt, claw)
        vl.update()
        cam(f, -14 + 6 * ease('io', (f - 20) / 24) + 2 * ease('io', (f - 46) / 14) - 5 * ease('io', (f - 130) / 25), yaw=4 * ease('io', (f - 60) / 20),
            shake=shake_env(f, [(8, 0.6, 5), (20, 0.25, 30), (46, 1.6, 8), (112, 0.9, 20)]) + (0.25 if 112 < f < 140 else 0))
        vl.update()
        over = {}
        if not ripped:
            Hb = V.matrix_world.inverted() @ Hw
            over['neck'] = neck_to(Hw.to_translation())
            out_len = 0.0
        else:
            over['head'] = V.matrix_world.inverted() @ Hw
            out_len = min(Rope.N * Rope.SEG, max(0, ((Hw.to_translation()) - Rope().body_line()[0]).length - 0.02))
        skull = Hw @ Vector((0, 0.035, 0.0))  if False else (Hw @ (V.data.bones['head'].matrix_local.inverted() @ Vector((0, 0.035, 1.56))))
        pts = rope.step(skull, out_len)
        if not ripped: pts = [p for p in pts]
        over.update(vert_mats(pts))
        sc = {}
        if ripped:
            for n in ('VHeadStump', 'VNeckStump'): sc[n] = 1
            sc['VMouthBlood'] = (1, 1, min(1, (f - 48) / 20))
        return over, sc
    return L, pose, ev

def head_rest_M(): return Matrix.Translation((0, D, 0)) @ V.data.bones['head'].matrix_local
def foot(side, M): OB[f'ik_foot.{side}'].matrix_world = M
def foot_rest(side):
    X = 1 if side == 'R' else -1
    return MR.matrix_world @ hand_M((X * 0.27, 0.25, 0.06), (0, 0, 0))
def poles(hand=None):
    for s, X in (('R', 1), ('L', -1)): OB[f'pole_leg.{s}'].location = MR.matrix_world @ Vector((X * 0.35, 1.5, 0.9))
    for s, X in (('R', 1), ('L', -1)): OB[f'pole.{s}'].location = MR.matrix_world @ Vector((hand or {}).get(s, (X * 1.4, 0.2, 0.9)))
def grab_wrists(f, claw, tl='m_fore.R', tr='m_fore.L', at=0.85):
    """the survivor's hands on the monster's forearms"""
    for s, X, b in (('L', 1, tl), ('R', -1, tr)):
        victim_ik(s, fwd_point(MA, b, at) + Vector((0, 0, -0.03)) + nz3(f, 40 + X, 3) * 0.015, claw)
def held_head(f, keys, clamp_yaw=None):
    """set the head's rotation; return the head world matrix the hands should follow (yaw clamped)"""
    r = keys.at(f)
    if clamp_yaw is not None:
        set_rot(V, 'head', (r[0], r[1], max(-clamp_yaw, min(clamp_yaw, r[2])))); vl.update()
        Hc = V.matrix_world @ VB['head'].matrix
        set_rot(V, 'head', r); return Hc
    set_rot(V, 'head', r); vl.update(); return V.matrix_world @ VB['head'].matrix

# --- 2. Neck Snap
def k_twist():
    L = 140
    HR = head_rest_M()
    gL = HR.inverted() @ hand_M((-0.128, D - 0.1, 1.7), (0, -90, -14)); gR = HR.inverted() @ hand_M((0.128, D - 0.1, 1.7), (0, 90, 14))
    lungeL = hand_M((-0.4, 0.2, 1.2), (30, 0, -20)); lungeR = hand_M((0.4, 0.2, 1.2), (30, 0, 20))
    head = Ch([(0, (0, 0, 0)), (7, (-14, 0, 0), 'out'), (12, (-6, 0, 4)), (24, (-4, 2, 22)), (37, (-2, 5, 52), 'in'),
               (40, (12, 26, 168), 'snap'), (50, (16, 28, 172)), (53, (20, 32, 188), 'snap'), (64, (22, 30, 186)), (96, (34, 30, 190)), (140, (34, 30, 190))])
    ev = [dict(f=1, type='sound', s='scream'), dict(f=7, type='sound', s='grab'), dict(f=18, type='sound', s='strain'),
          dict(f=40, type='sound', s='crack'), dict(f=40, type='hurt', k=0.6), dict(f=53, type='sound', s='crunch'),
          dict(f=44, type='drip', at='fx_mouth', dur=2.4, rate=12), dict(f=40, type='blood', at='fx_mouth', n=12, v=(0, -0.6, 0.4), spread=0.5),
          dict(f=91, type='thud'), dict(f=100, type='sound', s='growl')]
    def pose(f):
        reset_pose(); MR.location = (0, 0, 0)
        VR.location = (0, D, 0); VR.rotation_euler = (0, 0, 0)
        startle(f, 0, 7)
        held = f < 64
        g = ease('io', (f - 8) / 6)
        # body: fights, then goes limp the instant it breaks
        fight = g * (1 - ease('io', (f - 40) / 2))
        set_rot(V, 'chest', (-8 + noise(f, 4, 2) * 5 * fight, noise(f, 5, 2) * 4 * fight, -10 * ease('io', (f - 12) / 25) * fight + noise(f, 6, 1.6) * 6 * fight))
        kicking(f, 0.5 * fight)
        if f >= 40: crumple(f, 41, 58, 0.45)
        if f >= 64:
            crumple(f, 58, 78, 1.0 - 0.95 * ease('io', (f - 76) / 14))
            fall_back(f, 74, 91, dy=0.1, side=-35)
            for s_, sd in (('L', 1), ('R', 2)): set_rot(V, f'thigh.{s_}', (-10 * sd, (sd - 1.5) * 20, 0))
        if f >= 40: limp_arms(f, 1, out=10 + 25 * ease('io', (f - 74) / 16))
        Hc = held_head(f, head, clamp_yaw=95)
        hk = ease('io', (f - 2) / 5)
        if held:
            ik('L', mat_lerp(lungeL, Hc @ gL, hk)); ik('R', mat_lerp(lungeR, Hc @ gR, hk))
        else:
            e = ease('io', (f - 64) / 12)
            ik('L', mat_lerp(Hc @ gL @ Matrix.Translation((0.06, -0.05, 0)), hand_M((-0.6, -0.05, 0.75), (20, 0, -25)), e))
            ik('R', mat_lerp(Hc @ gR @ Matrix.Translation((-0.06, -0.05, 0)), hand_M((0.6, -0.05, 0.75), (20, 0, 25)), e))
        tight = 45 + (12 if 36 < f < 64 else 0)
        c_ = [tight] * 4 if held and f > 6 else [12] * 4
        curl('L', c_, 6); curl('R', c_, 6)
        poles(); vl.update()
        grab_wrists(f, g * (1 - ease('io', (f - 40) / 3)))
        vl.update()
        cam(f, -14 + 2 * ease('io', (f - 12) / 20) - 30 * ease('io', (f - 66) / 26), yaw=-6 * ease('io', (f - 70) / 20),
            shake=shake_env(f, [(7, 0.6, 5), (20, 0.12, 20), (40, 1.8, 6), (53, 0.8, 5), (91, 0.5, 5), (100, 0.6, 18)]) + (0.15 if 14 < f < 38 else 0))
        Hw = V.matrix_world @ VB['head'].matrix
        over = {'neck': neck_to(Hw.to_translation())}; over.update(spine_inside(Hw))
        sc = {'VMouthBlood': (1, 1, ease('out', (f - 42) / 40))} if f > 41 else {}
        if 2 < f < 64: sc['VMouth'] = (1, 1, 1 + 2.5 * abs(noise(f, 12, 2)) * (1 if f < 40 else 0.3))
        return over, sc
    return L, pose, ev

# --- 3. Eye Gouge
def k_eyes():
    L = 155
    HR = head_rest_M()
    lungeL = hand_M((-0.4, 0.2, 1.2), (30, 0, -20)); lungeR = hand_M((0.42, 0.15, 1.25), (20, 0, 15))
    gL = HR.inverted() @ hand_M((-0.05, D - 0.1, 1.86), (-25, 0, -8))            # a fist in their hair, pulling the head back
    YAW = 14
    def gR(a):   # two claws at the eyes; a = how far in (m)
        d = Vector((-0.3, 0.55, 0.45)).normalized()      # up and in from below-right, under your line of sight
        tip = Vector((0, D - 0.098, 1.697)) + d * a
        return HR.inverted() @ Matrix.LocRotScale(tip - d * 0.335, d.to_track_quat('Y', 'Z'), Vector((1, 1, 1)))
    depth = Ch([(0, -0.25), (10, -0.12, 'out'), (18, -0.07), (25, -0.02, 'in'), (29, 0.034, 'snap'), (76, 0.038), (81, -0.1, 'snap'), (90, -0.14)])
    head = Ch([(0, (0, 0, 0)), (7, (-14, 0, 0), 'out'), (11, (-20, 0, 0)), (20, (-24, 0, -10)), (26, (-22, 0, 8)), (29, (-30, 0, 0), 'snap'),
               (76, (-26, 0, 0)), (82, (6, 0, 0), 'snap'), (100, (20, 0, 0)), (118, (-10, 0, 10)), (155, (-6, 0, 14))])
    ev = [dict(f=1, type='sound', s='scream'), dict(f=7, type='sound', s='grab'),
          dict(f=29, type='sound', s='squelch'), dict(f=29, type='blood', at='fx_eye.L', n=28, v=(0.3, -0.8, 0.5), spread=0.9), dict(f=29, type='blood', at='fx_eye.R', n=28, v=(-0.3, -0.8, 0.5), spread=0.9),
          dict(f=29, type='hurt', k=0.7), dict(f=31, type='sound', s='scream2'), dict(f=31, type='spurt', at='fx_eye.L', dur=1.5, rate=22, v=(0, -1.2, 0.3)), dict(f=31, type='spurt', at='fx_eye.R', dur=1.5, rate=22, v=(0, -1.2, 0.3)),
          dict(f=48, type='sound', s='squelch'), dict(f=64, type='sound', s='squelch'),
          dict(f=82, type='sound', s='rip'), dict(f=82, type='blood', at='fx_eye.L', n=30, v=(0, -1.6, 0.4), spread=1.0), dict(f=82, type='blood', at='fx_eye.R', n=30, v=(0, -1.6, 0.4), spread=1.0),
          dict(f=84, type='drip', at='fx_eye.L', dur=3.5, rate=9), dict(f=84, type='drip', at='fx_eye.R', dur=3.5, rate=9),
          dict(f=118, type='thud'), dict(f=120, type='pool', at='fx_head', r=0.45, grow=2.5), dict(f=126, type='sound', s='growl')]
    def pose(f):
        reset_pose(); MR.location = (0, 0, 0)
        startle(f, 0, 7)
        g = ease('io', (f - 8) / 6)
        conv = ease('io', (f - 29) / 3) * (1 - ease('io', (f - 80) / 6))     # convulsing while the claws are in
        fight = g * (1 - ease('io', (f - 29) / 3)) + conv * 0.5
        sway = Vector((noise(f, 31, 1.2) * 0.03 * (1 - ease('io', (f - 100) / 8)), 0.22 * ease('out', (f - 84) / 16), 0))
        if f < 102: VR.location = Vector((0, D, 0)) + sway; VR.rotation_euler = (0, 0, R(noise(f, 33, 1) * 6 * ease('io', (f - 84) / 10)))
        else: fall_back(f, 101, 118, y0=D + 0.22, dy=0.1, side=10)
        set_rot(V, 'chest', (-12 + noise(f, 4, 3) * 8 * fight, noise(f, 5, 3) * 6 * fight, noise(f, 6, 2.4) * 10 * fight))
        set_rot(V, 'spine', (-8 + noise(f, 7, 3) * 6 * conv, 0, 0))
        kicking(f, 0.4 * g * (1 - ease('io', (f - 84) / 4)) + 0.6 * conv, seed=3)
        if 30 < f < 84: crumple(f, 34, 60, 0.15)
        if f >= 84: crumple(f, 84, 100, 0.15 - 0.15 * ease('io', (f - 84) / 14))
        if f > 106: limp_arms(f, 1, out=30)
        Hw = held_head(f, head)
        hk = ease('io', (f - 2) / 5)
        if f < 84: ik('L', mat_lerp(lungeL, Hw @ gL, hk))
        else: ik('L', mat_lerp(Hw @ gL, hand_M((-0.6, -0.05, 0.75), (20, 0, -25)), ease('io', (f - 84) / 10)))
        wig = nz3(f, 50, 3.5) * 0.006 * conv
        M = Hw @ gR(depth.at(f)) @ Matrix.Translation(wig) @ Euler((R(noise(f, 52, 3) * 5 * conv), 0, R(noise(f, 53, 3) * 5 * conv))).to_matrix().to_4x4()
        rk = ease('io', (f - 4) / 8)
        ik('R', mat_lerp(lungeR, M, rk) if f < 81 else mat_lerp(M, hand_M((0.6, -0.05, 0.75), (20, 0, 25)), ease('io', (f - 81) / 9)))
        curl('L', [40, 70, 75, 70] if 7 < f < 84 else [12] * 4, 4)
        curl('R', [80, 0, 4, 95] if f > 8 else [10] * 4, 11)
        poles({'L': (-1.4, 0.1, 1.6), 'R': (1.2, 0.0, 0.4)}); vl.update()
        if f < 84:
            for s_, X, b, at in (('L', 1, 'm_fore.R', 0.45), ('R', -1, 'm_fore.L', 0.55)):
                victim_ik(s_, fwd_point(MA, b, at) + Vector((0, 0, -0.03)) + nz3(f, 40 + X, 3) * 0.015, fight * 0.9 + conv * 0.1)
        else:   # their hands go to their face
            fe = ease('io', (f - 86) / 8) * (1 - ease('io', (f - 108) / 6))
            for s, X in (('L', 1), ('R', -1)):
                victim_ik(s, OB[f'fx_eye.{s}'].matrix_world.to_translation() + Vector((X * 0.03, -0.09, -0.06)), fe)
        vl.update()
        cam(f, -15 + 1 * ease('io', (f - 10) / 15) - 28 * ease('io', (f - 104) / 22),
            shake=shake_env(f, [(7, 0.6, 5), (29, 1.4, 8), (48, 0.5, 4), (64, 0.5, 4), (82, 1.2, 6), (118, 0.5, 5), (126, 0.6, 18)]) + 0.25 * conv)
        Hw = V.matrix_world @ VB['head'].matrix
        over = {'neck': neck_to(Hw.to_translation())}; over.update(spine_inside(Hw))
        popped = f >= 29
        sc = {}
        for s in 'LR':
            if popped: sc[f'VEye.{s}'] = 1e-4; sc[f'VPupil.{s}'] = 1e-4; sc[f'VSocket.{s}'] = 1; sc[f'VTear.{s}'] = (1, 1, ease('out', (f - 30) / 50))
            elif f > 12:   # eyes wide
                sc[f'VEye.{s}'] = (1.15, 1, 1.25)
        if 2 < f < 110: sc['VMouth'] = (1.2, 1, 1 + 3 * abs(noise(f, 12, 2.5)) * (0.5 + conv))
        return over, sc
    return L, pose, ev

# --- 4. Punch & Stomp
def k_stomp():
    L = 165
    st = {}
    lungeL = hand_M((-0.42, 0.2, 1.25), (30, 0, -20))
    rest_R = hand_M((0.42, 0.25, 1.3), (20, 0, 20))
    wind = hand_M((0.55, -0.08, 1.58), (10, -20, 35))
    hit = hand_M((0.03, D - 0.27, 1.69), (4, -70, -6))                       # knuckles in the face
    thru = hand_M((0.0, D - 0.17, 1.72), (4, -75, -8))
    away_R = hand_M((0.7, -0.15, 0.45), (20, 0, 30)); away_L = hand_M((-0.7, -0.15, 0.45), (20, 0, -30))
    mr_y = Ch([(0, 0.0), (34, 0.0), (47, 0.85, 'io'), (60, 1.7, 'io'), (96, 1.7), (108, 2.3, 'io')])
    head = Ch([(0, (0, 0, 0)), (7, (-14, 0, 0), 'out'), (11, (-10, 0, 0)), (14, (-50, 6, -14), 'snap'), (30, (-10, 0, -10)), (34, (-2, 0, -14)),
               (48, (14, 0, -8)), (66, (22, 0, 0)), (79, (-6, 0, 8), 'snap'), (100, (-10, 0, 12)), (115, (-10, 0, 20), 'snap'), (165, (-10, 0, 20))])
    ev = [dict(f=1, type='sound', s='growl'), dict(f=4, type='sound', s='scream'), dict(f=12, type='sound', s='punch'), dict(f=12, type='hurt', k=0.35),
          dict(f=12, type='blood', at='fx_mouth', n=30, v=(0, 1.4, 0.8), spread=0.9), dict(f=30, type='thud'),
          dict(f=40, type='step'), dict(f=53, type='step'), dict(f=103, type='step'), dict(f=50, type='sound', s='whimper'),
          dict(f=79, type='sound', s='crunch'), dict(f=79, type='hurt', k=0.5), dict(f=79, type='blood', at='fx_mouth', n=34, v=(0, 0, 1.8), spread=0.8),
          dict(f=115, type='sound', s='splat'), dict(f=115, type='hurt', k=0.8), dict(f=115, type='blood', at='fx_head', n=80, v=(0, 0, 1.2), spread=2.2),
          dict(f=116, type='pool', at='fx_head', r=0.75, grow=2), dict(f=140, type='sound', s='roar')]
    def pose(f):
        reset_pose()
        steps = [(34, 47), (47, 60), (96, 108)]
        bob = sum(-0.045 * math.sin(math.pi * (f - a) / (b - a)) for a, b in steps if a <= f <= b)
        MR.location = (0.24 * ease('io', (f - 34) / 26), mr_y.at(f), bob)
        if f < 12: VR.location = (0, D, 0); VR.rotation_euler = (0, 0, 0); startle(f, 0, 7)
        else:
            fall_back(f, 12, 30, dy=0.25, side=-8)
            fl = ease('out', (f - 12) / 5) * (1 - ease('io', (f - 24) / 8))      # arms fly up as they go over
            for s, X in (('L', 1), ('R', -1)):
                set_rot(V, f'upperarm.{s}', (-100 * fl - 10, -X * (25 + 45 * fl), 0)); set_rot(V, f'forearm.{s}', (-30 * fl, 0, 0))
            for s in 'LR': set_rot(V, f'thigh.{s}', (-35 * fl, 0, 0)); set_rot(V, f'shin.{s}', (25 * fl, 0, 0))
            if f >= 30:
                limp_arms(f, 1, out=35)
                # it comes closer: they try to sit up and push it away
                beg = ease('io', (f - 44) / 14) * (1 - ease('in', (f - 77) / 2))
                set_rot(V, 'spine', (28 * beg, 0, 0)); set_rot(V, 'chest', (14 * beg, 0, 0))
                set_rot(V, 'upperarm.R', (-120 * beg - 8, 20, 0)); set_rot(V, 'forearm.R', (-20 * beg, 0, 0)); set_rot(V, 'hand.R', (-30 * beg + noise(f, 70, 3) * 10 * beg, 0, 0))
                for s, sd in (('L', 71), ('R', 72)):
                    set_rot(V, f'thigh.{s}', (-25 * beg + noise(f, sd, 1) * 6 * beg, 0, 0)); set_rot(V, f'shin.{s}', (45 * beg, 0, 0))
                jolt = sum(math.exp(-(f - h) / 3) for h in (79, 115) if f >= h)
                twitch = sum(math.exp(-(f - h) / 2.5) * math.sin((f - h) * 2.2) for h in (85, 92, 121, 132, 150) if f >= h)
                for s, X in (('L', 1), ('R', -1)):
                    set_rot(V, f'upperarm.{s}', (-8 - 55 * jolt - 15 * twitch, -X * 35, 0)); set_rot(V, f'forearm.{s}', (-40 * jolt, 0, 0))
                set_rot(V, 'thigh.L', (-20 * jolt - 12 * twitch, 0, 0)); set_rot(V, 'shin.L', (30 * jolt + 15 * twitch, 0, 0))
        held_head(f, head)
        # the right fist
        if f < 9: ik('R', mat_lerp(mat_lerp(rest_R, wind, ease('out', f / 9)), wind, 0))
        elif f < 12: ik('R', mat_lerp(wind, hit, ease('in', (f - 9) / 3)))
        elif f < 16: ik('R', mat_lerp(hit, thru, ease('out', (f - 12) / 4)))
        else: ik('R', mat_lerp(thru, away_R, ease('io', (f - 16) / 14)) if f < 40 else MR.matrix_world @ away_R)
        ik('L', mat_lerp(lungeL, hand_M((-0.46, 0.5, 1.4), (60, 0, -10)), ease('io', f / 8)) if f < 16 else
               (mat_lerp(hand_M((-0.46, 0.5, 1.4), (60, 0, -10)), away_L, ease('io', (f - 16) / 14)) if f < 40 else MR.matrix_world @ away_L))
        curl('R', [60, 100, 105, 100]); curl('L', [20, 30, 30, 30] if f < 20 else [50] * 4, 3)
        vl.update()
        # where they lie, once they are down
        if f >= 60 and 'chest' not in st:
            st['chest'] = Vector((0.0, 2.45, 0.19)); st['head'] = Vector((0.0, 2.76, 0.12))   # where they lie, once flat
        # the feet: two strides in, then the right one does the work
        def stride(side, a, b, y0, y1):
            X = 1 if side == 'R' else -1
            t = ease('io', (f - a) / (b - a))
            return hand_M((X * 0.3 + 0.24 * ease('io', (f - 34) / 26), y0 + (y1 - y0) * t, 0.06 + 0.28 * math.sin(math.pi * t) * (a <= f <= b)), (-25 * math.sin(math.pi * t) * (a <= f <= b), 0, 0))
        if f < 47: lf = stride('L', 34, 47, 0.25, 1.95)
        elif f < 96: lf = stride('L', 34, 47, 1.95, 1.95)
        else: lf = stride('L', 96, 108, 1.95, 2.55)
        foot('L', lf)
        if f < 60: foot('R', stride('R', 47, 60, 0.25, 1.95))
        else:
            up1 = hand_M((0.3, 2.2, 0.85), (55, 0, 0)); up2 = hand_M((0.3, 2.65, 0.9), (55, 0, 0))
            c1 = Matrix.LocRotScale(st['chest'], Euler((R(10), 0, R(10))).to_quaternion(), Vector((1, 1, 1)))
            c2 = Matrix.LocRotScale(st['head'], Euler((R(5), 0, R(-6))).to_quaternion(), Vector((1, 1, 1)))
            home = hand_M((0.54, 2.55, 0.06), (0, 0, 0))
            path = [(60, hand_M((0.54, 1.95, 0.06), (0, 0, 0)), 'io'), (72, up1, 'out'), (76, up1, 'io'), (79, c1, 'in'),
                    (90, c1 @ Euler((0, 0, R(18))).to_matrix().to_4x4(), 'io'), (102, up2, 'out'), (111, up2, 'io'), (115, c2, 'in'),
                    (126, c2 @ Euler((0, 0, R(-20))).to_matrix().to_4x4(), 'io'), (140, home, 'io')]
            M = path[-1][1]
            for (a, A, _), (b, B, e) in zip(path, path[1:]):
                if a <= f <= b: M = mat_lerp(A, B, ease(e, (f - a) / (b - a))); break
            foot('R', M)
        poles()
        for s, X in (('R', 1), ('L', -1)): OB[f'pole_leg.{s}'].location = MR.matrix_world @ Vector((X * 1.1, 1.1, 1.3))
        vl.update()
        hits = [(12, 1.5, 5), (30, 0.5, 4), (40, 0.25, 4), (53, 0.25, 4), (79, 1.8, 6), (103, 0.25, 4), (115, 2.2, 7), (140, 0.9, 20)]
        cam(f, -12 - 4 * ease('io', (f - 12) / 10) - 48 * ease('io', (f - 34) / 26) - 8 * ease('io', (f - 96) / 14) + 10 * ease('io', (f - 140) / 20),
            yaw=6 * ease('out', f / 9) * (1 - ease('io', (f - 9) / 6)), shake=shake_env(f, hits) + (0.3 if 140 < f < 160 else 0))
        Hw = V.matrix_world @ VB['head'].matrix
        over = {'neck': neck_to(Hw.to_translation())}; over.update(spine_inside(Hw))
        if f >= 115:
            k = ease('snap', (f - 115) / 2)
            set_scale(V, 'head', (1 + 0.6 * k, 1 + 0.2 * k, 1 - 0.75 * k)); vl.update()
        sc = {'VMouthBlood': (1, 1, ease('out', (f - 13) / 25))} if f > 12 else {}
        if f >= 115:
            for s in 'LR': sc[f'VSocket.{s}'] = 1; sc[f'VEye.{s}'] = (1.3, 1, 0.4)
        if 2 < f < 79: sc['VMouth'] = (1.1, 1, 1 + 2 * abs(noise(f, 12, 2)))
        return over, sc
    return L, pose, ev

KILLS = {'spine': k_spine, 'twist': k_twist, 'eyes': k_eyes, 'stomp': k_stomp}

# ---------------------------------------------------------------- recording and baking
def record(name):
    L, pose, ev = KILLS[name]()
    frames = []
    for f in range(L + 1):
        scn.frame_set(0)
        over, sc = pose(f)
        vl.update()
        vis = {b: V.pose.bones[b].matrix.copy() for b in VBONES}; vis.update(over)
        mvis = {b: MA.pose.bones[b].matrix.copy() for b in MBONES}
        objs = {n: (OB[n].location.copy(), OB[n].rotation_euler.to_quaternion(), OB[n].scale.copy()) for n in ('VictimRoot', 'MonsterRoot', 'KillCam')}
        for n in SCALED:
            v = sc.get(n, 1e-4 if n in GORE else 1); v = Vector(v if isinstance(v, tuple) else (v,) * 3)
            objs[n] = (OB[n].location.copy(), OB[n].rotation_euler.to_quaternion(), Vector([max(1e-4, x) for x in v]))
        frames.append((vis, mvis, objs))
    return L, frames, ev
def to_basis(arm, vis):
    out = {}
    for b in arm.data.bones:
        Br = b.matrix_local; M = vis[b.name]
        if b.parent: P = vis[b.parent.name]; Pr = b.parent.matrix_local; out[b.name] = (P @ Pr.inverted() @ Br).inverted() @ M
        else: out[b.name] = Br.inverted() @ M
    return out
def bake(all_frames):
    for o in (V, MA):
        for pb in o.pose.bones:
            for c in list(pb.constraints): pb.constraints.remove(c)
    for o in [V, MA] + [OB[n] for n in ANIM_OBJS]:
        o.animation_data_clear(); o.rotation_mode = 'QUATERNION'
    f0 = 0
    for fr in all_frames:
        for i, (vis, mvis, objs) in enumerate(fr):
            F = f0 + i
            for arm, v in ((V, vis), (MA, mvis)):
                for b, M in to_basis(arm, v).items():
                    pb = arm.pose.bones[b]; l, r, s = M.decompose()
                    pb.location = l; pb.rotation_quaternion = r; pb.scale = s
                    for p in ('location', 'rotation_quaternion', 'scale'): pb.keyframe_insert(p, frame=F)
            for n, (l, r, s) in objs.items():
                o = OB[n]; o.location = l; o.rotation_quaternion = r; o.scale = s
                for p in ('location', 'rotation_quaternion', 'scale'): o.keyframe_insert(p, frame=F)
        f0 += len(fr) + 10
    return f0

if __name__ == '__main__':
    names = [a for a in sys.argv[1:] if a in KILLS] or list(KILLS)
    info = {}; recs = []; f0 = 0
    for n in names:
        L, frames, ev = record(n); recs.append(frames)
        info[n] = dict(start=f0, end=f0 + L, events=ev); f0 += L + 1 + 10
    end = bake(recs)
    for o in list(OB):
        if o.name.startswith(('ik_', 'pole', 'v_ik', 'v_pole')): bpy.data.objects.remove(o)
    scn.frame_start, scn.frame_end = 0, end
    json.dump(info, open(DIR + 'kills.json', 'w'))
    bpy.ops.wm.save_as_mainfile(filepath=DIR + 'kills.blend')
    print('baked', info.keys(), end)
