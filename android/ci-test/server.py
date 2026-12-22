# serves v2 with Range support; the first download is cut off half way
import http.server, json, hashlib, sys, os
apk=open(sys.argv[1],'rb').read(); vc=int(sys.argv[2]); cut=[True]
info={"versionCode":vc,"url":"https://atrdbms.github.io/atr-dbms/get-app.html","apk":"http://10.0.2.2:8000/dl/ATR-DBMS.apk","size":len(apk),"sha256":hashlib.sha256(apk).hexdigest()}
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(s):
        if s.path.startswith('/apk-version.json'):
            d=dict(info)
            if os.path.exists('/tmp/badhash'): d['sha256']='0'*64
            b=json.dumps(d).encode(); s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b); return
        a=0; r=s.headers.get('Range')
        if r: a=int(r.split('=')[1].split('-')[0])
        print('DL range',r,flush=True)
        s.send_response(206 if r else 200); s.send_header('Content-Length',str(len(apk)-a)); s.end_headers()
        if cut[0]: cut[0]=False; s.wfile.write(apk[a:len(apk)//2]); s.wfile.flush(); s.connection.close(); return
        s.wfile.write(apk[a:])
http.server.ThreadingHTTPServer(('0.0.0.0',8000),H).serve_forever()
