# cover of v0.0.4 beta-5: the same dotted ball with a piece that came off and is on its way back, five small ones on its orbit
import math, sys, numpy as np
from PIL import Image, ImageDraw, ImageFont
W,H,K=1280,720,3
BG=(0x14,0x14,0x13); INK=(0xf0,0xee,0xe6)
im=Image.new('RGB',(W*K,H*K),BG); d=ImageDraw.Draw(im)
mix=lambda a:tuple(round(b+(i-b)*a) for b,i in zip(BG,INK))
cx,cy,R=860*K,800*K,520*K
tilt,roll=math.radians(-20),math.radians(-9)
def rot(p):
    x,y,z=p
    y,z=y*math.cos(tilt)-z*math.sin(tilt), y*math.sin(tilt)+z*math.cos(tilt)
    return x*math.cos(roll)-y*math.sin(roll), x*math.sin(roll)+y*math.cos(roll), z
# orbit: a ring close over the horizon, a little out of round, never in front of the ball
def orb(t):
    x,y=1.24*math.cos(t),1.10*math.sin(t); a=math.radians(-12)
    return x*math.cos(a)-y*math.sin(a), x*math.sin(a)+y*math.cos(a)
P=[orb(math.radians(a/2)) for a in range(360,721)]
for a,b in zip(P,P[1:]): d.line([cx+a[0]*R,cy+a[1]*R,cx+b[0]*R,cy+b[1]*R],fill=mix(.26),width=K)
T0=float(sys.argv[2]) if len(sys.argv)>2 else 300
L=np.array([-.55,-.62,.56]); L/=np.linalg.norm(L)
piece=[]
for i in range(1,56):
    th=math.pi*i/56; n=max(1,round(112*math.sin(th)))
    for j in range(112):
        ph=2*math.pi*j/112
        if math.sin(th)<.28 and j%2: continue
        p=rot((math.sin(th)*math.cos(ph),-math.cos(th),math.sin(th)*math.sin(ph)))
        if p[2]<=.03: continue
        l=max(0,float(np.dot(p,L)))
        r=R*(.0040+.0112*l**.85)*min(1,math.sin(th)*1.5)
        # the piece: a round patch lifted off along its own direction, its middle the furthest; its place stays empty
        C=np.array([.10,-.60,.79]); C/=np.linalg.norm(C)
        near=float(np.dot(np.array(p)/np.linalg.norm(p),C)); lift=0
        if near>math.cos(.27): lift=1
        # the dot lies on the ball: squeezed towards the edge
        a=math.atan2(p[1],p[0]); q=[]
        for s in range(20):
            u=2*math.pi*s/20; x,y=r*p[2]*math.cos(u),r*math.sin(u)
            q.append((cx+(p[0]+.17*lift)*R+x*math.cos(a)-y*math.sin(a),cy+(p[1]-.13*lift)*R+x*math.sin(a)+y*math.cos(a)))
        if lift: piece.append(q)
        else: d.polygon(q,fill=mix(.30+.42*l))
# nothing of the ball shows between the dots of the piece
for q in piece:
    x,y=(sum(v)/len(q) for v in zip(*q)); g=17*K; d.ellipse([x-g,y-g,x+g,y+g],fill=BG)
for q in piece: d.polygon(q,fill=mix(.95))
for t,r in ((T0,10),(T0+4.5,7.5),(T0+8,5.5),(T0+10.8,4),(T0+13,3)):
    p=orb(math.radians(t)); x,y=cx+p[0]*R,cy+p[1]*R; r*=K
    d.ellipse([x-r-5*K,y-r-5*K,x+r+5*K,y+r+5*K],fill=BG); d.ellipse([x-r,y-r,x+r,y+r],fill=INK)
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
text(X+2*K,280*K,'v0.0.4 beta-5',font(fc('JetBrains Mono:style=Regular'),36),0,mix(.66))
text(X,372*K,"It fixes itself.",font(RH,50,600),-.02)
text(X,640*K,'almost',font(RH,30,700),-.03,fills={5:mix(.4)})
im=im.resize((W,H),Image.LANCZOS)
im.save(sys.argv[1],quality=92,subsampling=0)
