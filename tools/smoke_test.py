"""Run only on the dedicated Android emulator; never grants permissions on a physical phone.
Prerequisite: app and QA APKs installed, consent granted, accessibility service enabled,
and the app's Start button pressed. Does not use UiAutomator while automation runs,
because a UiAutomation client can suppress other accessibility services.
"""
import argparse
import json
from pathlib import Path
import subprocess
import time
import xml.etree.ElementTree as ET

from qa_environment import ADB, OUT, SERIAL

parser=argparse.ArgumentParser()
parser.add_argument('--serial',default=SERIAL)
args=parser.parse_args()
assert args.serial.startswith('emulator-'), 'Only an emulator may be used'
results=[]

def adb(*cmd, binary=False):
    return subprocess.check_output([str(ADB),'-s',args.serial,*cmd],timeout=25,text=not binary)

def scene(mode, landscape=False, free=False):
    adb('shell','am','force-stop','cn.local.lightswipe.qa')
    adb('shell','am','start','-W','-n','cn.local.lightswipe.qa/.FixtureActivity',
        '--es','mode',mode,'--ez','landscape',str(landscape).lower(),'--ez','freeRotate',str(free).lower())

def result():
    root=ET.fromstring(adb('shell','run-as','cn.local.lightswipe.qa','cat','shared_prefs/qa.xml'))
    return {e.get('name'): e.get('value',e.text) for e in root}

def count(): return int(result()['swipes'])

def capture(name): (OUT/(name+'.png')).write_bytes(adb('exec-out','screencap','-p',binary=True))

def wait_swipe(timeout=15):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        if count()>0:return result()
        time.sleep(.4)
    capture('failure'); raise AssertionError('No swipe before timeout')

def clear_ad(landscape=False):
    # Allow three complete OCR/native observations even on a slow, cold emulator.
    # A stuck ad intentionally cannot rearm until this readable non-ad transition is confirmed.
    scene('normal',landscape);time.sleep(8)
    assert count()==0,'Normal drama was swiped'

def record(name,detail):
    results.append({'case':name,'passed':True,'detail':detail})
    (OUT/'smoke.json').write_text(json.dumps(results,ensure_ascii=False,indent=2))
    print(name,detail,flush=True)

for landscape in [False,True]:
    orientation='landscape' if landscape else 'portrait'
    clear_ad(landscape)
    scene('wait',landscape)
    time.sleep(1.5);assert count()==0,'Swiped before countdown ended'
    done=wait_swipe();assert int(done['delay'])>=4000,done
    time.sleep(3);assert count()==1,'Repeated swipe into drama'
    capture(orientation+'-after-countdown')
    record(orientation+' countdown',done)
    clear_ad(landscape)
    scene('ready',landscape);done=wait_swipe();time.sleep(3);assert count()==1
    record(orientation+' ready',done)
    clear_ad(landscape)
    scene('negative',landscape);time.sleep(6);assert count()==0
    record(orientation+' negative hint','no swipe')

clear_ad()
scene('stuck');done=wait_swipe();time.sleep(10);assert count()==1
capture('stuck-ad-latched');record('same ad remains','one swipe, no blind retry')

clear_ad()
adb('shell','settings','put','system','accelerometer_rotation','0')
adb('shell','settings','put','system','user_rotation','0')
scene('wait',free=True);time.sleep(1)
adb('shell','settings','put','system','user_rotation','1')
done=wait_swipe(20);assert int(done['delay'])>=4000
time.sleep(3);assert count()==1
record('rotate during countdown',done)
adb('shell','settings','put','system','user_rotation','0')
clear_ad()
print('All smoke cases passed',flush=True)
