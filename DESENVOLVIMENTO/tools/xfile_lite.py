"""Pure-python reader for PZ text .x clips: hierarchy, bind, rotation/position keys, FK."""
import re, math, sys
def brace_end(s,i):
    d=1;i+=1
    while d:
        c=s[i]
        if c=='{':d+=1
        elif c=='}':d-=1
        i+=1
    return i
NUM=r'-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?'
def parse(path):
    s=open(path,encoding='latin-1').read()
    frames={};stack=[]
    for m in re.finditer(r'\bFrame\s+(\w+)\s*\{',s):
        st=m.end()-1;en=brace_end(s,st)
        while stack and stack[-1][1]<st:stack.pop()
        par=stack[-1][0] if stack else None
        mm=re.match(r'\s*FrameTransformMatrix\s*\{([^}]+)',s[st+1:])
        if mm:
            v=list(map(float,re.findall(NUM,mm[1])))
            frames[m[1]]=dict(parent=par,mat=[v[0:4],v[4:8],v[8:12],v[12:16]])
            stack.append((m[1],en))
    tps=re.search(r'AnimTicksPerSecond\s*\{\s*(\d+)',s)
    tps=int(tps[1]) if tps else 4800
    anims={}
    for m in re.finditer(r'\bAnimation\s+\w*\s*\{\s*\{\s*(\w+)\s*\}',s):
        en=brace_end(s,s.index('{',m.start()));body=s[m.end():en];ch={}
        for k in re.finditer(r'AnimationKey\s*\w*\s*\{([^}]+)\}',body):
            typ,count,tail=k[1].split(';',2)
            rows=re.findall(r'(\d+);\s*(\d+);([^;]+);;',tail)
            ch[int(typ)]=[(int(t),[float(x) for x in v.split(',')]) for t,_,v in rows]
        anims[m[1]]=ch
    return frames,anims,tps
def qmat(w,x,y,z):  # verified on Bob_Idle: feet static, L/R on +-x, head up
    return [list(r) for r in zip(*_qmat(w,x,y,z))]
def _qmat(w,x,y,z):
    n=math.sqrt(w*w+x*x+y*y+z*z) or 1;w,x,y,z=w/n,x/n,y/n,z/n
    return [[1-2*(y*y+z*z),2*(x*y+z*w),2*(x*z-y*w)],[2*(x*y-z*w),1-2*(x*x+z*z),2*(y*z+x*w)],[2*(x*z+y*w),2*(y*z-x*w),1-2*(x*x+y*y)]]
def sample(keys,t):
    if t<=keys[0][0]:return keys[0][1]
    if t>=keys[-1][0]:return keys[-1][1]
    for i in range(1,len(keys)):
        if keys[i][0]>=t:
            t0,a=keys[i-1];t1,b=keys[i];u=(t-t0)/max(1,t1-t0)
            if len(a)==4:
                d=sum(p*q for p,q in zip(a,b))
                if d<0:b=[-q for q in b]
            return [p+(q-p)*u for p,q in zip(a,b)]
def local(frames,anims,bone,t):
    f=frames[bone];m=[r[:] for r in f['mat']]
    ch=anims.get(bone,{})
    if 4 in ch:
        v=sample(ch[4],t);m=[v[0:4],v[4:8],v[8:12],v[12:16]]
        return m
    if 0 in ch:
        r=qmat(*sample(ch[0],t))
        for i in range(3):m[i][:3]=r[i]
    if 2 in ch:
        p=sample(ch[2],t);m[3][:3]=p
    return m
def mul(a,b):return [[sum(a[i][k]*b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]
def world(frames,anims,t):
    out={}
    def w(b):
        if b in out:return out[b]
        l=local(frames,anims,b,t);p=frames[b]['parent']
        out[b]=mul(l,w(p)) if p in frames else l
        return out[b]
    for b in frames:w(b)
    return out
def span(anims):
    ts=[k[0] for ch in anims.values() for keys in ch.values() for k in keys]
    return (min(ts),max(ts)) if ts else (0,0)
def qkey(anims,frames,bone,t):
    ch=anims.get(bone,{})
    if 0 in ch:return sample(ch[0],t)
    return None
def qangle(a,b):
    d=abs(sum(p*q for p,q in zip(a,b)))/ (math.sqrt(sum(p*p for p in a))*math.sqrt(sum(q*q for q in b)))
    return math.degrees(2*math.acos(min(1,d)))
