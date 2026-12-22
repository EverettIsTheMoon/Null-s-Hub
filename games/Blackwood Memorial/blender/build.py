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
  'maw': mat('maw', srgb(0x2a0505), 0.6),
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
def add_finger(target, arm_o, pts, bones, m, falloff=0.008):
    """a finger as its own piece, rooted inside the palm, joined to the arm mesh"""
    g = skin_mesh('fing', pts_nodes(pts), [(i, i + 1) for i in range(len(pts) - 1)])
    g.data.materials.append(M[m]); auto_weights(g, arm_o, bones, falloff=falloff)
    g.select_set(True); target.select_set(True); bpy.context.view_layer.objects.active = target; bpy.ops.object.join(); target.select_set(False)
def pts_nodes(pts): return [(Vector(p), r, r) for p, r in pts]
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
    (f'upperarm.{s}', (X * 0.19, 0, 1.41), (X * 0.47, 0, 1.41), f'shoulder.{s}', False),
    (f'forearm.{s}', (X * 0.47, 0, 1.41), (X * 0.72, 0, 1.41), f'upperarm.{s}', True),
    (f'hand.{s}', (X * 0.72, 0, 1.41), (X * 0.80, 0, 1.41), f'forearm.{s}', True),
    (f'finga.{s}', (X * 0.80, 0, 1.41), (X * 0.84, 0, 1.41), f'hand.{s}', True),
    (f'fingb.{s}', (X * 0.84, 0, 1.41), (X * 0.89, 0, 1.41), f'finga.{s}', True),
    (f'thumb.{s}', (X * 0.745, -0.03, 1.405), (X * 0.80, -0.062, 1.40), f'hand.{s}', False),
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
    sh = node((X * 0.2, 0, 1.405), 0.058); ua = node((X * 0.33, 0, 1.41), 0.05); el = node((X * 0.47, 0, 1.41), 0.04)
    fa = node((X * 0.55, 0, 1.41), 0.042); wr = node((X * 0.715, 0, 1.41), 0.028, 0.023)
    pa = node((X * 0.765, 0, 1.41), 0.036, 0.016); pb = node((X * 0.81, 0, 1.41), 0.037, 0.013)
    E += [(upch, sh), (sh, ua), (ua, el), (el, fa), (fa, wr), (wr, pa), (pa, pb)]
body = skin_mesh('VictimBody', N, E)
# cut the mesh along the hems so the clothes have clean edges
bm = bmesh.new(); bm.from_mesh(body.data)
for co_, no_ in (((0, 0, 0.115), (0, 0, 1)), ((0, 0, 0.985), (0, 0, 1)), ((0, 0, 1.475), (0, 0, 1)), ((0.36, 0, 0), (1, 0, 0)), ((-0.36, 0, 0), (1, 0, 0))):
    bmesh.ops.bisect_plane(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:], plane_co=co_, plane_no=no_)
bm.to_mesh(body.data); bm.free()
def body_mat(c):
    if abs(c.x) > 0.36: return 'skin'
    if c.z < 0.115: return 'shoe'
    if c.z < 0.985: return 'pants'
    if c.z > 1.475 and abs(c.x) < 0.1: return 'skin'
    return 'shirt'
assign_mat_by(body, body_mat)
ARM = ('shoulder', 'upperarm', 'forearm', 'hand', 'finga', 'fingb', 'thumb'); LEG = ('thigh', 'shin', 'foot')
auto_weights(body, varm, ['hips', 'spine', 'chest', 'neck'] + [f'{b}.{s}' for s in 'LR' for b in ARM + LEG], falloff=0.03,
    only=lambda p: 'neck' if p.z > 1.5 and abs(p.x) < 0.09 else None)
# no weights across the middle: the left leg never pulls on the right one
for v in body.data.vertices:
    for g in list(v.groups):
        n = body.vertex_groups[g.group].name
        if '.' in n and ((n.endswith('L') and v.co.x < -0.012) or (n.endswith('R') and v.co.x > 0.012)): body.vertex_groups[n].remove([v.index])
