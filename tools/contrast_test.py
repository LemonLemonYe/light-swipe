"""Validate visible glyph colors over a light and dark target scene without UiAutomation."""
from pathlib import Path
import subprocess,time,re,json
from PIL import Image
from qa_environment import ADB, OUT, SERIAL
def adb(*a,binary=False):return subprocess.check_output([str(ADB),'-s',SERIAL,*a],text=not binary,timeout=25)
results=[]
for light in [True,False]:
 adb('shell','am','force-stop','cn.local.lightswipe.qa')
 adb('shell','am','start','-W','-n','cn.local.lightswipe.qa/.FixtureActivity','--es','mode','normal','--ez','light',str(light).lower())
 time.sleep(7)
 s=adb('shell','dumpsys','window','windows').split('ty=ACCESSIBILITY_OVERLAY',1)[1]
 m=re.search(r'Frames:.*?frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]',s);assert m
 l,t,r,b=map(int,m.groups());p=OUT/('ice-blue-'+('light' if light else 'dark')+'.png')
 p.write_bytes(adb('exec-out','screencap','-p',binary=True));im=Image.open(p).convert('RGB')
 pixels=[im.getpixel((x,y)) for y in range(t+int((b-t)*.36),t+int((b-t)*.65)) for x in range(l+int((r-l)*.2),l+int((r-l)*.75))]
 black=sum(max(c)<10 for c in pixels);white=sum(min(c)>245 for c in pixels)
 assert (black>35 and black>white) if light else (white>35 and white>black),(light,black,white)
 results.append({'scene':'light' if light else 'dark','ink':'black' if light else 'white','black_pixels':black,'white_pixels':white})
 print(results[-1],flush=True)
(OUT/'contrast.json').write_text(json.dumps(results,indent=2))
print('Automatic glyph contrast passed',flush=True)
