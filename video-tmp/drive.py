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

def quick(name,tap=None):
    N[0]+=1; k='%02d-%s'%(N[0],name)
    Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB').save('%s/%s.jpg'%(OUT,k),quality=90)
    META[k]={'nodes':[]}
    if tap: META[k]['tap']=tap; tapb(tap)
    print('SNAP',k,flush=True)
def fix(i): subprocess.run('adb emu geo fix %f %f'%(78.8302+i*.0004+(.0002 if i%3 else 0),16.3743+i*.0003),shell=True)
def run():
    print(subprocess.run('adb install /tmp/demo.apk',shell=True,capture_output=True,text=True).stdout)
    sh('settings put system screen_off_timeout 1800000'); sh('locksettings set-pin 1234')
    for p in ('ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','POST_NOTIFICATIONS'): sh('pm grant %s android.permission.%s'%(P,p))
    u=re.search(r'uid:(\d+)',sh('pm list packages -U '+P)).group(1); D='/data/data/%s/shared_prefs'%P
    v={'name':'Ravi Kumar (Demo)','designation':'FBO','mobile':'+919876543210','email':'demo.officer@gmail.com','emailToken':'demo','place':'Yerrapenta (N) beat'}
    open('/tmp/p.xml','w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"+''.join('<string name="%s">%s</string>'%i for i in v.items())+'<boolean name="placeAsked" value="true" /></map>')
    subprocess.run(['adb','push','/tmp/p.xml','/data/local/tmp/p.xml'],capture_output=True)
    sh('mkdir -p %s; cp /data/local/tmp/p.xml %s/atr_live.xml; chown -R %s:%s %s; chmod 771 %s; chmod 660 %s/atr_live.xml; restorecon -R /data/data/%s'%(D,D,u,u,D,D,D,P))
    fix(0); sh('am start -n %s/.MainActivity'%P); time.sleep(14); quick('gate')
    sh('input tap 540 965'); time.sleep(2); typ('demo1234'); sh('input keyevent 66'); time.sleep(5); quick('bio')
    b=find('^(Yes|YES)$'); snap('bio-offer') if b else None
    if b: tapb(b)
    time.sleep(3); quick('modules')
    sh("am start -n %s/.MainActivity --es goTo '16.3912,78.8455' --es goToName 'Demo point'"%P); time.sleep(12); fix(1); time.sleep(5); quick('nav-link')
    b=find('^Clear|Clear$'); print('clear',b)
    if b: tapb(b); time.sleep(2)
    ns=nodes(); fb=find('^(Lat, Long|Target lat)',ns); gb=find('^Go$',ns); print('field',fb,gb)
    fb=fb or [60,1650,860,1770]; gb=gb or [920,1660,1030,1770]
    tapb(fb); time.sleep(3); quick('nav-focus'); sh("input text '16.3912,'"); sh("input text '78.8455'"); time.sleep(1); quick('nav-typed')
    k='%02d-nav-go'%(N[0]+1); sh('input keyevent 111'); time.sleep(2); quick('nav-go'); META[k]['tap']=gb; tapb(gb); time.sleep(5); quick('nav-on')
    b=find('KML Track'); tapb(b); time.sleep(3)
    ns=snap('trk-start'); b=find('Start track',META[ns]['nodes']); META[ns]['tap']=b; tapb(b); time.sleep(1)
    for i in range(1,16): fix(i); time.sleep(2)
    quick('trk-run'); b2=find('Stop',META[ns]['nodes']); print('stop',b2); tapb(b2); time.sleep(3); quick('trk-done'); k=snap('trk-export'); b3=find('Export KML',META[k]['nodes']); print('exp',b3)
    if b3: META[k]['tap']=b3; tapb(b3); time.sleep(3); quick('trk-saved')
part(run); json.dump(META,open(OUT+'/meta.json','w'),ensure_ascii=False,indent=0)
