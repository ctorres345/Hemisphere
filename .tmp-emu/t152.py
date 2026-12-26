import subprocess
subprocess.run('sudo apt-get install -y imagemagick ffmpeg >/dev/null 2>&1',shell=True)
from lib import *
p,c=setup(); api=int(sh('getprop ro.build.version.sdk'))
sh('settings put secure show_ime_with_hard_keyboard 1')
open('big.txt','w').write(''.join(f'{i:06d} input_player1_button = "nul" # some text\n' for i in range(21000)))
open('crlf.cfg','wb').write(b'video_driver = "gl"\r\nvideo_smooth = "false"\r\n'); open('utf16.ini','wb').write('\ufeffname=Pokémon\r\n'.encode('utf-16-le'))
open('bin.dat','wb').write(bytes(range(256))*20)
D='/sdcard/AAA'; sh(f'mkdir -p {D}')
for f in ('big.txt','crlf.cfg','utf16.ini','bin.dat'): adb('push',f,f'{D}/{f}')
if c: sh(f'mkdir -p /storage/{c}/BBB'); adb('push','crlf.cfg',f'/storage/{c}/BBB/card.cfg')
start(p); allow(); time.sleep(2)
def folder(name='AAA'):
    sh('input keyevent HOME'); start(p); allow(); time.sleep(1)
    if name=='AAA': tap('AAA',8)
def menu(name):
    for i in range(14):
        sh('input keyevent DPAD_DOWN' if i<11 else 'input keyevent DPAD_UP'); n=find(name)
        if n and any(m[4] and abs(m[3]-n[3])<40 for m in nodes()):
            sh('input keyevent MENU'); time.sleep(1.5); return
    print('!! no focus on',name,texts()[:30])
def edit(name): menu(name); shot('menu'); return tap('Edit text',5)
def save(wait=1):
    # uiautomator on Android 9 sees nothing while the cursor blinks, so Save is pressed by its place
    sh(f'input tap {SAVE[0]} {SAVE[1]}'); time.sleep(wait)
SAVE=(1010,224)
def where():
    global SAVE
    n=find('Save',5)
    if n: SAVE=(n[2],n[3])
    print('Save at',SAVE)
def md5(f): return sh(f'md5sum {f}').split()[0]
def cat(f): return adb('exec-out','cat',f)
def step(n,*a): print(n,*a); cr=crash(); cr and print('CRASH',cr)
def rec(name,f):
    r=subprocess.Popen([ADB,'shell','screenrecord','--size','540x1170','--bit-rate','2000000','/sdcard/r.mp4']); time.sleep(1.5); f(); time.sleep(1.5)
    sh('pkill -INT screenrecord'); r.wait(20); time.sleep(1); adb('pull','/sdcard/r.mp4',f'shots/{name}.mp4')
    print(subprocess.run(['ffmpeg','-v','error','-y','-i',f'shots/{name}.mp4','-vf','fps=5,scale=300:-1,split[a][b];[a]palettegen=max_colors=48[p];[b][p]paletteuse=dither=none',f'shots/{name}.gif'],capture_output=True,text=True).stderr[:300])
def frames(f):
    sh(f'dumpsys gfxinfo {p} reset'); f(); o=sh(f'dumpsys gfxinfo {p}'); return [l.strip() for l in o.splitlines() if re.search('Total frames|Janky frames:|percentile',l) and 'gpu' not in l][:6]
folder(); before=md5(D+'/crlf.cfg')
def first():
    edit('crlf.cfg'); time.sleep(1); tap('Save'); time.sleep(1)
def body():
    n=nodes(); h=max([m for m in n if 'video_driver' in m[0]] or [('','',540,600)],key=lambda m:len(m[0])); sh('input tap 700 330'); time.sleep(2)
