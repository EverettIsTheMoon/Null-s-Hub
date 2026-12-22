# Blackwood Memorial kill scene: survivor + monster arms/leg + kill camera.
# Blender coords: Z up, the monster's camera at (0,0,1.95) looking +Y. The survivor stands on +Y facing -Y.
import bpy, bmesh, math, random
from mathutils import Vector, Matrix, Euler, Quaternion

random.seed(7)
bpy.ops.wm.read_factory_settings(use_empty=True)
scn = bpy.context.scene
scn.render.fps = 30

def mat(name, col, rough=0.6, metal=0.0, emit=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value = (*col, 1); b.inputs['Roughness'].default_value = rough; b.inputs['Metallic'].default_value = metal
    if emit: b.inputs['Emission Color'].default_value = (*emit, 1); b.inputs['Emission Strength'].default_value = 1.0
    return m
def srgb(h):
    c = [((h >> s) & 255) / 255 for s in (16, 8, 0)]
    return tuple(x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c)
M = {
  'shirt': mat('shirt', srgb(0xffffff), 0.85), 'pants': mat('pants', srgb(0x2a2f3c), 0.9), 'skin': mat('skin', srgb(0xc9a184), 0.55),
  'shoe': mat('shoe', srgb(0x1b1512), 0.5), 'hair': mat('hair', srgb(0x2a1c12), 0.9), 'eyew': mat('eyew', srgb(0xe8e4dc), 0.3),
  'pupil': mat('pupil', srgb(0x161210), 0.2), 'blood': mat('blood', srgb(0x5a0303), 0.25), 'flesh': mat('flesh', srgb(0x8e1a14), 0.35),
  'bone': mat('bone', srgb(0xe4d8bf), 0.5), 'mskin': mat('mskin', srgb(0x5d5248), 0.75), 'claw': mat('claw', srgb(0x1a1512), 0.3, 0.1),
  'lips': mat('lips', srgb(0x9a5f55), 0.5),
}

def link(o):
    scn.collection.objects.link(o); return o
def skin_mesh(name, nodes, edges, subd=2):
    """nodes: list of (pos, rx, ry). Returns a mesh object made with the Skin modifier (applied)."""
    me = bpy.data.meshes.new(name); me.from_pydata([n[0] for n in nodes], edges, []); me.update()
    o = link(bpy.data.objects.new(name, me))
    sk = o.modifiers.new('skin', 'SKIN'); sk.use_smooth_shade = True
    o.modifiers.new('sub', 'SUBSURF').levels = subd
    for v, n in zip(me.skin_vertices[0].data, nodes): v.radius = (n[1], n[2])
    me.skin_vertices[0].data[0].use_root = True
    bpy.context.view_layer.objects.active = o; o.select_set(True)
    for m in list(o.modifiers): bpy.ops.object.modifier_apply(modifier=m.name)
    o.select_set(False)
    for p in me.polygons: p.use_smooth = True
    return o
def prim(kind, name, loc, scale=(1, 1, 1), m=None, **kw):
    if kind == 'sphere': bpy.ops.mesh.primitive_uv_sphere_add(segments=kw.get('seg', 20), ring_count=kw.get('rings', 14), radius=kw.get('r', 1), location=loc)
    elif kind == 'cone': bpy.ops.mesh.primitive_cone_add(vertices=kw.get('seg', 8), radius1=kw.get('r1', 1), radius2=kw.get('r2', 0), depth=kw.get('d', 1), location=loc)
    elif kind == 'cyl': bpy.ops.mesh.primitive_cylinder_add(vertices=kw.get('seg', 12), radius=kw.get('r', 1), depth=kw.get('d', 1), location=loc)
    elif kind == 'circle': bpy.ops.mesh.primitive_circle_add(vertices=kw.get('seg', 20), radius=kw.get('r', 1), fill_type='NGON', location=loc)
    elif kind == 'cube': bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    o = bpy.context.active_object; o.name = name; o.scale = scale
    if 'rot' in kw: o.rotation_euler = kw['rot']
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    if m: o.data.materials.append(M[m])
    for p in o.data.polygons: p.use_smooth = kw.get('smooth', True)
    o.select_set(False)
    return o
def armature(name, bones, loc=(0, 0, 0)):
    """bones: list of (name, head, tail, parent, connect)."""
    a = bpy.data.armatures.new(name); o = link(bpy.data.objects.new(name, a)); o.location = loc
    bpy.context.view_layer.objects.active = o; bpy.ops.object.mode_set(mode='EDIT')
    for n, h, t, p, c in bones:
        e = a.edit_bones.new(n); e.head = h; e.tail = t; e.roll = 0
        if p: e.parent = a.edit_bones[p]; e.use_connect = c
    bpy.ops.object.mode_set(mode='OBJECT')
    for pb in o.pose.bones: pb.rotation_mode = 'QUATERNION'
    return o
def seg_dist(p, a, b):
    ab = b - a; t = max(0, min(1, (p - a).dot(ab) / max(1e-9, ab.length_squared))); return (a + ab * t - p).length
def auto_weights(mesh_o, arm_o, names, falloff=0.06, only=None):
    """weight each vertex to its nearest bones (distance to the bone segment), blended."""
    bones = [(n, arm_o.data.bones[n].head_local, arm_o.data.bones[n].tail_local) for n in names]
    groups = {n: mesh_o.vertex_groups.new(name=n) for n in names}
    mw = mesh_o.matrix_world; aw_inv = arm_o.matrix_world.inverted()
    for v in mesh_o.data.vertices:
        p = aw_inv @ (mw @ v.co)
        if only:
            n = only(p)
            if n: groups[n].add([v.index], 1.0, 'REPLACE'); continue
        ds = sorted(((seg_dist(p, h, t), n) for n, h, t in bones))[:3]
        w = [(math.exp(-(d - ds[0][0]) / falloff), n) for d, n in ds]
        s = sum(x for x, _ in w)
        for x, n in w:
            if x / s > 0.02: groups[n].add([v.index], x / s, 'REPLACE')
    mod = mesh_o.modifiers.new('arm', 'ARMATURE'); mod.object = arm_o
    mesh_o.parent = arm_o
def bone_parent(o, arm_o, bone):
    """rigidly attach an object to a bone, keeping where it is"""
    mw = o.matrix_world.copy()
    o.parent = arm_o; o.parent_type = 'BONE'; o.parent_bone = bone
    bpy.context.view_layer.update()
    o.matrix_world = mw
def assign_mat_by(o, fn):
    me = o.data
    names = sorted(set(fn(sum((me.vertices[i].co for i in p.vertices), Vector()) / len(p.vertices)) for p in me.polygons))
    for n in names: me.materials.append(M[n])
    idx = {n: i for i, n in enumerate(names)}
    for p in me.polygons:
        c = sum((me.vertices[i].co for i in p.vertices), Vector()) / len(p.vertices); p.material_index = idx[fn(c)]

# ------------------------------------------------------------------ the survivor (built at the origin facing -Y; moved by VictimRoot)
root = link(bpy.data.objects.new('VictimRoot', None)); root.empty_display_size = 0.2
B = [
  ('hips', (0, 0, 0.92), (0, 0, 1.04), None, False),
  ('spine', (0, 0, 1.04), (0, 0, 1.24), 'hips', True),
  ('chest', (0, 0, 1.24), (0, 0, 1.46), 'spine', True),
  ('neck', (0, 0, 1.46), (0, -0.01, 1.57), 'chest', True),
  ('head', (0, -0.01, 1.57), (0, -0.01, 1.8), 'chest', False),
]
for s, X in (('L', 1), ('R', -1)):
  B += [
    (f'shoulder.{s}', (X * 0.04, 0, 1.43), (X * 0.18, 0, 1.42), 'chest', False),
    (f'upperarm.{s}', (X * 0.19, 0, 1.41), (X * 0.235, 0.01, 1.13), f'shoulder.{s}', False),
    (f'forearm.{s}', (X * 0.235, 0.01, 1.13), (X * 0.255, -0.02, 0.88), f'upperarm.{s}', True),
    (f'hand.{s}', (X * 0.255, -0.02, 0.88), (X * 0.262, -0.03, 0.77), f'forearm.{s}', True),
    (f'thigh.{s}', (X * 0.1, 0, 0.92), (X * 0.1, -0.01, 0.5), 'hips', False),
    (f'shin.{s}', (X * 0.1, -0.01, 0.5), (X * 0.1, 0.01, 0.09), f'thigh.{s}', True),
    (f'foot.{s}', (X * 0.1, 0.01, 0.09), (X * 0.1, -0.13, 0.03), f'shin.{s}', True),
  ]
# the spine that comes out with the head: hangs from the base of the skull down inside the body
prev = 'head'
for k in range(13):
    z0 = 1.56 - k * 0.05
    B.append((f'vert{k}', (0, 0.035, z0), (0, 0.035, z0 - 0.05), prev, k > 0)); prev = f'vert{k}'
varm = armature('Victim', B); varm.parent = root

N = []; E = []
def node(p, rx, ry=None): N.append((Vector(p), rx, ry if ry else rx)); return len(N) - 1
hips = node((0, 0.0, 0.93), 0.155, 0.105); waist = node((0, 0.005, 1.06), 0.135, 0.095); chest = node((0, 0, 1.25), 0.165, 0.105)
upch = node((0, 0.005, 1.4), 0.17, 0.095); nb = node((0, 0.0, 1.49), 0.055); nt = node((0, -0.005, 1.575), 0.05)
E += [(hips, waist), (waist, chest), (chest, upch), (upch, nb), (nb, nt)]
for X in (1, -1):
    hj = node((X * 0.095, 0, 0.88), 0.085); kn = node((X * 0.1, -0.012, 0.5), 0.058); an = node((X * 0.1, 0.01, 0.1), 0.042)
    heel = node((X * 0.1, 0.03, 0.05), 0.042, 0.035); toe = node((X * 0.1, -0.13, 0.04), 0.042, 0.03)
    E += [(hips, hj), (hj, kn), (kn, an), (an, heel), (heel, toe)]
    sh = node((X * 0.195, 0, 1.405), 0.06); el = node((X * 0.235, 0.01, 1.13), 0.044); wr = node((X * 0.255, -0.02, 0.885), 0.033)
    pa = node((X * 0.26, -0.028, 0.82), 0.038, 0.017); fi = node((X * 0.262, -0.033, 0.755), 0.028, 0.013)
    E += [(upch, sh), (sh, el), (el, wr), (wr, pa), (pa, fi)]
body = skin_mesh('VictimBody', N, E)
def body_mat(c):
    if c.z < 0.11: return 'shoe'
    if c.z < 0.97 and abs(c.x) < 0.2: return 'pants'
    if c.z > 1.47: return 'skin'
    if abs(c.x) > 0.2 and c.z < 1.2: return 'skin'
    return 'shirt'
assign_mat_by(body, body_mat)
auto_weights(body, varm, ['hips', 'spine', 'chest', 'neck'] + [f'{b}.{s}' for s in 'LR' for b in ('shoulder', 'upperarm', 'forearm', 'hand', 'thigh', 'shin', 'foot')], falloff=0.035, only=lambda p: 'neck' if p.z > 1.5 and abs(p.x) < 0.09 else None)

# head and face: rigid on the head bone so it can be torn off
hz = 1.675
head = prim('sphere', 'VHead', (0, -0.005, hz), (0.093, 0.105, 0.118), 'skin', r=1, seg=28, rings=20)
jaw = prim('sphere', 'VJaw', (0, -0.03, hz - 0.06), (0.07, 0.07, 0.055), 'skin', r=1, seg=20, rings=12)
nose = prim('sphere', 'VNose', (0, -0.108, hz + 0.0), (0.016, 0.022, 0.028), 'skin', r=1, seg=12, rings=8)
eyes = []
for s, X in (('L', 1), ('R', -1)):
    e = prim('sphere', f'VEye.{s}', (X * 0.036, -0.088, hz + 0.022), (0.017, 0.012, 0.014), 'eyew', r=1, seg=14, rings=10)
    p_ = prim('sphere', f'VPupil.{s}', (X * 0.036, -0.1, hz + 0.022), (0.008, 0.004, 0.008), 'pupil', r=1, seg=10, rings=8)
    br = prim('cube', f'VBrow.{s}', (X * 0.036, -0.1, hz + 0.045), (0.03, 0.008, 0.007), 'hair', rot=(0, X * 0.15, 0))
    ear = prim('sphere', f'VEar.{s}', (X * 0.094, 0.0, hz + 0.0), (0.012, 0.022, 0.032), 'skin', r=1, seg=10, rings=8)
    # what is left after the claws: a ragged red socket, and the blood running down the cheek
    so = prim('sphere', f'VSocket.{s}', (X * 0.036, -0.092, hz + 0.022), (0.02, 0.012, 0.017), 'blood', r=1, seg=12, rings=8)
    tr = prim('cube', f'VTear.{s}', (X * 0.038, -0.099, hz - 0.02), (0.012, 0.004, 0.075), 'blood')
    tr.data.transform(Matrix.Translation((0, 0, -0.035))); tr.location.z += 0.035
    eyes += [e, p_, br, ear, so, tr]
mouth = prim('cube', 'VMouth', (0, -0.096, hz - 0.045), (0.035, 0.008, 0.008), 'lips')
hair = prim('sphere', 'VHair', (0, 0.006, hz + 0.012), (0.1, 0.113, 0.118), 'hair', r=1, seg=28, rings=20)
bm = bmesh.new(); bm.from_mesh(hair.data)
cut = [v for v in bm.verts if v.co.z < -0.02 * 1 + (0.06 if v.co.y < 0 else -0.06) or (v.co.y < -0.06 and v.co.z < 0.045)]
bmesh.ops.delete(bm, geom=cut, context='VERTS'); bm.to_mesh(hair.data); bm.free()
sol = hair.modifiers.new('sol', 'SOLIDIFY'); sol.thickness = 0.012
bpy.context.view_layer.objects.active = hair; bpy.ops.object.modifier_apply(modifier='sol')
# stumps for the spine rip
hstump = prim('sphere', 'VHeadStump', (0, 0.0, 1.575), (0.05, 0.05, 0.02), 'flesh', r=1, seg=14, rings=8)
nstump = prim('sphere', 'VNeckStump', (0, -0.005, 1.618), (0.052, 0.052, 0.018), 'flesh', r=1, seg=14, rings=8)
mblood = prim('cube', 'VMouthBlood', (0, -0.1, hz - 0.05), (0.02, 0.005, 0.07), 'blood')
mblood.data.transform(Matrix.Translation((0, 0, -0.035)))
for o in [head, jaw, nose, mouth, hair, hstump, mblood] + eyes: bone_parent(o, varm, 'head')
bone_parent(nstump, varm, 'neck')
# vertebrae, ribs of gristle, torn strands
for k in range(13):
    z0 = 1.56 - k * 0.05 - 0.025
    w = 0.026 - k * 0.0006
    v = prim('cyl', f'VVert{k}', (0, 0.035, z0), (w, w, 0.03), 'bone', seg=10, r=1, d=1)
    pr = prim('cube', f'VVertP{k}', (0, 0.058, z0 - 0.004), (0.01, 0.022, 0.014), 'bone', rot=(0.5, 0, 0))
    tr = prim('cube', f'VVertT{k}', (0, 0.04, z0), (0.07, 0.009, 0.009), 'bone')
    parts = [v, pr, tr]
    if k % 2 == 0: parts.append(prim('sphere', f'VGore{k}', (random.uniform(-0.015, 0.015), 0.02, z0 - 0.01), (0.022, 0.02, 0.018), 'flesh', r=1, seg=8, rings=6))
    for o in parts: bone_parent(o, varm, f'vert{k}')
# a flashlight in the right hand
fl = prim('cyl', 'VFlashlight', (-0.262, -0.05, 0.8), (0.018, 0.018, 0.16), 'claw', seg=10, r=1, d=1, rot=(math.pi / 2, 0, 0))
bone_parent(fl, varm, 'hand.R')
root.location = (0, 1.4, 0)

# ------------------------------------------------------------------ the monster: two arms and a leg, from the camera
MB = []
for s, X in (('L', -1), ('R', 1)):
    MB += [
      (f'm_upper.{s}', (X * 0.3, -0.15, 1.6), (X * 0.42, 0.3, 1.45), None, False),
      (f'm_fore.{s}', (X * 0.42, 0.3, 1.45), (X * 0.3, 0.78, 1.4), f'm_upper.{s}', True),
      (f'm_hand.{s}', (X * 0.3, 0.78, 1.4), (X * 0.3, 0.89, 1.4), f'm_fore.{s}', True),
    ]
    for f in range(4):
        fx = X * 0.3 + (f - 1.5) * 0.028 * (1 if X > 0 else -1)
        if f == 0:   # thumb
            MB += [(f'm_f{f}a.{s}', (X * 0.3 - X * 0.035, 0.83, 1.38), (X * 0.3 - X * 0.06, 0.89, 1.37), f'm_hand.{s}', False),
                   (f'm_f{f}b.{s}', (X * 0.3 - X * 0.06, 0.89, 1.37), (X * 0.3 - X * 0.07, 0.95, 1.37), f'm_f{f}a.{s}', True)]
        else:
            MB += [(f'm_f{f}a.{s}', (fx, 0.89, 1.4), (fx, 0.97, 1.4), f'm_hand.{s}', False),
                   (f'm_f{f}b.{s}', (fx, 0.97, 1.4), (fx, 1.05, 1.4), f'm_f{f}a.{s}', True)]
for s, X in (('R', 1), ('L', -1)):
    MB += [(f'm_thigh.{s}', (X * 0.2, -0.05, 1.15), (X * 0.26, 0.3, 0.6), None, False), (f'm_shin.{s}', (X * 0.26, 0.3, 0.6), (X * 0.27, 0.25, 0.06), f'm_thigh.{s}', True),
           (f'm_foot.{s}', (X * 0.27, 0.25, 0.06), (X * 0.27, 0.45, 0.01), f'm_shin.{s}', True)]
marm = armature('Monster', MB)
# arm and leg meshes: knotted, too long, too thin
for s, X in (('L', -1), ('R', 1)):
    N = []; E = []
    a = node((X * 0.3, -0.15, 1.6), 0.07); b = node((X * 0.37, 0.08, 1.53), 0.058); c = node((X * 0.42, 0.3, 1.45), 0.045)
    c2 = node((X * 0.38, 0.45, 1.44), 0.05); d = node((X * 0.34, 0.6, 1.42), 0.042); e = node((X * 0.3, 0.78, 1.4), 0.03, 0.026); p = node((X * 0.3, 0.85, 1.4), 0.048, 0.02)
    E += [(a, b), (b, c), (c, c2), (c2, d), (d, e), (e, p)]
    fingers = []
    for f in range(4):
        if f == 0: q1 = node((X * 0.3 - X * 0.06, 0.89, 1.37), 0.014); q2 = node((X * 0.3 - X * 0.07, 0.95, 1.37), 0.011)
        else:
            fx = X * 0.3 + (f - 1.5) * 0.028 * (1 if X > 0 else -1)
            q1 = node((fx, 0.97, 1.4), 0.013); q2 = node((fx, 1.05, 1.4), 0.01)
        E += [(p, q1), (q1, q2)]
    arm_o = skin_mesh(f'MArm.{s}', N, E)
    arm_o.data.materials.append(M['mskin'])
    names = [f'm_upper.{s}', f'm_fore.{s}', f'm_hand.{s}'] + [f'm_f{f}{k}.{s}' for f in range(4) for k in 'ab']
    auto_weights(arm_o, marm, names, falloff=0.02)
    for f in range(4):   # claws
        bn = marm.data.bones[f'm_f{f}b.{s}']; t = bn.tail_local
        cl = prim('cone', f'MClaw{f}.{s}', (t.x, t.y + 0.03, t.z), (1, 1, 1), 'claw', seg=8, r1=0.011, r2=0, d=0.07, rot=(-math.pi / 2, 0, 0))
        bone_parent(cl, marm, f'm_f{f}b.{s}')
for s, X in (('R', 1), ('L', -1)):
    N = []; E = []
    a = node((X * 0.2, -0.05, 1.15), 0.075); b = node((X * 0.26, 0.3, 0.6), 0.058); c = node((X * 0.27, 0.25, 0.06), 0.055); d = node((X * 0.27, 0.36, 0.03), 0.06, 0.03); e = node((X * 0.27, 0.46, 0.025), 0.05, 0.022)
    E += [(a, b), (b, c), (c, d), (d, e)]
    leg = skin_mesh(f'MLeg.{s}', N, E); leg.data.materials.append(M['mskin'])
    auto_weights(leg, marm, [f'm_thigh.{s}', f'm_shin.{s}', f'm_foot.{s}'], falloff=0.03)
    for k in range(3):
        cl = prim('cone', f'MToe{k}.{s}', (X * 0.27 + (k - 1) * 0.035, 0.52, 0.025), (1, 1, 1), 'claw', seg=8, r1=0.016, r2=0, d=0.1, rot=(-math.pi / 2, 0, 0))
        bone_parent(cl, marm, f'm_foot.{s}')

# IK targets for the monster's limbs
def empty(name, loc):
    o = link(bpy.data.objects.new(name, None)); o.location = loc; o.empty_display_size = 0.05; return o
for s, X in (('L', -1), ('R', 1)):
    t = empty(f'ik_hand.{s}', (X * 0.3, 0.78, 1.4)); pl = empty(f'pole.{s}', (X * 1.4, 0.2, 0.9))
    c = marm.pose.bones[f'm_fore.{s}'].constraints.new('IK'); c.target = t; c.pole_target = pl; c.chain_count = 2; c.pole_angle = 0
    # the hand keeps the target's orientation
    cr = marm.pose.bones[f'm_hand.{s}'].constraints.new('COPY_ROTATION'); cr.target = t
for s, X in (('R', 1), ('L', -1)):
    t = empty(f'ik_foot.{s}', (X * 0.27, 0.25, 0.06)); pl = empty(f'pole_leg.{s}', (X * 0.35, 1.5, 0.9))
    c = marm.pose.bones[f'm_shin.{s}'].constraints.new('IK'); c.target = t; c.pole_target = pl; c.chain_count = 2; c.pole_angle = 0
    cr = marm.pose.bones[f'm_foot.{s}'].constraints.new('COPY_ROTATION'); cr.target = t

for s, X in (('L', 1), ('R', -1)):
    t = empty(f'v_ik.{s}', (X * 0.26, -0.03, 0.88)); pl = empty(f'v_pole.{s}', (X * 0.8, 0.6, 1.0))
    c = varm.pose.bones[f'forearm.{s}'].constraints.new('IK'); c.name = 'IK'; c.target = t; c.pole_target = pl; c.chain_count = 2; c.influence = 0
# ------------------------------------------------------------------ camera, a floor and a wall to judge it against, a light like the flashlight
cam = bpy.data.cameras.new('KillCam'); cam.lens_unit = 'FOV'; cam.angle_y = math.radians(72); cam.sensor_fit = 'VERTICAL'
mroot = link(bpy.data.objects.new('MonsterRoot', None))
co = link(bpy.data.objects.new('KillCam', cam)); co.location = (0, 0, 1.95); co.rotation_euler = (math.radians(88), 0, 0); co.parent = mroot
marm.parent = mroot
scn.camera = co
bpy.context.view_layer.update()
fx = {}
for n, bone, off in (('fx_neck', 'neck', (0, 0, 0.1)), ('fx_head', 'head', (0, -0.05, 0.05)), ('fx_eye.L', 'head', (0.036, -0.1, 0.1)), ('fx_eye.R', 'head', (-0.036, -0.1, 0.1)),
                     ('fx_mouth', 'head', (0, -0.1, 0.06)), ('fx_chest', 'chest', (0, -0.08, 0.1)), ('fx_spine', 'vert12', (0, 0, 0.0))):
    e = empty(n, (0, 0, 0)); b = varm.data.bones[bone]; e.location = varm.matrix_world @ (b.head_local + Vector(off)) if bone != 'vert12' else varm.matrix_world @ b.tail_local
    bpy.context.view_layer.update()
    bone_parent(e, varm, bone); fx[n] = e
bpy.ops.wm.save_as_mainfile(filepath='/tmp/claude-0/s/232548558242/scratchpad/blend/kills_base.blend')
print('built')
