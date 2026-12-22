# Rocketbox motion capture -> turns of the kill skeleton's bones, as differences from its rest pose. out/anims.json
import bpy, glob, json, base64, numpy as np, sys
R = '/home/user/microsoft/microsoft-rocketbox/Assets/'
def imp(f):
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=f); return next(o for o in bpy.data.objects if o.type == 'ARMATURE')
A = imp(glob.glob(R + 'Avatars/*/Male_Adult_06/Export/Male_Adult_06_facial.fbx')[0])
RB = {b.name[6:]: np.array((A.matrix_world @ b.matrix_local).to_3x3().normalized()) for b in A.data.bones}; HIP0 = np.array(A.matrix_world @ A.data.bones['Bip01 Pelvis'].head_local)
z = np.load('out/1.npz'); AL = {k[2:]: z[k] for k in z.files if k.startswith('R_')}
SRC = {'hips': 'Pelvis', 'spine': 'Spine1', 'chest': 'Spine2', 'neck': 'Neck', 'head': 'Head'}
for s in 'LR':
    for a, b in (('shoulder', 'Clavicle'), ('upperarm', 'UpperArm'), ('forearm', 'Forearm'), ('hand', 'Hand'), ('finga', 'Finger2'), ('fingb', 'Finger21'), ('thumb', 'Finger0'), ('thigh', 'Thigh'), ('shin', 'Calf'), ('foot', 'Foot')): SRC[f'{a}.{s}'] = f'{s} {b}'
YUP = np.array([[1, 0, 0], [0, 0, 1], [0, -1, 0.]])
from mathutils import Matrix
def quat(m): q = Matrix((YUP @ m @ YUP.T).tolist()).to_quaternion(); return np.array([q.x, q.y, q.z, q.w])
def load(name):
    A = imp(glob.glob(R + f'Animations/*/{name}.max.fbx')[0]); a, b = map(int, A.animation_data.action.frame_range); S = bpy.context.scene; fr = []
    for f in range(a, b + 1):
        S.frame_set(f); W = {p.name[6:]: np.array(A.matrix_world @ p.matrix) for p in A.pose.bones}; fr.append(W)
    print(name, 'frames', len(fr), 'fps', S.render.fps, 'pelvis', fr[0]['Pelvis'][:3, 3].round(2), fr[-1]['Pelvis'][:3, 3].round(2)); return fr
nr = lambda m: m / np.linalg.norm(m, axis=0)
def pack(fr, sel, loop, out, root=True):
    F = [fr[i] for i in sel]; n = len(F); Q = np.zeros((n, len(SRC), 4)); H = np.zeros((n, 3))
    # face the way the character does: average facing of the pelvis
    fw = sum((nr(w['Pelvis'][:3, :3]) @ RB['Pelvis'].T @ np.array([0, -1, 0]) for w in F)); an = np.arctan2(fw[0], -fw[1]); c, s = np.cos(-an), np.sin(-an); Y = np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])
    p0 = np.array([w['Pelvis'][:3, 3] for w in F]) @ Y.T; t = np.arange(n) / max(1, n - 1); drift = p0[:1] + (p0[-1:] - p0[:1]) * t[:, None] if loop else p0.mean(0, keepdims=True); drift = drift.copy(); drift[:, 2] = HIP0[2]
    if loop: d = p0[:, 0:2] - drift[:, 0:2]; drift[:, 0:2] += d.mean(0)
    for i, w in enumerate(F):
        for j, (v, b) in enumerate(SRC.items()): Q[i, j] = quat(Y @ nr(w[b][:3, :3]) @ RB[b].T @ AL[b].T)
        H[i] = YUP @ (p0[i] - drift[i])
    for i in range(1, n): Q[i] *= np.where((Q[i] * Q[i - 1]).sum(1) < 0, -1, 1)[:, None]
    if loop:      # the last frame is the first one again: spread what is left over the whole loop
        e = Q[-1] - Q[0]; Q = Q - t[:, None, None] * e; H = H - t[:, None] * (H[-1] - H[0]); Q /= np.linalg.norm(Q, axis=2, keepdims=True); Q, H = Q[:-1], H[:-1]
    if out:       # resample
        n = len(Q); x = np.arange(out) * n / out; i0 = x.astype(int); k = (x - i0)[:, None]; i1 = (i0 + 1) % n; Q = Q[i0] * (1 - k[..., None]) + Q[i1] * k[..., None]; Q /= np.linalg.norm(Q, axis=2, keepdims=True); H = H[i0] * (1 - k) + H[i1] * k
    return {'n': len(Q), 'q': base64.b64encode(np.round(Q * 32767).astype('<i2').tobytes()).decode(), 'h': base64.b64encode(np.round(H * 10000).astype('<i2').tobytes()).decode()}
def cycle(name):
    """one full stride, from left foot forward to left foot forward"""
    fr = load(name); g = np.array([(w['L Foot'][:3, 3] - w['R Foot'][:3, 3]) for w in fr]); tr = fr[-1]['Pelvis'][:3, 3] - fr[0]['Pelvis'][:3, 3]; v = tr[:2] / max(1e-6, np.linalg.norm(tr[:2]))
    if np.linalg.norm(tr[:2]) < .3: fw = nr(fr[0]['Pelvis'][:3, :3]) @ RB['Pelvis'].T @ np.array([0, -1, 0]); v = fw[:2]
    s = g[:, :2] @ v; pk = [i for i in range(1, len(s) - 1) if s[i] >= s[i - 1] and s[i] > s[i + 1] and s[i] > s.max() * .6]; pk = [p for i, p in enumerate(pk) if i == 0 or p - pk[i - 1] > 8]
    if len(pk) < 2:      # already one stride: start it at the peak
        a = int(s.argmax()); print('  one loop of', len(fr)); step = tr; sel = list(range(len(fr))); a = 0; b = len(fr) - 1; rollp = int(s.argmax())
    else: i = max(0, len(pk) // 2 - 1); a, b = pk[i], pk[i + 1]; rollp = 0
    # length of the stride: the pelvis moves, or (if it was taken out) the standing foot slides back under it
    mv = np.linalg.norm((fr[b]['Pelvis'] - fr[a]['Pelvis'])[:2, 3])
    sl = 0
    for i in range(a, b):
        k = 'L' if fr[i]['L Foot'][2, 3] < fr[i]['R Foot'][2, 3] else 'R'; sl += -((fr[i + 1][k + ' Foot'] - fr[i][k + ' Foot'])[:2, 3] @ v)
    print('  cycle', a, b, 'moves', round(mv, 2), 'slides', round(sl, 2)); r = pack(fr, range(a, b + 1), True, 32); r['stride'] = round(float(max(mv, sl)), 3)
    r['roll'] = round(rollp / max(1, b - a), 3); r['time'] = (b - a) / 30; return r
def still(name, a, b, step):
    fr = load(name); return {**pack(fr, range(a, min(b, len(fr)), step), True, 0), 'fps': 30 / step}
out = {'bones': list(SRC)}
for k, f in (('walk', sys.argv[1]), ('run', sys.argv[2]), ('sprint', sys.argv[3]), ('hurt', 'm_walk_bruised')): out[k] = cycle(f)
out['idle'] = still('m_idle_nervous_01', 0, 400, 3); out['look'] = still('m_idle_look_around_01', 0, 300, 3); out['crouch'] = still('m_crouch_idle', 0, 200, 4)
json.dump(out, open('out/anims.json', 'w'), separators=(',', ':')); print({k: (v['n'], v.get('stride'), v.get('time')) for k, v in out.items() if k != 'bones'})
