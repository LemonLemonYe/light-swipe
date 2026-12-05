"""Tutorial UI checks on the disposable emulator, before enabling monitoring."""
from pathlib import Path
import subprocess,time,re,json,xml.etree.ElementTree as ET
from qa_environment import ADB, OUT, SERIAL
def adb(*args,binary=False):return subprocess.check_output([str(ADB),'-s',SERIAL,*args],text=not binary,timeout=25)
def tree():
 adb('shell','uiautomator','dump','/sdcard/window.xml')
 return ET.fromstring(adb('shell','cat','/sdcard/window.xml'))
def tap(text,scroll=True):
 for _ in range(20 if scroll else 1):
  for n in tree().iter('node'):
   if n.get('text')==text:
    l,t,r,b=map(int,re.findall(r'\d+',n.get('bounds')))
    if b-t>90 and b<2274:
     adb('shell','input','tap',str((l+r)//2),str((t+b)//2));time.sleep(.5);return
  if scroll:adb('shell','input','swipe','450','1950','450','850','350')
 raise AssertionError('Missing reachable button: '+text)
def shot(name):(OUT/(name+'.png')).write_bytes(adb('exec-out','screencap','-p',binary=True))
def check_settings(label):
 tap(label);time.sleep(.6)
 focus=adb('shell','dumpsys','activity','activities')
 assert re.search(r'topResumedActivity=.*com.android.settings',focus),label
 adb('shell','input','keyevent','4');time.sleep(.5)
 assert re.search(r'topResumedActivity=.*SetupActivity',adb('shell','dumpsys','activity','activities')),label
 print('Settings link passed:',label,flush=True)
tap('设置教程与后台运行');shot('guide-top-portrait')
tap('打开无障碍设置')
if any(n.get('text')=='同意并前往设置' for n in tree().iter('node')):tap('同意并前往设置',False)
assert re.search(r'topResumedActivity=.*com.android.settings',adb('shell','dumpsys','activity','activities'))
adb('shell','input','keyevent','4');time.sleep(.5)
check_settings('打开轻滑助手应用信息')
check_settings('打开电池设置');shot('guide-battery-portrait')
check_settings('打开手机设置（搜索后台耗电 / 自启动）')
tap('返回首页，准备开始')
assert re.search(r'topResumedActivity=.*MainActivity',adb('shell','dumpsys','activity','activities'))
tap('设置教程与后台运行')
adb('shell','settings','put','system','accelerometer_rotation','0');adb('shell','settings','put','system','user_rotation','1');time.sleep(1)
shot('guide-top-landscape')
assert any(n.get('text')=='设置与后台使用' for n in tree().iter('node'))
adb('shell','settings','put','system','user_rotation','0');time.sleep(.5)
adb('shell','input','keyevent','4')
(OUT/'setup.json').write_text(json.dumps({'guide':'portrait + landscape rendered','links':'accessibility / app info / battery / settings open and return','consent':'accepted in UI; no service enabled by tutorial'},ensure_ascii=False,indent=2))
print('Tutorial checks passed',flush=True)
