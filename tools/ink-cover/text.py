
import sys
from PIL import Image,ImageDraw,ImageFont
S=int(sys.argv[1]); im=Image.open(f'art_{S}.png').convert('RGB'); d=ImageDraw.Draw(im); F='/home/mista/Проекты/typ0/fonts/OTF/typ0%s.otf'
def t(x,y,s,wt,size,col,tr):
    f=ImageFont.truetype(F%wt,round(size*S)); x*=S
    for i,ch in enumerate(s):
        c=col[i] if isinstance(col,list) else col
        d.text((x,y*S),ch,font=f,fill=c,anchor='ls'); x+=(f.getlength(s[i:i+2])-f.getlength(s[i+1:i+2]))+tr*size*S
INK=(20,20,19); M=(94,93,88)
t(86,214,'cl0udly','Display-Bold',150,INK,-.018)
t(92,280,'v0.0.5 beta-1','-Medium',35,M,0)
t(90,372,'It makes apps now.','Display-Medium',52,INK,-.012)
t(90,640,'almost','Display-Bold',33,[INK]*5+[(176,173,163)],-.018)
im.save(f'cover_{S}.png')
if S==2: im.resize((1280,720),Image.LANCZOS).save('v0.0.5-beta-1.jpg',quality=93,subsampling=0)