rec('edit',lambda:(edit('crlf.cfg'),time.sleep(1),where(),body(),sh('input text "smooth"'),time.sleep(1),shot('keyboard'),save(1)))
step('1 crlf saved',repr(cat(D+'/crlf.cfg')),before!=md5(D+'/crlf.cfg'),texts()[:12])
sh('ls -la '+D); print(sh('ls -la '+D))
sh('input text "zz"'); time.sleep(.5); sh('input keyevent BACK'); time.sleep(1); sh('input keyevent BACK') if not find('Keep editing',2) else None
time.sleep(1); shot('unsaved'); step('2 back asks',texts()[:20]); tap('Keep editing')
# the system closes the app
sh('input keyevent HOME'); time.sleep(2); sh(f'am kill {p}'); time.sleep(1); print('pid after kill',sh(f'pidof {p}')); sh(f'monkey -p {p} -c android.intent.category.LAUNCHER 1'); time.sleep(5)
shot('restored'); step('3 after kill',texts()[:14]); print('drafts',sh(f'run-as {p} ls -la no_backup/text-drafts no_backup/text-saves'))
# someone else changes it
sh(f'echo other >> {D}/crlf.cfg'); save(2); shot('changed'); step('4 changed',texts()[:20]); tap('Save a copy'); time.sleep(1); step('4 copy',sh('ls '+D),texts()[:6]); print('drafts',sh(f'run-as {p} ls no_backup/text-drafts'))
folder(); edit('utf16.ini'); time.sleep(1); step('5 utf16',texts()[:10]); shot('utf16')
folder(); edit('bin.dat'); time.sleep(1); step('6 binary',texts()[:10])
folder(); t=time.time(); edit('big.txt'); find('UTF-8',20,False); step('7 big opened',texts()[1:4][:1] and [s[:60] for s in texts()[:10]]); shot('big')
sh('input tap 540 900'); time.sleep(2)
def typing():
    for _ in range(12): sh('input text "abc"')
def scroll():
    for _ in range(6): sh('input swipe 540 1000 540 450 120'); time.sleep(.3)
print('typing',frames(typing)); shot('typed')
rec('big',lambda:(sh('input text "hello"'),sh('input keyevent BACK'),time.sleep(1),print('scroll',frames(scroll)),sh('input tap 540 900'),sh('input text "end"')))
t=time.time(); save(2); step('7 big saved',sh(f'grep -c abcabcabc {D}/big.txt; grep -n end {D}/big.txt | head -3; wc -c {D}/big.txt')); shot('bigsaved')
print('mem',[l.strip() for l in sh(f'dumpsys meminfo {p}').splitlines() if 'TOTAL' in l][:1]); print('anr',[l for l in adb('logcat','-d').splitlines() if 'ANR in' in l][:3])
# gamepad
sh('input keyevent BACK'); folder(); edit('utf16.ini'); time.sleep(1); sh('input gamepad keyevent DPAD_DOWN'); time.sleep(.5); shot('pad-text'); sh('input gamepad keyevent BUTTON_X'); time.sleep(.7); shot('pad-save'); step('8 pad X',[n[:2] for n in nodes() if n[4]])
for _ in range(3): sh('input gamepad keyevent DPAD_LEFT'); time.sleep(.4)
sh('input gamepad keyevent BUTTON_A'); time.sleep(1); sh('input text name'); time.sleep(1); shot('pad-find'); step('8 pad find',[n[:2] for n in nodes() if n[4]],texts()[:14])
sh('input keyevent BACK'); time.sleep(1); sh('input gamepad keyevent BUTTON_B'); time.sleep(1); step('8 pad B',[n[:2] for n in nodes() if n[4]]); sh('input gamepad keyevent BUTTON_A'); time.sleep(1.5); shot('pad-keyboard')
if c:
    sh('input keyevent BACK'); sh('input keyevent BACK'); folder('x'); shot('home'); print(texts()[:30])
    n=find('Places',3) or find('Open places',2); n and sh(f'input tap {n[2]} {n[3]}'); time.sleep(1); print(texts()[:30])
    n=[m for m in nodes() if re.search('SD card|SDCARD|Virtual',m[0])]; n and sh(f'input tap {n[0][2]} {n[0][3]}'); time.sleep(2); tap('BBB',8); edit('card.cfg'); time.sleep(1); sh('input tap 700 330'); time.sleep(1); sh('input text card'); time.sleep(.5)
    v=[l.split()[0] for l in sh('sm list-volumes public').splitlines()][0]
    sh(f'sm unmount {v}'); time.sleep(3); step('9 card out',texts()[:12]); save(2); shot('card-out'); step('9 save says',texts()[:14])
    sh(f'sm mount {v}'); time.sleep(5); save(2); step('9 card back',texts()[:14],repr(cat(f'/storage/{c}/BBB/card.cfg')),sh(f'ls -la /storage/{c}/BBB'))
print('crash',crash())
b64('.png')
for g in ('edit','big'):
    import base64; print('IMG',g+'.gif',base64.b64encode(open(f'shots/{g}.gif','rb').read()).decode())
