# cover of v0.0.4 beta-6: the same dotted ball blown apart from its upper right: plates come off and tumble, then single dots
import math, sys, numpy as np
from PIL import Image, ImageDraw, ImageFont
W,H,K=1280,720,3
BG=(0x14,0x14,0x13); INK=(0xf0,0xee,0xe6)
im=Image.new('RGB',(W*K,H*K),BG); d=ImageDraw.Draw(im)
mix=lambda a:tuple(round(b+(i-b)*a) for b,i in zip(BG,INK))
cx,cy,R=880*K,600*K,400*K
tilt,roll=math.radians(-20),math.radians(-9)
def rot(p):
    x,y,z=p
    y,z=y*math.cos(tilt)-z*math.sin(tilt), y*math.sin(tilt)+z*math.cos(tilt)
    return x*math.cos(roll)-y*math.sin(roll), x*math.sin(roll)+y*math.cos(roll), z
rng=np.random.default_rng(int(sys.argv[2]) if len(sys.argv)>2 else 23)
L=np.array([-.55,-.62,.56]); L/=np.linalg.norm(L)
# where it bursts; the far left side still holds
B=np.array([.62,-.60,.50]); B/=np.linalg.norm(B)
seeds=[]
for _ in range(60000):
    if len(seeds)>=150: break
    v=rng.normal(size=3); v/=np.linalg.norm(v)
    if all(float(v@s)<math.cos(.17) for s in seeds): seeds.append(v)
seeds=np.array(seeds); axis=rng.normal(size=seeds.shape); axis/=np.linalg.norm(axis,axis=1)[:,None]; luck=rng.uniform(.75,1.3,len(seeds)); spin=rng.uniform(-1,1,len(seeds))
def turn(v,k,a): return v*math.cos(a)+np.cross(k,v)*math.sin(a)+k*float(k@v)*(1-math.cos(a))
out=[]
for i in range(1,56):
    th=math.pi*i/56
    for j in range(112):
        ph=2*math.pi*j/112
        if math.sin(th)<.28 and j%2: continue
        p=np.array(rot((math.sin(th)*math.cos(ph),-math.cos(th),math.sin(th)*math.sin(ph))))
        if p[2]<=.03: continue
        n=int(np.argmax(seeds@p+0)); s=seeds[n]
        # how hard it was hit: nothing on the far side, everything at the middle
        e=max(0,(float(s@B)-.30)/.70)**1.35*luck[n]
        edge=1-float(s@p)
        l=max(0,float(p@L)); size=(.0040+.0112*l**.85)*min(1,math.sin(th)*1.5); tone=.30+.42*l; norm=p
        q=p
        if e>.004:
            k=axis[n]; a=spin[n]*e*1.1
            away=s*.72+B*.28; away=away/np.linalg.norm(away)
            q=s+turn(p-s,k,a)+away*e*.50; norm=turn(p,k,a)
            # the plates crumble at their rims, more the harder they were hit
            if rng.random()<e*(.10+edge*22): q=q+(away*rng.uniform(.05,.85)+rng.normal(size=3)*.12)*e; norm=rng.normal(size=3); norm/=np.linalg.norm(norm); size*=rng.uniform(.45,1.15)
            tone=min(.97,tone+e*.9); size=max(size,.0062)*(1+.35*min(1,e))
        out.append((q,norm,size,tone))
F=4.2 # the eye: what flies at us grows
for q,norm,size,tone in sorted(out,key=lambda o:o[0][2]):
    g=F/(F-q[2])*(F-.6)/F; x0,y0=cx+q[0]*R*g,cy+q[1]*R*g; r=R*size*g
    flat=max(.28,abs(norm[2])); a=math.atan2(norm[1],norm[0])
    if x0<640*K and y0<290*K: continue
    pts=[]
    for t in range(20):
        u=2*math.pi*t/20; x,y=r*flat*math.cos(u),r*math.sin(u)
        pts.append((x0+x*math.cos(a)-y*math.sin(a),y0+x*math.sin(a)+y*math.cos(a)))
    d.polygon(pts,fill=mix(tone))
RH='/usr/share/fonts/redhat-vf/RedHatDisplay[wght].ttf'
def font(path,size,w=None):
    f=ImageFont.truetype(path,round(size*K))
    if w: f.set_variation_by_axes([w])
    return f
def text(x,y,s,f,track=0,fill=INK,fills=None):
    for i,ch in enumerate(s):
        d.text((x,y),ch,font=f,fill=(fills or {}).get(i,fill),anchor='ls'); x+=f.getlength(s[i:i+2])-f.getlength(s[i+1:i+2])+track*f.size
    return x
import subprocess
fc=lambda q:subprocess.check_output(['fc-match','-f','%{file}',q],text=True)
X=88*K
text(X-4*K,214*K,'cl0udly',font(RH,150,800),-.035)
text(X+2*K,280*K,'v0.0.4 beta-6',font(fc('JetBrains Mono:style=Regular'),36),0,mix(.66))
text(X,372*K,"Ask for a widget.",font(RH,50,600),-.02)
text(X,640*K,'almost',font(RH,30,700),-.03,fills={5:mix(.4)})
im=im.resize((W,H),Image.LANCZOS)
im.save(sys.argv[1],quality=92,subsampling=0)
