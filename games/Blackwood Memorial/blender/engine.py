# Shared by the kills: easing, the survivor's ragdoll, limb solving, grips, recording.
import bpy, math, random, json, sys, pickle
from mathutils import Vector, Matrix, Quaternion, Euler
DIR = '/tmp/claude-0/s/232548558242/scratchpad/blend/'
bpy.ops.wm.open_mainfile(filepath=DIR + 'kills_base.blend')
OB = bpy.data.objects; V, MA, GA = OB['Victim'], OB['Monster'], OB['Guts']
for o_ in (V, MA):      # connected bones ignore their location keys, and the ragdoll needs them
    bpy.context.view_layer.objects.active = o_; bpy.ops.object.mode_set(mode='EDIT')
    for b_ in o_.data.edit_bones: b_.use_connect = False
    bpy.ops.object.mode_set(mode='OBJECT')
VR_, MR_ = {b.name: b.matrix_local.copy() for b in V.data.bones}, {b.name: b.matrix_local.copy() for b in MA.data.bones}
Vb, Mb, Gb = V.data.bones, MA.data.bones, GA.data.bones; GR_ = {b.name: b.matrix_local.copy() for b in Gb}
R = math.radians; vec = lambda *a: Vector(a); I3 = Matrix.Identity(3)

def ease(k, t):
    t = max(0.0, min(1.0, t))
    return {'lin': t, 'in': t ** 3, 'out': 1 - (1 - t) ** 3, 'snap': 1 - (1 - t) ** 5}.get(k, t * t * (3 - 2 * t))
def E(f, a, b, k='io'): return ease(k, (f - a) / max(1e-6, b - a))
def bell(f, a, b): return math.sin(math.pi * max(0, min(1, (f - a) / (b - a))))
def lerp(a, b, t):
    if isinstance(a, (int, float)): return a + (b - a) * t
    if isinstance(a, Vector): return a.lerp(b, t)
    return tuple(lerp(x, y, t) for x, y in zip(a, b))
class Ch:
    """keys (frame, value[, ease]). Smooth through the keys (Hermite), so nothing stops dead at a key unless it has its own ease"""
    def __init__(s, *k): s.k = [(q[0], q[1] if isinstance(q[1], (int, float)) else Vector(q[1]), q[2] if len(q) > 2 else None) for q in k]
    def tan(s, i):
        k = s.k
        if i == 0 or i == len(k) - 1 or k[i][2] or k[i + 1][2]: return k[0][1] * 0
        return (k[i + 1][1] - k[i - 1][1]) / (k[i + 1][0] - k[i - 1][0])
    def __call__(s, f):
        k = s.k
        if f <= k[0][0]: return k[0][1]
        for i in range(len(k) - 1):
            a, b = k[i], k[i + 1]
            if f <= b[0]:
                h = b[0] - a[0]; t = (f - a[0]) / h
                if b[2]: return a[1] + (b[1] - a[1]) * ease(b[2], t)
                t2, t3 = t * t, t * t * t
                return a[1] * (2 * t3 - 3 * t2 + 1) + s.tan(i) * h * (t3 - 2 * t2 + t) + b[1] * (3 * t2 - 2 * t3) + s.tan(i + 1) * h * (t3 - t2)
        return k[-1][1]
def noise(f, seed, freq=1.0):
    r = random.Random(seed); return sum(math.sin(f * r.uniform(0.7, 1.3) * freq * 1.8 ** o * 0.21 + r.uniform(0, 6.28)) * 0.55 ** o for o in range(3)) / 1.85
def nz3(f, seed, freq=1.0): return vec(noise(f, seed, freq), noise(f, seed + 11, freq), noise(f, seed + 23, freq))
def rot(x=0, y=0, z=0): return Euler((R(x), R(y), R(z))).to_matrix()
def frame2(a, b):
    """orthonormal axes from a main direction and a second one"""
    x = a.normalized(); z = x.cross(b)
    if z.length < 1e-6: z = x.orthogonal()
    z.normalize(); y = z.cross(x); return Matrix((x, y, z)).transposed()
def align(ra, rb, ca, cb): return frame2(ca, cb) @ frame2(ra, rb).transposed()
def swing(Rp, rest, d):
    """the parent's rotation, swung so the rest direction points along d"""
    c = Rp @ rest; return c.rotation_difference(d).to_matrix() @ Rp
def T4(p, m): M = m.to_4x4(); M.translation = p; return M
def part(rest_p, p, m): return T4(p - m @ rest_p, m)      # rest space -> world, for a body part
def mlerp(a, b, t):
    la, ra, _ = a.decompose(); lb, rb, _ = b.decompose(); return T4(la.lerp(lb, t), ra.slerp(rb, t).to_matrix())
def slerp3(a, b, t): return a.to_quaternion().slerp(b.to_quaternion(), t).to_matrix()

# ------------------------------------------------------------------ the survivor: a ragdoll with muscles
REST = {'P': (0, 0, .95), 'PF': (0, -.12, .95), 'N': (0, 0, 1.46), 'NF': (0, -.12, 1.33), 'H0': (0, -.01, 1.57), 'H1': (0, -.01, 1.79), 'HF': (0, -.12, 1.66)}
for s, X in (('L', 1), ('R', -1)):
    REST |= {'H' + s: (X * .1, 0, .92), 'S' + s: (X * .19, 0, 1.41), 'E' + s: (X * .47, 0, 1.41), 'W' + s: (X * .72, 0, 1.41),
             'K' + s: (X * .1, -.01, .5), 'A' + s: (X * .1, .01, .09), 'T' + s: (X * .1, -.13, .03)}
