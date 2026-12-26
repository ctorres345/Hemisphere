import subprocess,re,time,sys,os
import xml.etree.ElementTree as ET
ADB=os.environ['ANDROID_HOME']+'/platform-tools/adb'
os.makedirs('shots',exist_ok=True)
def adb(*a,t=60):
    r=subprocess.run([ADB,*a],capture_output=True,timeout=t); return (r.stdout+r.stderr).decode(errors='replace')
def sh(c,t=60): return adb('shell',c,t=t)
def nodes():
    for _ in range(4):
        sh('rm -f /sdcard/u.xml'); sh('uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
        try:
            root=ET.fromstring(x[x.index('<?xml'):]) ; break
        except Exception as e: time.sleep(1)
    else: return []
    out=[]
    for n in root.iter('node'):
        l,t,r,b=map(int,re.findall(r'\d+',n.get('bounds')))
        out.append((n.get('text') or '',n.get('content-desc') or '',(l+r)//2,(t+b)//2,n.get('focused')=='true',n.get('package')))
    return out
def find(text,wait=15,exact=True):
    end=time.time()+wait
    while True:
        for n in nodes():
            for s in n[:2]:
                if (s==text) if exact else (text in s): return n
        if time.time()>end: return None
def texts(): return [s for n in nodes() for s in n[:2] if s]
def tap(text,wait=15,long=False,exact=True):
    n=find(text,wait,exact)
    if not n: print('!! not found:',text,'| on screen:',texts()[:40]); shot('missing-'+re.sub(r'\W','',text)); return False
    x,y=n[2],n[3]; sh(f'input swipe {x} {y} {x} {y} 900' if long else f'input tap {x} {y}'); time.sleep(1.2); return True
k=[0]
def shot(name):
    k[0]+=1; f=f'{k[0]:02d}-{name}.png'
    sh('screencap -p /sdcard/s.png'); adb('pull','/sdcard/s.png','shots/'+f)
def probe(): 
    o=adb('logcat','-d','-s','PROBE:I'); adb('logcat','-c'); return [l.split('PROBE',1)[1] for l in o.splitlines() if 'PROBE' in l]
def crash(): return [l for l in adb('logcat','-d','-b','crash').splitlines() if 'hemisphere' in l or 'Exception' in l][:12]
PKG='io.github.ctorres345.hemisphere'
def setup():
    global CARD
    print(adb('root')); time.sleep(3); adb('wait-for-device')
    sh('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put secure immersive_mode_confirmations confirmed')
    p=[l.split(':')[1] for l in sh('pm list packages').split() if PKG in l]; print(p)
    sh(f'appops set {p[0]} MANAGE_EXTERNAL_STORAGE allow')
    for q in ('READ_EXTERNAL_STORAGE','WRITE_EXTERNAL_STORAGE','POST_NOTIFICATIONS'): sh(f'pm grant {p[0]} android.permission.{q}')
    for _ in range(40):
        c=[l.split()[-1] for l in sh('sm list-volumes public').splitlines() if 'mounted' in l]
        if c: break
        time.sleep(2)
    CARD=c[0] if c else None; print('card',CARD, sh('getprop ro.build.version.sdk'))
    return p[0],CARD
def start(p): sh(f'am force-stop {p}'); sh(f'monkey -p {p} -c android.intent.category.LAUNCHER 1'); time.sleep(5)

def b64(*names):
    import glob,base64
    for f in sorted(glob.glob('shots/*.png')):
        if any(n in f for n in names):
            subprocess.run(['convert',f,'-resize','540x','-quality','70','/tmp/o.jpg']); print('IMG',os.path.basename(f)[:-4],base64.b64encode(open('/tmp/o.jpg','rb').read()).decode())
def allow():
    if find('ALLOW',2): tap('ALLOW'); time.sleep(2)
def pick(name='Probe one'):
    """Picks an app in the share sheet, scrolling it."""
    for _ in range(5):
        n=find(name,2)
        if n: sh(f'input tap {n[2]} {n[3]}'); time.sleep(3); return True
        sh('input swipe 540 1900 540 700 300'); time.sleep(1.5)
    print('!! no',name,texts()[:40]); return False
