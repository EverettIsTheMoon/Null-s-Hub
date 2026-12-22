# ------------------------------------------------------------------ parts for the second set of kills (runs at the end of build.py)
from mathutils.bvhtree import BVHTree
random.seed(21)
M['gut'] = mat('gut', srgb(0x8a3f36), 0.3); M['heart'] = mat('heart', srgb(0x6a0f0d), 0.28); M['fang'] = mat('fang', srgb(0xb9a67c), 0.35); M['gum'] = mat('gum', srgb(0x38100e), 0.35)
def mesh_copy(o, name):
    me = o.data.copy(); me.transform(o.matrix_world); c = link(bpy.data.objects.new(name, me)); return c
def boolean(o, cut, op):
    m = o.modifiers.new('b', 'BOOLEAN'); m.operation = op; m.solver = 'EXACT'; m.object = cut; bpy.context.view_layer.objects.active = o; bpy.ops.object.modifier_apply(modifier='b')
def drop(*os):
    for o in os: bpy.data.objects.remove(o, do_unlink=True)
def join(os, name):
    for o in bpy.context.selected_objects: o.select_set(False)
    for o in os: o.select_set(True)
    bpy.context.view_layer.objects.active = os[0]; bpy.ops.object.join(); o = bpy.context.active_object; o.name = name; o.select_set(False)
    bpy.ops.object.select_all(action='DESELECT'); return o
def origin(o, p):
    p = Vector(p); mw = o.matrix_world.copy(); o.data.transform(mw); o.matrix_world = Matrix.Identity(4); o.data.transform(Matrix.Translation(-p)); o.location = p; bpy.context.view_layer.update()
def inside(p, c, r, k=0.97): return Vector(((p.x - c[0]) / r[0], (p.y - c[1]) / r[1], (p.z - c[2]) / r[2])).length < k
def tube(name, pts, m): o = skin_mesh(name, pts_nodes(pts), [(i, i + 1) for i in range(len(pts) - 1)]); o.data.materials.append(M[m]); return o
def lumps(name, c, spread, n, size, ms, squash=1):
    r = []
    for k in range(n):
        p = Vector(c) + Vector([random.uniform(-1, 1) * s for s in spread]); z = size * random.uniform(.6, 1.35)
        r.append(prim('sphere', f'{name}{k}', p, (z * random.uniform(.8, 1.5), z, z * squash * random.uniform(.7, 1.1)), random.choice(ms), r=1, seg=9, rings=6, rot=(random.uniform(0, 3), random.uniform(0, 3), 0)))
    return r
def smooth(o, on=True):
    for p in o.data.polygons: p.use_smooth = on

# ---- the head with a real mouth: skull half and a jaw that opens
HB, HRr = (0, -0.005, hz), (0.093, 0.105, 0.118); JB, JRr = (0, -0.03, hz - 0.06), (0.07, 0.07, 0.055); LIPZ = hz - 0.052
whole = mesh_copy(head, 'w1'); j2 = mesh_copy(jaw, 'w2'); boolean(whole, j2, 'UNION')
box = prim('cube', 'bx', (0, -0.2 + 0.012, LIPZ - 0.2), (0.6, 0.4, 0.4), 'flesh', smooth=False)
hu = mesh_copy(whole, 'VHeadU'); boolean(hu, box, 'DIFFERENCE')
jw = mesh_copy(whole, 'JRJaw'); boolean(jw, box, 'INTERSECT')
cav = prim('sphere', 'cv', (0, -0.018, LIPZ + 0.004), (0.054, 0.062, 0.044), 'flesh', r=1, seg=20, rings=14); boolean(jw, cav, 'DIFFERENCE')
cav2 = prim('sphere', 'cv2', (0, -0.012, LIPZ), (0.05, 0.056, 0.03), 'flesh', r=1, seg=20, rings=14); boolean(hu, cav2, 'DIFFERENCE')
for o in (hu, jw):
    me = o.data; me.materials.clear(); me.materials.append(M['skin']); me.materials.append(M['flesh'])
    for p in me.polygons: p.material_index = 1 if inside(p.center, HB, HRr, .955) and inside(p.center, JB, JRr, .955) or (inside(p.center, HB, HRr, .955) and not inside(p.center, JB, JRr, 1.02)) or (inside(p.center, JB, JRr, .955) and not inside(p.center, HB, HRr, 1.02)) else 0; p.use_smooth = True
    m_ = o.modifiers.new('es', 'EDGE_SPLIT'); m_.split_angle = math.radians(38); bpy.context.view_layer.objects.active = o; bpy.ops.object.modifier_apply(modifier='es')
