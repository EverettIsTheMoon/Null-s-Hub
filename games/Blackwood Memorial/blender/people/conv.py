# One Rocketbox person -> refitted onto the skeleton of the kills -> out/<n>.bin   usage: conv.py <n> <Name>
import bpy, sys, glob, json, struct, io, numpy as np
from PIL import Image
n, P = sys.argv[1], sys.argv[2]; R = '/home/user/microsoft/microsoft-rocketbox/Assets/Avatars/'
bpy.ops.wm.read_factory_settings(use_empty=True)
d = glob.glob(R + '*/' + P)[0]; bpy.ops.import_scene.fbx(filepath=f'{d}/Export/{P}_facial.fbx')
A = next(o for o in bpy.data.objects if o.type == 'ARMATURE'); O = next(o for o in bpy.data.objects if o.type == 'MESH'); me = O.data
MW = np.array(O.matrix_world); co = np.array([v.co for v in me.vertices]) @ MW[:3, :3].T + MW[:3, 3]
J = {b.name[6:]: np.array(A.matrix_world @ b.head_local) for b in A.data.bones}
f = 1.697 / J['LEye'][2]; co *= f; J = {k: v * f for k, v in J.items()}
KB = me.shape_keys.key_blocks; base = np.array([k.co for k in KB[0].data])
def key(q): return (np.array([k.co for k in KB[q].data]) - base) @ MW[:3, :3].T * f
names = {k.name.split('_', 2)[2]: k.name for k in KB if k.name.startswith('AK_')}
def mix(**kw):
    r = 0
    for k, w in kw.items():
        for s in ([k] if k in names else [k + 'Left', k + 'Right']): r = r + key(names[s]) * w
    return r
MORPH = {'scream': mix(JawOpen=1.0, MouthStretch=.75, MouthUpperUp=.55, MouthLowerDown=.5, NoseSneer=.6, CheekSquint=.4), 'fear': mix(EyeWide=1, BrowInnerUp=1, MouthFrown=.5, MouthStretch=.45),
         'pain': mix(EyeSquint=1, EyeBlink=.45, BrowDown=1, NoseSneer=1, MouthUpperUp=.5, MouthStretch=.5, CheekSquint=.8), 'blink': mix(EyeBlink=1), 'open': mix(JawOpen=.62, MouthFrown=.25)}
W = np.zeros((len(co), len(O.vertex_groups))); G = [g.name[6:] for g in O.vertex_groups]
for v in me.vertices:
    for g in v.groups: W[v.index, g.group] = g.weight
W /= np.maximum(W.sum(1, keepdims=True), 1e-9)
# ---- where every bone goes: 4x4 per source bone
X = np.eye(3); nrm = lambda v: v / np.linalg.norm(v)
def swing(a, b):
    a, b = nrm(a), nrm(b); v = np.cross(a, b); c = a @ b; K = np.array([[0, -v[2], v[1]], [v[2], 0, -v[0]], [-v[1], v[0], 0]]); return np.eye(3) + K + K @ K / (1 + c)
def about(ax, t): ax = nrm(ax); K = np.array([[0, -ax[2], ax[1]], [ax[2], 0, -ax[0]], [-ax[1], ax[0], 0]]); return np.eye(3) + np.sin(t) * K + (1 - np.cos(t)) * K @ K
M = {}; ROT = {}
def setm(b, s, t, r, axis=None, k=1.0):
    L = r @ (np.eye(3) + (k - 1) * np.outer(nrm(axis), nrm(axis))) if axis is not None else r
    m = np.eye(4); m[:3, :3] = L; m[:3, 3] = np.array(t) - L @ s; M[b] = m; ROT[b] = r