REST = {k: Vector(v) for k, v in REST.items()}
TORSO = ['P', 'PF', 'HL', 'HR', 'N', 'NF', 'SL', 'SR']; HEAD = ['H0', 'H1', 'HF']
RAD = {'P': .125, 'PF': .03, 'HL': .09, 'HR': .09, 'N': .125, 'NF': .02, 'SL': .09, 'SR': .09, 'H0': .06, 'H1': .06, 'HF': .015, 'EL': .045, 'ER': .045, 'WL': .035, 'WR': .035,
       'KL': .06, 'KR': .06, 'AL': .07, 'AR': .07, 'TL': .03, 'TR': .03}
INVM = {k: 1.0 for k in REST} | {'P': .45, 'N': .45, 'HL': .6, 'HR': .6, 'SL': .7, 'SR': .7, 'H0': .7, 'H1': .7, 'WL': 1.6, 'WR': 1.6}
class Doll:
    def __init__(s, D, arms_down=True):
        s.D = D; off = vec(0, D, 0); s.p = {k: v + off for k, v in REST.items()}
        for sd, X in (('L', 1), ('R', -1)):
            s.p['E' + sd] = vec(X * .235, D + .02, 1.135); s.p['W' + sd] = vec(X * .25, D - .04, .893)
        s.q = {k: v.copy() for k, v in s.p.items()}; s.headless = False; s.neck_loose = 0.0; s.neck_max = 1.0; s.grip = {}
        def d(a, b): return (REST[a] - REST[b]).length
        s.c = []
        for g in (['P', 'PF', 'HL', 'HR'], ['N', 'NF', 'SL', 'SR'], HEAD):
            s.c += [(a, b, d(a, b), d(a, b), 1) for i, a in enumerate(g) for b in g[i + 1:]]
        s.c += [('P', 'N', d('P', 'N') * .86, d('P', 'N'), .8), ('NF', 'PF', d('NF', 'PF') * .55, d('NF', 'PF') * 1.16, .6)]
        s.c += [('NF', 'P', d('NF', 'P') * .9, d('NF', 'P') * 1.07, .8), ('PF', 'N', d('PF', 'N') * .9, d('PF', 'N') * 1.07, .8)]
        for a, b in (('SL', 'HL'), ('SR', 'HR'), ('SL', 'HR'), ('SR', 'HL')): s.c.append((a, b, d(a, b) * .78, d(a, b) * 1.07, .6))
        for x in 'LR':
            s.c += [('S' + x, 'E' + x, d('S' + x, 'E' + x), 0, 1), ('E' + x, 'W' + x, d('E' + x, 'W' + x), 0, 1), ('H' + x, 'K' + x, d('H' + x, 'K' + x), 0, 1), ('K' + x, 'A' + x, d('K' + x, 'A' + x), 0, 1),
                    ('A' + x, 'T' + x, d('A' + x, 'T' + x), 0, 1), ('K' + x, 'T' + x, d('K' + x, 'T' + x) * .88, d('K' + x, 'T' + x) * 1.12, .7),
                    ('S' + x, 'W' + x, .16, .522, 1), ('H' + x, 'A' + x, .32, .826, 1), ('N', 'E' + x, .17, 9, .6), ('N', 'K' + x, .56, 9, .8), ('N', 'A' + x, .7, 9, .8), ('H0', 'A' + x, .8, 9, .5)]
        s.c = [(a, b, lo, hi or lo, k) for a, b, lo, hi, k in s.c]
        s.neck = [('N', 'H1', .88, 1.02), ('SL', 'H1', .72, 1.22), ('SR', 'H1', .72, 1.22), ('NF', 'HF', .55, 1.25)]
    def solve(s, a, b, lo, hi, k):
        if s.headless and (a in HEAD or b in HEAD): return
        d = s.p[b] - s.p[a]; L = d.length or 1e-6; t = lo if L < lo else hi if L > hi else None
        if t is None: return
        wa, wb = INVM[a] * s.free.get(a, 1), INVM[b] * s.free.get(b, 1)
        if wa + wb == 0: return
        d *= (L - t) / L * k / (wa + wb); s.p[a] += d * wa; s.p[b] -= d * wb
    def split(s):
        """torn apart at the waist: two bodies from here on. U and B are the ends that got torn"""
        lo = {'P', 'PF', 'HL', 'HR'} | {a + x for a in 'KAT' for x in 'LR'}; P = s.parts(); s.is_split = True
        s.c = [c for c in s.c if (c[0] in lo) == (c[1] in lo)]
        for k, r, M, g in (('U', vec(0, 0, 1.12), P['chest'], ('N', 'NF', 'SL', 'SR')), ('B', vec(0, 0, 1.0), P['hips'], ('P', 'PF', 'HL', 'HR'))):
            RAD[k] = .1 if k == 'U' else .11; INVM[k] = .8; s.p[k] = M @ r; s.q[k] = s.p[k] - (s.p[g[0]] - s.q[g[0]])
            for b in g: L = (r - REST[b]).length; s.c.append((k, b, L, L, 1))
    is_split = False
    def step(s, goals, pins=None, sub=5, g=9.8, damp=.985):
        """goals: name -> (target, muscle strength 0-1); pins: name -> target, exact"""
        pins = pins or {}; dt = 1 / 30 / sub; start = {k: s.p[k].copy() for k in pins}; s.free = {k: 0 for k in pins}
        rd = lambda a, b: (REST[a] - REST[b]).length
        for u in range(sub):
            for k in s.p:
                v = (s.p[k] - s.q[k]) * damp; v *= min(1, .03 / max(v.length, 1e-9)); s.q[k] = s.p[k].copy(); s.p[k] = s.p[k] + v + vec(0, 0, -g * dt * dt)
            for k, (t, w) in goals.items():
                if w > 0: s.p[k] += (t - s.p[k]) * (1 - (1 - min(w, .999)) ** (1 / sub))
            for it in range(9):
                for k, t in pins.items(): s.p[k] = start[k].lerp(t, (u + 1) / sub)
                for c in s.c: s.solve(*c)
                s.solve('N', 'H0', rd('N', 'H0') * .95, rd('N', 'H0') * s.neck_max, 1)
                for a, b, lo, hi in s.neck: s.solve(a, b, rd(a, b) * (lo - .35 * s.neck_loose), rd(a, b) * (hi * s.neck_max + .3 * s.neck_loose), .5)
                fr = (s.p['PF'] - s.p['P']).normalized(); up = (s.p['N'] - s.p['P']).normalized() if not s.is_split else (s.p['N'] - s.p['U']).normalized(); base_ = s.p['U'] - up * .15 if s.is_split else s.p['P']
                for x, X in (('L', 1), ('R', -1)):
                    # knees bend forward only, elbows never fold through the back
                    m = (s.p['H' + x] + s.p['A' + x]) / 2; dd = (s.p['K' + x] - m).dot(fr)
                    if dd < .012: s.p['K' + x] += fr * (.012 - dd) * .7
                    for a in ('E' + x, 'W' + x):   # arms stay out of the chest
                        if a in pins: continue
                        rel = s.p[a] - base_; h = max(-.05, min(.5, rel.dot(up))); c = base_ + up * h; o = s.p[a] - c; r = .185 if a[0] == 'E' else .15
                        if o.length < r: s.p[a] = c + o.normalized() * r
                    if not s.headless:
                        c = (s.p['H0'] + s.p['H1']) / 2; o = s.p['W' + x] - c
                        if o.length < .15 and 'W' + x not in pins: s.p['W' + x] = c + o.normalized() * .15
                s.solve('KL', 'KR', .13, 9, .5); s.solve('AL', 'AR', .13, 9, .5)
                if not s.headless:
                    c = (s.p['H0'] + s.p['H1']) / 2
                    if c.z < .112:
                        for k in HEAD:
                            if k not in pins: s.p[k].z += (.112 - c.z)
                m = (s.p['P'].z + s.p['N'].z) / 2
                if m < .13 and not s.is_split:
                    for k in ('P', 'N'): s.p[k].z += .13 - m
                for k in s.p:
                    if s.p[k].z < RAD[k] and k not in pins and not (s.headless and k in HEAD): s.p[k].z = RAD[k]
            for k in s.p:   # friction where they touch the ground
                if s.p[k].z < RAD[k] + .004: s.q[k].x += (s.p[k].x - s.q[k].x) * .5; s.q[k].y += (s.p[k].y - s.q[k].y) * .5
    def kick(s, imp):
        for k, v in imp.items(): s.q[k] = s.q[k] - Vector(v) / 30 / 5
    # part transforms (rest space -> world)
    def parts(s):
        p = s.p; r = REST; o = {}
        Rh = align(r['HL'] - r['HR'], r['PF'] - r['P'], p['HL'] - p['HR'], p['PF'] - p['P'])
        Rc = align(r['SL'] - r['SR'], r['NF'] - r['N'], p['SL'] - p['SR'], p['NF'] - p['N'])
        o['hips'] = part(r['P'], p['P'], Rh); o['chest'] = part(r['N'], p['N'], Rc)
        a = o['hips'] @ vec(0, 0, 1.04); b = o['chest'] @ vec(0, 0, 1.24); Rs = swing(slerp3(Rh, Rc, .5), vec(0, 0, 1), b - a)
        o['spine'] = part(vec(0, 0, 1.04), a, Rs) if not s.is_split else o['chest'].copy()
        o['head'] = part(r['H0'], p['H0'], align(r['H1'] - r['H0'], r['HF'] - r['H0'], p['H1'] - p['H0'], p['HF'] - p['H0']))
        for x, X in (('L', 1), ('R', -1)):
            S_, E_, W_ = p['S' + x], p['E' + x], p['W' + x]
            Ru = swing(Rc, vec(X, 0, 0), E_ - S_); Rf = swing(Ru, vec(X, 0, 0), W_ - E_)
            o['shoulder.' + x] = o['chest']; o['upperarm.' + x] = part(r['S' + x], S_, Ru); o['forearm.' + x] = part(r['E' + x], E_, Rf); o['hand.' + x] = part(r['W' + x], W_, Rf)
            Rt = swing(Rh, r['K' + x] - r['H' + x], p['K' + x] - p['H' + x]); Rn = swing(Rt, r['A' + x] - r['K' + x], p['A' + x] - p['K' + x]); Ro = swing(Rn, r['T' + x] - r['A' + x], p['T' + x] - p['A' + x])
            o['thigh.' + x] = part(r['H' + x], p['H' + x], Rt); o['shin.' + x] = part(r['K' + x], p['K' + x], Rn); o['foot.' + x] = part(r['A' + x], p['A' + x], Ro)
        return o
