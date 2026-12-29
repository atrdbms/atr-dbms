# TEMP: at what time does FSI publish the points of each satellite pass?
import re,sys,time,urllib.request,datetime as D,collections
IST=D.timezone(D.timedelta(hours=5,minutes=30)); end=time.time()+float(sys.argv[1])*60; seen=None
while time.time()<end:
    now=D.datetime.now(IST)
    try:
        rows=set()
        f=(now-D.timedelta(days=1)).strftime('%Y-%m-%d')
        for st in ('32',''):
            u=f'https://fsiforestfire.gov.in/FirePointSearch/Search?FromDate={f}&__Invariant=FromDate&ToDate={now:%Y-%m-%d}&__Invariant=ToDate&Source=Both&State={st}&Circle=&Division=&PageSize=100'
            h=urllib.request.urlopen(u,timeout=60).read().decode('utf8','replace')
            rows|={(st or 'IN',)+r for r in re.findall(r'<td>(\d{4}-\d\d-\d\d)</td>\s*<td>([\d:]+)</td>\s*<td>(\w+)</td>\s*<td>([\d.]+)</td>\s*<td>([\d.]+)</td>',h)}
        new=rows if seen is None else rows-seen
        C=collections.Counter((r[0],r[1],r[2][:5],r[3]) for r in new)
        if seen is None: C=dict(sorted(C.items())[-14:])
        print(f'{now:%d %H:%M:%S}','START' if seen is None else 'NEW' if new else 'same',dict(C) if new else '',flush=True)
        seen=(seen or set())|rows
    except Exception as e: print(f'{now:%H:%M:%S}','ERR',e,flush=True)
    time.sleep(max(1,min(300,end-time.time())))
