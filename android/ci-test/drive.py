import subprocess,time,re,sys,json,urllib.request,base64,io
P='org.atr.dbms'
def sh(c,t=90):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout
    except subprocess.TimeoutExpired: return ''
def note(m): print('NOTE '+m,flush=True)
def nodes():
    sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
    return [(a,c,list(map(int,re.findall(r'\d+',b)))) for a,c,b in re.findall(r'text="([^"]*)".*?class="([^"]*)".*?bounds="([^"]*)"',x)]
def snap(n):
    p=subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout
    open('/tmp/s.png','wb').write(p); subprocess.run(['convert','/tmp/s.png','-resize','300x','-quality','40','/tmp/s.jpg'])
    print('SHOT %s %s'%(n,base64.b64encode(open('/tmp/s.jpg','rb').read()).decode()),flush=True)
def find(pat,wait=30):
    end=time.time()+wait
    while time.time()<end:
        for n in nodes():
            if re.search(pat,n[0],re.I): return n
        time.sleep(1)
    snap('missing'); note('NOT FOUND %s; screen=%s'%(pat,[n[0] for n in nodes() if n[0]])); note('RESULT FAIL'); note(sh('logcat -d | grep -E "ActivityManager|ActivityTaskManager|lowmemorykiller|WindowManager" | grep -E "atr.dbms|lowmem" | tail -25')); note(sh('logcat -d -b crash')[-1500:]); sys.exit(1)
def tapn(n): b=n[2]; sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); time.sleep(1)
def tap(pat,wait=30): tapn(find(pat,wait))
def scroll_to(pat):
    for i in range(12):
        for n in nodes():
            if re.search(pat,n[0],re.I) and n[2][3]-n[2][1]>20: return n
        sh('input swipe 540 1300 540 800 300'); time.sleep(1)
    return find(pat,1)
def typ(pat,v):
    tapn(scroll_to(pat)); tapn(scroll_to(pat)); sh('input keyevent 123'); sh('input text '+v.replace(' ','%s')); time.sleep(1); sh('input keyevent 111'); time.sleep(1)
def get(u): return json.load(urllib.request.urlopen('http://localhost:8000'+u))
sh('settings put secure show_ime_with_hard_keyboard 0')
def start(): sh('pm clear '+P); [sh('pm grant %s android.permission.%s'%(P,x)) for x in ('ACCESS_FINE_LOCATION','ACCESS_COARSE_LOCATION','POST_NOTIFICATIONS')]; sh('am start -n %s/.MainActivity'%P); find('^Welcome to ATR',60); find('tap Add employee',30)
def spinner(label,choice):
    n=scroll_to('^%s$'%label); ns=nodes(); y=[a for a in ns if a[0]==n[0]][0][2][3]
    s=sorted([a for a in ns if a[2][1]>=y-5 and a[0]=='Select'],key=lambda a:a[2][1])[0]
    tapn(s); time.sleep(1); snap('list'); tap('^%s$'%choice)
# 1: a person who is not there adds the details
start(); snap('welcome')
tapn(scroll_to('^Not in the list')); find('First fill in')
typ('^Name$','Newa Person'); typ('^Designation$','FBO'); typ('^Mobile number','9800000001'); typ('^Gmail address','newa@example.com')
tap('^send code$'); tap('yes, correct'); find('not in the Employee Database'); snap('refused')
tapn(scroll_to('^Not in the list'))
tap('^Regular$'); snap('form'); tap('^continue$'); find('Choose: Designation')
sh('input swipe 540 800 540 1600 300'); spinner('Designation','Forest Beat Officer'); time.sleep(1); snap('beat')
tap('^continue$'); find('Choose: Beat'); spinner('Beat','Bollaram'); tap('^continue$'); tap('yes, correct',10); find('Double entry'); snap('double')
tapn(scroll_to('^Not in the list'))
tap('^Regular$'); snap('form'); tap('^continue$'); find('Choose: Designation')
sh('input swipe 540 800 540 1600 300'); spinner('Designation','Forest Beat Officer'); time.sleep(1); snap('beat')
tap('^continue$'); find('Choose: Beat'); spinner('Beat','Appapur'); snap('filled')
tap('^continue$'); tap('yes, correct',10); find('Verify your Gmail'); snap('otp')
typ('6-digit code$',get('/otp')); tap('^verify$'); time.sleep(5); snap('inside')
e=get('/state')['emp']; note('row added: %s'%e[-1]); ok=len(e)==4 and e[-1][2]=='Newa Person' and e[-1][12]=='Appapur'
pr=sh('run-as %s cat shared_prefs/atr_live.xml || cat /data/data/%s/shared_prefs/atr_live.xml'%(P,P)); note('phone: '+pr.replace('\n',' ')); ok&='Appapur' in pr and 'employeeId">3<' in pr and 'emailToken' in pr
# 2: a person who is there, first with a wrong mobile number, name in its short form
start(); typ('^Name$','T Kumar'); typ('^Designation$','FBO'); typ('^Mobile number','9800000009'); typ('^Gmail address','testa@example.com')
tap('^send code$'); tap('yes, correct'); find('This mobile number is not'); snap('wrong-mobile')
n=scroll_to('^9800000009$'); tapn(n); sh('input keyevent 123'); sh('input keyevent '+'67 '*10); sh('input text 9811111111'); sh('input keyevent 111'); time.sleep(1)
find('^Your record: Testa Kumar'); find('^Testa Kumar$'); snap('record')
tap('^send code$'); tap('yes, correct'); find('Verify your Gmail'); typ('6-digit code$',get('/otp')); tap('^verify$'); time.sleep(4)
s=get('/state'); pr=sh('cat /data/data/%s/shared_prefs/atr_live.xml'%P); note('phone: '+pr.replace('\n',' ')); ok&=len(s['emp'])==4 and 'Testa Kumar' in pr and 'Bollaram' in pr
# 3: the office corrects the Users tab; the phone follows at the next start
get('/edit'); sh('am force-stop '+P); sh('am start -n %s/.MainActivity'%P); time.sleep(12); snap('corrected')
pr=sh('cat /data/data/%s/shared_prefs/atr_live.xml'%P); note('phone: '+pr.replace('\n',' ')); ok&='Other Person' in pr and '>FRO<' in pr and 'Bollaram' not in pr
note('log: %s'%s['log']); note('crash: '+sh('logcat -d -b crash')[-800:]); note('RESULT '+('PASS' if ok else 'FAIL')); sys.exit(0 if ok else 1)