def posed(names, M): return {k: M @ REST[k] for k in names}
def stand(D, off=(0, 0, 0), lean=0, roll=0, yaw=0, twist=0, hyaw=0, hpitch=0, hroll=0, w=.5, wh=.4, wf=.6):
    """muscle targets for someone on their feet. lean +: toward you. twist: shoulders against hips"""
    base = T4(vec(0, D, 0) + Vector(off), rot(0, 0, yaw)); g = {}
    for k, t in posed(['P', 'PF', 'HL', 'HR'], base).items(): g[k] = (t, w)
    tm = base @ T4(REST['P'], I3) @ rot(lean, roll, twist).to_4x4() @ T4(-REST['P'], I3)
    for k, t in posed(['N', 'NF', 'SL', 'SR'], tm).items(): g[k] = (t, w)
    hm = tm @ T4(REST['N'], I3) @ rot(hpitch, hroll, hyaw).to_4x4() @ T4(-REST['N'], I3)
    for k, t in posed(HEAD, hm).items(): g[k] = (t, wh)
    for x in 'LR':
        for k in ('A', 'T'): g[k + x] = (vec(0, D, 0) + REST[k + x], wf)
    return g

def lie(c, u, front, w, legs=.6, knee=(0, 0), wh=None):
    """loose guidance towards lying on the ground: u is where the head points, front where the chest faces"""
    u = Vector(u).normalized(); fr = Vector(front); fr = (fr - u * fr.dot(u)).normalized(); y = -fr; M = Matrix((y.cross(u), y, u)).transposed(); g = {}
    for k, v in REST.items():
        if k[0] in 'EW': continue
        q = v - REST['P']; t = Vector(c) + M @ q; ww = w
        if k in HEAD: ww = w if wh is None else wh
        if k[0] in 'KAT': ww = w * legs; i = 0 if k[1] == 'L' else 1; t = t + vec(0, 0, knee[i]) * (1 if k[0] == 'K' else 0) + u * (knee[i] * (.35 if k[0] == 'K' else .8))
        t.z = max(t.z, RAD[k]); g[k] = (t, ww)
    return g

