# invented staff only
import http.server,json
U='http://10.0.2.2:8000/'
P=lambda **k:dict(dict(desig='',place='Range office',division='Amrabad',range='Mannanur',section='',beat='',basecamp=''),**k)
B=dict(desig='Forest Beat Officer',section='Behrapur',beat='Behrapur (N)')
DIR={'ok':True,'data':{'employees':[P(id='7',name='Test Officer One',photo='',**B),P(id='8',name='Test Watcher Two',photo='',desig='Animal Tracker')],'posts':[P(**B),P(desig='Forest Range Officer')]}}
class H(http.server.BaseHTTPRequestHandler):
    def out(s,o):
        b=json.dumps(o,separators=(',',':')).encode(); s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def do_GET(s):
        print('GET',s.path,flush=True)
        s.out({'employeeApiUrl':U+'emp','liveRecordUrl':U+'live','liveRecordEveryMinutes':60} if 'app-config' in s.path else DIR)
    def do_POST(s):
        print('POST',s.path,s.rfile.read(int(s.headers['Content-Length'])).decode(),flush=True); s.out({'ok':True})
http.server.ThreadingHTTPServer(('0.0.0.0',8000),H).serve_forever()