drop(whole, j2, box, cav, cav2)
def arc(rx, ry, a): return Vector((rx * math.sin(a), -0.028 - ry * math.cos(a), 0))
up, lo = [], []
for k in range(12):
    a = math.radians(-78 + k * 156 / 11); w = 0.0062 if 3 < k < 8 else 0.0056
    for lst, z, s in ((up, LIPZ - 0.001, 1), (lo, LIPZ - 0.001, -1)):
        p = arc(0.055, 0.058, a) + Vector((0, 0, z + s * 0.004))
        lst.append(prim('cube', 't', p, (w * 2, 0.007, 0.016), 'bone', rot=(random.uniform(-.1, .1), random.uniform(-.08, .08), a), smooth=False))
for lst, z in ((up, LIPZ + 0.0035), (lo, LIPZ - 0.0035)):
    pts = []
    for k in range(9):
        a = math.radians(-46 + k * 11.5); q = arc(0.078, 0.073, a); q.z = z; o_ = hu if lst is up else jw
        ok, l, n, _ = o_.closest_point_on_mesh(o_.matrix_world.inverted() @ q); pts.append((Vector((l.x, l.y, z)), 0.0034 + 0.002 * math.sin(math.pi * k / 8)))
    lst.append(tube('lip', pts, 'lips'))
throat = prim('sphere', 'th', (0, 0.012, LIPZ - 0.02), (0.03, 0.006, 0.026), 'maw', r=1, seg=14, rings=8)
tat = []      # torn cheek, left on the skull once the jaw is gone
for X in (1, -1):
    for k in range(4):
        y = -0.062 + k * 0.02; x = X * 0.093 * math.sqrt(max(0, 1 - ((y + .005) / .105) ** 2 - (.052 / .118) ** 2)) * .97; ln = random.uniform(0.016, 0.04)
        tat.append(prim('cone', 'tt', (x, y, LIPZ - ln / 2 + .004), (1.0, .45, 1), random.choice(['skin', 'flesh', 'flesh']), seg=6, r1=0.002, r2=0.011, d=ln, rot=(random.uniform(-.3, .3), X * -.12, math.pi / 2)))
hu = join([hu] + up + [throat], 'VHeadU'); jw = join([jw] + lo, 'JRJaw'); tat = join(tat, 'VTatter'); origin(tat, (0, -0.03, LIPZ)); origin(jw, (0, 0.004, LIPZ + 0.012))
rag = lumps('rg', (0, 0.006, LIPZ - 0.012), (0.055, 0.006, 0.012), 12, 0.009, ['flesh', 'blood']); rag = join(rag, 'JRRag'); origin(rag, (0, 0.004, LIPZ + 0.012))      # torn meat at the hinge end of the jaw
tg = tube('Tongue', [((0, 0.006, 0), 0.018), ((0, -0.03, 0.004), 0.021), ((0, -0.062, 0.002), 0.019), ((0, -0.088, -0.002), 0.011)], 'heart'); tg.scale = (1.15, 1, .55); bpy.ops.object.select_all(action='DESELECT')
bpy.context.view_layer.objects.active = tg; tg.select_set(True); bpy.ops.object.transform_apply(location=False, rotation=False, scale=True); tg.select_set(False)
for o in (hu, tat): bone_parent(o, varm, 'head')

