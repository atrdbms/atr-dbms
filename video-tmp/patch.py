import re
J='android/app/src/main/java/org/atr/dbms/'
def sub(f,a,b):
    s=open(f).read(); assert a in s,(f,a); open(f,'w').write(s.replace(a,b))
# demo build: never talks to the live sheets
sub(J+'LiveService.java','https://atrdbms.github.io/atr-dbms/app-config.json','https://raw.githubusercontent.com/atrdbms/atr-dbms/claude/project-thread-570u8f/video-tmp/config.json')
sub(J+'LiveService.java','emp.startsWith("https://script.google.com/")','!emp.isEmpty()')
sub(J+'MainActivity.java','if (!url.isEmpty()) {\n                    String t = LiveService.postText(url, body.toString());','if (true) {\n                    Thread.sleep(700); String t = "{\\"ok\\":true,\\"token\\":\\"demo\\"}";')
h=re.search(r"DASH_HASH='([0-9a-f]+)'",open('index.html').read()).group(1)
f='android/app/src/main/assets/offline-shim.js'; s=open(f).read()
open(f,'w').write("""(function(){var of=window.fetch;window.fetch=function(u,o){if(o&&/post/i.test(o.method||''))return new Promise(function(){});return of.apply(this,arguments)};
document.addEventListener('submit',function(e){if(e.target&&e.target.id==='gateForm'){e.preventDefault();e.stopImmediatePropagation();
sessionStorage.setItem('atrAuth','%s');sessionStorage.setItem('atrDbmsSess','%s');try{ATRApp.offerBiometric()}catch(x){}location.reload();}},true);})();
"""%(h,h)+s)
