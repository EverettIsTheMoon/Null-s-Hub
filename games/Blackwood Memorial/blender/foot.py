# how much floor each kill needs: the 30 cm squares the survivor's body passes over. -> foot.json
import pickle, json
out={}
for k in ('spine','twist','eyes','stomp','jaw','heart','half','feast','choke'):
    fr,ev=pickle.load(open(f'rec_{k}.pkl','rb')); S={}
    for F in fr:
        for b,m in F[1][0].items():
            x,y=m[1][0][3],m[1][1][3]
            for dx,dy in ((0,0),(.1,0),(-.1,0),(0,.1),(0,-.1)): c=(round((x+dx)/.3),round((y+dy)/.3)); S[c]=S.get(c,0)+1
    out[k]=[[round(a*.3,1),round(b*.3,1)] for a,b in sorted(c for c,n in S.items() if n>25)]
    print(k,len(out[k]),'x',min(p[0] for p in out[k]),max(p[0] for p in out[k]),'y',min(p[1] for p in out[k]),max(p[1] for p in out[k]))
json.dump(out,open('foot.json','w'))
