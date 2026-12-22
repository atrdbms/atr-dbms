#!/usr/bin/env python3
"""Copies every ATR-DBMS module site into the APK (assets/www/<repo>/...) so each module opens offline
even on a phone that has never saved it. The phone still prefers its own newer saved copy.

usage: bundle_modules.py <dashboard index.html> <out dir>
Clones each atrdbms.github.io/<repo>/ linked from the dashboard (public repos, depth 1)."""
import os, re, shutil, subprocess, sys, tempfile

SKIP_EXT = {'.gs', '.py', '.md', '.apk', '.zip', '.pdf', '.doc', '.docx', '.xls', '.xlsx', '.ppt', '.pptx',
            '.mp4', '.webm', '.mov', '.psd', '.tif', '.tiff', '.sh', '.yml', '.yaml', '.tsv', '.jks', '.keystore'}
IMG_EXT = {'.png', '.jpg', '.jpeg', '.webp', '.gif'}
MAX_FILE = 3 * 1024 * 1024      # bigger files are left to the phone's own save
MAX_REPO = 25 * 1024 * 1024
SKIP_REPOS = {'atr-dbms'}       # the dashboard is bundled by the gradle build

def main(index, out):
    html = open(index, encoding='utf-8').read()
    repos = sorted(set(re.findall(r'https://atrdbms\.github\.io/([A-Za-z0-9_.-]+)/', html)) - SKIP_REPOS)
    tmp = tempfile.mkdtemp()
    total = 0
    for repo in repos:
        src = os.path.join(tmp, repo)
        r = subprocess.run(['git', 'clone', '-q', '--depth', '1', 'https://github.com/atrdbms/%s.git' % repo, src],
                           env=dict(os.environ, GIT_TERMINAL_PROMPT='0'))
        if r.returncode:
            print('::warning::%s not bundled (clone failed)' % repo); continue
        files = []
        for root, dirs, names in os.walk(src):
            dirs[:] = [d for d in dirs if not d.startswith('.') and d not in ('node_modules', 'build', 'apps-script', 'cartosat')]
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
            used += size
        total += used
        print('%-28s %4d files %6.1f MB' % (repo, len(files), used / 1048576))
    print('total %.1f MB' % (total / 1048576))
    shutil.rmtree(tmp, ignore_errors=True)

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
