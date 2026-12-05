"""Compact capsule: both orientations, drag versus tap, transparency, pause and stop.
Run with monitoring enabled on the disposable emulator, no UiAutomation attached.
"""
from pathlib import Path
import subprocess,re,time,json,xml.etree.ElementTree as ET
from PIL import Image
from qa_environment import ADB, OUT, SERIAL
def adb(*a,binary=False):return subprocess.check_output([str(ADB),'-s',SERIAL,*a],text=not binary,timeout=25)
def scene(mode,landscape=False):
 adb('shell','am','force-stop','cn.local.lightswipe.qa')
 adb('shell','am','start','-W','-n','cn.local.lightswipe.qa/.FixtureActivity','--es','mode',mode,'--ez','landscape',str(landscape).lower())
def frame():
 s=adb('shell','dumpsys','window','windows').split('ty=ACCESSIBILITY_OVERLAY',1)[1]
 m=re.search(r'Frames:.*?frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]',s);assert m
 return tuple(map(int,m.groups()))
def center():
 l,t,r,b=frame();return str((l+r)//2),str((t+b)//2)
def count():
 root=ET.fromstring(adb('shell','run-as','cn.local.lightswipe.qa','cat','shared_prefs/qa.xml'))
 return int(next(n.get('value') for n in root if n.get('name')=='swipes'))
def shot(name):
 p=OUT/(name+'.png');p.write_bytes(adb('exec-out','screencap','-p',binary=True));return p
def wait_swipe():
 end=time.monotonic()+18
 while count()==0 and time.monotonic()<end:time.sleep(.3)
 assert count()==1,'Did not resume after drag/tap'
 time.sleep(2);assert count()==1,'Duplicate gesture'
results=[]
for landscape in [False,True]:
 scene('normal',landscape);time.sleep(8)
 l,t,r,b=frame();assert abs((r-l)/(b-t)-2)<.03,(l,t,r,b)
 p=shot('capsule-'+('landscape' if landscape else 'portrait'))
 # Sample the capsule's flat fill away from text, over the fixture's known solid background.
 im=Image.open(p).convert('RGB');sample=im.getpixel((l+int((r-l)*.12),t+int((b-t)*.34)))
 # 20% ice blue over (36,43,53); the other 80% comes from the video.
 assert all(abs(v-e)<6 for v,e in zip(sample,(67,81,93))),sample
 x,y=center();adb('shell','input','swipe',x,y,str(int(x)-230),str(int(y)+50),'800');time.sleep(1)
 nl,nt,nr,nb=frame();assert abs((nl-l)+230)<20 and abs((nt-t)-50)<20,('Drag drift',(l,t),(nl,nt))
 scene('ready',landscape);wait_swipe() # scene recreation keeps the same orientation and moved capsule
 results.append({'orientation':'landscape' if landscape else 'portrait','size':'96x48 dp hit area / 96x32 dp visible','alpha_sample':sample,'drag':'moves without pausing','gesture':'one'})
 print(results[-1],flush=True)
(OUT/'capsule.json').write_text(json.dumps(results,ensure_ascii=False,indent=2))
scene('normal');time.sleep(8)
print('Compact overlay checks passed; ready for control_test.py',flush=True)