# ------------------------------------------------------------------ limbs and hands
def ik2(S, T, l1, l2, pole):
    d = T - S; L = min(max(d.length, abs(l1 - l2) + 1e-4), (l1 + l2) * .9995); u = d.normalized()
    n = pole - S; n = n - u * n.dot(u); n = n.normalized() if n.length > 1e-6 else u.orthogonal().normalized()
    a = (l1 * l1 - l2 * l2 + L * L) / (2 * L); return S + u * a + n * math.sqrt(max(0, l1 * l1 - a * a))
def twist_about(Ra, Rb, axis):
    """how far Rb is turned about the axis, compared with Ra"""
    q = (Rb @ Ra.transposed()).to_quaternion(); v = vec(q.x, q.y, q.z).dot(axis.normalized()); a = 2 * math.atan2(v, q.w); return (a + math.pi) % (2 * math.pi) - math.pi
HC = vec(0, -.012, 1.683); HR3 = vec(.092, .122, .136)         # the head as an ellipsoid (hair included)
def head_dist(q):
    u = q - HC; k = vec(u.x / HR3.x, u.y / HR3.y, u.z / HR3.z).length; return u.length * (1 - 1 / max(k, 1e-6))
def mbone(n, e=0): b = Mb[n]; return (b.tail_local if e else b.head_local).copy()
class Hand:
    """a monster hand: wrist position, rotation (rest axes: Y out along the fingers, -Z the palm), and each finger as (yaw, pitch, bend)"""
    def __init__(s, w, m, f): s.w, s.m, s.f = Vector(w), m, [tuple(x) for x in f]
    def lerp(s, o, t): return Hand(s.w.lerp(o.w, t), slerp3(s.m, o.m, t), [lerp(a, b, t) for a, b in zip(s.f, o.f)])
    def on(s, M): return Hand(M @ s.w, M.to_3x3() @ s.m, s.f)
def curls(a, b=None, spread=0): b = a if b is None else b; return [(0, -R(a * .6), -R(b * .5))] + [(R(-spread * (q - 1)), -R(a), -R(b)) for q in range(3)]
def finger_fk(side, h, q):
    a0, k0, t0, w0 = mbone(f'm_f{q}a.{side}'), mbone(f'm_f{q}b.{side}'), mbone(f'm_f{q}b.{side}', 1), mbone(f'm_hand.{side}')
    y, p, b = h.f[q]; Ra = h.m @ Matrix.Rotation(y, 3, 'Z') @ Matrix.Rotation(p, 3, 'X'); Rb = Ra @ Matrix.Rotation(b, 3, 'X')
    base = h.w + h.m @ (a0 - w0); j = base + Ra @ (k0 - a0); t = j + Rb @ (t0 - k0); return base, Ra, j, Rb, t, t + Rb @ vec(0, .06, 0)
def wrap(side, h, dist, gap=.0155, thumb=0, spread=0, tmax=86):
    """curl every finger until it lies on the surface (dist: signed distance function, in the same space as h)"""
    for q in range(4):
        if q == 0 and thumb: continue
        y = 0 if q == 0 else R(-spread * (q - 2)) * (1 if side == 'R' else -1)
        for a in range(-20, tmax, 2):
            h.f[q] = (y, -R(a), 0); base, _, j, _, _, _ = finger_fk(side, h, q)
            if min(dist(j), dist(base.lerp(j, .5))) < gap: break
        a = max(-20, a - 2)
        for b in range(0, 96, 2):
            h.f[q] = (y, -R(a), -R(b)); _, _, j, _, t, c = finger_fk(side, h, q)
            if min(dist(t) - gap * .7, dist(j.lerp(t, .5)) - gap * .9, dist(c) - .003) < 0: break
        h.f[q] = (y, -R(a), -R(max(0, b - 2)))
    if thumb:      # the thumb goes round the other side: search for the pose whose claw just touches
        best = None
        for y in range(0, 86, 5):
            for p in range(-40, 76, 5):
                h.f[0] = (R(y) * (1 if side == 'R' else -1), -R(p), 0); bs, Ra, j, _, _, _ = finger_fk(side, h, 0); dj = min(dist(j), dist(bs.lerp(j, .6)))
                if dj < .010: continue
                for b in range(4, 88, 6):
                    h.f[0] = (h.f[0][0], -R(p), -R(b)); _, _, _, _, t, c = finger_fk(side, h, 0); dt = min(dist(t), dist(j.lerp(t, .5)))
                    if dt < .006: break
                    s_ = 30 * abs(dist(c)) + .9 * abs(dt - .012) + .004 * abs(y - thumb) + .002 * abs(p - 10) + .0015 * abs(b - 30)
                    if best is None or s_ < best[0]: best = (s_, h.f[0])
        if best: h.f[0] = best[1]
    return h