I = np.eye(3); Z = np.zeros(3)
setm('Pelvis', Z, (0, 0, .92 - J['Pelvis'][2]), I); chz = 1.41 - J['L UpperArm'][2]
for b, k in (('Spine', .25), ('Spine1', .6), ('Spine2', 1)): setm(b, Z, (0, -J['L UpperArm'][1] * k * .9, (.92 - J['Pelvis'][2]) * (1 - k) + chz * k), I)
hd = np.array([0, -.088 - J['LEye'][1], 0]); setm('Head', Z, hd, I); setm('Neck', Z, (hd + M['Spine2'][:3, 3]) / 2, I)
for s, sx in (('L', 1), ('R', -1)):
    j = lambda q: J[f'{s} {q}']; ax = np.array([sx, 0, 0.]); T = lambda *a: np.array([sx * a[0], a[1], a[2]])
    S_, E_, W_ = T(.19, 0, 1.41), T(.47, 0, 1.41), T(.72, 0, 1.41); setm(f'{s} Clavicle', j('UpperArm'), S_, I)
    u, fo = j('Forearm') - j('UpperArm'), j('Hand') - j('Forearm'); Ru = swing(u, ax); Rf = swing(Ru @ fo, ax) @ Ru
    dh = j('Finger2') - j('Hand'); kn = j('Finger1') - j('Finger4'); kn = kn - nrm(dh) * (kn @ nrm(dh)); a = np.stack([nrm(dh), nrm(kn), np.cross(nrm(dh), nrm(kn))], 1); q = np.array([0, -1., 0]); b = np.stack([ax, q, np.cross(ax, q)], 1); Rh = b @ a.T
    Q = Rh @ Rf.T; tw = np.arctan2((Q[2, 1] - Q[1, 2]) * sx, Q[1, 1] + Q[2, 2]); Rf = about(ax, tw * .6) @ Rf; Ru = about(ax, tw * .15) @ Ru
    setm(f'{s} UpperArm', j('UpperArm'), S_, Ru, u, .28 / np.linalg.norm(u)); setm(f'{s} Forearm', j('Forearm'), E_, Rf, fo, .25 / np.linalg.norm(fo)); setm(f'{s} Hand', j('Hand'), W_, Rh)
    H = lambda p: Rh @ (p - j('Hand')) + W_
    for k in range(5):
        c = [j(f'Finger{k}{e}') for e in ('', '1', '2')]
        if k == 0:
            for e, p in zip(('', '1', '2'), c): setm(f'{s} Finger0{e}', p, H(p), Rh)
            continue
        p = H(c[0]); r = Rh
        for i in range(3):
            v = c[i + 1] - c[i] if i < 2 else c[2] - c[1]; r = swing(Rh @ v, ax * np.array([1, 0, 0]) + np.array([0, (Rh @ v)[1] / max(1e-6, np.linalg.norm(v)) * .5, 0])) @ Rh
            setm(f'{s} Finger{k}{["", "1", "2"][i]}', c[i], p, r); p = p + r @ v
    h, k_, an = j('Thigh'), j('Calf'), j('Foot'); H1, K1, A1 = T(.1, 0, .92), T(.1, -.01, .5), T(.1, .01, an[2]); a, b = k_ - h, an - k_
    setm(f'{s} Thigh', h, H1, swing(a, K1 - H1), a, np.linalg.norm(K1 - H1) / np.linalg.norm(a)); setm(f'{s} Calf', k_, K1, swing(b, A1 - K1), b, np.linalg.norm(A1 - K1) / np.linalg.norm(b)); setm(f'{s} Foot', an, A1, I); setm(f'{s} Toe0', an, A1, I)
face = [g for g in G if g not in M]
for g in face: M[g] = M['Head']; ROT[g] = I
MM = np.stack([M[g] for g in G]); B = np.einsum('vb,bij->vij', W, MM); co2 = np.einsum('vij,vj->vi', B[:, :3, :3], co) + B[:, :3, 3]
MORPH = {k: np.einsum('vij,vj->vi', B[:, :3, :3], v) for k, v in MORPH.items()}
print(P, 'scale', round(f, 3), 'box', co2.min(0).round(3), co2.max(0).round(3))
# ---- weights on the kill skeleton
JN = ['hips', 'spine', 'chest', 'neck', 'head'] + [f'{b}.{s}' for s in 'LR' for b in ('shoulder', 'upperarm', 'forearm', 'hand', 'finga', 'fingb', 'thumb', 'thigh', 'shin', 'foot')] + ['jaw', 'eyeL', 'eyeR']; ji = {k: i for i, k in enumerate(JN)}
def to(g):
    if g in ('Pelvis',): return {'hips': 1}
    if g == 'Spine': return {'spine': .8, 'hips': .2}
    if g == 'Spine1': return {'spine': .45, 'chest': .55}
    if g == 'Spine2': return {'chest': 1}
    if g == 'Neck': return {'neck': 1}
    if g in ('LEye', 'REye'): return {'eye' + g[0]: 1}
    if g in ('MJaw', 'MBottomLip', 'MTongue', 'LMouthBottom', 'RMouthBottom'): return {'jaw': 1}
    if g in face or g == 'Head': return {'head': 1}
    s, q = g.split(' ')
    if q.startswith('Finger0'): return {f'thumb.{s}': 1}
    if q.startswith('Finger'): return {(f'finga.{s}' if len(q) == 7 else f'fingb.{s}'): 1}
    return {{'Clavicle': 'shoulder', 'UpperArm': 'upperarm', 'Forearm': 'forearm', 'Hand': 'hand', 'Thigh': 'thigh', 'Calf': 'shin', 'Foot': 'foot', 'Toe0': 'foot'}[q] + '.' + s: 1}
C = np.zeros((len(G), len(JN)))
for i, g in enumerate(G):
    for k, w in to(g).items(): C[i, ji[k]] = w