# ---- blood that soaks the shirt, laid on the real chest
def person_tree(sel, D='/tmp/claude-0/s/232548558242/scratchpad/rb/out/1.npz'):
    """a real survivor's surface in the rest pose, for the grips and the wounds to lie on"""
    import numpy as np
    z = np.load(D); p, ix, pt, g = z['pos'], z['ix'].reshape(-1, 3).astype(int), z['part'], z['groups'] // 3; k = np.arange(len(ix)); t = pt[ix[:, 0]]; ok = (k < g[0] + g[1]) & (t >= 2 if sel == 'head' else t < 2)
    return BVHTree.FromPolygons([Vector(map(float, v)) for v in p], [tuple(map(int, f)) for f in ix[ok]])
bvt = person_tree('body')
def on_body(x, z, back=False, y0=None): h = bvt.ray_cast(Vector((x, 1 if back else -1, z)), Vector((0, -1 if back else 1, 0))); return h[0], h[1]
def stain(name, edge, z1, z0, bone, lift=0.004, m='blood'):
    """edge(t) -> half widths (left, right) from the top (t=0) down to the ragged bottom"""
    vs, fs = [], []; NU, NT = 25, 22
    for i in range(NT + 1):
        t = i / NT; a, b = edge(t)
        for j in range(NU):
            u = j / (NU - 1); x = -a + (a + b) * u; hem = (.5 + .5 * math.sin(u * 23 + 1.3) * math.cos(u * 9.1 + .4)) * .62; z = z1 + (z0 - z1) * t * (1 - hem * t); p, n = on_body(x, z); vs.append(p + n * lift)
    for i in range(NT):
        for j in range(NU - 1): a = i * NU + j; fs.append((a, a + 1, a + NU + 1, a + NU))
    me = bpy.data.meshes.new(name); me.from_pydata(vs, [], fs); me.materials.append(M[m]); o = link(bpy.data.objects.new(name, me)); smooth(o)
    bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); f0 = bm.faces[:][5]; f0.normal_update()
    if f0.normal.y > 0: bmesh.ops.reverse_faces(bm, faces=bm.faces)
    bm.to_mesh(me); bm.free(); return o
bib = stain('VBib', lambda t: (.045 + .03 * math.sin(math.pi * min(1, t * 1.02)) ** .7, .042 + .034 * math.sin(math.pi * min(1, t * 1.0)) ** .7), 1.485, 1.22, 'chest'); origin(bib, (0, -0.09, 1.485)); bone_parent(bib, varm, 'chest')
bib2 = stain('VBibLow', lambda t: (.066 - .012 * t, .064 - .010 * t), 1.37, 1.05, 'spine', .0055); origin(bib2, (0, -0.09, 1.37)); bone_parent(bib2, varm, 'spine')

# ---- the hole in the chest, and the heart
HX, HZ = 0.035, 1.315; hp, hn = on_body(HX, HZ)
hole = [prim('sphere', 'ho', hp - hn * .001, (0.05, 0.006, 0.047), 'maw', r=1, seg=18, rings=8)]
for k in range(70):      # torn cloth and meat round the edge: no two alike, and not in a ring
    a = random.uniform(0, 6.283); r = random.gauss(.045, .006) + .008 * math.sin(a * 3 + 1); p, n = on_body(HX + math.cos(a) * r, HZ + math.sin(a) * r)
    hole.append(prim('sphere', 'hr', p + n * random.uniform(-.004, .003), (random.uniform(.003, .010), random.uniform(.003, .007), random.uniform(.004, .013)), random.choice(['flesh', 'flesh', 'blood', 'maw']), r=1, seg=7, rings=5, rot=(random.uniform(-.6, .6), a, random.uniform(-.6, .6))))
for k, (a, l) in enumerate(((.3, .032), (2.7, .036), (3.5, .028), (5.9, .03), (1.2, .02))):      # rib ends
    p, n = on_body(HX + math.cos(a) * .046, HZ + math.sin(a) * .046); d_ = Vector((-math.cos(a), -.75, -math.sin(a) * .6)).normalized(); q = d_.to_track_quat('Z', 'Y').to_euler()
    hole.append(prim('cone', 'hb', p + d_ * l * .4, (1, .6, 1), 'bone', seg=6, r1=.0085, r2=.003, d=l, rot=tuple(q), smooth=False))
