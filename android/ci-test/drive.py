import subprocess,time,re,sys,json,urllib.request,base64,io
from PIL import Image
from xml.sax.saxutils import escape
api=int(sys.argv[1]); P='org.atr.dbms'; D='/data/data/%s/shared_prefs/'%P
def sh(c,t=90):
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
def sounding(): return any('state:started' in l and 'USAGE_ALARM' in l for l in sh('dumpsys audio').split('\n'))
def top(): return 'FireAlertActivity' in ''.join(l for l in sh('dumpsys activity activities').split('\n') if 'ResumedActivity' in l)
uid=re.search(r'uid:(\d+)',sh('pm list packages -U '+P)).group(1)
def put(name,xml):
    open('/tmp/p.xml','w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"+xml+'</map>')
    subprocess.run(['adb','push','/tmp/p.xml','/data/local/tmp/p.xml'],capture_output=True)
    sh('mkdir -p %s; cp /data/local/tmp/p.xml %s%s; chown -R %s:%s %s; chmod 771 %s; chmod 660 %s%s; restorecon -R /data/data/%s'%(D,D,name,uid,uid,D,D,D,name,P))
def S(k,v): return '<string name="%s">%s</string>'%(k,escape(v))
def person(name,des,div='',ran='',sec='',beat='',url=''):
    # force-stop: a process restarted by Android between the kill and the new files would write the old 'seen' list back
    sh('am force-stop '+P); time.sleep(2); pid=sh('pidof '+P).strip()
    if pid: sh('kill -9 '+pid); time.sleep(1)
    put('atr_live.xml',S('name',name)+S('designation',des)+S('place','x')+S('division',div)+S('range',ran)+S('section',sec)+S('beat',beat)+S('employeeUrl',url)+'<boolean name="placeAsked" value="true" />')
    put('atr_fire.xml','')
# in the background: 'am broadcast' returns only when the receiver has finished, after the siren
def tick(): sh('(am broadcast -f 32 -n %s/.FireWatch -a org.atr.dbms.FIRE_TICK >/dev/null 2>&1 &)'%P)
def watch(label,limit,want):
    t0=time.time(); on=off=None
    while time.time()-t0<limit:
        s=sounding()
        if s and not on: on=time.time(); time.sleep(2); snap(label)
        if on and not s: off=time.time(); break
        time.sleep(0.4)
    pop=top(); t=[x for x,b in texts()][:12]; f=sh('cat %satr_fire.xml'%D)
    note('%s: sound=%s after %ds, %.0fs long, popup=%s; seen saved=%s; error=%s'%(label,bool(on),(on or time.time())-t0,(off-on) if off else -1,pop,'|VIIRS' in f,re.findall(r'"error">([^<]*)',f)))
    if want: note('%s texts: %s'%(label,t))
    return bool(on)==want,pop
import datetime as DT
ok={}
G=['ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','POST_NOTIFICATIONS']
[sh('pm grant %s android.permission.%s'%(P,x)) for x in G]
def loc(on): sh('settings put secure location_mode %d'%(3 if on else 0)); sh('cmd location set-location-enabled %s'%('true' if on else 'false'))
def loc_on(): return sh('settings get secure location_mode').strip() not in ('0','')
def free(): return P in sh('dumpsys deviceidle whitelist')
def offnote(): return bool(re.search(r'NotificationRecord.*pkg=%s.* id=9 '%re.escape(P),sh('dumpsys notification --noredact')))
def main(): sh('am start -n %s/.MainActivity'%P)
def nxt():   # minutes to the next fire check
    x=sh('dumpsys alarm'); up=float(sh('cat /proc/uptime').split()[0])*1000
    for m in re.finditer(r'tag=\*walarm\*:\S*FIRE_TICK',x):
        e=x[m.start():m.end()+400]; w=re.search(r'whenElapsed=(\S+)',e)
        if not w: continue
        print('ALARM '+re.sub(r'\s+',' ',e)[:260],flush=True); q=w.group(1)
        if q.isdigit(): return round((int(q)-up)/60000,1)
        return round(sum(int(a)*{'d':1440,'h':60,'m':1,'s':1/60,'ms':0}[b] for a,b in re.findall(r'(\d+)(ms|d|h|m|s)',q)),1)
    return None
def ist(d): return (DT.datetime.utcnow()+DT.timedelta(minutes=330+d)).strftime('%H:%M')
def fire(windows,extra=''):
    sh('am force-stop '+P); time.sleep(2)
    put('atr_fire.xml',S('windows',windows)+'<int name="everyMin" value="5" /><int name="otherMin" value="60" />'+extra)
    main(); time.sleep(4); tick(); time.sleep(25)
def until(f,limit=90):
    t0=time.time()
    while time.time()-t0<limit:
        if f(): return round(time.time()-t0,1)
        time.sleep(1)
    return None
sh('am wait-for-broadcast-idle',200) if api>=33 else time.sleep(30)
loc(True); person('Test Officer','Admin')
main(); time.sleep(9); snap('battery'); t=[x for x,b in texts()]; note('battery box: %s'%t[:6])
ok['battery box']=tap(r'(?i)^allow$'); w=until(free,30); note('allowed after %s s'%w); ok['battery allowed']=w is not None
if not ok['battery allowed']: sh('dumpsys deviceidle whitelist +'+P)
main(); time.sleep(6); t=[x for x,b in texts()]; ok['not asked again']=not any(re.search('(?i)run in (the )?background',x) for x in t)
sh('input keyevent 3'); loc(False); w=until(offnote); note('notification after %s s'%w); ok['notification when off']=w is not None
sh('cmd statusbar expand-notifications'); time.sleep(3); snap('note'); tap(r'Location \(GPS\) is off'); time.sleep(9)
snap('location'); note('log %s'%sh('logcat -d -s ATRPhone:*')[-700:]); t=[x for x,b in texts()]; note('location box: %s'%t[:8])
g=tap(r'(?i)^(ok|yes)$'); time.sleep(8)
if not loc_on():
    snap('own'); own=tap(r'(?i)^turn on$'); time.sleep(6); snap('settings'); st=[x for x,b in texts()]; note('own box=%s then %s'%(own,st[:5])); g=own and any('ocation' in x for x in st)
    loc(True); time.sleep(8)
ok['location box']=bool(g); ok['notification gone']=until(lambda: not offnote(),30) is not None
note('process deaths: %s'%[l[:150] for l in sh('logcat -d -b events').split('\n') if re.search('am_(kill|proc_died|crash|anr)',l) and ('org.atr' in l or 'gms' in l)][-6:])
if not loc_on(): loc(True)
# hours: inside a window, outside, shortly before one, and after a failed check
fire('%s-%s'%(ist(-30),ist(90))); a=nxt(); ok['inside: 5 min']=a is not None and 3<a<5.1
fire('%s-%s'%(ist(300),ist(360))); b=nxt(); ok['outside: 60 min']=b is not None and 56<b<60.1
fire('%s-%s'%(ist(20),ist(60))); c=nxt(); ok['window start']=c is not None and 15<c<21
f=sh('cat %satr_fire.xml'%D); note('fire prefs %s'%re.sub(r'\s+',' ',f)[:500])
sh('svc wifi disable; svc data disable'); time.sleep(5); fire('%s-%s'%(ist(300),ist(360))); d=nxt(); ok['after a failed check: 5 min']=d is not None and 3<d<5.1
sh('svc wifi enable; svc data enable'); time.sleep(15); note('minutes to next check: inside %s, outside %s, before window %s, failed %s'%(a,b,c,d))
# a fire of yesterday or today not shown before still opens the popup with one siren
person('Test Officer','Admin'); put('atr_fire.xml',S('seen','{}')); sh('input keyevent 3'); tick(); ok['alert']=watch('alert',70,True)[0]
cr=sh('logcat -d -b crash'); ok['no crash']=P not in cr
if not ok['no crash']: note(cr[-800:])
note('RESULT %s'%ok); sys.exit(0 if all(ok.values()) else 1)