VW = W @ C
# ---- corners -> render vertices
me.calc_loop_triangles(); uvl = me.uv_layers[0].data; mats = [m.name for m in me.materials]; mk = [0 if 'body' in m else 1 if 'head' in m else 2 for m in mats]
cn = me.corner_normals; NL = MW[:3, :3] / np.cbrt(np.linalg.det(MW[:3, :3])); idx = {}; V = []; TR = []
for t in me.loop_triangles:
    r = []
    for l in t.loops:
        v = me.loops[l].vertex_index; nl = NL @ np.array(cn[l].vector); uv = uvl[l].uv; k = (v, round(uv[0], 4), round(uv[1], 4), *(nl * 20).round().astype(int), mk[t.material_index])
        if k not in idx: idx[k] = len(V); V.append((v, uv[0], uv[1], *nl))
        r.append(idx[k])
    TR.append((*r, mk[t.material_index]))
V = np.array(V); vi = V[:, 0].astype(int); Bn = B[vi, :3, :3]; no = np.einsum('vij,vj->vi', Bn, V[:, 3:6]); TR = np.array(TR)
data = np.concatenate([co2[vi], no, V[:, 1:3], VW[vi]] + [MORPH[k][vi] for k in MORPH], 1); NW = 8; NM = NW + len(JN)
# ---- pre-cut along the waist and the neck, so tearing apart has a clean edge
data = list(data); hw = lambda t: np.mean([data[i][NW + ji['head']] + data[i][NW + ji['jaw']] + data[i][NW + ji['eyeL']] + data[i][NW + ji['eyeR']] for i in t[:3]])
NP, NN = np.array([0, -.02, 1.556]), nrm(np.array([0, -.36, 1.])); WP, WN = np.array([0, 0, 1.055]), np.array([0, 0, 1.])
def cut(TR, p, nn, sel, up, lo):
    """splits the triangles; returns them with a part number"""
    out = []; mem = {}
    def mid(a, b, da, db):
        k = (min(a, b), max(a, b))
        if k not in mem: t = da / (da - db); data.append(data[a] * (1 - t) + data[b] * t); mem[k] = len(data) - 1
        return mem[k]
    for t in TR:
        a = sel(t)
        if a is None: out.append(t); continue
        if a in ('up', 'lo'): out.append((*t[:4], up if a == 'up' else lo)); continue
        ds = [(data[i][:3] - p) @ nn for i in t[:3]]; ds = [x if abs(x) > 1e-5 else 1e-5 for x in ds]; s = [x > 0 for x in ds]
        if all(s): out.append((*t[:4], up)); continue
        if not any(s): out.append((*t[:4], lo)); continue
        o = next(i for i in range(3) if s[i] != s[(i + 1) % 3] and s[i] != s[(i + 2) % 3]); a, b, c = t[o], t[(o + 1) % 3], t[(o + 2) % 3]; da, db, dc = ds[o], ds[(o + 1) % 3], ds[(o + 2) % 3]
        m1, m2 = mid(a, b, da, db), mid(a, c, da, dc); A_, B_ = (up, lo) if s[o] else (lo, up); out += [(a, m1, m2, t[3], A_), (m1, b, c, t[3], B_), (m1, c, m2, t[3], B_)]
    return out
T5 = [(*t, 1) for t in TR]
T5 = cut(T5, WP, WN, lambda t: 'up' if abs(np.mean([data[i][0] for i in t[:3]])) > .3 else 'cut', 1, 0)
def nsel(t):
    if t[4] == 0: return None
    c = np.mean([data[i][:3] for i in t[:3]], 0)
    if t[3] == 2: return 'up' if hw(t) > .3 else None
    if hw(t) > .97: return 'up'
    if abs(c[0]) > .13 or c[2] < 1.47: return None
    return 'cut'
T5 = cut(T5, NP, NN, nsel, 2, 1)
T5 = [(*t[:4], 3) if t[4] == 2 and t[3] == 1 and np.mean([data[i][NW + ji['jaw']] for i in t[:3]]) > .5 else t for t in T5]
# each part owns its vertices
own = {}; FV = []; tri = {0: [], 1: [], 2: []}; part = []
for t in T5:
    r = []
    for i in t[:3]:
        k = (i, t[4])
        if k not in own: own[k] = len(FV); FV.append(data[i]); part.append(t[4])
        r.append(own[k])
    tri[t[3]].append(r)
