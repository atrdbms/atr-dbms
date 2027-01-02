/**
 * Beat Information Book - Amrabad Tiger Reserve: saving script.
 *
 * Paste this into Extensions > Apps Script of the sheet
 * "Beat Information Book - Amrabad Tiger Reserve (records)".
 * It reads and writes ONLY that sheet (the one it is attached to).
 * The only other sheets it opens are the ones listed in SOURCES, and those it only reads.
 *
 * Setup (once):
 *  1. Run the function `setup` (Run button). Allow access when asked.
 *     The access code for officers is shown in View > Logs (Execution log).
 *  2. Deploy > New deployment > type "Web app"; Execute as: Me; Who has access: Anyone.
 *  3. Copy the web app link (ends in /exec) and paste it with the access code
 *     in the book app: "Beats, backup & import" > "Shared Google Sheet".
 *  4. Run checkLoginService once and allow the permission (needed before action "src" with a login works).
 */
const KEY_COL = 'Row ID';
/* The BIB records sheet. Works whether this script is attached to the sheet or stands alone. */
const BIB_SHEET_ID = '1fMAYoZHsuqjS3iku7S6Luls8EUc0RMHnKg0iVKiBskA';
function book_() { return SpreadsheetApp.getActiveSpreadsheet() || SpreadsheetApp.openById(BIB_SHEET_ID); }
/* Who may save: a person with an ATR-DBMS login {email, token} (registered employees, office logins, Admin), or the access code.
   A login can ONLY add, update or remove rows in tabs that already exist (never About). The officer key that was built into the
   page until January 2027 is no longer accepted. Opening a whole saved book still needs the access code; the sheets in SOURCES
   open with the login. */

/* Source sheets the book may READ through this script (private sheets only).
   The script only reads them (getDisplayValues); it never writes to them. */
const SOURCES = {
  tiger: { id: '1zp2XweoeTHOcu0cUMAeN7ATfSpjXEQizUDLulQOtdIA', range: 'Sheet1!A1:S' },
  rofr: { id: '13Km-9I035ix5Un9ob4tsLFg52CK0aGBa3WBLR8JQ96k', range: 'ROFR!A1:W' },
  rfind: { id: '1YF6RakOgeLGp_h3coBq-oflrV4HOpO8iK5GMsr4JOIc', range: "'RoFR findings'!A1:V" },
  /* the field staff's own beat books, imported into this records sheet (tab written by the Claude app) */
  fb: { id: BIB_SHEET_ID, range: "'Field books (imported)'!A1:C" }
};

function readSource_(key) {
  const s = SOURCES[key];
  if (!s) throw new Error('Unknown source');
  return SpreadsheetApp.openById(s.id).getRange(s.range).getDisplayValues()
    .filter(function (r) { return r.some(function (x) { return x !== ''; }); });
}

function setup() {
  const p = PropertiesService.getScriptProperties();
  if (!p.getProperty('WRITE_CODE')) p.setProperty('WRITE_CODE', 'ATR' + Math.floor(100000 + Math.random() * 900000));
  Logger.log('Access code for the book app: ' + p.getProperty('WRITE_CODE'));
}

/* change the access code: set it here and run once */
function setAccessCode() {
  const code = 'ATR123456';
  PropertiesService.getScriptProperties().setProperty('WRITE_CODE', code);
  Logger.log('Access code is now ' + code);
}

function out_(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }

function check_(code) {
  const w = PropertiesService.getScriptProperties().getProperty('WRITE_CODE');
  if (!w) throw new Error('The sheet owner has not run setup yet');
  /* 100 wrong codes in 10 minutes stop reading for 10 minutes, so that the code cannot be found by trying */
  const c = CacheService.getScriptCache(), wrong = Number(c.get('wrong') || 0);
  if (wrong >= 100) throw new Error('Too many wrong access codes. Please try again after 10 minutes');
  if (String(code || '').trim() !== w) {
    if (code) c.put('wrong', String(wrong + 1), 600);
    throw new Error('Wrong access code');
  }
}

function doGet(e) {
  try {
    const q = (e && e.parameter) || {};
    if (q.action === 'encstatus') return out_({ ok: 1, updated: new Date().toISOString(), items: encStatus_() });
    check_(q.code);
    if (q.action === 'beats') return out_({ ok: 1, beats: readTab_('Beats') });
    if (q.action === 'beat') return out_({ ok: 1, data: loadBook_(q.id) });
    if (q.action === 'src') return out_({ ok: 1, values: readSource_(q.id) });
    return out_({ ok: 1 });
  } catch (err) { return out_({ ok: 0, error: String(err.message || err) }); }
}

