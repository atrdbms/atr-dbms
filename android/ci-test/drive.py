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
    note('%s log: %s'%(label,subprocess.run(['adb','logcat','-d','-v','time','-s','ATRFire'],capture_output=True,text=True).stdout[-400:]))
    if not on: note('%s players: %s'%(label,[l.strip() for l in sh('dumpsys audio').split('\n') if 'usage' in l.lower() and 'layer' in l][-6:]))
    note('%s texts: %s'%(label,[t for t,b in texts()][:14])); note('%s prefs: %s'%(label,sh('cat '+F)[-700:]))
    return bool(on),popup or top()
def forget():
    sh('am kill '+P); time.sleep(1); pid=sh('pidof '+P).strip()
    if pid: sh('kill -9 '+pid); time.sleep(1)
    sh("sed -i 's#<string name=\"seen\">.*</string>#<string name=\"seen\">{}</string>#' "+F)
    note('process now: [%s] alarm: %s'%(sh('pidof '+P).strip(),re.sub(r'\s+',' ',''.join(re.findall(r'[^\n]*%s[^\n]*\n[^\n]*FIRE_TICK[^\n]*\n[^\n]*\n[^\n]*'%P,sh('dumpsys alarm'))[:1]))[:500]))
ok=[]
sh('am start -n %s/.MainActivity'%P)
a=watch('1 app open',60); ok.append(all(a))
note('OK tapped: %s'%tap('I have seen')); time.sleep(2); note('closed: %s'%(not top()))
sh('input keyevent 3'); time.sleep(2); forget()
sh('input keyevent 223'); time.sleep(3); sh('dumpsys battery unplug'); note('doze: '+sh('dumpsys deviceidle force-idle').strip())
a=watch('2 locked, app closed, deep doze',420); ok.append(all(a))
sh('dumpsys deviceidle unforce; dumpsys battery reset; input keyevent 224; wm dismiss-keyguard'); time.sleep(2)
note('OK tapped: %s'%tap('I have seen')); time.sleep(1); sh('input keyevent 3'); time.sleep(2)
forget(); sh('am start -a android.settings.SETTINGS'); time.sleep(3)
a=watch('3 another app in use',420); ok.append(a[0])
sh('cmd statusbar expand-notifications'); time.sleep(2); note('opened from notification: %s'%tap('^FOREST FIRE')); time.sleep(3); note('popup: %s'%[t for t,b in texts()][:14])
sh('input keyevent 223'); time.sleep(2); sh('input keyevent 224'); time.sleep(2)
g=tap('Add to Geo Tracker'); time.sleep(5); m='MainActivity' in ''.join(l for l in sh('dumpsys activity activities').split('\n') if 'ResumedActivity' in l)
note('Geo Tracker from popup, phone locked: tapped=%s app opened=%s notification left=%s'%(g,m,notif())); ok.append(m)
cr=subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout; note('crash head: '+cr[:850]); note('our crash: %s'%('Process: '+P in cr))
note('crash log: '+subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout[-700:])
note('RESULT %s'%ok); sys.exit(0 if all(ok) else 1)
