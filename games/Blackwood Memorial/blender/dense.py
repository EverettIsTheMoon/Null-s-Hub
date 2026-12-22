# dense strips: python dense.py kill step from to view
import bpy, sys, json, math
from mathutils import Vector
k,step,a,b,view=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),int(sys.argv[4]),sys.argv[5]
D='/tmp/claude-0/s/232548558242/scratchpad/blend/'
bpy.ops.wm.open_mainfile(filepath=D+'kills.blend'); scn=bpy.context.scene; O=bpy.data.objects
s=json.load(open(D+'kills.json'))[k]['start']
scn.render.engine='CYCLES'; scn.cycles.samples=5; scn.cycles.max_bounces=2; scn.render.resolution_x=320; scn.render.resolution_y=214
bpy.data.materials['shirt'].node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value=(.05,.2,.7,1)
m=bpy.data.materials.new('f'); m.use_nodes=True; m.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value=(.2,.25,.2,1)
bpy.ops.mesh.primitive_plane_add(size=14,location=(0,2,0)); bpy.context.active_object.data.materials.append(m)
w=bpy.data.worlds.new('w'); w.use_nodes=True; w.node_tree.nodes['Background'].inputs['Color'].default_value=(.5,.5,.5,1); scn.world=w
l=bpy.data.lights.new('s','SUN'); l.energy=2; lo=bpy.data.objects.new('s',l); scn.collection.objects.link(lo); lo.rotation_euler=(.5,.3,0)
c=bpy.data.objects.new('c',bpy.data.cameras.new('c')); scn.collection.objects.link(c)
from PIL import Image
import os
fs=list(range(a,b+1,step)); ims=[]
for f in fs:
    scn.frame_set(s+f)
    if view=='cam': scn.camera=O['KillCam']
    else:
        V=O['Victim']; h=V.matrix_world@V.pose.bones['head'].head
        off={'side':(1.6,-.35,.15),'left':(-1.6,-.35,.15),'close':(.75,-.55,.25),'closeL':(-.75,-.55,.25),'wide':(3.2,-.4,.4),'back':(.6,1.3,.5)}[view]
        c.location=h+Vector(off); tgt=h+Vector((0,-.2 if view in('side','left','wide') else 0,-.05 if view!='wide' else -.5))
        c.rotation_euler=(tgt-c.location).to_track_quat('-Z','Y').to_euler(); c.data.lens=30; scn.camera=c
    p=D+f'r/_d{os.getpid()}.png'; scn.render.filepath=p; bpy.ops.render.render(write_still=True); ims.append(Image.open(p).convert('RGB').copy())
from PIL import ImageDraw
cols=5; W,H=320,214; sh=Image.new('RGB',(W*cols,H*((len(ims)+cols-1)//cols)))
for i,im in enumerate(ims): ImageDraw.Draw(im).text((6,4),f'{k} {fs[i]} {view}',fill=(255,255,0)); sh.paste(im,((i%cols)*W,(i//cols)*H))
sh.save(D+f'r/D_{k}_{view}.png'); print('saved')