for s, X in (('L', 1), ('R', -1)):
    for q in range(4):
        fy = (q - 1.5) * 0.0165; ln = 0.888 - abs(q - 1.3) * 0.006
        add_finger(body, varm, [((X * 0.77, fy * 0.8, 1.41), 0.0095), ((X * 0.805, fy, 1.41), 0.0098), ((X * 0.84, fy, 1.41), 0.0092), ((X * ln, fy, 1.41), 0.0075)], [f'hand.{s}', f'finga.{s}', f'fingb.{s}'], 'skin')
    add_finger(body, varm, [((X * 0.745, -0.012, 1.408), 0.012), ((X * 0.77, -0.043, 1.404), 0.0115), ((X * 0.80, -0.06, 1.40), 0.0085)], [f'hand.{s}', f'thumb.{s}'], 'skin')
for p in body.data.polygons: p.use_smooth = True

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
mouth = prim('sphere', 'VMouth', (0, -0.099, hz - 0.052), (0.021, 0.007, 0.005), 'maw', r=1, seg=16, rings=10)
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


crush = []
for k in range(26):
    a = random.uniform(0, 6.283); r = random.uniform(0.02, 0.17) ; sz = random.uniform(0.02, 0.05) * (1.25 - r * 3)
    crush.append(prim('sphere', f'c{k}', (math.cos(a) * r, math.sin(a) * r, 0.012), (sz * random.uniform(0.8, 1.6), sz, sz * random.uniform(0.35, 0.8)), random.choice(['flesh', 'blood', 'blood', 'flesh', 'hair']), r=1, seg=9, rings=6, rot=(0, 0, a)))
for k in range(11):
    a = random.uniform(0, 6.283); r = random.uniform(0.04, 0.15)
    crush.append(prim('cone', f's{k}', (math.cos(a) * r, math.sin(a) * r, 0.03), (1, 0.45, 1), 'bone', seg=5, r1=0.018, r2=0.004, d=0.05, rot=(random.uniform(-1.2, 1.2), random.uniform(-1.2, 1.2), a), smooth=False))
for o in crush: o.select_set(True)
bpy.context.view_layer.objects.active = crush[0]; bpy.ops.object.join(); crush = bpy.context.active_object; crush.name = 'Crush'
bpy.ops.object.transform_apply(location=True, rotation=True, scale=True); crush.select_set(False)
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
MB += [('m_body', (0, -0.24, 1.12), (0, -0.34, 1.5), None, False)]
for s, X in (('R', 1), ('L', -1)):
    MB += [(f'm_thigh.{s}', (X * 0.15, -0.22, 1.1), (X * 0.2, 0.06, 0.55), 'm_body', False), (f'm_shin.{s}', (X * 0.2, 0.06, 0.55), (X * 0.2, -0.14, 0.09), f'm_thigh.{s}', True),
           (f'm_foot.{s}', (X * 0.2, -0.14, 0.09), (X * 0.2, 0.06, 0.03), f'm_shin.{s}', True)]
