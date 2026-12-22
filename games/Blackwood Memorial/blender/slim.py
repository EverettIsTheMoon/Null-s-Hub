# makes kills.glb small: throws away keys a straight line already gives, stores turns as 16-bit. python slim.py
import json, struct, numpy as np
D='/tmp/claude-0/s/232548558242/scratchpad/blend/'
b=open(D+'kills.glb','rb').read(); n=struct.unpack('<I',b[12:16])[0]; J=json.loads(b[20:20+n]); bn=b[28+n:]
K=json.load(open(D+'kills.json')); cuts=[(k['start'],k['end']) for k in K.values()]
def read(i):
    a=J['accessors'][i]; v=J['bufferViews'][a['bufferView']]; c={'SCALAR':1,'VEC3':3,'VEC4':4}[a['type']]; assert a['componentType']==5126
    return np.frombuffer(bn,'<f4',a['count']*c,v.get('byteOffset',0)+a.get('byteOffset',0)).reshape(-1,c)
used={v for m in J['meshes'] for p in m['primitives'] for v in [*p['attributes'].values(),p.get('indices')] if v is not None}|{s['inverseBindMatrices'] for s in J.get('skins',[])}
acc,bv,out={}, [], bytearray(); newacc=[]; nbv=[]
def blob(x,extra={}):
    while len(out)%4: out.append(0)
    nbv.append({'buffer':0,'byteOffset':len(out),'byteLength':len(x),**extra}); out.extend(x); return len(nbv)-1
S={5120:1,5121:1,5122:2,5123:2,5125:4,5126:4}; C={'SCALAR':1,'VEC2':2,'VEC3':3,'VEC4':4,'MAT4':16}
for i in sorted(used):
    a=dict(J['accessors'][i]); v=J['bufferViews'][a['bufferView']]; o=v.get('byteOffset',0)+a.get('byteOffset',0); assert 'byteStride' not in v or v['byteStride']==S[a['componentType']]*C[a['type']]
    ex={'target':v['target']} if 'target' in v else {}; a['bufferView']=blob(bn[o:o+a['count']*S[a['componentType']]*C[a['type']]],ex); a.pop('byteOffset',None); acc[i]=len(newacc); newacc.append(a)
for m in J['meshes']:
    for p in m['primitives']: p['attributes']={k:acc[v] for k,v in p['attributes'].items()}; p['indices']=acc[p['indices']]
for s in J['skins']: s['inverseBindMatrices']=acc[s['inverseBindMatrices']]
def keep(v,a,b,eps,ks):
    st=[(a,b)]
    while st:
        i,j=st.pop()
        if j-i<2: continue
        t=np.arange(1,j-i)[:,None]/(j-i); e=np.abs(v[i]*(1-t)+v[j]*t-v[i+1:j]).max(1); k=int(e.argmax())
        if e[k]>eps: ks.add(i+1+k); st+=[(i,i+1+k),(i+1+k,j)]
times={}; n0=n1=0
for A in J['animations']:
    ns=[]
    for ch in A['channels']:
        s=A['samplers'][ch['sampler']]; T=read(s['input'])[:,0]; v=read(s['output']); p=ch['target']['path']; fr=np.round(T*30).astype(int); ks=set()
        if np.abs(v-v[0]).max()<2e-4:      # never changes: still give every kill its own value
            f_=np.array(sorted({x for c in cuts for x in c})); T=f_/30.0; T=T.astype('<f4'); v=np.repeat(v[:1],len(f_),0); fr=f_; ks=set(range(len(f_)))
        elif (fr[-1]-fr[0]+1)!=len(fr): raise SystemExit(('sparse track that moves', J['nodes'][ch['target']['node']]['name'], p, fr, v))
        else:
            for a,b_ in cuts: a-=fr[0]; b_-=fr[0]; ks|={a,b_}; keep(v,a,min(b_,len(fr)-1),{'translation':.0003,'rotation':.0006,'scale':.002}[p],ks)
        ks=sorted(k for k in ks if k<len(fr)); n0+=len(fr); n1+=len(ks); t=T[ks]; key=t.tobytes()
        if key not in times: times[key]=len(newacc); newacc.append({'bufferView':blob(t.astype('<f4').tobytes()),'componentType':5126,'count':len(t),'type':'SCALAR','min':[float(t.min())],'max':[float(t.max())]})
        w=v[ks]
        if p=='rotation': newacc.append({'bufferView':blob(np.round(np.clip(w,-1,1)*32767).astype('<i2').tobytes()),'componentType':5122,'normalized':True,'count':len(w),'type':'VEC4'})
        else: newacc.append({'bufferView':blob(w.astype('<f4').tobytes()),'componentType':5126,'count':len(w),'type':'VEC3'})
        ns.append({'input':times[key],'output':len(newacc)-1,'interpolation':s.get('interpolation','LINEAR')}); ch['sampler']=len(ns)-1
    A['samplers']=ns
J['accessors'],J['bufferViews'],J['buffers']=newacc,nbv,[{'byteLength':len(out)}]
j=json.dumps(J,separators=(',',':')).encode(); j+=b' '*(-len(j)%4); out+=b'\0'*(-len(out)%4)
open(D+'kills.glb','wb').write(struct.pack('<4sII',b'glTF',2,28+len(j)+len(out))+struct.pack('<I4s',len(j),b'JSON')+j+struct.pack('<I4s',len(out),b'BIN\0')+out)
print('keys',n0,'->',n1,' MB',round(len(b)/1e6,2),'->',round((28+len(j)+len(out))/1e6,2),{s.get('interpolation') for A in J['animations'] for s in A['samplers']})