def head_grip(side, u, d, gap=.02):
    """a hand laid on the head: palm where direction u leaves the skull, fingers along d. In the head's rest space"""
    u = Vector(u).normalized(); p = HC + vec(u.x * HR3.x, u.y * HR3.y, u.z * HR3.z); n = vec(u.x / HR3.x, u.y / HR3.y, u.z / HR3.z).normalized()
    d = Vector(d); d = (d - n * d.dot(n)).normalized(); m = Matrix((d.cross(n), d, n)).transposed()
    return wrap(side, Hand(p + n * gap - d * .07, m, curls(0)), head_dist)
from mathutils.bvhtree import BVHTree
def person_tree(sel, D='/tmp/claude-0/s/232548558242/scratchpad/rb/out/1.npz'):
    """a real survivor's surface in the rest pose, for the grips and the wounds to lie on"""
    import numpy as np
    z = np.load(D); p, ix, pt, g = z['pos'], z['ix'].reshape(-1, 3).astype(int), z['part'], z['groups'] // 3; k = np.arange(len(ix)); t = pt[ix[:, 0]]; ok = (k < g[0] + g[1]) & (t >= 2 if sel == 'head' else t < 2)
    return BVHTree.FromPolygons([Vector(map(float, v)) for v in p], [tuple(map(int, f)) for f in ix[ok]])
BODY = person_tree('body'); SKULL = [person_tree('head')]
def bvh_dist(t, q):
    l, n, _, d = t.find_nearest(q); return d if (q - l).dot(n) > 0 else -d
def body_dist(q): return bvh_dist(BODY, q)
def neck_dist(q): return min(bvh_dist(BODY, q), *(bvh_dist(t, q) for t in SKULL))
def body_grip(side, c, u, d, gap=.02, thumb=0, spread=0, dist=None, back=.07, tilt=None):
    """a hand laid on the survivor's body (rest space): the palm where the ray from c along u leaves the body, fingers along d"""
    c, u = Vector(c), Vector(u).normalized(); p = BODY.ray_cast(c + u * .4, -u)[0]; n = Vector(tilt).normalized() if tilt else u; d = Vector(d); d = (d - n * d.dot(n)).normalized()
    return wrap(side, Hand(p + n * gap - d * back, Matrix((d.cross(n), d, n)).transposed(), curls(0)), dist or body_dist, thumb=thumb, spread=spread)
def aim_hand(w, d, back, f): d = Vector(d).normalized(); b = Vector(back); b = (b - d * b.dot(d)).normalized(); return Hand(w, Matrix((d.cross(b), d, b)).transposed(), f)
BENT = {}      # fingers asked to fold further than they can: their claws would stop short
def point_finger(side, h, q, tgt, up=1):
    """solve one finger so its claw tip lands exactly on tgt"""
    base = finger_fk(side, h, q)[0]; v = h.m.transposed() @ (tgt - base); l1 = (mbone(f'm_f{q}b.{side}') - mbone(f'm_f{q}a.{side}')).length; l2 = (mbone(f'm_f{q}b.{side}', 1) - mbone(f'm_f{q}b.{side}')).length + .06
    L = min(max(v.length, abs(l1 - l2) + .002), (l1 + l2) * .999); al = math.acos(max(-1, min(1, (l1 * l1 + L * L - l2 * l2) / (2 * l1 * L)))); be = math.acos(max(-1, min(1, (l2 * l2 + L * L - l1 * l1) / (2 * l2 * L))))
    h.f[q] = (math.atan2(-v.x, v.y), math.atan2(v.z, math.hypot(v.x, v.y)) + al, -(al + be))
    if al + be > R(85): BENT[side + str(q)] = max(BENT.get(side + str(q), 0), round(math.degrees(al + be)))
def hang(side, root=vec(0, 0, 0)):
    X = 1 if side == 'R' else -1; return aim_hand(root + vec(X * .4, -.2, .74), (X * -.05, .16, -1), (X, .15, 0), curls(22, 26))
def ready(side):
    X = 1 if side == 'R' else -1; return aim_hand(vec(X * .42, .12, 1.12), (X * -.15, 1, .1), (X * .3, 0, 1), curls(26, 30))
def phases(f, first, *ph):
    """a chain of poses, each blending in over its own frames, so the hand can never jump. (from, to, pose, ease, arc)"""
    h = first(f) if callable(first) else first
    for q in ph:
        if f <= q[0]: break
        t = E(f, q[0], q[1], q[3] if len(q) > 3 else 'io'); n = q[2](f) if callable(q[2]) else q[2]; h = h.lerp(n, t)
        if len(q) > 4: h.w = h.w + Vector(q[4]) * math.sin(math.pi * t)
    return h
def victim_grip(a, b, t, shoulder, r=.04):
    """a human hand closed round a monster limb a-b"""
    ax = (b - a).normalized(); c = a.lerp(b, t); n = shoulder - c; n = (n - ax * n.dot(ax)).normalized(); d = ax.cross(n)
    if d.z + d.x * (-1 if shoulder.x > c.x else 1) * .6 < 0: d = -d
    return c + n * (r + .017) - d * .055, d, n      # wrist, finger direction, back of the hand

# ------------------------------------------------------------------ one frame, solved
class Frame:
    def __init__(s): s.v, s.m, s.ob, s.arm, s.g = {}, {}, {}, {}, {}
