# render check stills of a .blend: python look.py file.blend out_prefix [frame...] [--views front,side,cam]
import bpy, sys, math
from mathutils import Vector
argv = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else sys.argv[1:]
path, out = argv[0], argv[1]
frames = [int(a) for a in argv[2:] if a.lstrip('-').isdigit()]
views = next((a.split('=')[1] for a in argv if a.startswith('--views=')), 'cam').split(',')
bpy.ops.wm.open_mainfile(filepath=path)
scn = bpy.context.scene
scn.render.engine = 'CYCLES'; scn.cycles.samples = 12; scn.cycles.use_denoising = False; scn.cycles.device = 'CPU'
scn.render.resolution_x = 480; scn.render.resolution_y = 300; scn.render.film_transparent = False
# a room: floor and back wall, dim warm ambient, a flashlight at the camera
bpy.ops.mesh.primitive_plane_add(size=12, location=(0, 2, 0)); fl = bpy.context.active_object
m = bpy.data.materials.new('floor'); m.use_nodes = True; m.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value = (0.25, 0.22, 0.2, 1); fl.data.materials.append(m)
bpy.ops.mesh.primitive_plane_add(size=12, location=(0, 4.2, 3), rotation=(math.pi / 2, 0, 0)); bpy.context.active_object.data.materials.append(m)
w = bpy.data.worlds.new('w'); w.use_nodes = True; w.node_tree.nodes['Background'].inputs['Color'].default_value = (0.03, 0.025, 0.02, 1); scn.world = w
cam0 = scn.camera
sp = bpy.data.lights.new('flash', 'SPOT'); sp.energy = 120; sp.spot_size = math.radians(70); sp.spot_blend = 0.5
spo = bpy.data.objects.new('flash', sp); scn.collection.objects.link(spo); spo.parent = cam0
fill = bpy.data.lights.new('fill', 'AREA'); fill.energy = 60; fill.size = 3
fo = bpy.data.objects.new('fill', fill); scn.collection.objects.link(fo); fo.location = (2, -1, 3.5); fo.rotation_euler = (0.6, 0.3, 0.6)
def cam(name, loc, look):
    c = bpy.data.objects.new(name, bpy.data.cameras.new(name)); scn.collection.objects.link(c); c.location = loc
    d = Vector(look) - Vector(loc); c.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler(); c.data.lens = 35; return c
V = {'cam': cam0, 'front': cam('front', (0.2, -1.2, 1.5), (0, 1.2, 0.95)), 'side': cam('side', (3.2, 0.9, 1.3), (0, 0.9, 0.9)), 'top': cam('top', (1.8, -1.0, 3.2), (0, 1.0, 0.6))}
for f in frames or [scn.frame_current]:
    scn.frame_set(f)
    for v in views:
        scn.camera = V[v]; scn.render.filepath = f'{out}_{v}_{f:04d}.png'; bpy.ops.render.render(write_still=True)
print('rendered')
