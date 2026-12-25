import subprocess,time,re,json,io,os,sys
from PIL import Image
P='org.atr.dbms'; OUT='video-tmp/shots'; os.makedirs(OUT,exist_ok=True); N=[9]; META={}
def sh(c,t=90):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return ''
def nodes():
    for _ in range(3):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
        if '<node' in x: break
        time.sleep(1)
    out=[]
    for n in re.findall(r'<node [^>]*>',x):
        g=lambda k:(re.search(' '+k+'="([^"]*)"',n) or [0,''])[1]
        t=g('text') or g('content-desc') or g('hint')
        if t: out.append((t.replace('&#10;',' ').replace('&amp;','&'),list(map(int,re.findall(r'\d+',g('bounds')))),g('class').split('.')[-1]))
    return out
def snap(name,ns=None):
    N[0]+=1; k='%02d-%s'%(N[0],name)
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
    im.save('%s/%s.jpg'%(OUT,k),quality=90); META[k]={'nodes':ns if ns is not None else nodes()}
    json.dump(META,open(OUT+'/meta.json','w'),ensure_ascii=False,indent=0); print('SNAP',k,[a[0][:40] for a in META[k]['nodes']][:25],flush=True); return k
def find(p,ns=None):
    for t,b,c in (nodes() if ns is None else ns):
        if re.search(p,t) and len(b)==4 and b[2]>b[0] and b[3]>b[1]: return b
def tapb(b): sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2))
def step(name,p,wait=2.5):
    """snapshot, remember what is tapped, tap it"""
    ns=nodes(); b=find(p,ns); k=snap(name,ns); META[k]['tap']=b; json.dump(META,open(OUT+'/meta.json','w'),ensure_ascii=False,indent=0)
    if b: tapb(b); time.sleep(wait)
    else: print('!! not found',p,flush=True)
    return bool(b)
def typ(s): sh("input text '%s'"%s.replace(' ','%s')); time.sleep(1)
def part(f):
    try: f()
    except Exception as e: print('!! PART',f.__name__,repr(e),flush=True); snap('err-'+f.__name__)

def install():
    sh('settings put global development_settings_enabled 1; settings put system screen_off_timeout 1800000')
    open('/tmp/cl','w').write('chrome --disable-fre --no-first-run --no-default-browser-check'); subprocess.run(['adb','push','/tmp/cl','/data/local/tmp/chrome-command-line'],capture_output=True); sh('chmod 644 /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome')
    print('chrome',sh('pm list packages chrome'))
    sh('am start -a android.intent.action.VIEW -d about:blank com.android.chrome'); time.sleep(10)
    for _ in range(4):
        b=find(r'^(Use without an account|No thanks|Got it|Accept & continue|Skip|No, thanks)$')
        if not b: break
        tapb(b); time.sleep(3)
    snap('chrome-blank')
    sh('am start -a android.intent.action.VIEW -d https://atrdbms.github.io/atr-dbms/get-app.html com.android.chrome'); time.sleep(6)
    last=None; idle=0
    pats=[r'^Download anyway$',r'^Allow$',r'^(Settings|SETTINGS)$',r'^Allow from this source$',r'^(Install|INSTALL)$',r'^(Open|OPEN)$',r'^Continue$']
    allowed=False
    for i in range(45):
        ns=nodes()
        if any(re.search(r'^App installed',t) for t,_,_ in ns): snap('installed',ns); break
        if allowed and find(r'^Allow from this source$',ns): sh('input keyevent 4'); time.sleep(3); continue
        hit=next(((p,find(p,ns)) for p in pats if find(p,ns)),None)
        if not hit:
            t=' '.join(x[0] for x in ns)
            if t!=last and idle<14: snap('dl-wait',ns); idle+=1; last=t
            time.sleep(4); continue
        k=snap('inst-'+re.sub(r'\W','',hit[0])[:14],ns); META[k]['tap']=hit[1]; tapb(hit[1]); time.sleep(3)
        if 'Allow from' in hit[0]: allowed=True; snap('allowed-on')
    sh('input keyevent 3'); time.sleep(2); sh('input swipe 540 1900 540 500 300'); time.sleep(3); snap('app-drawer')

