import subprocess,time,re,sys
api=int(sys.argv[1]); P='org.atr.dbms'; F='/data/data/%s/shared_prefs/atr_fire.xml'%P
def sh(c,t=90):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return ''
def note(m): print('::notice title=API %d::%s'%(api,m.replace('\n',' ')[:900]),flush=True)
def texts():
    sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
    return [(t,list(map(int,re.findall(r'\d+',b)))) for t,b in re.findall(r'text="([^"]+)".*?bounds="([^"]*)"',x)]
def tap(p):
    for t,b in texts():
        if re.search(p,t,re.I): sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); return True
    return False
def sounding():
    a=sh('dumpsys audio'); return bool(re.search(r'USAGE_ALARM[^\n]*|state:started[^\n]*USAGE_ALARM',a)) and any('state:started' in l and 'USAGE_ALARM' in l for l in a.split('\n'))
def awake(): return bool(re.search(r'mWakefulness=Awake',sh('dumpsys power')))
def top(): return 'FireAlertActivity' in ''.join(l for l in sh('dumpsys activity activities').split('\n') if re.search('ResumedActivity',l))
def notif(): return 'FOREST FIRE' in sh('dumpsys notification --noredact')
def watch(label,limit):
    t0=time.time(); on=off=None; popup=nt=False; aw=None
    while time.time()-t0<limit:
        s=sounding()
        if s and not on: on=time.time(); note('%s: sound started after %ds'%(label,on-t0))
        popup|=top(); nt|=notif()
        if on and aw is None: time.sleep(1); aw=awake()
        if on and not s: off=time.time(); break
        time.sleep(0.4)
    note('%s: sound=%s length~%.1fs popup=%s notification=%s screenOn=%s'%(label,bool(on),(off-on) if on and off else -1,popup or top(),nt,aw))
    note('%s texts: %s'%(label,[t for t,b in texts()][:14])); note('%s prefs: %s'%(label,sh('cat '+F)[-700:]))
    return bool(on),popup or top()
def forget():
    sh('am kill '+P); time.sleep(1); pid=sh('pidof '+P).strip()
    if pid: sh('kill -9 '+pid); time.sleep(1)
    sh("sed -i 's#<string name=\"seen\">.*</string>#<string name=\"seen\">{}</string>#' "+F)
    note('process now: [%s] alarm: %s'%(sh('pidof '+P).strip(),re.sub(r'\s+',' ',''.join(re.findall(r'[^\n]*%s[^\n]*\n[^\n]*FIRE_TICK[^\n]*\n[^\n]*\n[^\n]*'%P,sh('dumpsys alarm'))[:1]))[:500]))
ok=[]
def logs(): note('log: '+subprocess.run(['adb','logcat','-d','-v','time','-s','ATRFire'],capture_output=True,text=True).stdout[-800:]); note('device time '+sh('date'))
note('alarm uri: '+sh('settings get system alarm_alert').strip()+' ; '+sh('date').strip())
for n in range(3):
    sh('am start -n %s/.MainActivity'%P)
    a=watch('app open, try %d'%n,40); ok.append(all(a)); logs()
    note('OK tapped: %s'%tap('I have seen')); time.sleep(1); sh('input keyevent 3'); time.sleep(2); forget()
    sh("sed -i 's#name=\"lastTry\" value=\"[0-9]*\"#name=\"lastTry\" value=\"0\"#' "+F)
note('RESULT %s'%ok); sys.exit(0 if all(ok) else 1)
