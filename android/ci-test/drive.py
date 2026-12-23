import subprocess,time,re,sys,base64,io
P='org.atr.dbms'
def sh(c,t=90):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return ''
def nodes():
    sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
    return [(a,c,list(map(int,re.findall(r'\d+',b)))) for a,c,b in re.findall(r'text="([^"]*)".*?class="([^"]*)".*?bounds="([^"]*)"',x)]
def texts(): return [n[0] for n in nodes() if n[0]]
def snap(n):
    b=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    open('/tmp/s.png','wb').write(b); subprocess.run(['convert','/tmp/s.png','-resize','480x','-quality','75','/tmp/s.jpg'])
    print('SHOT %s %s'%(n,base64.b64encode(open('/tmp/s.jpg','rb').read()).decode()),flush=True)
def tap(pat,wait=60):
    end=time.time()+wait
    while time.time()<end:
        for t,c,b in nodes():
            if re.fullmatch(pat,t,re.I): sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); return True
        time.sleep(1)
    print('NOT FOUND',pat,texts()); return False
def launch(): sh('am start -n %s/.MainActivity'%P)
def prefs(): return sh('cat /data/data/%s/shared_prefs/atr_live.xml'%P)
ok=True
def check(n,v):
    global ok; ok&=bool(v); print('CHECK',n,'PASS' if v else 'FAIL',flush=True)
subprocess.run('sudo apt-get install -y -q imagemagick >/dev/null 2>&1',shell=True)
subprocess.run(['adb','emu','geo','fix','78.65','16.42'])
launch(); check('list loaded',tap('Type the first letters.*',90) ); 
check('name field',tap('Name')); sh('input text Test'); time.sleep(3); snap('suggest'); sh('input text "%sOff"'); time.sleep(3); snap('one')
m=re.search(r'PopupWindow:.*?rame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sh('dumpsys window windows'),re.S); print('popup',m and m.groups()); m=list(map(int,m.groups()))
sh('input tap %d %d'%((m[0]+m[2])//2,(m[1]+m[3])//2)); time.sleep(2); sh('input keyevent 4'); time.sleep(2)
t=texts(); print(t); snap('filled')
check('name filled','Test Officer One' in t); check('designation filled','Forest Beat Officer' in t); check('place filled','Behrapur (N) beat, Behrapur section, Mannanur range' in t)
check('mobile',tap('Mobile number.*')); time.sleep(2); sh('input text 9000000000'); sh('input keyevent 61'); time.sleep(1); sh('input text test@example.com'); time.sleep(1); sh('input keyevent 4'); time.sleep(2)
check('send',tap('Send code')); time.sleep(8); print(texts()); snap('sent')
p=prefs(); print(p); check('saved',all(x in p for x in ['name="employeeId">7<','name="beat">Behrapur (N)<','name="range">Mannanur<']))
for i in range(60):
    subprocess.run(['adb','emu','geo','fix','78.65%d'%(i%10),'16.42']); log=open('/tmp/server.log').read()
    if 'POST /live' in log: break
    time.sleep(3)
print(log); check('record has place','"beat":"Behrapur (N)"' in log and '"empId":"7"' in log)
# phone registered before this version: asked once, can be cancelled
sh('am force-stop '+P)
uid=sh('stat -c %u /data/data/'+P).strip()
f='/data/data/%s/shared_prefs/atr_live.xml'%P
sh("echo '<map><string name=\"name\">Old User</string><string name=\"designation\">Driver</string><string name=\"mobile\">+919000000000</string><string name=\"email\">a@b.co</string><string name=\"emailToken\">t</string></map>' > %s; chown %s:%s %s; restorecon %s"%(f,uid,uid,f,f))
launch(); check('old phone asked once',tap('Cancel',60)); time.sleep(2); sh('am force-stop '+P); launch(); time.sleep(12); check('not asked again','Change your details' not in texts())
log=subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout; print(log[-1500:]); check('no crash',P not in log)
print('RESULT','PASS' if ok else 'FAIL'); sys.exit(0 if ok else 1)
