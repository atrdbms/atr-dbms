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
    note('%s: sound=%s after %ds, %.0fs long, popup=%s; seen saved=%s; error=%s'%(label,bool(on),(on or time.time())-t0,(off-on) if off else -1,pop,'2026-12-25|' in f,re.findall(r'"error">([^<]*)',f)))
    if want: note('%s texts: %s'%(label,t))
    return bool(on)==want,pop
ok={}
[sh('pm grant %s android.permission.%s'%(P,x)) for x in ('ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','ACCESS_BACKGROUND_LOCATION')]; sh('dumpsys deviceidle whitelist +'+P)
sh('pm grant %s android.permission.POST_NOTIFICATIONS'%P)
sh('am start -n %s/.MainActivity'%P); time.sleep(12); sh('input keyevent 3')
URL='https://raw.githubusercontent.com/atrdbms/atr-dbms/claude/project-thread-1myinf/android/ci-test/dir.json'
def extra(): return re.findall(r'name="dutyExtra">([^<]*)',sh('cat %satr_fire.xml'%D))
person('Test None','FBO',url=URL); tick(); ok['own beat only: silent']=watch('none',45,False)[0]; note('extra %s'%extra()); ok['read']=extra()==['[]']
person('Test Beat','FBO',url=URL); tick(); ok['additional beat']=watch('beat',60,True)[0]; note('extra %s'%extra())
person('Test Section','FBO',url=URL); tick(); ok['additional section']=watch('section',60,True)[0]
note('RESULT %s'%ok); sys.exit(0 if all(ok.values()) else 1)