hole = join(hole, 'VHole'); origin(hole, hp); bone_parent(hole, varm, 'chest')
soak = stain('VSoak', lambda t: (.03 + .035 * math.sin(math.pi * min(1, t * 1.1)) ** .6 - HX * .0 + (-HX * 1), .03 + .035 * math.sin(math.pi * min(1, t * 1.1)) ** .6 + HX), 1.30, 1.17, 'chest', .0045); origin(soak, (HX, -0.1, 1.30)); bone_parent(soak, varm, 'chest')
soak2 = stain('VSoakLow', lambda t: (.046 - .010 * t - HX, .046 - .008 * t + HX), 1.25, 1.04, 'spine', .0055); origin(soak2, (HX, -0.1, 1.25)); bone_parent(soak2, varm, 'spine')
H_ = [tube('h', [((0, 0, .02), .034), ((.004, 0, -.012), .037), ((.014, -.004, -.042), .025), ((.02, -.006, -.06), .010)], 'heart'),
      prim('sphere', 'h2', (-.026, .002, .012), (.022, .024, .03), 'heart', r=1, seg=14, rings=10), prim('sphere', 'h3', (.018, .006, .03), (.022, .02, .02), 'heart', r=1, seg=14, rings=10),
      tube('h4', [((-.004, 0, .03), .012), ((-.006, 0, .06), .012), ((.006, .002, .078), .011), ((.024, .004, .074), .010), ((.03, .004, .06), .009)], 'flesh'), tube('h5', [((.012, -.012, .03), .011), ((.008, -.02, .055), .010), ((-.012, -.02, .07), .009)], 'gut'),
      tube('h6', [((-.028, .004, .03), .008), ((-.032, .006, .066), .008)], 'maw')]
for p0, p1, p2 in (((-.004, -.0365, .01), (.006, -.04, -.02), (.014, -.031, -.045)), ((.006, -.039, -.012), (.024, -.032, -.022), (.03, -.02, -.035)), ((-.002, -.038, -.0), (-.018, -.034, -.014), (-.02, -.026, -.03))):
    H_.append(tube('hv', [(p0, .0028), (p1, .0032), (p2, .002)], 'gut'))
heart = join(H_, 'Heart')
mush = join(lumps('ms', (0, 0, 0), (.03, .03, .035), 16, .017, ['heart', 'flesh', 'blood', 'gut']), 'HeartMush')
for k in range(0): pass

# ---- the body in two halves
CUT = 1.055
halves = {}
for nm, keep in (('VictimTop', 1), ('VictimBot', -1)):
    me = body.data.copy(); o = link(bpy.data.objects.new(nm, me))
    for g in body.vertex_groups: o.vertex_groups.new(name=g.name)
    bm = bmesh.new(); bm.from_mesh(me); mi = len(me.materials)
    bmesh.ops.bisect_plane(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:], plane_co=(0, 0, CUT), plane_no=(0, 0, 1), clear_inner=keep > 0, clear_outer=keep < 0)
    dl = bm.verts.layers.deform.active; rim = [v for v in bm.verts if abs(v.co.z - CUT) < 1e-5]; hipg, spg, chg = (body.vertex_groups[n].index for n in ('hips', 'spine', 'chest'))
    for v in bm.verts:      # each half only listens to its own bones
        if keep > 0 and v.co.z < 1.5 and abs(v.co.x) < .3:
            w = v[dl].get(hipg, 0) + v[dl].get(spg, 0)
            if hipg in v[dl]: del v[dl][hipg]
            for X in 'LR':
                t_ = body.vertex_groups['thigh.' + X].index
                if t_ in v[dl]: w += v[dl][t_]; del v[dl][t_]
            if w: v[dl][spg] = w
        if keep < 0:
            w = sum(v[dl].get(g, 0) for g in (hipg, spg, chg))
            for g in (spg, chg):
                if g in v[dl]: del v[dl][g]
            if w: v[dl][hipg] = w
    for v in rim: a = math.atan2(v.co.y, v.co.x); v.co.z -= keep * (.012 + .022 * (.5 + .5 * math.sin(a * 5 + 1)) * (.5 + .5 * math.sin(a * 11.3)))      # a torn hem
    ed = [e for e in bm.edges if e.is_boundary and all(v in rim for v in e.verts)]
    r = bmesh.ops.contextual_create(bm, geom=ed)
    if not r['faces']: r = bmesh.ops.triangle_fill(bm, edges=ed, use_beauty=True); r['faces'] = [g for g in r['geom'] if isinstance(g, bmesh.types.BMFace)]
    for f in r['faces']: f.material_index = mi; f.smooth = False
    bm.to_mesh(me); bm.free(); me.materials.append(M['flesh']); print(nm, 'cap faces', len(r['faces']), 'rim', len(rim))
    md = o.modifiers.new('arm', 'ARMATURE'); md.object = varm; o.parent = varm; halves[nm] = o
