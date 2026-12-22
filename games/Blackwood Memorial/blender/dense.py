# dense strips: python dense.py kill step from to view[,view]   (hides and shows meshes the way the game does)
import bpy, sys, json, math, os
from mathutils import Vector
from PIL import Image, ImageDraw
k,step,a,b,views=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),int(sys.argv[4]),sys.argv[5].split(',')
D='/tmp/claude-0/s/232548558242/scratchpad/blend/'
bpy.ops.wm.open_mainfile(filepath=D+(sys.argv[6] if len(sys.argv)>6 else 'kills')+'.blend'); scn=bpy.context.scene; O=bpy.data.objects
I=json.load(open(D+(sys.argv[6] if len(sys.argv)>6 else 'kills')+'.json'))[k]; s=I['start']
scn.render.engine='CYCLES'; scn.cycles.samples=5; scn.cycles.max_bounces=2; scn.render.resolution_x=400; scn.render.resolution_y=240; scn.render.threads_mode='FIXED'; scn.render.threads=2; scn.render.use_persistent_data=True
bpy.data.materials['shirt'].node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value=(.05,.2,.7,1)
m=bpy.data.materials.new('f'); m.use_nodes=True; m.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value=(.2,.25,.2,1)
bpy.ops.mesh.primitive_plane_add(size=14,location=(0,2,0)); bpy.context.active_object.data.materials.append(m)
w=bpy.data.worlds.new('w'); w.use_nodes=True; w.node_tree.nodes['Background'].inputs['Color'].default_value=(.5,.5,.5,1); scn.world=w
l=bpy.data.lights.new('s','SUN'); l.energy=2; lo=bpy.data.objects.new('s',l); scn.collection.objects.link(lo); lo.rotation_euler=(.5,.3,0)
c=bpy.data.objects.new('c',bpy.data.cameras.new('c')); scn.collection.objects.link(c); c.data.clip_start=.02; O['KillCam'].data.clip_start=.04
fs=list(range(a,b+1,step))
for view in views:
    ims=[]
    for f in fs:
        scn.frame_set(s+f); hid={'VictimTop','VictimBot'}
        for e in I['events']:
            if e['type']=='vis' and e['f']<=f: hid=(hid-set(e['show']))|set(e['hide'])
        for n in ('VictimTop','VictimBot','VictimBody'): O[n].hide_render=n in hid
        if view=='cam': scn.camera=O['KillCam']
        else:
            V=O['Victim']; h=V.matrix_world@V.pose.bones['head'].head
            off={'side':(1.6,-.35,.15),'left':(-1.6,-.35,.15),'close':(.75,-.55,.25),'closeL':(-.75,-.55,.25),'wide':(3.2,-.4,.4),'back':(.6,1.3,.5),'under':(.1,-.75,-.35),'top':(0,-.3,1.5),'front':(.25,-.62,-.12)}[view]
            c.location=h+Vector(off); tgt=h+Vector((0,-.2 if view in('side','left','wide') else 0,-.05 if view!='wide' else -.5))
            c.rotation_euler=(tgt-c.location).to_track_quat('-Z','Y').to_euler(); c.data.lens=30; scn.camera=c
        p=D+f'r/_d{os.getpid()}.png'; scn.render.filepath=p; bpy.ops.render.render(write_still=True); ims.append(Image.open(p).convert('RGB').copy())
    cols=5; W,H=400,240; sh=Image.new('RGB',(W*cols,H*((len(ims)+cols-1)//cols)))
    for i,im in enumerate(ims): ImageDraw.Draw(im).text((6,4),f'{k} {fs[i]} {view}',fill=(255,255,0)); sh.paste(im,((i%cols)*W,(i//cols)*H))
    sh.save(D+f'r/D_{k}_{view}.png')
os.remove(p); print('saved')