L1, L2 = (mbone('m_fore.R') - mbone('m_upper.R')).length, (mbone('m_hand.R') - mbone('m_fore.R')).length
G1, G2 = (mbone('m_shin.R') - mbone('m_thigh.R')).length, (mbone('m_foot.R') - mbone('m_shin.R')).length
def monster_arm(F, side, h, pole, root=vec(0, 0, 0)):
    X = 1 if side == 'R' else -1; S = mbone(f'm_upper.{side}') + root; k_ = ease('io', (1.25 - (h.w.z - root.z)) / .45); S = S + vec(X * .02, -.2, -.06) * k_; d = h.w - S
    if d.length > (L1 + L2) * .97: S = S + d.normalized() * (d.length - (L1 + L2) * .97)      # leans into a long reach
    e = ik2(S, h.w, L1, L2, Vector(pole).lerp(vec(X * .62, -1.4, 1.1), k_) + root)      # elbows go back when the arm hangs
    u0, e0, w0 = mbone(f'm_upper.{side}'), mbone(f'm_fore.{side}'), mbone(f'm_hand.{side}'); n0 = (e0 - u0).cross(w0 - e0); n1 = (e - S).cross(h.w - e)
    if n1.length < 1e-5: n1 = (e - S).orthogonal()
    if n1.normalized().dot(vec(X, 0, 0).cross(h.w - S).normalized()) and False: pass
    Ru = align(e0 - u0, n0, e - S, n1); Rf = align(w0 - e0, n0, h.w - e, n1); Rf = Matrix.Rotation(twist_about(Rf, h.m, h.w - e) * .55, 3, h.w - e) @ Rf
    F.m[f'm_upper.{side}'] = part(u0, S, Ru) @ MR_[f'm_upper.{side}']; F.m[f'm_fore.{side}'] = part(e0, e, Rf) @ MR_[f'm_fore.{side}']; F.m[f'm_hand.{side}'] = part(w0, h.w, h.m) @ MR_[f'm_hand.{side}']
    for q in range(4):
        b, Ra, j, Rb, _, _ = finger_fk(side, h, q)
        F.m[f'm_f{q}a.{side}'] = part(mbone(f'm_f{q}a.{side}'), b, Ra) @ MR_[f'm_f{q}a.{side}']; F.m[f'm_f{q}b.{side}'] = part(mbone(f'm_f{q}b.{side}'), j, Rb) @ MR_[f'm_f{q}b.{side}'] @ Matrix.Diagonal((1, 1 - .45 * E(math.degrees(-h.f[q][2]), 84, 97), 1, 1))      # claws tuck into a fist
    F.arm[side] = (S, e, h.w)
def monster_leg(F, side, ankle, m, root, knee=None):
    X = 1 if side == 'R' else -1; h0, k0, a0 = mbone(f'm_thigh.{side}'), mbone(f'm_shin.{side}'), mbone(f'm_foot.{side}'); H = h0 + root
    d = ankle - H
    if d.length > (G1 + G2) * .985: H = H + d.normalized() * (d.length - (G1 + G2) * .985)
    k = ik2(H, ankle, G1, G2, knee or H + vec(X * .25, 1.2, .1)); n0 = vec(1, 0, 0); n1 = (k - H).cross(ankle - k); n1 = -n1 if n1.x < 0 else n1
    n1 = n1 if n1.length > 1e-5 else n0
    F.m[f'm_thigh.{side}'] = part(h0, H, align(k0 - h0, n0, k - H, n1)) @ MR_[f'm_thigh.{side}']; F.m[f'm_shin.{side}'] = part(k0, k, align(a0 - k0, n0, ankle - k, n1)) @ MR_[f'm_shin.{side}']
    F.m[f'm_foot.{side}'] = part(a0, ankle, m) @ MR_[f'm_foot.{side}']; F.arm['leg' + side] = (H, k, ankle)
def foot_home(side, root): X = 1 if side == 'R' else -1; return vec(X * .2, -.14, .09) + root * 1
def survivor(F, doll, hands=None, curl=None, neck_top=None, headM=None, rope=None, crush=0.0):
    """writes the survivor's bones. hands: side -> (wrist, finger dir, back dir, blend)"""
    P = doll.parts()
    for x, X in (('L', 1), ('R', -1)):
        fc = (curl or {}).get(x, 18); g = (hands or {}).get(x)
        if g and g[3] > 0:
            W = doll.p['W' + x].lerp(g[0], g[3]); S_ = doll.p['S' + x]; r = REST; e = ik2(S_, W, .28, .25, doll.p['E' + x]); dd = W - S_
            if dd.length > .529: W = S_ + dd.normalized() * .529; e = ik2(S_, W, .28, .25, doll.p['E' + x])
            Rc = P['chest'].to_3x3(); Ru = swing(Rc, vec(X, 0, 0), e - S_); Rf = swing(Ru, vec(X, 0, 0), W - e)
            Rg = align(vec(X, 0, 0), vec(0, 0, 1), g[1], g[2]); Rh = slerp3(Rf, Rg, g[3]); Rf = Matrix.Rotation(twist_about(Rf, Rh, W - e) * .6, 3, W - e) @ Rf
            P['upperarm.' + x] = part(r['S' + x], S_, Ru); P['forearm.' + x] = part(r['E' + x], e, Rf); P['hand.' + x] = part(r['W' + x], W, Rh)
        h = P['hand.' + x]; d_ = h.to_3x3() @ vec(X, 0, 0); w_ = h @ REST['W' + x]      # a hand lies on the floor, not in it
        if w_.z < .24 and w_.z + d_.z * .16 < .022:
            dz = max(-.99, (.022 - w_.z) / .16); fl = vec(d_.x, d_.y, 0); fl = fl.normalized() if fl.length > .05 else (h.to_3x3() @ vec(0, 0, 1)); fl.z = 0; fl = fl.normalized() * math.sqrt(1 - dz * dz) + vec(0, 0, dz); h = P['hand.' + x] = part(REST['W' + x], w_, d_.rotation_difference(fl).to_matrix() @ h.to_3x3()); fc = min(fc, 10)
        ax = vec(0, 1, 0)
        a = part(Vb['finga.' + x].head_local, h @ Vb['finga.' + x].head_local, h.to_3x3() @ Matrix.Rotation(R(X * fc), 3, ax)); P['finga.' + x] = a
        P['fingb.' + x] = part(Vb['fingb.' + x].head_local, a @ Vb['fingb.' + x].head_local, a.to_3x3() @ Matrix.Rotation(R(X * fc * 1.15), 3, ax))
        P['thumb.' + x] = part(Vb['thumb.' + x].head_local, h @ Vb['thumb.' + x].head_local, h.to_3x3() @ Matrix.Rotation(R(X * fc * .5), 3, ax))
    if headM: P['head'] = headM
    for b, M in P.items(): F.v[b] = M @ VR_[b]
    # the neck reaches for the skull, and stretches
    n0, n1 = Vb['neck'].head_local, Vb['neck'].tail_local; h = P['chest'] @ n0; t = P['chest'] @ n1 if doll.headless else P['head'] @ n1
    if neck_top: t = neck_top
    Rn = swing(P['chest'].to_3x3(), n1 - n0, t - h); L = (t - h).length / (n1 - n0).length
    F.v['neck'] = T4(h, Rn @ VR_['neck'].to_3x3()) @ Matrix.Diagonal((1, max(.6, L), 1, 1))
    if crush: F.v['head'] = F.v['head'] @ Matrix.Diagonal((1 - .99 * crush,) * 3 + (1,))
    if rope:
        for k in range(13):
            a, b = rope[k], rope[k + 1]; Bq = VR_[f'vert{k}'].to_3x3(); F.v[f'vert{k}'] = T4(a, swing(P['head'].to_3x3() if k == 0 else Rl, vec(0, 0, -1), b - a) @ Bq); Rl = F.v[f'vert{k}'].to_3x3() @ Bq.transposed(); F.v[f'vert{k}'] = F.v[f'vert{k}'] @ Matrix.Diagonal((1.25, 1.12, 1.25, 1))
    else:
        pm, pr = F.v['head'], VR_['head']
        for k in range(13):
            m = pm @ pr.inverted() @ VR_[f'vert{k}']; F.v[f'vert{k}'] = m @ Matrix.Diagonal((1e-3,) * 3 + (1,)) if k == 0 else m; pm, pr = F.v[f'vert{k}'], VR_[f'vert{k}']
    F.P = P; return P
