"""Verify floating pause/resume/stop on the dedicated emulator after smoke_test.py."""
from pathlib import Path
import subprocess,re,time,json,xml.etree.ElementTree as ET
from qa_environment import ADB, OUT, SERIAL
def adb(*args,binary=False):return subprocess.check_output([str(ADB),'-s',SERIAL,*args],text=not binary,timeout=25)
def count():
 root=ET.fromstring(adb('shell','run-as','cn.local.lightswipe.qa','cat','shared_prefs/qa.xml'))
 return int(next(n.get('value') for n in root if n.get('name')=='swipes'))
def scene(mode):
 adb('shell','am','force-stop','cn.local.lightswipe.qa')
 adb('shell','am','start','-W','-n','cn.local.lightswipe.qa/.FixtureActivity','--es','mode',mode)
def button():
 s=adb('shell','dumpsys','window','windows').split('ty=ACCESSIBILITY_OVERLAY',1)[1]
 m=re.search(r'Frames:.*?frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]',s)
 assert m,'No floating control frame'
 l,t,r,b=map(int,m.groups());return str((l+r)//2),str(round(t+(b-t)*.72))
def capture(name):(OUT/(name+'.png')).write_bytes(adb('exec-out','screencap','-p',binary=True))
x,y=button();adb('shell','input','tap',x,y)
scene('ready');time.sleep(7);assert count()==0,'Pause failed';capture('paused')
x,y=button();adb('shell','input','tap',x,y)
end=time.monotonic()+15
while count()==0 and time.monotonic()<end:time.sleep(.4)
assert count()==1,'Resume did not execute';time.sleep(3);assert count()==1,'Repeated gesture after resume'
capture('resumed')
x,y=button();adb('shell','input','swipe',x,y,x,y,'1000')
scene('ready');time.sleep(6);assert count()==0,'Stop failed'
assert 'ty=ACCESSIBILITY_OVERLAY' not in adb('shell','dumpsys','window','windows'),'Overlay remained after stop'
(OUT/'controls.json').write_text(json.dumps({'pause':'passed; no gestures for 7s on eligible ad','resume':'passed; exactly one gesture','long_press_stop':'passed; no gestures and overlay removed'},ensure_ascii=False,indent=2))
print('Pause, resume, and long-press stop passed',flush=True)
