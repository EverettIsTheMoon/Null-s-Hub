# every frame: how far each monster claw and palm is from what it is holding (cm; minus = inside). python touch.py kill
import bpy,sys,json
from mathutils import Vector
from mathutils.bvhtree import BVHTree
D='/tmp/claude-0/s/232548558242/scratchpad/blend/'; bpy.ops.wm.open_mainfile(filepath=D+'kills.blend'); s=bpy.context.scene; O=bpy.data.objects; I=json.load(open(D+'kills.json'))
W={'jaw':{'L':(13,127),'R':(13,114)},'heart':{'L':(9,135),'R':(68,138)},'half':{'L':(9,121),'R':(36,121)},'feast':{'L':(8,206),'R':(8,206)}}
for k in sys.argv[1:]:
    rows={}
    for f in range(0,I[k]['end']-I[k]['start']+1,2):
        act=[sd for sd in 'LR' if W[k][sd][0]<=f<=W[k][sd][1]]
        if not act: continue
        s.frame_set(I[k]['start']+f); dg=bpy.context.evaluated_depsgraph_get(); hid={'VictimTop','VictimBot'}
        for e in I[k]['events']:
            if e['type']=='vis' and e['f']<=f: hid=(hid-set(e['show']))|set(e['hide'])
        T=[]
        for n in ('VictimBody','VictimTop','VictimBot','VHead','VJaw','VHeadU','JRJaw','VHair','Heart','HeartMush'):
            o=O[n]
            if n in hid or o.matrix_world.to_scale().x<.01 or (k!='jaw' and n in('VHeadU','JRJaw')): continue
            e=o.evaluated_get(dg); me=e.to_mesh(); T.append(BVHTree.FromPolygons([e.matrix_world@v.co for v in me.vertices],[tuple(p.vertices) for p in me.polygons])); e.to_mesh_clear()
        def d(p):
            b=9
            for t in T:
                l,n,_,x=t.find_nearest(p)
                if x is None: continue
                x=x if (p-l).dot(n)>0 else -x; b=min(b,x)
            return b*100
        for sd in act:
            M=O['Monster']; r=[]
            for q in range(4):
                b=M.pose.bones[f'm_f{q}b.{sd}']; m=M.matrix_world@b.matrix; r.append(d(m@Vector((0,b.length+.06,0))))
            h=M.pose.bones[f'm_hand.{sd}']; r.append(d(M.matrix_world@h.matrix@Vector((0,.07,0)))); rows.setdefault(sd,[]).append((f,r))
    for sd,l in rows.items():
        print(f'== {k} {sd}: claw thumb,1,2,3 | palm (cm)')
        for i in range(5):
            v=[(r[i],f) for f,r in l]; print('  ',('thumb','f1','f2','f3','palm')[i],'near %.1f @%d  far %.1f @%d  avg %.1f'%(*min(v),*max(v),sum(x for x,_ in v)/len(v)))