FV = np.array(FV); part = np.array(part); print('verts', len(FV), 'tris', {k: len(v) for k, v in tri.items()}, 'parts', np.bincount(part))
# order the vertices is not needed; one index buffer, three groups
ix = np.concatenate([np.array(tri[k]).reshape(-1) for k in (0, 1, 2)]).astype('<u2'); groups = [len(tri[k]) * 3 for k in (0, 1, 2)]
w = FV[:, NW:NM]; o4 = np.argsort(-w, 1)[:, :4]; w4 = np.take_along_axis(w, o4, 1); w4 /= w4.sum(1, keepdims=True); w8 = np.round(w4 * 255).astype(int); w8[:, 0] += 255 - w8.sum(1)
yup = lambda a: np.stack([a[:, 0], a[:, 2], -a[:, 1]], 1); pos = yup(FV[:, :3]); nn = yup(FV[:, 3:6]); nn /= np.maximum(np.linalg.norm(nn, axis=1, keepdims=True), 1e-9)
blobs = []; head = {'name': P, 'joints': JN, 'groups': groups, 'nv': len(FV), 'morphs': list(MORPH), 'bufs': {}}
def add(k, b):
    if isinstance(b, np.ndarray): b = b.tobytes()
    off = sum(len(x) for x in blobs); head['bufs'][k] = [off, len(b)]; blobs.append(b + b'\0' * (-len(b) % 4))
add('pos', np.round(pos * 16000).astype('<i2')); add('nor', np.round(nn * 127).astype('i1')); uv = FV[:, 6:8]; head['uv'] = [float(uv.min()), float(uv.max())]; add('uv', np.round((uv - uv.min()) / (uv.max() - uv.min()) * 65535).astype('<u2'))
add('ji', o4.astype('u1')); add('jw', w8.astype('u1')); add('part', part.astype('u1')); add('ix', ix)
for q, k in enumerate(MORPH):
    m = yup(FV[:, NM + q * 3:NM + q * 3 + 3]); s = np.where(np.abs(m).max(1) > 2e-4)[0]; add('mi_' + k, s.astype('<u2')); add('mv_' + k, np.round(m[s] * 32000 / .1 * .1 * 10).clip(-32767, 32767).astype('<i2'))   # 1/320000? see scale
    head.setdefault('ms', 1 / 320000 * 1.0)
# morphs are stored in 1/320000 m would overflow at 10 cm: enough for a jaw
eyes = {s: (J[s + 'Eye'] + M['Head'][:3, 3]).round(4).tolist() for s in 'LR'}; head['eye'] = eyes; head['jaw'] = (J['MJaw'] + M['Head'][:3, 3]).round(4).tolist()
# how far this chest and neck stand off the body the wounds were made for
from mathutils.bvhtree import BVHTree
from mathutils import Vector
bv = BVHTree.FromPolygons([Vector(v[:3]) for v in FV], [tuple(map(int, r)) for k in (0, 1) for r in tri[k]])
h = bv.ray_cast(Vector((.035, -1, 1.315)), Vector((0, 1, 0)))[0]; wn = Vector((-.8, -.55, .12)).normalized(); c = Vector((0, -.002, 1.512)); b = bv.ray_cast(c + wn * .3, -wn)[0]
head['hole'] = [round(x, 4) for x in h]; head['bite'] = [round(x, 4) for x in b]; print('hole', head['hole'], 'bite', head['bite'])
def tex(k, kind, size, q, alpha=False):
    im = Image.open(glob.glob(f'{d}/Textures/*_{k}_{kind}.tga')[0]); im = im.convert('RGBA' if alpha else 'RGB').resize((size, size), Image.LANCZOS); b = io.BytesIO(); im.save(b, 'WEBP', quality=q, method=6, alpha_quality=80, exact=False); add(f'{k}_{kind}', b.getvalue()); return len(b.getvalue()) // 1024
print('tex kB', [tex('body', 'color', 1024, 82), tex('head', 'color', 1024, 86), tex('opacity', 'color', 512, 82, True) if glob.glob(f'{d}/Textures/*_opacity_color.tga') else 0, tex('body', 'normal', 1024, 74), tex('head', 'normal', 1024, 78)])
im = np.asarray(Image.open(glob.glob(f'{d}/Textures/*_head_color.tga')[0]).convert('RGB')) / 255.; hv = FV[(np.abs(FV[:, 0]) > .03) & (np.abs(FV[:, 0]) < .055) & (FV[:, 1] < -.08) & (FV[:, 2] > 1.63) & (FV[:, 2] < 1.67)]
cs = im[((1 - hv[:, 7] % 1) * (im.shape[0] - 1)).astype(int), ((hv[:, 6] % 1) * (im.shape[1] - 1)).astype(int)]; head['skin'] = np.median(cs, 0).round(3).tolist(); print('skin', head['skin'], len(hv))
H = json.dumps(head, separators=(',', ':')).encode(); H += b' ' * (-len(H) % 4); open(f'out/{n}.bin', 'wb').write(struct.pack('<I', len(H)) + H + b''.join(blobs)); print('kB', (len(H) + sum(map(len, blobs))) // 1024)
np.savez(f'out/{n}.npz', **{'R_' + k: v for k, v in ROT.items()}, pos=FV[:, :3], ix=ix, part=part, w=FV[:, NW:NM], groups=groups)
