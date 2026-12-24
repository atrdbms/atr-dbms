#!/usr/bin/env python3
"""Copies every ATR-DBMS module site into the APK (assets/www/<repo>/...) so each module opens offline
even on a phone that has never saved it. The phone still prefers its own newer saved copy.

Libraries the pages load from public CDNs go to <out dir>/../cdn/<SHA-1 of the address> (OfflineCache.libFromBundle).

usage: bundle_modules.py <dashboard index.html> <out dir>
Clones each atrdbms.github.io/<repo>/ linked from the dashboard (public repos, depth 1)."""
import hashlib, os, re, shutil, subprocess, sys, tempfile, time, urllib.parse, urllib.request

SKIP_EXT = {'.gs', '.py', '.md', '.apk', '.zip', '.pdf', '.doc', '.docx', '.xls', '.xlsx', '.ppt', '.pptx',
            '.mp4', '.webm', '.mov', '.psd', '.tif', '.tiff', '.sh', '.yml', '.yaml', '.tsv', '.jks', '.keystore'}
IMG_EXT = {'.png', '.jpg', '.jpeg', '.webp', '.gif'}
MAX_FILE = 7 * 1024 * 1024      # bigger files are left to the phone's own save
MAX_REPO = 25 * 1024 * 1024
SKIP_DIRS = {'node_modules', 'build', 'apps-script', 'cartosat', 'source'}   # source: raw KML the pages do not load
CDN = re.compile(r'''(?:src|href)=["'](https://(?:unpkg\.com|cdn\.jsdelivr\.net|cdnjs\.cloudflare\.com)/[^"'?#]+\.(?:js|css))["']''')
SKIP_REPOS = {'atr-dbms'}       # the dashboard is bundled by the gradle build

def fetch(url):
    for wait in (0, 5, 20):
        time.sleep(wait)
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'atr-dbms-build'}), timeout=60) as r:
                return r.read()
        except Exception as e:
            err = e
    print('::warning::%s not bundled (%s)' % (url, err))
    return None

def bundle_libs(urls, dst):
    os.makedirs(dst, exist_ok=True)
    todo, seen, size = sorted(urls), set(), 0
    while todo:
        url = todo.pop(0)
        if url in seen: continue
        seen.add(url)
        data = fetch(url)
        if data is None: continue
        with open(os.path.join(dst, hashlib.sha1(url.encode()).hexdigest()), 'wb') as f: f.write(data)
        size += len(data)
        if url.endswith('.css'):       # pictures and fonts named in the style sheet
            for ref in re.findall(r'url\(\s*["\']?([^"\')]+)', data.decode('utf-8', 'replace')):
                if not ref.startswith(('data:', '#')): todo.append(urllib.parse.urljoin(url, ref).split('#')[0].split('?')[0])
        if re.search(r'/leaflet(\.min)?\.css$', url):       # marker pictures that Leaflet asks for by itself
            todo += [urllib.parse.urljoin(url, 'images/' + n) for n in ('marker-icon.png', 'marker-icon-2x.png', 'marker-shadow.png')]
    print('%-28s %4d files %6.1f MB' % ('libraries (cdn)', len(seen), size / 1048576))

def main(index, out):
    html = open(index, encoding='utf-8').read()
    repos = sorted(set(re.findall(r'https://atrdbms\.github\.io/([A-Za-z0-9_.-]+)/', html)) - SKIP_REPOS)
    tmp = tempfile.mkdtemp()
    total = 0
    libs = set()
    for repo in repos:
        src = os.path.join(tmp, repo)
        r = subprocess.run(['git', 'clone', '-q', '--depth', '1', 'https://github.com/atrdbms/%s.git' % repo, src],
                           env=dict(os.environ, GIT_TERMINAL_PROMPT='0'))
        if r.returncode:
            print('::warning::%s not bundled (clone failed)' % repo); continue
        files = []
        for root, dirs, names in os.walk(src):
            dirs[:] = [d for d in dirs if not d.startswith('.') and d not in SKIP_DIRS]
            for n in names:
                p = os.path.join(root, n)
                ext = os.path.splitext(n)[1].lower()
                if n.startswith('.') or ext in SKIP_EXT or os.path.islink(p): continue
                size = os.path.getsize(p)
                if size > MAX_FILE: continue
                files.append((0 if ext not in IMG_EXT else 1, size, p))
        files.sort()                       # pages, scripts and data first, then images, smallest first
        used = 0
        for _, size, p in files:
            if used + size > MAX_REPO: continue
            dst = os.path.join(out, repo, os.path.relpath(p, src))
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(p, dst)
            if p.endswith('.html'): libs |= set(CDN.findall(open(p, encoding='utf-8', errors='replace').read()))
            used += size
        total += used
        print('%-28s %4d files %6.1f MB' % (repo, len(files), used / 1048576))
    bundle_libs(libs, os.path.join(os.path.dirname(os.path.abspath(out)), 'cdn'))
    print('total %.1f MB' % (total / 1048576))
    shutil.rmtree(tmp, ignore_errors=True)

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
