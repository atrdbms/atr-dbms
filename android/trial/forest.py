import base64,io,json,re,subprocess,sys,threading,time
from http.server import BaseHTTPRequestHandler,HTTPServer
from PIL import Image
P='org.atr.dbms'; POSTS=[]; OFF=False
CFG={"liveRecordUrl":"http://10.0.2.2:8000/live","liveRecordEveryMinutes":60,"loginApiUrl":"http://10.0.2.2:8000/login","selfie":{"on":True,"url":"http://10.0.2.2:8000/selfie"},"fireAlerts":{"on":False}}
class S(BaseHTTPRequestHandler):
    def go(self,b):
        b=json.dumps(b,separators=(',',':')).encode(); self.send_response(200); self.send_header('Content-Length',str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self): self.go(CFG)
    def do_POST(self):
        d=json.loads(self.rfile.read(int(self.headers['Content-Length'])))
        if self.path!='/login': POSTS.append((self.path,d))
        self.go({"ok":True,"notices":[]})
    def log_message(self,*a): pass
threading.Thread(target=HTTPServer(('0.0.0.0',8000),S).serve_forever,daemon=True).start()
def sh(*a,raw=False):
    o=subprocess.run(['adb',*a],capture_output=True,timeout=120).stdout
    return o if raw else o.decode(errors='replace')
bad=0
def ok(n,c,more=''):
    global bad; bad+=not c; print('PASS' if c else 'FAIL',n,more,flush=True)
def shot(k):
    i=Image.open(io.BytesIO(sh('exec-out','screencap','-p',raw=True))).convert('RGB'); i.thumbnail((400,900)); o=io.BytesIO(); i.save(o,'JPEG',quality=55)
    print('SHOT',k,base64.b64encode(o.getvalue()).decode(),flush=True)
def dump():
    for i in range(4):
        sh('shell','uiautomator dump /sdcard/u.xml'); x=sh('shell','cat /sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(2)
    return ''
def tap(t):
    for m in re.finditer(r'<node [^>]*>',dump()):
        if f'text="{t}"' in m[0]:
            b=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]+)"',m[0])[1]))); sh('shell',f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); return True
    return False
def note():
    s=sh('shell','dumpsys notification --noredact'); return [x for x in re.findall(r'android.title=\w* ?\(?([^\n)]*)',s)]
def at(lat,lon,secs=25):
    """the phone is there, and a look is due"""
    n=len(POSTS)
    for i in range(3): sh('emu','geo','fix',str(lon),str(lat)); time.sleep(1)
    sh('shell',f'am start-foreground-service -n {P}/.LiveService -a {P}.LIVE_TICK')
    for i in range(secs): sh('emu','geo','fix',str(lon),str(lat)); time.sleep(1)
    return POSTS[n:]
