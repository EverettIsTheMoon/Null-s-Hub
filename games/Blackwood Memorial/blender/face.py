import bpy, numpy as np, math, random, sys
from skimage.measure import marching_cubes
random.seed(5); out=sys.argv[1]
N=150; lo=np.array([-1.3,-1.4,-1.9]); hi=np.array([1.3,1.3,1.6]); st=(hi-lo)/(N-1)
X,Y,Z=np.meshgrid(*[np.linspace(lo[i],hi[i],N) for i in range(3)],indexing='ij')
def ell(c,r,rot=0):
    x=X-c[0]; z=Z-c[2]; y=Y-c[1]
    if rot: x,z=x*math.cos(rot)+z*math.sin(rot),-x*math.sin(rot)+z*math.cos(rot)
    k=np.sqrt((x/r[0])**2+(y/r[1])**2+(z/r[2])**2); return (k-1)*min(r)
def un(a,b,k): h=np.clip(.5+.5*(b-a)/k,0,1); return b*(1-h)+a*h-k*h*(1-h)
def sub(a,b,k): return -un(-a,b,k)
d=ell((0,.1,.45),(.84,.95,.9))
d=un(d,ell((0,-.12,-.55),(.6,.72,.95)),.25)                       # long jaw
for s in(-1,1):
    d=un(d,ell((s*.56,-.52,-.02),(.24,.26,.14),s*.35),.14)        # cheekbones
    d=un(d,ell((s*.36,-.72,.5),(.34,.18,.1),-s*.32),.12)          # angry brow
    d=sub(d,ell((s*.36,-.86,.2),(.25,.42,.21),-s*.35),.09)        # sockets
    d=sub(d,ell((s*.66,-.5,-.55),(.13,.4,.42),s*.12),.16)         # hollow cheeks
    d=sub(d,ell((s*.075,-.92,-.12),(.055,.3,.12),s*.3),.04)       # nose holes
d=un(d,ell((0,-.8,.08),(.09,.14,.2)),.1)
mouth=ell((0,-.75,-.78),(.45,.75,.5))
d=un(d,np.maximum(ell((0,-.62,-.78),(.55,.32,.62)),-mouth),.08)
d=sub(d,mouth,.05)
for k in range(9):                                                 # skin strands stretched over the mouth corners
    pass
v,f,_,_=marching_cubes(d,0,spacing=st); v+=lo
S=bpy.context.scene
for o in list(bpy.data.objects): bpy.data.objects.remove(o)
def mesh(n,v,f,m):
    me=bpy.data.meshes.new(n); me.from_pydata([tuple(map(float,a)) for a in v],[],[tuple(map(int,a)) for a in f]); me.update()
    for p in me.polygons: p.use_smooth=True
    o=bpy.data.objects.new(n,me); S.collection.objects.link(o); me.materials.append(m); return o
def mat(n,col,rough,**kw):
    m=bpy.data.materials.new(n); m.use_nodes=True; b=m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value=(*col,1); b.inputs['Roughness'].default_value=rough
    for k,x in kw.items(): b.inputs[k.replace('_',' ')].default_value=x
    return m,b
skin,b=mat('skin',(.5,.4,.34),.42); nt=skin.node_tree; L=nt.links; A=nt.nodes.new
b.inputs['Subsurface Weight'].default_value=.12; b.inputs['Subsurface Radius'].default_value=(.12,.03,.02)
tc=A('ShaderNodeTexCoord')
def noise(sc,det,stretch=(1,1,1)):
    mp=A('ShaderNodeMapping'); mp.inputs['Scale'].default_value=stretch; L.new(tc.outputs['Object'],mp.inputs[0])
    n=A('ShaderNodeTexNoise'); n.inputs['Scale'].default_value=sc; n.inputs['Detail'].default_value=det; n.inputs['Distortion'].default_value=.6; L.new(mp.outputs[0],n.inputs['Vector']); return n
def ramp(src,a,bb,ca,cb):
    r=A('ShaderNodeValToRGB'); r.color_ramp.elements[0].position=a; r.color_ramp.elements[1].position=bb; r.color_ramp.elements[0].color=(*ca,1); r.color_ramp.elements[1].color=(*cb,1); L.new(src,r.inputs[0]); return r
