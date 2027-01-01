import subprocess,time,re,sys,json,base64,io,threading,http.server
from PIL import Image
from xml.sax.saxutils import escape
api=int(sys.argv[1]); P='org.atr.dbms'; D='/data/data/%s/shared_prefs/'%P; MSG=[]; REQ=[]
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(s):
        b=json.loads(s.rfile.read(int(s.headers['Content-Length']))); REQ.append(b)
        o=json.dumps({'ok':True,'notices':MSG} if b.get('action')=='notices' else {'ok':True}).encode()
        s.send_response(200); s.send_header('Content-Length',str(len(o))); s.end_headers(); s.wfile.write(o)
    def log_message(s,*a): pass
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0',8099),H).serve_forever,daemon=True).start()
def sh(c,t=60):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return ''
def note(m): print('::notice title=API %d::%s'%(api,m.replace('\n',' ')[:900]),flush=True)
def texts():
    sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
    return [(t,list(map(int,re.findall(r'\d+',b)))) for t,b in re.findall(r'text="([^"]+)".*?bounds="([^"]*)"',x)]
def tap(p):
    for t,b in texts():
        if re.search(p,t): sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); return True
    return False
def snap(n):
    im=Image.open(io.BytesIO(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB'); im.thumbnail((420,900))
    o=io.BytesIO(); im.save(o,'JPEG',quality=70); print('IMG %d-%s %s'%(api,n,base64.b64encode(o.getvalue()).decode()),flush=True)
def top(): return 'NoticeActivity' in ''.join(l for l in sh('dumpsys activity activities').split('\n') if 'ResumedActivity' in l)
def beeps(): return len(re.findall(r'player.*USAGE_NOTIFICATION|new player.*usage=USAGE_NOTIFICATION',sh('dumpsys audio')))
def noted(): return bool(re.search(r'NotificationRecord.*pkg=%s.* id=4[12] '%re.escape(P),sh('dumpsys notification --noredact')))
uid=re.search(r'uid:(\d+)',sh('pm list packages -U '+P)).group(1)
def put(name,xml):
    open('/tmp/p.xml','w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"+xml+'</map>')
    subprocess.run(['adb','push','/tmp/p.xml','/data/local/tmp/p.xml'],capture_output=True)
    sh('mkdir -p %s; cp /data/local/tmp/p.xml %s%s; chown -R %s:%s %s; chmod 771 %s; chmod 660 %s%s; restorecon -R /data/data/%s'%(D,D,name,uid,uid,D,D,D,name,P))
S=lambda k,v:'<string name="%s">%s</string>'%(k,escape(v))
def tick(): sh('(am broadcast -f 32 -n %s/.NoticeWatch -a org.atr.dbms.NOTICE_TICK >/dev/null 2>&1 &)'%P)
def msg(i,t,title,text): MSG.append({'id':i,'type':t,'title':title,'text':text,'at':int(time.time()*1000)})
def until(f,l=40):
    t0=time.time()
    while time.time()-t0<l:
        if f(): return True
        time.sleep(1)
    return False
ok={}
sh('am wait-for-broadcast-idle',150) if api>=33 else time.sleep(30)
for x in ['ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','POST_NOTIFICATIONS']: sh('pm grant %s android.permission.%s'%(P,x))
sh('dumpsys deviceidle whitelist +'+P); sh('appops set %s USE_FULL_SCREEN_INTENT allow'%P)
sh('am force-stop '+P); time.sleep(2)
put('atr_live.xml',S('name','K Ravi')+S('designation','Driver')+S('place','x')+S('mobile','9000000000')+S('email','a@x.in')+S('emailToken','T')+S('loginUrl','http://10.0.2.2:8099/')+'<boolean name="placeAsked" value="true" />')
put('atr_fire.xml','<boolean name="on" value="false" />')
sh('am start -n %s/.MainActivity'%P); ok['asks when app is opened']=until(lambda:any(r['action']=='notices' for r in REQ),60); time.sleep(8)
note('request %s'%[r for r in REQ if r['action']=='notices'][:1])
a=sh('dumpsys alarm'); ok['next check set']='NOTICE_TICK' in a

def sirens(): return len(re.findall(r'player.*USAGE_ALARM|new player.*usage=USAGE_ALARM',sh('dumpsys audio')))
def started(): return len(re.findall(r'event:started',sh('dumpsys audio')))
def alert(i,title): msg(i,'Important',title,'Your patrol data of December 2026 is not received. Upload your patrol backup immediately.'); MSG[-1]['siren']=True
def dash(): return any(re.search('Dashboard password|Unlock|Enter password|password',x,re.I) for x,_ in texts())
# 1. app on the screen: siren, two buttons
s0=sirens(); alert('a1','Upload patrol backup: December 2026'); tick(); ok['popup in the app']=until(top); time.sleep(2); s1=sirens(); snap('siren')
t=[x for x,_ in texts()]; note('texts %s sirens %s->%s'%(t,s0,s1)); ok['siren']=s1>s0; ok['upload button']='Upload patrol backup' in t
time.sleep(10); ok['siren stops']=sirens()<=s0 or 'state:started' not in '\n'.join(l for l in sh('dumpsys audio').split('\n') if 'USAGE_ALARM' in l and 'AudioPlaybackConfiguration' in l)
tick(); time.sleep(6)
ok['upload opens the app']=tap('^Upload patrol backup$') and until(lambda:not top() and not noted(),15); time.sleep(4); snap('upload'); note('after upload %s'%[x for x,_ in texts()][:12])
# 2. an ordinary message keeps the beep and has no upload button
b0=beeps(); s0=sirens(); msg('m1','Meeting','Review meeting','Tomorrow 11 AM'); tick(); ok['message popup']=until(top); time.sleep(1); t=[x for x,_ in texts()]; ok['beep only']=beeps()>b0 and sirens()<=s0 and 'Upload patrol backup' not in t; tap('^OK$'); time.sleep(2)
# 3. locked, screen off
sh('locksettings set-pin 1234'); sh('input keyevent 223'); time.sleep(4); s0=sirens(); alert('a2','Second alert'); tick()
ok['popup on locked phone']=until(top,40); time.sleep(1); ok['siren on locked phone']=sirens()>s0; snap('locked')
tap('^OK$'); time.sleep(1); ok['OK stops']=not top()
cr=sh('logcat -d -b crash'); ok['no crash']=P not in cr
if P in cr: note(cr[-800:])
note('RESULT %s'%ok); sys.exit(0 if all(ok.values()) else 1)