def live(p): return [d for u,d in p if u=='/live']
def prefs(): return sh('shell',f'cat /data/data/{P}/shared_prefs/atr_live.xml')
def due(): return (int(re.search(r'name="nextDue" value="(\d+)"',prefs())[1])-time.time()*1000)/60000
print(sh('install',sys.argv[1])); sh('root'); time.sleep(5); sh('wait-for-device')
for p in ('ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','POST_NOTIFICATIONS'): sh('shell','pm','grant',P,'android.permission.'+p)
sh('shell','dumpsys deviceidle whitelist +'+P)
U=sh('shell','stat -c %U /data/data/'+P).strip()
q=json.dumps([{"lat":17.4,"lon":78.5,"acc":10,"time":1},{"lat":16.35,"lon":78.8,"acc":10,"time":2}]).replace('"','&quot;')
open('p.xml','w').write(f'<map><string name="name">Test Officer</string><string name="designation">FBO</string><string name="emailToken">tok</string><string name="email">test@example.com</string><string name="mobile">+910000000000</string><boolean name="placeAsked" value="true" /><string name="loginUrl">http://10.0.2.2:8000/login</string><string name="url">http://10.0.2.2:8000/live</string><string name="queue">{q}</string></map>')
sh('shell',f'mkdir -p /data/data/{P}/shared_prefs'); sh('push','p.xml',f'/data/data/{P}/shared_prefs/atr_live.xml')
sh('shell',f'chown -R {U}:{U} /data/data/{P}/shared_prefs; restorecon -R /data/data/{P}')
FAR,NEAR,IN=(17.385,78.487),(16.579662,78.984892),(16.35,78.8)
for i in range(3): sh('emu','geo','fix',str(FAR[1]),str(FAR[0]))
sh('shell',f'am start -W -n {P}/.MainActivity'); a=at(*FAR,secs=40); l=live(a) or live(POSTS)
ok('far: only the words are sent',bool(l) and l[0].get('area')=='out',json.dumps(l)[:400])
ok('old queue: the record from outside is not sent',bool(l) and [r['time'] for r in l[0]['records']]==[2])
ok('nowhere the far position',not any('17.38' in json.dumps(d) or '78.48' in json.dumps(d) for d in [x[1] for x in POSTS]) and '17.38' not in prefs() and '78.48' not in prefs())
ok('notification: outside',any('Outside the forest' in t for t in note()),str(note())); ok('next look about 60 min',55<due()<61,due())
a=at(*FAR); ok('far again: nothing sent',not live(a),str(a)[:200])
sh('shell','input keyevent HOME')
Q=lambda: any('Confirm your identity' in t for t in note())
SP=f'/data/data/{P}/shared_prefs/atr_selfie.xml'
a=at(*NEAR); ok('near, outside: no position sent',not live(a),str(a)[:200]); ok('near, outside: NO question',not Q(),str(note())); ok('near: next look 5 min',4<due()<6,due())
a=at(*IN); l=live(a); ok('inside: position sent',bool(l) and abs(l[0]['records'][0]['lat']-16.35)<.001 and 'area' not in l[0],json.dumps(l)[:300]); ok('inside: question asked',Q(),str(note())); ok('question open: next look 10 min',8<due()<10.5,due())
a=at(*NEAR); ok('left without answer: question goes away',not Q(),str(note()))
a=at(*IN); ok('back inside: asked again',Q()); sh('shell','input keyevent HOME')
sh('shell','cmd statusbar expand-notifications'); time.sleep(3); shot('notification'); ok('tap the notification',tap('Confirm your identity')); time.sleep(4); shot('question')
ok('no camera before the tap','text="Confirm"' in dump() and 'Not now' not in dump())
a=at(*NEAR); ok('screen open, leaves the forest: screen closes','text="Confirm"' not in dump() and not Q())
a=at(*IN); ok('back inside: asked again',Q())
sh('shell','cmd statusbar expand-notifications'); time.sleep(3); tap('Confirm your identity'); time.sleep(5); sh('shell','input keyevent BACK'); time.sleep(2); ok('Back leaves, the notification stays',Q())
sh('shell',f'am start -n {P}/.MainActivity'); time.sleep(8); x=dump(); ok('app usable: no second question within 10 min','text="Confirm"' not in x,'app on screen: '+str(P in x))
sh('shell','cmd statusbar expand-notifications'); time.sleep(3); tap('Confirm your identity'); time.sleep(5); ok('asked again from the notification','text="Confirm"' in dump())
tap('Confirm'); time.sleep(4); x=dump()
if 'ermission' in x or 'take pictures' in x: shot('permission'); ok('allow camera',tap('While using the app') or tap('WHILE USING THE APP') or tap('Only this time'))
time.sleep(2); shot('camera'); time.sleep(6); shot('preview'); n=len(POSTS); ok('send',tap('Send')); time.sleep(8)
s=[d for u,d in POSTS[n:] if u=='/selfie']; ok('selfie sent once',len(s)==1)
if s: ph=base64.b64decode(s[0].pop('photo')); ok('photo',ph[:2]==b'\xff\xd8',f'{len(ph)} bytes {Image.open(io.BytesIO(ph)).size} {json.dumps(s[0])}'); ok('place from inside',abs(s[0].get('lat',0)-16.35)<.001 and s[0]['inside'] is True)
n=sum(len(d['records']) for d in live(POSTS)); a=at(*IN); ok('inside again: no second question, no extra record',not Q() and sum(len(d['records']) for d in live(POSTS))==n,f'{n} records'); ok('notification: in the forest',any('In the forest' in t for t in note()),str(note())); ok('next look within the hour',40<due()<61,due())
a=at(*NEAR); a=at(*IN); ok('over the boundary for a moment: not a new entry',not Q())
a=at(*FAR); l=live(a); ok('leaving: only the words',bool(l) and l[0].get('area')=='out' and l[0]['records']==[],json.dumps(l)[:300]); ok('far: no question',not Q())
a=at(*IN); ok('new entry: asked',Q())
sh('shell','am force-stop '+P); x=re.sub(r'(name="shown" value=")\d+',r'\g<1>5',sh('shell','cat '+SP)); open('s.xml','w').write(x); sh('push','s.xml',SP); sh('shell',f'chown {U}:{U} {SP}; restorecon {SP}')
sh('shell',f'am start -n {P}/.MainActivity'); time.sleep(12); ok('opening the app later asks again','text="Confirm"' in dump()); sh('shell','input keyevent BACK'); time.sleep(4); x=dump(); ok('Back: the app can be used','text="Confirm"' not in x and P in x)
sh('shell','logcat -d > /sdcard/l'); c=sh('shell','logcat -d -b crash'); ok('no crash',P not in c,c[-1500:] if P in c else '')
print('BAD',bad); sys.exit(bad>0)