/* {action:"src", id, email, token}: one sheet of SOURCES for a person with an ATR-DBMS login. Only reads. */
function staffSource_(b) {
  const who = atrStaff_(b.email, b.token);
  if (!who.ok) return { ok: 0, auth: who.denied ? 1 : 0, error: who.error };
  if (!Object.prototype.hasOwnProperty.call(SOURCES, b.id)) return { ok: 0, error: 'Unknown source' };
  return { ok: 1, values: readSource_(b.id) };
}

function doPost(e) {
  let q = null;
  try { q = JSON.parse(e.postData.contents); } catch (err) { /* answered below */ }
  if (q && q.action === 'src') {
    try { return out_(staffSource_(q)); } catch (err) { return out_({ ok: 0, error: String(err.message || err) }); }
  }
  const lock = LockService.getScriptLock();
  try {
    const b = q || {}, staff = !b.code;
    if (staff) {
      const who = atrStaff_(b.email, b.token);
      if (!who.ok) return out_({ ok: 0, auth: who.denied ? 1 : 0, error: who.error });
    } else check_(b.code);
    lock.waitLock(30000);
    return out_({ ok: 1, done: applyOps_(b.ops || [], staff) });
  } catch (err) { return out_({ ok: 0, error: String(err.message || err) }); }
  finally { try { lock.releaseLock(); } catch (x) {} }
}

function cellText_(v) {
  if (v instanceof Date) return Utilities.formatDate(v, Session.getScriptTimeZone(), 'yyyy-MM-dd');
  return v === null || v === undefined ? '' : String(v);
}

function tab_(name, header) {
  const ss = book_();
  let sh = ss.getSheetByName(name);
  if (!sh) {
    if (name === 'About') throw new Error('Not allowed');
    sh = ss.insertSheet(name);
    sh.getRange(1, 1, 1, header.length).setValues([header]).setFontWeight('bold').setBackground('#d9ebdb');
    sh.setFrozenRows(1);
  }
  return sh;
}

/* ops: [{tab, key, id, row:{header:value}}] or [{tab, key, id, del:1}] */
function applyOps_(ops, officer) {
  const byTab = {}, ss = book_();
  if (officer && ops.length > 500) throw new Error('Too many changes at once');
  ops.forEach(function (o) {
    if (!o || !o.tab || !o.id) return;
    if (officer && (o.tab === 'About' || !ss.getSheetByName(o.tab))) return;
    (byTab[o.tab] = byTab[o.tab] || []).push(o);
  });
  let n = 0;
  Object.keys(byTab).forEach(function (t) {
    const list = byTab[t], key = list[0].key || KEY_COL;
    const first = list.find(function (o) { return o.row; });
    const sh = tab_(t, first ? Object.keys(first.row) : [key]);
    const lastCol = Math.max(1, sh.getLastColumn()), lastRow = Math.max(1, sh.getLastRow());
    const data = sh.getRange(1, 1, lastRow, lastCol).getValues().map(function (r) { return r.map(cellText_); });
    const head = data[0];
    list.forEach(function (o) { if (o.row) Object.keys(o.row).forEach(function (h) { if (head.indexOf(h) < 0) head.push(h); }); });
    const W = head.length;
    data.forEach(function (r) { while (r.length < W) r.push(''); });
    let k = head.indexOf(key); if (k < 0) { head.unshift(key); data.forEach(function (r, i) { if (i) r.unshift(''); }); k = 0; }
    const at = {}; for (let i = 1; i < data.length; i++) if (data[i][k]) at[data[i][k]] = i;
    const drop = {};
    list.forEach(function (o) {
      const id = String(o.id);
      if (o.del) { if (at[id]) drop[at[id]] = 1; n++; return; }
      const r = at[id] ? data[at[id]] : head.map(function () { return ''; });
      head.forEach(function (h, j) { if (h in o.row) r[j] = o.row[h] === null || o.row[h] === undefined ? '' : String(o.row[h]); });
      r[k] = id;
      if (!at[id]) { data.push(r); at[id] = data.length - 1; }
      n++;
    });
    const keep = data.filter(function (r, i) { return !drop[i]; });
    const rng = sh.getRange(1, 1, keep.length, W);
    rng.setNumberFormat('@');
    rng.setValues(keep);
    sh.getRange(1, 1, 1, W).setFontWeight('bold').setBackground('#d9ebdb');
    if (keep.length < data.length) sh.getRange(keep.length + 1, 1, data.length - keep.length, W).clearContent();
  });
  return n;
}

