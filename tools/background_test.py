"""Foreground-only and screen-off behavior on the dedicated emulator.
Prerequisite: service connected and monitoring; no UiAutomation while monitoring.
"""
from pathlib import Path
import subprocess,time,json,xml.etree.ElementTree as ET
from qa_environment import ADB, OUT, SERIAL
def adb(*args):return subprocess.check_output([str(ADB),'-s',SERIAL,*args],text=True,timeout=25)
def scene(mode):
 adb('shell','am','force-stop','cn.local.lightswipe.qa')
 adb('shell','am','start','-W','-n','cn.local.lightswipe.qa/.FixtureActivity','--es','mode',mode)
def count():
 root=ET.fromstring(adb('shell','run-as','cn.local.lightswipe.qa','cat','shared_prefs/qa.xml'))
 return int(next(n.get('value') for n in root if n.get('name')=='swipes'))
def overlay():return 'ty=ACCESSIBILITY_OVERLAY' in adb('shell','dumpsys','window','windows')
def clear():scene('normal');time.sleep(8);assert count()==0
results=[]
def record(case):results.append({'case':case,'passed':True});print(case,'passed',flush=True);(OUT/'background.json').write_text(json.dumps(results,ensure_ascii=False,indent=2))
def wait_swipe():
 end=time.monotonic()+18
 while time.monotonic()<end and count()==0:time.sleep(.4)
 assert count()==1,'Expected one gesture after returning to target'
 time.sleep(3);assert count()==1,'Repeated gesture'
clear()
# Leave during the countdown; the target becomes eligible while behind the launcher.
scene('wait');time.sleep(.7);adb('shell','input','keyevent','3');time.sleep(6)
assert count()==0,'Gesture reached background target';assert not overlay(),'Overlay remained on launcher'
record('Hongguo background: no gesture, overlay hidden')
adb('shell','am','start','-W','-n','cn.local.lightswipe.qa/.FixtureActivity','-f','0x10200000')
wait_swipe();record('Helper background: return to target resumes once')
clear();scene('wait');time.sleep(.7);adb('shell','input','keyevent','223');time.sleep(6)
assert count()==0,'Gesture while screen off';assert not overlay(),'Overlay remained while screen off'
assert 'mWakefulness=Asleep' in adb('shell','dumpsys','power')
record('Screen off: no gesture, overlay hidden')
adb('shell','input','keyevent','224');adb('shell','wm','dismiss-keyguard');wait_swipe()
record('Wake and unlock: resumes once')
clear()
# A system-rebound service must require the user to start again.
adb('shell','settings','delete','secure','enabled_accessibility_services');time.sleep(1)
adb('shell','settings','put','secure','enabled_accessibility_services','cn.local.lightswipe/cn.local.lightswipe.SwipeService');time.sleep(2)
scene('ready');time.sleep(7);assert count()==0;assert not overlay()
record('Service reconnect: remains stopped until manual Start')
print('All background cases passed',flush=True)