base=ramp(noise(3.5,9).outputs[0],.35,.68,(.16,.09,.08),(.62,.52,.43))
bl=ramp(noise(2.6,10,(2.6,2,.55)).outputs[0],.5,.56,(0,0,0),(1,1,1))      # blood runs downward
mx=A('ShaderNodeMix'); mx.data_type='RGBA'; L.new(bl.outputs[0],mx.inputs[0]); L.new(base.outputs[0],mx.inputs[6]); mx.inputs[7].default_value=(.2,.003,.002,1); L.new(mx.outputs[2],b.inputs['Base Color'])
rr=ramp(bl.outputs[0],0,1,(.5,)*3,(.13,)*3); L.new(rr.outputs[0],b.inputs['Roughness'])
wr=noise(9,12,(1,1,2.6)); vo=A('ShaderNodeTexVoronoi'); vo.inputs['Scale'].default_value=26; L.new(tc.outputs['Object'],vo.inputs['Vector'])
bu=A('ShaderNodeBump'); bu.inputs['Strength'].default_value=.9; bu.inputs['Distance'].default_value=.09; L.new(wr.outputs[0],bu.inputs['Height'])
b2=A('ShaderNodeBump'); b2.inputs['Strength'].default_value=.35; b2.inputs['Distance'].default_value=.02; L.new(vo.outputs[0],b2.inputs['Height']); L.new(bu.outputs[0],b2.inputs['Normal']); L.new(b2.outputs[0],b.inputs['Normal'])
o=mesh('head',v,f[:,::-1],skin)
# teeth: long crooked needles round the whole mouth
tooth,tb=mat('tooth',(.62,.5,.3),.22); nt=tooth.node_tree; L=nt.links; A=nt.nodes.new; tc=A('ShaderNodeTexCoord')
r=ramp(noise(5,8,(3,3,.8)).outputs[0],.47,.6,(.62,.5,.3),(.22,.01,.005)); L.new(r.outputs[0],tb.inputs['Base Color'])
def cone(p,q,w):
    p=np.array(p,float); q=np.array(q,float); ax=q-p; u=np.cross(ax,[0,1,0]); u/=np.linalg.norm(u); w2=np.cross(ax,u); w2/=np.linalg.norm(w2); vs=[];fs=[]; bend=np.array([random.uniform(-.05,.05),-.09,0])
    for i in range(9):
        t=i/8; c=p+ax*t+bend*math.sin(t*math.pi); r=w*(1-t)**.75+.002
        for k in range(10): a=k/10*6.2832; vs.append(c+(u*math.cos(a)+w2*math.sin(a)*.8)*r)
    for i in range(8):
        for k in range(10): fs.append((i*10+k,i*10+(k+1)%10,i*10+10+(k+1)%10,i*10+10+k))
    mesh('t',vs,fs,tooth)
for row,(dep,n,ln) in enumerate([(-.86,26,.34),(-.7,20,.26)]):
    for i in range(n):
        a=i/n*6.2832+random.uniform(-.09,.09)+row*.12; e=abs(math.sin(a)); l=ln*(.45+.75*e)*random.uniform(.65,1.35)
        rx,rz=.45,.5; c=np.array([math.cos(a)*rx,dep+.12*abs(math.cos(a))**2,-.78+math.sin(a)*rz]); inn=np.array([-math.cos(a)*.45+random.uniform(-.25,.25),-.15,-math.sin(a)]); inn/=np.linalg.norm(inn)
        cone(c-inn*.05,c+inn*l,random.uniform(.028,.05))
gl,_=mat('g',(.02,0,0),.1)
def ball(c,r,m,sc=(1,1,1)):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=48,ring_count=24,radius=r,location=c); q=bpy.context.object; q.scale=sc; q.data.materials.append(m); [setattr(p,'use_smooth',True) for p in q.data.polygons]; return q
em,eb=mat('em',(1,.5,.2),.3); eb.inputs['Emission Color'].default_value=(1,.32,.08,1); eb.inputs['Emission Strength'].default_value=16
for s in(-1,1):
    ball((s*.35,-.5,.19),.17,gl); ball((s*.345,-.675,.175),.026 if s<0 else .02,em)
    l=bpy.data.lights.new('e','POINT'); l.energy=.7; l.color=(1,.2,.05); l.shadow_soft_size=.03; q=bpy.data.objects.new('e',l); q.location=(s*.35,-.8,.18); S.collection.objects.link(q)
def area(loc,e,col,size,tgt=(0,-.4,-.2)):
    from mathutils import Vector
    l=bpy.data.lights.new('a','AREA'); l.energy=e; l.color=col; l.size=size; q=bpy.data.objects.new('a',l); q.location=loc; q.rotation_euler=(Vector(tgt)-Vector(loc)).to_track_quat('-Z','Y').to_euler(); S.collection.objects.link(q); return q
area((-.9,-2.2,2.6),95,(1,.86,.72),.5); area((2.4,-.2,.4),130,(1,.06,.02),.8); area((-2.2,.2,-1.4),45,(1,.05,.02),.7)
c=bpy.data.cameras.new('c'); c.lens=62; co=bpy.data.objects.new('c',c); co.location=(0,-5.2,-.55); co.rotation_euler=(math.radians(92.5),0,math.radians(0)); S.collection.objects.link(co); S.camera=co
w=bpy.data.worlds.new('w'); w.use_nodes=True; w.node_tree.nodes['Background'].inputs[0].default_value=(0,0,0,1); S.world=w
S.render.engine='CYCLES'; S.cycles.samples=int(sys.argv[2]); S.cycles.use_denoising=True; S.render.resolution_x=int(sys.argv[3]); S.render.resolution_y=int(sys.argv[3]); S.view_settings.view_transform='AgX'; S.view_settings.look='AgX - Punchy'
S.render.filepath=out; bpy.ops.render.render(write_still=True)
