# measures every frame of kills.blend and lists what is off
import bpy, json, math, sys
from mathutils import Vector
from mathutils.bvhtree import BVHTree
D='/tmp/claude-0/s/232548558242/scratchpad/blend/'
bpy.ops.wm.open_mainfile(filepath=D+'kills.blend')
info=json.load(open(D+'kills.json')); scn=bpy.context.scene; O=bpy.data.objects
V,M,CAM=O['Victim'],O['Monster'],O['KillCam']
def wb(a,b,t=0): pb=a.pose.bones[b]; return a.matrix_world@pb.head.lerp(pb.tail,t)
def verts(o,dg):
    e=o.evaluated_get(dg); me=e.to_mesh(); r=[e.matrix_world@v.co for v in me.vertices]; e.to_mesh_clear(); return r
def runs(fs):
    out=[]
    for f in fs:
        if out and f-out[-1][1]<=1: out[-1][1]=f
        else: out.append([f,f])
    return ', '.join(f'{a}-{b}' if a!=b else str(a) for a,b in out)
for k in (sys.argv[1:] or list(info)):
    s,e=info[k]['start'],info[k]['end']; prev={}; bad={}
    def note(n,f,v): bad.setdefault(n,[]).append((f,v))
    for F in range(s,e+1):
        scn.frame_set(F); f=F-s; dg=bpy.context.evaluated_depsgraph_get()
        cam=CAM.matrix_world.to_translation()
        pts={}
        for sd in 'LR':
            pts['Mhand'+sd]=wb(M,'m_hand.'+sd); pts['Melbow'+sd]=wb(M,'m_fore.'+sd); pts['Mfoot'+sd]=wb(M,'m_foot.'+sd); pts['Mknee'+sd]=wb(M,'m_shin.'+sd)
            pts['Vhand'+sd]=wb(V,'hand.'+sd); pts['Velbow'+sd]=wb(V,'forearm.'+sd); pts['Vfoot'+sd]=wb(V,'foot.'+sd); pts['Vknee'+sd]=wb(V,'shin.'+sd)
            # joint bends: wrist
            a=(wb(M,'m_fore.'+sd,1)-wb(M,'m_fore.'+sd)); b=(wb(M,'m_hand.'+sd,1)-wb(M,'m_hand.'+sd)); w=math.degrees(a.angle(b))
            if w>75: note(f'monster wrist {sd} bent >75deg',f,w)
            a=wb(V,'forearm.'+sd)-wb(V,'upperarm.'+sd); b=wb(V,'forearm.'+sd,1)-wb(V,'forearm.'+sd); 
            w=math.degrees(a.angle(b))
            if w>150: note(f'survivor elbow {sd} folded >150',f,w)
        pts['Vhead']=wb(V,'head',.4); pts['Vhips']=wb(V,'hips'); pts['cam']=cam
        for n,p in pts.items():
            if n in prev and len(prev[n])==2:
                a,b=prev[n]; acc=(p-2*b+a).length
                if acc>0.14: note(f'jerk {n}',f,acc)
            prev[n]=(prev.get(n,())+(p,))[-2:]
        body=verts(O['VictimBody'],dg); mz=min(v.z for v in body)
        if mz<-0.03: note('survivor body under floor',f,mz)
        if mz>0.06: note('survivor floating',f,mz)
        hd=verts(O['VHead'],dg)
        if min(v.z for v in hd)<-0.03: note('head under floor',f,min(v.z for v in hd))
        for sd in 'LR':
            arm=verts(O['MArm.'+sd],dg); leg=verts(O['MLeg.'+sd],dg)
            if min(v.z for v in leg)<-0.03: note(f'monster leg {sd} under floor',f,min(v.z for v in leg))
            for nm,vs in (('arm',arm),('leg',leg)):
                d=min((v-cam).length for v in vs)
                if d<0.2: note(f'monster {nm} {sd} <20cm from camera',f,d)
            for on in ('VHead','VictimBody'):
                o=O[on].evaluated_get(dg); inv=o.matrix_world.inverted(); deep=0;n=0
                sc=o.matrix_world.to_scale().x
                for v in arm[::2]:
                    ok,loc,nor,_=o.closest_point_on_mesh(inv@v)
                    if ok:
                        dv=(inv@v)-loc
                        if dv.dot(nor)<0: deep=max(deep,dv.length*sc);n+=1
                if deep>0.02: note(f'monster arm {sd} inside {on} >2cm',f,deep)
        for sd in 'LR':
            o=O['VHead'].evaluated_get(dg)
            for b in ('m_hand',):
                p=wb(M,b+'.'+sd,.6); ok,loc,nor,_=o.closest_point_on_mesh(o.matrix_world.inverted()@p)
                d=(o.matrix_world@loc-p).length
                info.setdefault('_d',{}).setdefault(k,{}).setdefault(sd,[]).append(round(d,3))
    print(f'\n=== {k} ({e-s} frames)')
    for n,l in sorted(bad.items()): w=max(l,key=lambda x:abs(x[1])); print(f'  {n}: frames {runs([x[0] for x in l])}  worst {w[1]:.2f} @ {w[0]}')
    for sd in 'LR': print('  palm to head',sd,info['_d'][k][sd][::6])