for nm, bone, s in (('VStumpT', 'spine', -1), ('VStumpB', 'hips', 1)):
    L_ = lumps('st', (0, .0, CUT + s * .012), (.095, .055, .012), 26, .024, ['flesh', 'gut', 'blood', 'flesh', 'heart'])
    for k in range(4 if s < 0 else 2): z = CUT + s * (.016 + k * .03); L_ += [prim('cyl', 'sb', (random.uniform(-.004, .004), .05, z), (.021, .021, .024), 'bone', seg=9, r=1, d=1), prim('cube', 'sp', (0, .05, z), (.056, .01, .009), 'bone', smooth=False)]
    for k in range(9): a = k / 9 * 6.283; ln = random.uniform(.03, .075); L_.append(prim('cone', 'sk', (.125 * math.cos(a), .082 * math.sin(a), CUT + s * (ln / 2 + .005)), (1, .4, 1), random.choice(['skin', 'flesh', 'flesh']), seg=6, r1=.014 if s > 0 else .002, r2=.002 if s > 0 else .014, d=ln, rot=(0, 0, a + math.pi / 2)))
    o = join(L_, nm); origin(o, (0, 0, CUT)); bone_parent(o, varm, bone)

# ---- guts: loose ropes with their own bones
GN, GSEG = (9, 9, 8, 7), .062; GB = []
for r, n in enumerate(GN):
    for k in range(n): GB.append((f'gut{r}_{k}', (3 + r * .3, 0, 2 - k * GSEG), (3 + r * .3, 0, 2 - (k + 1) * GSEG), None, False))
garm = armature('Guts', GB); gm = []
for r, n in enumerate(GN):
    pts = []
    for k in range(n * 3 + 1): t = k / 3; pts.append(((3 + r * .3 + .011 * math.sin(k * 1.5), .011 * math.cos(k * 1.2), 2 - t * GSEG), (.0265 if k % 3 == 1 else .0185) * (1 - .25 * (k == n * 3)) * (1 if r != 2 else .72)))
    o = tube(f'gt{r}', pts, 'gut' if r != 2 else 'heart'); auto_weights(o, garm, [f'gut{r}_{k}' for k in range(n)], falloff=.018); gm.append(o)
gm = join(gm, 'GutMesh')

