# close looks at each monster hand: python hands.py kill side f1 f2 ...
import bpy,sys,json,os
from mathutils import Vector
from PIL import Image,ImageDraw
D='/tmp/claude-0/s/232548558242/scratchpad/blend/'; k,sd=sys.argv[1:3]; fs=[int(x) for x in sys.argv[3:]]
bpy.ops.wm.open_mainfile(filepath=D+'kills.blend'); s=bpy.context.scene; O=bpy.data.objects; I=json.load(open(D+'kills.json'))[k]
s.render.engine='CYCLES'; s.cycles.samples=6; s.cycles.max_bounces=2; s.render.resolution_x=400; s.render.resolution_y=320; s.render.threads_mode='FIXED'; s.render.threads=2
bpy.data.materials['shirt'].node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value=(.05,.2,.7,1)
w=bpy.data.worlds.new('w'); w.use_nodes=True; w.node_tree.nodes['Background'].inputs['Color'].default_value=(.6,.6,.6,1); s.world=w
l=bpy.data.lights.new('s','SUN'); l.energy=2; lo=O.new('s',l); s.collection.objects.link(lo); lo.rotation_euler=(.6,.3,0)
c=O.new('c',bpy.data.cameras.new('c')); s.collection.objects.link(c); s.camera=c; c.data.clip_start=.02; c.data.lens=42
ims=[]; views=((-.15,-.62,.25),(.62,-.1,.12),(-.62,-.1,.12),(.1,-.35,-.55))
for f in fs:
    s.frame_set(I['start']+f); hid={'VictimTop','VictimBot'}
    for e in I['events']:
        if e['type']=='vis' and e['f']<=f: hid=(hid-set(e['show']))|set(e['hide'])
    for n in ('VictimTop','VictimBot','VictimBody'): O[n].hide_render=n in hid
    for n in ('MFangU','MFangL'): O[n].hide_render=True
    p=O['Monster'].matrix_world@O['Monster'].pose.bones['m_hand.'+sd].tail
    for v in views:
        c.location=p+Vector(v); c.rotation_euler=(p-c.location).to_track_quat('-Z','Y').to_euler(); q=D+f'r/_h{os.getpid()}.png'; s.render.filepath=q; bpy.ops.render.render(write_still=True); im=Image.open(q).convert('RGB').copy(); ImageDraw.Draw(im).text((5,4),f'{k} {sd} {f}',fill=(255,255,0)); ims.append(im)
n=len(views); sh=Image.new('RGB',(400*n,320*len(fs)))
for i,m in enumerate(ims): sh.paste(m,((i%n)*400,(i//n)*320))
sh.save(D+f'r/H_{k}_{sd}.png')