class Rope:
    """the spine: threaded through the neck hole, then hanging from the skull"""
    N, SEG = 13, .05
    def __init__(s): s.p = None; s.free = False
    def line(s, P):
        return [P['chest'] @ vec(0, .02, 1.555), P['chest'] @ vec(0, .035, 1.42), P['chest'] @ vec(0, .035, 1.24), P['spine'] @ vec(0, .035, 1.06), P['hips'] @ vec(0, .035, .92), P['hips'] @ vec(0, .035, .6)]
    @staticmethod
    def along(l, d):
        for a, b in zip(l, l[1:]):
            L = (b - a).length
            if d <= L: return a.lerp(b, d / L)
            d -= L
        return l[-1].copy()
    def step(s, skull, out, P, sub=5):
        l = s.line(P); n = s.N; s.free = s.free or out > n * s.SEG - .05; out = 99 if s.free else out
        if s.p is None: s.p = [s.along(l, max(0, k * s.SEG - out)) for k in range(n + 1)]; s.p[0] = skull.copy(); s.q = [x.copy() for x in s.p]; s.sk = skull.copy()
        dt = 1 / 30 / sub
        for u in range(sub):
            sk = s.sk.lerp(skull, (u + 1) / sub); pin = [k == 0 or k * s.SEG >= out for k in range(n + 1)]
            for k in range(n + 1):
                v = (s.p[k] - s.q[k]) * .992; s.q[k] = s.p[k].copy(); s.p[k] = sk.copy() if k == 0 else s.along(l, k * s.SEG - out) if pin[k] else s.p[k] + v + vec(0, 0, -9.8 * dt * dt)
            for it in range(14):
                for k in range(n):
                    if pin[k] and pin[k + 1]: continue
                    a, b = s.p[k], s.p[k + 1]; d = b - a; d *= (d.length - s.SEG) / max(d.length, 1e-6)
                    if pin[k]: s.p[k + 1] = b - d
                    elif pin[k + 1]: s.p[k] = a + d
                    else: s.p[k] = a + d / 2; s.p[k + 1] = b - d / 2
                for k in range(1, n):      # it bends like bone, not string
                    if pin[k] : continue
                    m = (s.p[k - 1] + s.p[k + 1]) / 2; s.p[k] = s.p[k].lerp(m, .12)
        s.sk = skull.copy(); return s.p
class Cam:
    """looks at a point that is smoothed over time, plus shake"""
    def __init__(s): s.t = None; s.hits = []
    def hit(s, f, k, d): s.hits.append((f, k, d))
    def __call__(s, F, f, target, pos=vec(0, 0, 0), roll=0, lag=.3, shake=0):
        s.t = target.copy() if s.t is None else s.t.lerp(target, lag)
        k = shake + sum(a * math.exp(-(f - h) / d) for h, a, d in s.hits if f >= h); n = nz3(f, 9, 4.5) * k
        p = vec(0, 0, 1.95) + pos + n * .008; dn = E(-(s.t - p).normalized().z, .55, .92); p = p + vec(0, .3, -.05) * dn; vd = s.t - p; vd.y = max(vd.y, .62); vd.x = max(-.8 * vd.y, min(.8 * vd.y, vd.x)); q = vd.to_track_quat('-Z', 'Y').to_matrix() @ rot(n.x * 1.6, n.y * 1.6, roll + n.z * 1.2); F.ob['KillCam'] = (p, q.to_quaternion(), vec(1, 1, 1))