marm = armature('Monster', MB)
# arm and leg meshes: knotted, too long, too thin
for s, X in (('L', -1), ('R', 1)):
    N = []; E = []
    a = node((X * 0.3, -0.15, 1.6), 0.07); b = node((X * 0.37, 0.08, 1.53), 0.058); c = node((X * 0.42, 0.3, 1.45), 0.045)
    c2 = node((X * 0.38, 0.45, 1.44), 0.05); d = node((X * 0.34, 0.6, 1.42), 0.042); e = node((X * 0.3, 0.78, 1.4), 0.03, 0.026); p = node((X * 0.3, 0.84, 1.4), 0.046, 0.02); p2 = node((X * 0.3, 0.895, 1.4), 0.05, 0.017)
    E += [(a, b), (b, c), (c, c2), (c2, d), (d, e), (e, p), (p, p2)]
    arm_o = skin_mesh(f'MArm.{s}', N, E)
    arm_o.data.materials.append(M['mskin'])
    auto_weights(arm_o, marm, [f'm_upper.{s}', f'm_fore.{s}', f'm_hand.{s}'], falloff=0.02)
    for f in range(4):
        A_, B_ = marm.data.bones[f'm_f{f}a.{s}'], marm.data.bones[f'm_f{f}b.{s}']; h_, k_, t_ = A_.head_local, B_.head_local, B_.tail_local
        root_ = Vector((X * 0.3 + (h_.x - X * 0.3) * 0.7, 0.835 if f else 0.81, 1.4))
        add_finger(arm_o, marm, [(root_, 0.014), (h_, 0.0145), (k_, 0.0135), (t_, 0.0095)], [f'm_hand.{s}', f'm_f{f}a.{s}', f'm_f{f}b.{s}'], 'mskin')
    for f in range(4):   # claws
        bn = marm.data.bones[f'm_f{f}b.{s}']; t = bn.tail_local
        cl = prim('cone', f'MClaw{f}.{s}', (t.x, t.y + 0.03, t.z), (1, 1, 1), 'claw', seg=8, r1=0.011, r2=0, d=0.07, rot=(-math.pi / 2, 0, 0))
        bone_parent(cl, marm, f'm_f{f}b.{s}')
for s, X in (('R', 1), ('L', -1)):
    N = []; E = []
    a = node((X * 0.15, -0.22, 1.1), 0.085); a2 = node((X * 0.175, -0.08, 0.83), 0.066); b = node((X * 0.2, 0.06, 0.55), 0.056); b2 = node((X * 0.2, -0.02, 0.4), 0.052)
    c = node((X * 0.2, -0.14, 0.09), 0.036, 0.042); d = node((X * 0.2, -0.03, 0.045), 0.045, 0.03)
    E += [(a, a2), (a2, b), (b, b2), (b2, c), (c, d)]
    for k in range(3):
        t1 = node((X * 0.2 + (k - 1) * 0.042, 0.055, 0.028), 0.02); E.append((d, t1))
    leg = skin_mesh(f'MLeg.{s}', N, E); leg.data.materials.append(M['mskin'])
    auto_weights(leg, marm, [f'm_thigh.{s}', f'm_shin.{s}', f'm_foot.{s}'], falloff=0.03)
    for k in range(3):
        cl = prim('cone', f'MToe{k}.{s}', (X * 0.2 + (k - 1) * 0.045, 0.095, 0.022), (1, 1, 1), 'claw', seg=8, r1=0.014, r2=0, d=0.07, rot=(-math.pi / 2, 0, 0))
        bone_parent(cl, marm, f'm_foot.{s}')
N = []; E = []
q = [node((0, -0.22, 1.0), 0.16, 0.12), node((0, -0.22, 1.1), 0.17, 0.11), node((0, -0.25, 1.22), 0.1, 0.075), node((0, -0.31, 1.4), 0.16, 0.11), node((0, -0.36, 1.58), 0.2, 0.1)]
E += list(zip(q, q[1:])); tor = skin_mesh('MTorso', N, E); tor.data.materials.append(M['mskin']); bone_parent(tor, marm, 'm_body')
for k in range(5):   # ribs under the skin
    for X in (1, -1):
        rb = prim('sphere', f'MRib{k}{X}', (X * 0.075, -0.225 - k * 0.018, 1.3 + k * 0.045), (0.075, 0.018, 0.009), 'mskin', r=1, seg=10, rings=6, rot=(0, X * 0.35, -X * 0.45)); bone_parent(rb, marm, 'm_body')

def empty(name, loc):
    o = link(bpy.data.objects.new(name, None)); o.location = loc; o.empty_display_size = 0.05; return o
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
exec(compile(open('/tmp/claude-0/s/232548558242/scratchpad/blend/more.py').read(), 'more.py', 'exec'))
bpy.ops.wm.save_as_mainfile(filepath='/tmp/claude-0/s/232548558242/scratchpad/blend/kills_base.blend')
print('built')