def register():
    sh('am force-stop com.android.chrome'); print(subprocess.run('adb uninstall org.atr.dbms; adb install /tmp/demo.apk',shell=True,capture_output=True,text=True).stdout)
    sh('settings put system screen_off_timeout 1800000'); sh('locksettings set-pin 1234'); sh('cmd uimode night no'); sh('settings put secure location_mode 3')
    subprocess.run('adb emu geo fix 78.8301 16.3742',shell=True)
    sh('am start -n %s/.MainActivity'%P); time.sleep(14)
    snap('welcome')
    step('name','^Name$',2); typ('Ravi'); time.sleep(3)
    k=snap('name-list'); META[k]['tap']=[122,825,958,960]; sh('input tap 400 880'); time.sleep(2); sh('input keyevent 111'); time.sleep(1)
    snap('name-filled')
    b=find('^Mobile number'); 
    if not b: sh('input swipe 540 1400 540 900 300'); time.sleep(1)
    step('mobile','^Mobile number',2); typ('9876543210'); sh('input keyevent 111'); time.sleep(1)
    if not find('^Gmail address'): sh('input swipe 540 1400 540 900 300'); time.sleep(1)
    step('gmail','^Gmail address',2); typ('demo.officer@gmail.com'); sh('input keyevent 111'); time.sleep(1)
    step('send-code','^(Send code|SEND CODE)$',2)
    step('mobile-ok','^(Yes, correct|YES, CORRECT)$',3)
    step('otp','^6-digit code$',1.5); typ('123456'); sh('input keyevent 111'); time.sleep(1)
    step('verify','^(Verify|VERIFY)$',3)
    step('perm-loc','While using the app',3)
    step('perm-note','^Allow$',4)
def login():
    snap('gate'); step('gate-pw','^(Password|Dashboard password)$',2); typ('demo1234'); time.sleep(.5); snap('gate-typed'); sh('input keyevent 111'); time.sleep(1)
    step('gate-enter','Enter dashboard',5)
    step('bio-offer','^(Yes|YES)$',4)
    if not find('M-STrIPES'): step('tab-modules','^Modules$',3)
    snap('modules-1'); sh('input swipe 540 1900 540 900 600'); time.sleep(2); snap('modules-2'); sh('input swipe 540 600 540 2000 300'); time.sleep(1)
def geo():
    subprocess.run('adb emu geo fix 78.8301 16.3742',shell=True)
    step('tab-geo','^(Geo Location|Geo)$',14); subprocess.run('adb emu geo fix 78.8302 16.3743',shell=True); time.sleep(8); snap('geo-loc')
    step('geo-nav','Geo Tracker',3); step('nav-in','^(Lat, Long|Target lat)',2); typ('16.3912,78.8455'); sh('input keyevent 111'); time.sleep(1)
    step('nav-go','^Go$',5); snap('nav-on')
    step('geo-trk','KML Track',3); step('trk-start','Start track',3)
    for i in range(14):
        subprocess.run('adb emu geo fix %f %f'%(78.8302+i*.0004+(.0002 if i%3 else 0),16.3743+i*.0003),shell=True); time.sleep(2)
    snap('trk-run'); step('trk-stop','Stop',3); snap('trk-done'); step('trk-export','Export KML',4); snap('trk-saved')
def alert():
    f=json.dumps([{'test':True,'beat':'Yerrapenta (N)','section':'Yerrapenta','range':'Kollapur','date':'2026-12-25','time':'13:20','lat':'16.3912','lon':'78.8455'}]).replace('"','&quot;')
    x=sh('cat /data/data/%s/shared_prefs/atr_fire.xml'%P); print('fireprefs',x[:300])
    open('/tmp/p.xml','w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map><string name=\"waiting\">"+f+"</string></map>")
    sh('am force-stop '+P); time.sleep(2); u=re.search(r'uid:(\d+)',sh('pm list packages -U '+P)).group(1)
    subprocess.run(['adb','push','/tmp/p.xml','/data/local/tmp/p.xml'],capture_output=True); D='/data/data/%s/shared_prefs/'%P
    sh('cp /data/local/tmp/p.xml %satr_fire.xml; chown %s:%s %satr_fire.xml; chmod 660 %satr_fire.xml; restorecon -R /data/data/%s'%(D,u,u,D,D,P))
    sh('am start -n %s/.FireAlertActivity'%P); time.sleep(5); snap('alert')
def home():
    sh('input keyevent 3'); time.sleep(2); sh('input swipe 540 1900 540 500 300'); time.sleep(3); snap('drawer-demo'); sh('input keyevent 3'); time.sleep(1)
    sh('cmd statusbar expand-notifications'); time.sleep(2); snap('notif'); sh('cmd statusbar collapse')
for f in (register,login,geo,home,alert): part(f)
json.dump(META,open(OUT+'/meta.json','w'),ensure_ascii=False,indent=0)
