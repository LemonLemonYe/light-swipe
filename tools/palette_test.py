"""Exercise the four appearance choices before enabling the accessibility service."""
from pathlib import Path
import subprocess,time,re,json,xml.etree.ElementTree as E
from qa_environment import ADB, OUT, SERIAL
def adb(*a,binary=False):return subprocess.check_output([str(ADB),'-s',SERIAL,*a],text=not binary,timeout=25)
def tree():
 adb('shell','uiautomator','dump','/sdcard/window.xml');return E.fromstring(adb('shell','cat','/sdcard/window.xml'))
def tap(label,prefix=False):
 for _ in range(18):
  for n in tree().iter('node'):
   match=n.get('text','').startswith(label) if prefix else n.get('text')==label
   if match:
    l,t,r,b=map(int,re.findall(r'\d+',n.get('bounds')))
    if b-t>65 and b<2274:
     adb('shell','input','tap',str((l+r)//2),str((t+b)//2));time.sleep(.4);return
  adb('shell','input','swipe','450','1950','450','900','300')
 raise AssertionError(label)
names=['冰晶蓝','薄荷绿','奶油白','樱花粉']
for index in [1,2,3,0]:
 tap('悬浮配色 ·',True)
 available={n.get('text') for n in tree().iter('node')}
 assert all(n in available for n in names),available
 if index==1:(OUT/'palette-dialog.png').write_bytes(adb('exec-out','screencap','-p',binary=True))
 tap(names[index]);time.sleep(.2)
 prefs=E.fromstring(adb('shell','su','0','cat','/data/data/cn.local.lightswipe/shared_prefs/settings.xml'))
 assert int(next(n.get('value') for n in prefs if n.get('name')=='overlayPalette'))==index
 print('Selected and saved',names[index],flush=True)
adb('shell','am','force-stop','cn.local.lightswipe')
adb('shell','am','start','-W','-n','cn.local.lightswipe/.MainActivity','-f','0x10008000');time.sleep(1)
tap('悬浮配色 · 冰晶蓝')
assert any(n.get('text')=='冰晶蓝' and n.get('checked')=='true' for n in tree().iter('node'))
adb('shell','input','keyevent','4')
(OUT/'palette.json').write_text(json.dumps({'choices':names,'saved_across_process_restart':True,'default':'冰晶蓝','transparency':'80%'},ensure_ascii=False,indent=2))
print('Palette selection and persistence passed',flush=True)