function readTab_(name) {
  const sh = book_().getSheetByName(name);
  if (!sh || sh.getLastRow() < 2) return [];
  const v = sh.getRange(1, 1, sh.getLastRow(), sh.getLastColumn()).getValues();
  const h = v[0].map(cellText_);
  return v.slice(1).filter(function (r) { return r.some(function (x) { return x !== ''; }); })
    .map(function (r) { const o = {}; h.forEach(function (k, j) { if (k) o[k] = cellText_(r[j]); }); return o; });
}

function loadBook_(id) {
  if (!id) throw new Error('No book chosen');
  const res = {};
  book_().getSheets().forEach(function (sh) {
    const n = sh.getName(); if (n === 'About') return;
    const rows = readTab_(n).filter(function (r) { return r['Book ID'] === id; });
    if (rows.length) res[n] = rows;
  });
  return res;
}

/* Read-only, no code needed: the ground-check details of satellite encroachment
   patches (SAT-), weekly alerts (ALERT-) and cultivation areas (CULT-), for the
   Encroachment Watch page. Only these fields go out; no encroacher names. */
const ENC_TABS = {
  'Forest cover change (FCC) points': { status: 'Present status / action taken', found: 'Found on ground', by: 'Verified by', on: 'Verified on' },
  'Encroachments (other than Gothikoyas)': { status: 'Present status', by: 'Inspected by', on: 'Date of inspection', area: 'Area in Ha' }
};
function encStatus_() {
  const best = {};
  Object.keys(ENC_TABS).forEach(function (t) {
    const m = ENC_TABS[t];
    readTab_(t).forEach(function (r) {
      const src = String(r['Brought in from'] || ''), mm = src.match(/^(SAT|ALERT|CULT)-(.+)$/);
      if (!mm) return;
      const o = { id: mm[2], kind: mm[1], beat: r['Beat (book)'] || r['Beat'] || '', saved: r['Saved on'] || '' };
      Object.keys(m).forEach(function (k) { o[k] = r[m[k]] || ''; });
      if (!o.status && !o.found && !o.by && !o.on) return;
      const prev = best[o.id];
      if (!prev || String(o.saved) > String(prev.saved)) best[o.id] = o;
    });
  });
  return Object.keys(best).map(function (k) { return best[k]; });
}

// ---------- who is this? (no password) ----------
/* The page sends the person's own ATR-DBMS login (Gmail and token). The ATR-DBMS login service answers whether that is a
   registered employee, an office login or the Admin. A yes is remembered for 10 minutes. */
const ATR_LOGIN_API = 'https://script.google.com/macros/s/AKfycbwvmGPHFnjDk7HLuOZHKKPa44dZyuRMwQZSj-3gWrCF70ySaoGEfAQZNsj9m9OTT0p-Mw/exec';
function atrStaff_(email, token) {
  email = String(email || '').trim().toLowerCase(); token = String(token || '');
  if (!email || !token) return { ok: false, denied: true, error: 'Your ATR-DBMS login was not found. Update the ATR-DBMS app, or open the ATR-DBMS dashboard and verify your Gmail.' };
  const cache = CacheService.getScriptCache(),
    key = 'atr' + Utilities.base64EncodeWebSafe(Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, email + '|' + token)), hit = cache.get(key);
  if (hit) return JSON.parse(hit);
  const r = atrAsk_(email, token);
  if (!r) return { ok: false, error: 'The ATR-DBMS login could not be checked. Please try again.' };
  // only the one answer that means yes: an older login service, or an error, never opens anything
  if (r.ok !== true || r.access !== true) return { ok: false, denied: !/^Server error/.test(r.error || ''), error: r.error || 'Your ATR-DBMS login could not be checked.' };
  const who = { ok: true, name: String(r.name || email), admin: r.admin === true, office: /^\s*office\b/i.test(r.designation || '') };
  cache.put(key, JSON.stringify(who), 600);
  return who;
}
function atrAsk_(email, token) {
  try {
    return JSON.parse(UrlFetchApp.fetch(ATR_LOGIN_API, { method: 'post', contentType: 'text/plain', muteHttpExceptions: true,
      payload: JSON.stringify({ action: 'access', email: email, token: token }) }).getContentText());
  } catch (err) { console.error('ATR-DBMS login service: ' + err); return null; }
}
/** Run once by hand: allows this script to ask the ATR-DBMS login service, and checks that it answers. */
function checkLoginService() {
  UrlFetchApp.fetch(ATR_LOGIN_API);   // not caught, so that Google asks for the permission
  const r = atrAsk_('nobody@example.com', 'x');
  console.log(r && r.reverify ? 'OK: the login service answers.' : 'PROBLEM: ' + JSON.stringify(r));
}
