import subprocess,time,re,sys,os
api=int(sys.argv[1]); P='org.atr.dbms'
def sh(c,t=90):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return ''
def note(m): print('::notice title=API %d::%s'%(api,m.replace('\n',' ')[:900]),flush=True)
def nodes():
    sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
    return [(a,c,list(map(int,re.findall(r'\d+',b)))) for a,c,b in re.findall(r'text="([^"]*)".*?class="([^"]*)".*?bounds="([^"]*)"',x)]
def texts(): return [n[0] for n in nodes() if n[0]]
shot=[0]
def snap(n):
    shot[0]+=1; open('/tmp/shots/%d-%02d-%s.png'%(api,shot[0],n),'wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def tap(pat,wait=60,cls=None):
    end=time.time()+wait
    while time.time()<end:
        for t,c,b in nodes():
            if (cls and cls in c) or (not cls and re.fullmatch(pat,t,re.I)):
                sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); return True
        time.sleep(1)
    snap('missing'); note('NOT FOUND %s ; screen=%s'%(pat or cls,texts())); return False
def ver(): return re.search(r'versionCode=(\d+)',sh('dumpsys package '+P)).group(1)
D='/data/data/%s/files'%P
def launch(): sh('am start -n %s/.MainActivity'%P)
ok=True
sh('settings put global window_animation_scale 0')
launch(); time.sleep(3); sh('am force-stop '+P)
uid=sh('stat -c %u /data/data/'+P).strip()
sh("mkdir -p %s/outbox %s/offline; echo '{\"status\":\"failed\",\"title\":\"kept\",\"url\":\"x\"}' > %s/outbox/1-a.json; echo page > %s/offline/testpage; chown -R %s:%s %s; restorecon -R %s"%(D,D,D,D,uid,uid,D,D))
note('start version '+ver())
# 1: wrong checksum must never install
open('/tmp/badhash','w').close(); sh('appops set %s REQUEST_INSTALL_PACKAGES allow'%P)
launch(); ok&=tap('update now'); time.sleep(1); snap('download')
for i in range(40):
    t=texts()
    if any('damaged' in x for x in t): note('bad checksum refused, version '+ver()); break
    time.sleep(1)
else: ok=False; note('bad checksum: no refusal; '+str(texts()))
snap('refused'); os.remove('/tmp/badhash')
sh('am force-stop '+P); sh('appops set %s REQUEST_INSTALL_PACKAGES default'%P)
# 2: real update, permission through the settings screen
launch(); ok&=tap('update now'); snap('permission'); ok&=tap('open settings'); time.sleep(3); snap('settings')
ok&=tap('allow from this source',wait=20); time.sleep(2); note('after switch: pid=%s'%sh('pidof '+P).strip()); snap('switched')
sh('input keyevent 4'); time.sleep(1); snap('after-back')
conf=0; retried=False; end=time.time()+240
while time.time()<end:
    if ver()=='102': break
    ns=nodes(); ts=[n[0] for n in ns]
    def hit(pat):
        for t,c,b in ns:
            if re.fullmatch(pat,t,re.I) and 'Button' in c: sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); return True
    if any('want to' in t.lower() for t in ts):
        conf+=1; note('confirm %d: %s'%(conf,ts))
        if conf==1: sh('am force-stop '+P); launch()          # leaves an unfinished install behind
        elif conf==2: hit('cancel')
        else: hit('update|install')
        time.sleep(3)
    elif hit('try again'): retried=True; note('refusal dialog: %s'%ts); time.sleep(2)
    elif hit('update now'): time.sleep(2)
    time.sleep(1)
note('confirmations=%d retried=%s'%(conf,retried))
if conf: ok&=conf==3 and retried
time.sleep(4); snap('after')
note('end version %s, android confirmation shown=%s'%(ver(),conf)); ok&=ver()=='102'
kept=sh('cat %s/outbox/1-a.json %s/offline/testpage; ls %s/update'%(D,D,D)); note('files after: '+kept); ok&='kept' in kept and 'page' in kept
for i in range(30):
    n=sh('dumpsys notification --noredact')
    if 'ATR-DBMS is updated' in n: break
    time.sleep(1)
note('notification after %d s'%i)
; note('notification shown: %s'%('ATR-DBMS is updated' in n)); 
sh('cmd statusbar expand-notifications'); time.sleep(2); snap('notification'); sh('cmd statusbar collapse')
launch(); time.sleep(8); t=texts(); snap('new-version'); note('new version opens: %s ; update offered again: %s'%(bool(sh('pidof '+P).strip()),'Update now' in t or 'UPDATE NOW' in t))
note('RESULT '+('PASS' if ok else 'FAIL')); note('server: '+open('/tmp/server.log').read())
log=subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout; note('crash log: '+log[-800:])
sys.exit(0 if ok else 1)
