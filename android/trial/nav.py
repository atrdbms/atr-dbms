import base64,json,re,subprocess,sys,time,urllib.request,io
import websocket
from PIL import Image
P='org.atr.dbms'; H='https://atrdbms.github.io/atr-dbms/'; B='https://atrdbms.github.io/'
def sh(*a,raw=False):
    o=subprocess.run(['adb',*a],capture_output=True,timeout=90).stdout
    return o if raw else o.decode(errors='replace')
HASH=re.search(r"DASH_HASH\s*=\s*['\"]([^'\"]+)",open('index.html').read())[1]
print(sh('install',sys.argv[1])); sh('root'); time.sleep(5); sh('wait-for-device')
for c in ('cmd connectivity airplane-mode enable','svc wifi disable','svc data disable'): sh('shell',c)
time.sleep(4)
assert '1 received' not in sh('shell','ping -c1 -W2 8.8.8.8'),'still online'
for p in ('ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','ACCESS_BACKGROUND_LOCATION','POST_NOTIFICATIONS'): sh('shell','pm','grant',P,'android.permission.'+p)
sh('shell','dumpsys deviceidle whitelist +'+P)
U=sh('shell','stat -c %U /data/data/'+P).strip()
sh('shell',f"""mkdir -p /data/data/{P}/shared_prefs; echo '<map><string name="name">Test Officer</string><string name="designation">DFO</string><string name="emailToken">x</string><string name="email">test@example.com</string><string name="mobile">+910000000000</string><boolean name="placeAsked" value="true" /></map>' > /data/data/{P}/shared_prefs/atr_live.xml; chown -R {U}:{U} /data/data/{P}/shared_prefs; restorecon -R /data/data/{P}""")
n=0
def js(x):
    pid=sh('shell','pidof',P).strip()
    sh('forward','tcp:9222','localabstract:webview_devtools_remote_'+pid)
    t=[q for q in json.load(urllib.request.urlopen('http://localhost:9222/json',timeout=20)) if q['type']=='page'][0]
    w=websocket.create_connection(t['webSocketDebuggerUrl'],suppress_origin=True,timeout=20)
    w.send(json.dumps({'id':1,'method':'Runtime.evaluate','params':{'expression':x,'userGesture':True,'returnByValue':True}}))
    while True:
        m=json.loads(w.recv())
        if m.get('id')==1: w.close(); return m['result']['result'].get('value')
def go(u,t=7): js("setTimeout(()=>{location.href=%s},50);1"%json.dumps(u)); time.sleep(t)
def where():
    for i in range(4):
        try: return js('location.href')
        except Exception as e: last=e; time.sleep(2)
    return repr(last)
def dump():
    for i in range(4):
        sh('shell','uiautomator dump /sdcard/u.xml'); x=sh('shell','cat /sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(2)
    return ''
def box(t):
    for m in re.finditer(r'<node [^>]*>',dump()):
        s=m[0]
        if f'text="{t}"' in s and 'class="android.widget.TextView"' in s and f'package="{P}"' in s and 'clickable="true"' in s:
            b=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]+)"',s)[1]))); 
            return b
def tap(t,w=6):
    b=box(t); print('  tap',t,b)
    if b: sh('shell',f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
    time.sleep(w)
def top(): return P in ''.join(l for l in sh('shell','dumpsys activity activities').splitlines() if 'ResumedActivity' in l)
def shot(k):
    i=Image.open(io.BytesIO(sh('exec-out','screencap','-p',raw=True))).convert('RGB'); i.thumbnail((400,900)); o=io.BytesIO(); i.save(o,'JPEG',quality=50)
    print('SHOT',k,base64.b64encode(o.getvalue()).decode())
bad=0
def ok(name,c,more=''):
    global bad; bad+=not c; print('PASS' if c else 'FAIL',name,more,flush=True)
sh('logcat','-c'); sh('shell',f'am start -W -n {P}/.MainActivity'); time.sleep(14)
ok('dashboard opens',where().startswith(H),where()); ok('no bar on dashboard',not box('Home'))
js(f"sessionStorage.setItem('atrDbmsSess','{HASH}');localStorage.setItem('x','1');setTimeout(()=>location.reload(),50);1"); time.sleep(8); shot('dashboard')
go(B+'forest-area-database/'); ok('module',where()==B+'forest-area-database/',where()); ok('bar on module',box('Back') and box('Home')); shot('module')
go(B+'forest-area-database/encroachment/'); tap('Back'); ok('Back = previous page',where()==B+'forest-area-database/',where())
tap('Back'); ok('Back = dashboard',where().split('#')[0]==H,where()); ok('bar hidden again',not box('Home'))
go(B+'forest-fire/'); go(H+'bib/'); ok('bar on Beat Book',bool(box('Home')),where()); shot('bib'); tap('Home'); ok('Home = dashboard',where().split('#')[0]==H,where())
ok('dashboard still unlocked',js("!document.body.classList.contains('locked')"))
sh('shell','input keyevent 4'); time.sleep(3); ok('phone Back after Home closes app',not top())
sh('shell',f'am start -W -n {P}/.MainActivity'); time.sleep(12)
go(B+'no-such-module/'); shot('nointernet'); ok('bar on no-internet page',bool(box('Back'))); print('  title',js('document.title'))
js('location.reload()'); time.sleep(6); tap('Back'); ok('Back leaves no-internet page',where().split('#')[0]==H,where())
sh('shell','am force-stop',P); sh('shell',f'am start -W -n {P}/.MainActivity --ez openFire true'); time.sleep(12)
print('  popup page',where()); js(f"sessionStorage.setItem('atrDbmsSess','{HASH}');1"); 
if where().startswith(H+'?'): sh('shell','am force-stop',P)
else: tap('Back'); ok('Back from popup page = dashboard',where().split('#')[0].split('?')[0]==H,where())
sh('shell',f'am start -W -n {P}/.MainActivity'); time.sleep(10)
js(f"sessionStorage.setItem('atrDbmsSess','{HASH}');1"); go(B+'forest-area-database/')
sh('shell','settings put system accelerometer_rotation 0'); sh('shell','settings put system user_rotation 1'); time.sleep(4); shot('landscape'); ok('bar in landscape',bool(box('Home')))
l=sh('logcat','-d'); print('\n'.join('  tap LOG '+x for x in l.splitlines() if 'NAVTRIAL' in x)); print('\n'.join([x for x in l.splitlines() if 'FATAL EXCEPTION' in x or 'AndroidRuntime: ' in x and ' E ' in x][:30])); ok('no crash','FATAL EXCEPTION' not in l)
print('FAILED',bad); sys.exit(bool(bad))
