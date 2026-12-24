/* ATR-DBMS app: offline support for every ATR page (put first in the page by the app).
   - Records a module saves with fetch POST to its Google Apps Script while offline are kept on the
     phone and uploaded automatically when the internet is back (window.ATROffline.queue).
   - Data a page reads with POST (Tiger Monitoring, Employee) is saved, and the saved copy is used offline.
   - ATR_SAVED(url) tells a page that the data it just read is the copy saved on the phone, and from when.
   - A small badge shows "Offline" and how many records are waiting to upload. */
(function () {
  if (window.__atrOffline) return;
  var O = window.ATROffline;
  if (!O || !window.fetch) return;
  window.__atrOffline = 1;
  var realFetch = window.fetch.bind(window);
  // actions that change the sheet; anything else (data, getAppData, login, idStatus…) is a read
  var WRITE = /^(add|save|update|edit|delete|del|remove|insert|append|submit|create|upsert|upload|record|report|entry|mark|approve)/i;
  var NEVER_QUEUE = /^(condition|login|logout|verify|send|otp|device|check)/i;
  var MAIN = /^(getappdata|data|getdata|list|load|all|read)$/i;
  var OWN_QUEUE = /^\/tcf-atr\//i.test(location.pathname);

  function isApi(u) { return /^https:\/\/script\.google(usercontent)?\.com\//i.test(u); }
  function parse(t) { try { return JSON.parse(t); } catch (e) { return null; } }
  function actionOf(t) {
    var j = parse(t);
    if (j && typeof j === 'object') return String(j.action || j.fn || j.op || '');
    var m = /(?:^|&)action=([^&]*)/.exec(t || '');
    return m ? decodeURIComponent(m[1]) : '';
  }
  function readKey(url, t) {
    var j = parse(t);
    if (j && typeof j === 'object') { j = Object.assign({}, j); delete j.token; t = JSON.stringify(j); }
    return url + '|' + t;
  }
  function bodyText(b) {
    if (b == null) return Promise.resolve('');
    if (typeof b === 'string') return Promise.resolve(b);
    if (typeof URLSearchParams !== 'undefined' && b instanceof URLSearchParams) return Promise.resolve(b.toString());
    if (typeof Blob !== 'undefined' && b instanceof Blob) return b.text();
    if (b instanceof ArrayBuffer || ArrayBuffer.isView(b)) return Promise.resolve(new TextDecoder().decode(b));
    return Promise.resolve(null);   // FormData etc.: sent as usual
  }
  function headerOf(h, name) {
    if (!h) return '';
    try {
      if (typeof Headers !== 'undefined' && h instanceof Headers) return h.get(name) || '';
      if (Array.isArray(h)) { for (var i = 0; i < h.length; i++) if (String(h[i][0]).toLowerCase() === name) return h[i][1]; return ''; }
      for (var k in h) if (k.toLowerCase() === name) return h[k];
    } catch (e) { }
    return '';
  }
  function json(text) { return new Response(text, { status: 200, headers: { 'Content-Type': 'application/json' } }); }
  function offline() { try { return O.isOffline(); } catch (e) { return !navigator.onLine; } }

  function queue(url, text, ct, act) {
    var id = '';
    try {
      id = O.queue(JSON.stringify({ url: url, method: 'POST', contentType: ct || 'text/plain;charset=utf-8', body: text,
        action: act, page: location.href, title: (document.title || location.pathname).slice(0, 80) }));
    } catch (e) { }
    if (!id) return null;
    badge();
    var fake = { ok: true, success: true, status: 'success', result: 'success', queued: true, offline: true,
      id: 'saved offline', key: 'saved offline', updated: true, deleted: true,
      message: 'No internet: saved on this phone. It uploads automatically when the internet is back.' };
    var main = parse(O.cacheGet(url + '|main') || 'null');
    if (main && main.data !== undefined) fake.data = main.data;
    return json(JSON.stringify(fake));
  }

  window.fetch = function (input, init) {
    var url = typeof input === 'string' ? input : (input && input.url) || String(input);
    var method = String((init && init.method) || (input && input.method) || 'GET').toUpperCase();
    if (method !== 'POST' || !isApi(url) || !(init && 'body' in init)) return realFetch(input, init);
    var ct = headerOf(init.headers, 'content-type');
    return bodyText(init.body).then(function (text) {
      if (text === null) return realFetch(input, init);
      var act = actionOf(text);
      // TCF keeps and retries its own changes in the page: leave its requests alone
      var write = !OWN_QUEUE && !NEVER_QUEUE.test(act) && (!act || WRITE.test(act));
      if (write) {
        if (offline()) { var q = queue(url, text, ct, act); if (q) return q; }
        return realFetch(input, init).catch(function (err) {
          var q2 = queue(url, text, ct, act);   // the request did not reach the sheet: keep it for later
          if (q2) return q2;
          throw err;
        });
      }
      var key = readKey(url, text);
      function saved(err) {
        var c = O.cacheGet(key);
        if (c) return json(c);
        if (err) throw err;
        return Promise.reject(new TypeError('Failed to fetch'));
      }
      if (offline()) return saved(null);
      return realFetch(input, init).then(function (r) {
        if (r && r.ok) r.clone().text().then(function (t) {
          var j = parse(t);
          if (j && !j.error && j.ok !== false && !j.auth) {
            O.cachePut(key, t);
            if (MAIN.test(act)) O.cachePut(url + '|main', t);
          }
        }).catch(function () { });
        return r;
      }, function (err) { return saved(err); });
    });
  };


  // '' when the last answer for this address came fresh from the internet, else a line to show instead of "Live"
  window.ATR_SAVED = function (url) {
    var t = 0;
    try { t = O.savedAt ? +O.savedAt(String(url)) : 0; } catch (e) { }
    if (!t) return '';
    return (offline() ? 'No internet' : 'Weak internet') + ' · showing records saved on ' +
      new Date(t).toLocaleString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' });
  };

  // ---------- location from the phone's GPS: works with no internet (all maps and forms) ----------
  try {
    if (O.geoAvailable && O.geoAvailable()) {
      var watches = {}, nextId = 1;
      var geoErr = function (code, msg) { return { code: code, message: msg, PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }; };
      window.__atrGeo = function (id, lat, lon, acc, alt, spd, hd, t) {
        var w = watches[id]; if (!w) return;
        var p = { coords: { latitude: lat, longitude: lon, accuracy: acc, altitude: alt, altitudeAccuracy: null, heading: hd, speed: spd }, timestamp: t };
        if (w.once) { clearTimeout(w.timer); delete watches[id]; O.geoStop(id); }
        try { w.ok(p); } catch (e) { setTimeout(function () { throw e; }); }
      };
      window.__atrGeoErr = function (id, code, msg) {
        var w = watches[id]; if (!w) return;
        if (w.once) { clearTimeout(w.timer); delete watches[id]; O.geoStop(id); }
        if (w.err) try { w.err(geoErr(code, msg)); } catch (e) { setTimeout(function () { throw e; }); }
      };
      var geo = {
        watchPosition: function (ok, err) { var id = nextId++; watches[id] = { ok: ok, err: err }; O.geoStart(id); return id; },
        getCurrentPosition: function (ok, err, opt) {
          var id = nextId++, w = { ok: ok, err: err, once: true }; watches[id] = w;
          // a first GPS fix without internet can take a few minutes: allow at least 2 minutes
          var to = opt && isFinite(opt.timeout) ? Math.max(opt.timeout, 120000) : 0;
          if (to) w.timer = setTimeout(function () { if (watches[id]) { delete watches[id]; O.geoStop(id); if (err) err(geoErr(3, 'Waiting for GPS satellites took too long. Move to open sky and try again.')); } }, to);
          O.geoStart(id);
        },
        clearWatch: function (id) { if (watches[id]) { delete watches[id]; O.geoStop(id); } }
      };
      Object.defineProperty(navigator, 'geolocation', { value: geo, configurable: true });
    }
  } catch (e) { }

  // ---------- badge: offline / records waiting ----------
  var el = null, flash = 0, lastUp = 0;
  function badge(uploaded) {
    var n = 0, f = 0, off = offline();
    try { n = O.pending(); f = O.failed(); } catch (e) { }
    if (uploaded > 0) { flash = Date.now() + 6000; lastUp = uploaded; }
    var showFlash = flash > Date.now();
    if (!n && !f && !off && !showFlash) { if (el) el.style.display = 'none'; return; }
    if (!document.body) return;
    if (!el) {
      el = document.createElement('div');
      // a slim tab on the left edge, half way down: clear of the menus and buttons at the top and bottom
      el.id = 'atr-offline-badge';
      el.style.cssText = 'position:fixed;left:0;top:50%;transform:translateY(-50%) rotate(180deg);writing-mode:vertical-rl;' +
        'z-index:2147483000;padding:10px 3px;border-radius:10px 0 0 10px;opacity:.92;' +
        'font:600 11px/1.2 system-ui,sans-serif;color:#fff;box-shadow:0 2px 6px rgba(0,0,0,.3);cursor:pointer;max-height:60vh;overflow:hidden';
      el.addEventListener('click', function () { try { O.showQueue(); } catch (e) { } });
      document.body.appendChild(el);
    }
    var parts = [];
    if (off) parts.push('Offline');
    if (n) parts.push('⬆ ' + n + ' waiting');
    if (f) parts.push('⚠ ' + f + ' not uploaded');
    if (showFlash && !n) parts.push('✓ ' + lastUp + ' uploaded');
    el.textContent = parts.join(' · ');
    el.style.background = f ? '#c62828' : n ? '#ef6c00' : off ? '#546e7a' : '#2e7d32';
    el.style.display = 'block';
  }
  window.__atrOutboxChanged = function (uploaded) { badge(uploaded || 0); };
  document.addEventListener('DOMContentLoaded', function () { badge(); });
  setInterval(badge, 8000);
})();