# ---- the bite: a wound in the neck, the chunk that came out of it, and your own teeth
w0 = Vector((-.047, -.022, 1.512)); wn = Vector((-.8, -.55, .12)).normalized(); nc = Vector((0, -.002, 1.512)); hit = bvt.ray_cast(nc + wn * .3, -wn); w0 = hit[0]; q_ = wn.to_track_quat('Z', 'Y').to_matrix().to_4x4()
B_ = [prim('sphere', 'b0', (0, 0, 0), (.032, .043, .008), 'maw', r=1, seg=16, rings=8)]
for k in range(16): a = k / 16 * 6.283; B_.append(prim('sphere', 'b1', (.031 * math.cos(a), .041 * math.sin(a), .001), (random.uniform(.006, .012), random.uniform(.007, .012), .008), random.choice(['flesh', 'flesh', 'blood', 'skin']), r=1, seg=8, rings=6))
B_ += [prim('sphere', 'b2', (random.uniform(-.018, .018), random.uniform(-.026, .026), .004), (.01, .013, .007), random.choice(['flesh', 'blood', 'heart']), r=1, seg=8, rings=6) for k in range(8)]
B_.append(tube('b3', [((-.012, -.03, .004), .0045), ((-.004, 0, .01), .0045), ((.004, .028, .004), .0045)], 'gut'))
bite = join(B_, 'VBite'); bite.data.transform(Matrix.Translation(w0) @ q_ ); origin(bite, w0); bone_parent(bite, varm, 'neck')
C_ = [prim('sphere', 'c0', (0, 0, 0), (.025, .015, .012), 'heart', r=1, seg=14, rings=10), prim('sphere', 'c1', (.004, -.010, .008), (.027, .013, .010), 'skin', r=1, seg=12, rings=8, rot=(.5, .2, 0))] + lumps('cl', (0, 0, -.004), (.026, .015, .010), 26, .0095, ['flesh', 'blood', 'heart', 'flesh'])
for k in range(6): ln = random.uniform(.03, .07); C_.append(prim('cone', 'c2', (random.uniform(-.026, .026), random.uniform(-.012, .012), -.014 - ln / 2), (1, .6, 1), random.choice(['flesh', 'blood', 'skin']), seg=6, r1=.0015, r2=.008, d=ln))
chunk = join(C_, 'Chunk')
def fangs(name, s):
    """camera space: x right, y up, looking down -z"""
    r = []; pts = []
    for k in range(9):
        a = math.radians(-84 + k * 21); pts.append(((.150 * math.sin(a), s * (.024 + .008 * abs(math.sin(a))), -.085 - .056 * math.cos(a)), .024))
    r.append(tube('gum', pts, 'gum')); r.append(tube('gum2', [((p[0] * 1.12, p[1] + s * .034, p[2] - .012), .034) for p, _ in pts], 'maw'))
    for k in range(11):
        a = math.radians(-60 + k * 12); ln = (.05 if k in (3, 7) else .034 if k % 2 else .027) * random.uniform(.88, 1.1); b = Vector((.122 * math.sin(a), s * (.008 + .006 * abs(math.sin(a))), -.079 - .064 * math.cos(a)))
        d_ = Vector((-.1 * math.sin(a) + random.uniform(-.08, .08), -s, .28)).normalized(); mid = b + d_ * ln * .55; tip = b + Vector((0, -s, .75)).normalized() * ln * .5 + d_ * ln * .5
        r.append(tube('fg', [(b, .0085), (mid, .0062), (tip, .0012)], 'fang'))
    return join(r, name)
fangs('MFangU', 1); fangs('MFangL', -1)
# ---- strands of meat: unit rods, stretched between two points
for k in range(10):
    o = prim('cyl', f'Strand{k}', (0, 0, .5), (1, 1, 1), 'flesh' if k % 3 else 'gut', seg=7, r=1, d=1); o.data.transform(Matrix.Translation((0, 0, .5))); o.location = (0, 0, 0)
    for v in o.data.vertices: v.co.x *= 1; v.co.y *= .7
for n, bone, off in (('fx_throat', 'neck', None), ('fx_hole', 'chest', None), ('fx_bite', 'neck', None), ('fx_top', 'spine', None), ('fx_bot', 'hips', None)):
    e = empty(n, {'fx_throat': (0, -.05, LIPZ - .015), 'fx_hole': hp + hn * .02, 'fx_bite': w0 + wn * .015, 'fx_top': (0, 0, CUT - .03), 'fx_bot': (0, 0, CUT + .03)}[n]); bpy.context.view_layer.update(); bone_parent(e, varm, 'head' if n == 'fx_throat' else bone)
for n in ('Heart', 'JRJaw'): e = empty('fx_' + n, bpy.data.objects[n].location); bpy.context.view_layer.update(); e.parent = bpy.data.objects[n]; e.location = (0, -.05, -.03) if n == 'JRJaw' else (0, 0, 0)
