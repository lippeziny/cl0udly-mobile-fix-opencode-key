import numpy as np, cairo
from PIL import Image
class WC:
    def __init__(s,S=1.0,seed=5):
        s.S=S; s.W=int(1280*S); s.H=int(720*S); s.rng=np.random.default_rng(seed)
        s.fy=np.fft.fftfreq(s.H)[:,None]; s.fx=np.fft.rfftfreq(s.W)[None]
        s.f2=(s.fy**2+s.fx**2).astype(np.float32)
        s.yy,s.xx=np.mgrid[0:s.H,0:s.W].astype(np.float32)
        g=s.noise(2.2)*.6+s.noise(5)*.4; s.paper=(g-g.mean())/g.std()
        s.D=np.zeros((s.H,s.W,3),np.float32)
    def blur(s,a,r):
        r*=s.S
        return np.fft.irfft2(np.fft.rfft2(a)*np.exp(-2*np.pi**2*r*r*s.f2),s=a.shape).astype(np.float32)
    def noise(s,r):
        # white noise made on a fixed grid so that every scale shows the same picture
        gw,gh=int(1280/max(r/2,1)),int(720/max(r/2,1))
        n=s.rng.standard_normal((gh,gw)).astype(np.float32)
        n=np.asarray(Image.fromarray(n).resize((s.W,s.H),Image.BICUBIC))
        n=s.blur(n,r*.7); return (n-n.mean())/n.std()
    def fbm(s,r,o=5,p=.55):
        t=0;a=1
        for i in range(o): t=t+a*s.noise(max(r/2**i,1.5)); a*=p
        return (t-t.mean())/t.std()
    def warp(s,a,dx,dy):
        x=np.clip(s.xx+dx*s.S,0,s.W-1.01); y=np.clip(s.yy+dy*s.S,0,s.H-1.01)
        xi=x.astype(np.int32); yi=y.astype(np.int32); fx=x-xi; fy=y-yi
        return (a[yi,xi]*(1-fx)+a[yi,xi+1]*fx)*(1-fy)+(a[yi+1,xi]*(1-fx)+a[yi+1,xi+1]*fx)*fy
    def canvas(s):
        im=cairo.ImageSurface(cairo.FORMAT_ARGB32,s.W,s.H); c=cairo.Context(im); c.scale(s.S,s.S)
        c.set_line_cap(cairo.LINE_CAP_ROUND); c.set_line_join(cairo.LINE_JOIN_ROUND); return im,c
    def read(s,im):
        im.flush(); b=np.ndarray((s.H,s.W,4),np.uint8,im.get_data()).astype(np.float32)/255
        A=b[...,3]; return A.copy(),np.where(A>.01,b[...,2]/np.maximum(A,.01),0)
    def lay(s,im,c1,c2,rag=3,edge=.9,soft=.8,knock=0,gran=.12,var=.35,bleed=0,k=1,blooms=.25,mask=None,rr=26):
        A,T=s.read(im) if mask is None else mask
        if rag:
            dx=s.fbm(rr,5,.62)*rag; dy=s.fbm(rr,5,.62)*rag
            A=s.warp(A,dx,dy); T=s.warp(T,dx,dy)
        # tone spreads outside its own shape before it is cut by the wet edge
        TT=s.blur(T*A,2.5)/np.maximum(s.blur(A,2.5),.02)
        if soft: 
            q=s.blur(A,soft)+s.noise(4)*.05*min(rag,3)/3
            A=np.clip((q-.32)/.36,0,1); A=A*A*(3-2*A)
        wet=s.blur(A,bleed) if bleed else 0
        e=np.clip(A-s.blur(A,3.2),0,1)
        n=s.fbm(90,5); m=s.fbm(60,4)
        z=(m-.5); bl=np.where(z<0,np.exp(z/.10)*.55*blooms,-.5*blooms*np.exp(-z/.5))
        d=A*TT*np.clip(1+var*n+bl,.18,2.2)+edge*e*(.25+.75*TT)
        if bleed: d=d+wet*.35*np.clip(TT.max()*.5+.3*n,0,1)
        d=np.clip(d*(1+gran*s.paper),0,None)*k
        mix=np.clip(.5+.42*s.fbm(110,4),0,1)[...,None]
        a1,a2=[-np.log(np.array(c)/255) for c in (c1,c2)]
        if knock: s.D*= (1-knock*A)[...,None]
        s.D+=d[...,None]*(a1*mix+a2*(1-mix)).astype(np.float32)
    def out(s,paper=(240,238,230)):
        lit=1+.012*np.clip(s.blur(s.paper,.5)-np.roll(s.blur(s.paper,.5),(1,1),(0,1)),-2.5,2.5)
        rgb=np.array(paper)/255*np.exp(-s.D)*lit[...,None]
        return np.clip(rgb*255,0,255).astype(np.uint8)
