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
    sh('am kill '+P); time.sleep(1); pid=sh('pidof '+P).strip()
    if pid: sh('kill -9 '+pid); time.sleep(1)
    put('atr_live.xml',S('name',name)+S('designation',des)+S('place','x')+S('division',div)+S('range',ran)+S('section',sec)+S('beat',beat)+S('employeeUrl',url)+'<boolean name="placeAsked" value="true" />')
    put('atr_fire.xml','')
# in the background: 'am broadcast' returns only when the receiver has finished, after the siren
def tick(): sh('(am broadcast -n %s/.FireWatch -a org.atr.dbms.FIRE_TICK >/dev/null 2>&1 &)'%P)
def watch(label,limit,want):
    t0=time.time(); on=off=None
    while time.time()-t0<limit:
        s=sounding()
        if s and not on: on=time.time(); time.sleep(2); snap(label)
        if on and not s: off=time.time(); break
        time.sleep(0.4)
    pop=top(); t=[x for x,b in texts()][:12]; f=sh('cat %satr_fire.xml'%D)
    note('%s: sound=%s after %ds, %.0fs long, popup=%s; seen saved=%s; error=%s'%(label,bool(on),(on or time.time())-t0,(off-on) if off else -1,pop,'2026-12-25|' in f,re.findall(r'"error">([^<]*)',f)))
    if want: note('%s texts: %s'%(label,t))
    return bool(on)==want,pop
ok={}
[sh('pm grant %s android.permission.%s'%(P,x)) for x in ('ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','ACCESS_BACKGROUND_LOCATION')]; sh('dumpsys deviceidle whitelist +'+P)
sh('pm grant %s android.permission.POST_NOTIFICATIONS'%P)
sh('am start -n %s/.MainActivity'%P); time.sleep(12); sh('input keyevent 3')
SATH=('Achampet','Lingal','Sathapur','Sathapur')
person('Test Person','FBO','Achampet','Kollapur','Yerrapenta','Yerrapenta (N)'); tick(); ok['other beat silent']=watch('other-beat',35,False)[0]
person('Test Person','Animal Tracker',*SATH); tick(); ok['tracker silent']=watch('tracker',25,False)[0]
person('Admin','Admin'); tick(); ok['admin gets it']=watch('admin',50,True)[0]
def state(l): note('%s: %s keyguard=%s'%(l,re.findall(r'mWakefulness=\w+',sh('dumpsys power')),re.findall(r'(?:mKeyguardShowing|isKeyguardShowing|KeyguardShowing|mIsShowing|  showing)=\w+',sh('dumpsys window; dumpsys activity activities'))[:4]))
def log(l): print('LOG '+l); print('\n'.join('LOG '+x[:260] for x in subprocess.run(['adb','logcat','-d','-t','4000'],capture_output=True,text=True).stdout.split('\n') if re.search('org.atr.dbms|PowerManagerService|PowerGroup|ull.?[sS]creen|StatusBarNotif|HeadsUp|ATRFire',x))[-14000:],flush=True)
# the banner was left alone and the phone is put aside: Android opens the popup over the lock screen
sh('input keyevent 223'); time.sleep(6); state('banner left, phone off'); ok['banner left, then locked']=top(); snap('left'); note('OK: %s'%tap('^OK$')); time.sleep(2); sh('wm dismiss-keyguard'); time.sleep(2)
person('Test Person','FBO',*SATH); state('before sleep'); sh('input keyevent 223'); time.sleep(8); state('after sleep'); tick(); time.sleep(5); state('after tick'); log('locked'); ok['own beat, locked']=all(watch('own-beat-locked',50,True))
sh('input keyevent 224'); time.sleep(1); note('OK: %s'%tap('^OK$')); time.sleep(2); note('closed: %s'%(not top())); sh('wm dismiss-keyguard')
cfg=json.load(open('app-config.json')); d=json.load(urllib.request.urlopen(cfg['employeeApiUrl']+'?action=getDirectory',timeout=60))['data']['employees']
who=[e for e in d if e['desig']=='FBO' and e['beat']=='Sathapur' and e['range']=='Lingal']; note('beat officers of Sathapur in the database: %d'%len(who))
if who:
    person(who[0]['name'],'Office staff',url=cfg['employeeApiUrl']); sh('am start -a android.settings.SETTINGS'); time.sleep(2); tick()
    ok['place from Employee Database, banner']=watch('database-banner',70,True)[0]
w=[e for e in d if e['desig']=='Basecamp watcher' and e['basecamp']=='Akkamabilam'][0]
person(w['name'],'Basecamp watcher',url=cfg['employeeApiUrl']); tick(); watch('camp-watcher',30,False)
b=re.findall(r'name="dutyBeat">([^<]*)',sh('cat %satr_fire.xml'%D)); note('camp Akkamabilam -> beat %s'%b); ok['camp watcher gets camp beat']=b==['Vatvarlapally']
person('Test Person','FRO','Achampet','Lingal'); sh('appops set %s SYSTEM_ALERT_WINDOW allow'%P); sh('am start -n %s/.MainActivity'%P); time.sleep(25)
person('Test Person','FRO','Achampet','Lingal'); sh('am start -a android.settings.SETTINGS'); note('waiting for the real 5-minute alarm')
ok['range officer, over another app']=all(watch('range-over-app',340,True))
g=tap('Add to Geo Tracker'); time.sleep(8); snap('geo'); note('in front: '+' '.join(l.strip() for l in sh('dumpsys activity activities').split('\n') if 'ResumedActivity' in l)); note('Geo Tracker tapped=%s, app in front=%s'%(g,'MainActivity' in ''.join(l for l in sh('dumpsys activity activities').split('\n') if 'ResumedActivity' in l)))
cr=subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout; note('our crash: %s %s'%('Process: '+P in cr,cr[:500]))
note('RESULT %s'%ok); sys.exit(0 if all(ok.values()) else 1)