HIDDEN = ('VSocket', 'VTear', 'VHeadStump', 'VNeckStump', 'VMouthBlood', 'VHeadU', 'VTatter', 'VBib', 'VHole', 'VSoak', 'VStumpT', 'VStumpB', 'VBite')
SCALED = [o.name for o in OB if o.name.startswith(HIDDEN + ('VMouth', 'VEye', 'VPupil', 'VJaw', 'VBrow')) or o.name == 'VHead']
FREE = ['Crush', 'JRJaw', 'JRRag', 'Tongue', 'Heart', 'HeartMush', 'Chunk', 'MFangU', 'MFangL'] + [f'Strand{k}' for k in range(10)]; GONE = (vec(0, 0, -5), Quaternion(), vec(1e-4, 1e-4, 1e-4))
GN, GSEG = (9, 9, 8, 7), .062
def gutname(r, k): return f'gut{r}_{k}'
def defaults(ob, g):
    for n in SCALED: ob.setdefault(n, vec(1, 1, 1) * (1e-4 if n.startswith(HIDDEN) else 1))
    for n in FREE: ob.setdefault(n, GONE)
    for b in Gb:
        if b.name not in g: g[b.name] = Matrix.Translation((0, 0, -5)) @ Matrix.Diagonal((1e-3, 1e-3, 1e-3, 1))
def finish(F, sc):
    for n in SCALED:
        v = sc.get(n, 1e-4 if n.startswith(HIDDEN) else 1); F.ob[n] = Vector([max(1e-4, x) for x in (v if isinstance(v, (tuple, Vector)) else (v,) * 3)])
    defaults(F.ob, F.g)
    return F
def scream(f, k, seed=12): a = max(0, k) * (.65 + .35 * noise(f, seed, 3)); return {'VMouth': (1 + .25 * a, 1, 1 + 4.2 * a), 'VBrow.L': (1, 1, 1 + a * .5), 'VBrow.R': (1, 1, 1 + a * .5)}
def body(F, root, lean=0): F.m['m_body'] = part(mbone('m_body'), mbone('m_body') + root, rot(lean)) @ MR_['m_body']

def put(F, n, M, s=1): F.ob[n] = (M.to_translation(), M.to_3x3().normalized().to_quaternion(), vec(*s) if isinstance(s, tuple) else vec(s, s, s))
def strand(F, k, a, b, r=.005):
    d = b - a; F.ob[f'Strand{k}'] = (a.copy(), d.to_track_quat('Z', 'Y'), vec(r, r, max(1e-4, d.length)))
class Gut:
    """a wet rope. ends can be held (a function's point) or loose; it lands and stays on the floor"""
    def __init__(s, r, a, b):
        s.r = r; s.n = GN[r]; s.p = [a.lerp(b, k / s.n) for k in range(s.n + 1)]; s.q = [x.copy() for x in s.p]; s.a0, s.b0 = a.copy(), b.copy()
    def step(s, a, b, F, sub=6):
        dt = 1 / 30 / sub; a0, b0 = s.a0, s.b0
        for u in range(sub):
            t = (u + 1) / sub
            for k in range(s.n + 1): v = (s.p[k] - s.q[k]) * .99; v *= min(1, .035 / max(v.length, 1e-9)); s.q[k] = s.p[k].copy(); s.p[k] = s.p[k] + v + vec(0, 0, -9.8 * dt * dt)
            for it in range(16):
                if a: s.p[0] = a0.lerp(a, t)
                if b: s.p[s.n] = b0.lerp(b, t)
                for k in range(s.n):
                    d = s.p[k + 1] - s.p[k]; d *= (d.length - GSEG) / max(d.length, 1e-6); fa, fb = (a is not None and k == 0), (b is not None and k + 1 == s.n)
                    if fa: s.p[k + 1] -= d
                    elif fb: s.p[k] += d
                    else: s.p[k] += d / 2; s.p[k + 1] -= d / 2
                for k in range(1, s.n): s.p[k] = s.p[k].lerp((s.p[k - 1] + s.p[k + 1]) / 2, .03)
            for k in range(s.n + 1):
                if s.p[k].z < .022: s.p[k].z = .022; s.q[k] = s.q[k].lerp(s.p[k], .6)
        if a: s.a0 = a.copy()
        if b: s.b0 = b.copy()
        ln = sum((s.p[k + 1] - s.p[k]).length for k in range(s.n)); Rl = I3
        for k in range(s.n):
            n = gutname(s.r, k); d = s.p[k + 1] - s.p[k]; B = GR_[n].to_3x3(); Rl = swing(Rl, vec(0, 0, -1), d); L = d.length / GSEG; w = 1 / math.sqrt(max(L, .3)); F.g[n] = T4(s.p[k], Rl @ B) @ Matrix.Diagonal((w, L, w, 1))
def cam_at(F, p, tgt, f, shake=0, roll=0, hits=()):
    """a free camera (for the floor work). returns camera to world"""
    k = shake + sum(a * math.exp(-(f - h) / d) for h, a, d in hits if f >= h); n = nz3(f, 9, 4.5) * k; p = p + n * .008
    m = (tgt - p).to_track_quat('-Z', 'Y').to_matrix() @ rot(n.x * 1.6, n.y * 1.6, roll + n.z * 1.2); F.ob['KillCam'] = (p, m.to_quaternion(), vec(1, 1, 1)); return T4(p, m)
def new_face(F, sc, H, open_, jawM=None, stretch=1.0, tongue=0.0, droop=0.0, f=0):
    """swap the plain head for the one with a real mouth. open_: degrees the jaw hangs open. jawM: the jaw is off, and here"""
    sc |= {'VHead': 1e-4, 'VJaw': 1e-4, 'VMouth': 1e-4, 'VHeadU': 1}; hinge = OB['JRJaw'].matrix_world.to_translation()
    J = jawM or H @ T4(hinge, rot(open_)) @ Matrix.Diagonal((1, 1, stretch, 1)); put(F, 'JRJaw', J, (1, 1, stretch if not jawM else 1)); put(F, 'JRRag', J, 1 if jawM else 1e-4)
    if jawM or tongue > 0: put(F, 'Tongue', H @ T4(vec(0, -.012, 1.612), rot(8 + droop, 0, noise(f, 71, 1.6) * 9)), (1, 1, 1))
    return J
