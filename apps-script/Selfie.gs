/**
 * ATR-DBMS app – selfie when an officer reaches the forest (Selfie.java in the app).
 * A separate Apps Script project in wgmsatr@gmail.com, because it needs Google Drive; the login and live record scripts do not.
 *   Drive folder "ATR forest selfies"  : the photos, one folder for each month. Private: never share it by link.
 *   Google Sheet "ATR forest selfies"  : Reached | Taken | Name | Designation | Place of working | Where | Latitude | Longitude |
 *                                        Accuracy (m) | Photo | Key. Private.
 * Both are made by setup(), which must be run once by hand. Their ids are kept in the script properties.
 *
 * Photos and rows older than KEEP_DAYS days are removed once a day, unless it is 0 (the photos go to the Drive bin, which Google empties).
 *
 * Who sends it is checked with the login script (action "access"): only verified, working staff. Name and post come from there.
 * The Live Tracker reports show them (actions "list" and "photos"), only with an ATR-DBMS login: Admin, Field Director, Deputy
 * Director, DFO, FDO and Range Officers see all selfies, everybody else only their own.
 * It is asked only inside the forest (user, 2027-01-03); a photo without a position from there is refused.
 *
 * Deploy: New deployment → Web app → Execute as: Me, Who has access: Anyone. Then put the /exec address in app-config.json
 * ("selfie": {"on": true, "url": ...}).
 */
var TZ = 'Asia/Kolkata';
var KEEP_DAYS = 0;   // 0 = nothing is deleted; 30 only after the user has confirmed it
var LOGIN_URL = 'https://script.google.com/macros/s/AKfycbwvmGPHFnjDk7HLuOZHKKPa44dZyuRMwQZSj-3gWrCF70ySaoGEfAQZNsj9m9OTT0p-Mw/exec';
var HEAD = ['Reached', 'Taken', 'Name', 'Designation', 'Place of working', 'Where', 'Latitude', 'Longitude', 'Accuracy (m)', 'Photo', 'Key'];

function setup() {
  var p = PropertiesService.getScriptProperties();
  if (!p.getProperty('folder')) p.setProperty('folder', DriveApp.createFolder('ATR forest selfies').getId());
  if (!p.getProperty('sheet')) {
    var ss = SpreadsheetApp.create('ATR forest selfies');
    ss.setSpreadsheetTimeZone(TZ);
    var s = ss.getSheets()[0].setName('Selfies');
    s.getRange(1, 1, 1, HEAD.length).setValues([HEAD]).setFontWeight('bold');
    s.setFrozenRows(1);
    DriveApp.getFileById(ss.getId()).moveTo(DriveApp.getFolderById(p.getProperty('folder')));
    p.setProperty('sheet', ss.getId());
  }
  UrlFetchApp.fetch(LOGIN_URL);   // asks for this permission now, not at the first selfie
}

function doGet() { return out({ ok: true, service: 'ATR-DBMS forest selfie' }); }

function doPost(e) {
  var lock = LockService.getScriptLock();
  try {
    var d = JSON.parse(e.postData.contents);
    if (['selfie', 'list', 'photos'].indexOf(d.action) < 0) return out({ ok: false, error: 'Unknown action.' });
    var who = login(d);
    if (!who.ok || !who.access) return out({ ok: false, error: who.error || 'Login not accepted.' });
    if (d.action === 'list') return out(list(who, d));
    if (d.action === 'photos') return out(photos(who, d));
    var photo = String(d.photo || '');
    if (!/^\/9j\//.test(photo) || photo.length > 3000000) return out({ ok: false, error: 'No photo.' });
    var reached = new Date(Number(d.reached)), taken = new Date(Number(d.taken));
    if (d.inside !== true) return out({ ok: false, error: 'Not inside the forest.' });
    if (!(reached > 0) || !(taken > 0)) return out({ ok: false, error: 'No time.' });

    lock.waitLock(30000);
    var p = PropertiesService.getScriptProperties(), sheet = SpreadsheetApp.openById(p.getProperty('sheet')).getSheetByName('Selfies');
    var key = String(d.email).trim().toLowerCase() + ' ' + taken.getTime(), last = sheet.getLastRow();
    // sent again because the answer was lost on the way: it is already saved
    if (last > 1 && sheet.getRange(2, HEAD.length, last - 1, 1).createTextFinder(key).matchEntireCell(true).findNext()) return out({ ok: true });
    var name = Utilities.formatDate(taken, TZ, 'yyyy-MM-dd HH.mm') + ' ' + who.name.replace(/[\\\/:*?"<>|]/g, ' ') + '.jpg';
    var file = month(DriveApp.getFolderById(p.getProperty('folder')), Utilities.formatDate(taken, TZ, 'yyyy-MM'))
      .createFile(Utilities.newBlob(Utilities.base64Decode(photo), 'image/jpeg', name));
    var f = 'dd-MM-yyyy HH:mm';
    sheet.appendRow([Utilities.formatDate(reached, TZ, f), Utilities.formatDate(taken, TZ, f), clean(who.name), clean(who.designation), clean(d.place),
      'Inside the forest', Number(d.lat) || '', Number(d.lon) || '', Number(d.acc) || '', file.getUrl(), clean(key)]);
    try { cleanup(p, sheet); } catch (x) { console.error('Clean-up failed: ' + x); }   // the selfie is saved all the same
    return out({ ok: true });
  } catch (err) {
    return out({ ok: false, error: String(err) });
  } finally {
    try { lock.releaseLock(); } catch (x) {}
  }
}

/** The login script's answer for this Gmail; a good one is remembered for 10 minutes, because a report asks several times. */
function login(d) {
  var email = String(d.email || '').trim().toLowerCase(), token = String(d.token || ''), cache = CacheService.getScriptCache();
  var key = 'who ' + Utilities.base64Encode(Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, email + ' ' + token)), hit = cache.get(key);
  if (hit) return JSON.parse(hit);
  var who = JSON.parse(UrlFetchApp.fetch(LOGIN_URL, { method: 'post', contentType: 'text/plain;charset=utf-8', muteHttpExceptions: true,
    payload: JSON.stringify({ action: 'access', email: email, token: token }) }).getContentText());
  who.email = email;
  if (who.ok && who.access) cache.put(key, JSON.stringify(who), 600);
  return who;
}

function seesAll(who) {
  return who.admin === true || /^(FD|FIELDDIRECTOR|DD|DEPUTYDIRECTOR|DFO|DISTRICTFORESTOFFICER|DIVISIONALFORESTOFFICER|FDO|FORESTDIVISIONALOFFICER|FRO|FORESTRANGEOFFICER)$/
    .test(String(who.designation || '').toUpperCase().replace(/[^A-Z]/g, ''));
}

/** The rows this person may see, newest first. */
function rowsFor(who) {
  var sheet = SpreadsheetApp.openById(PropertiesService.getScriptProperties().getProperty('sheet')).getSheetByName('Selfies');
  var last = sheet.getLastRow(), all = seesAll(who);
  if (last < 2) return [];
  return sheet.getRange(2, 1, last - 1, HEAD.length).getDisplayValues().map(function (r) {
    var cut = r[10].lastIndexOf(' '), m = /[-\w]{25,}/.exec(r[9]);
    return { mine: r[10].slice(0, cut).toLowerCase() === who.email, t: Number(r[10].slice(cut + 1)), id: m ? m[0] : '', reached: r[0], taken: r[1],
      name: r[2], designation: r[3], place: r[4], where: r[5] };
  }).filter(function (r) { return r.id && r.t > 0 && (all || r.mine); }).sort(function (a, b) { return b.t - a.t; });
}

/** from, to: milliseconds. At most 300 are given; `more` says that there are others. */
function list(who, d) {
  var r = rowsFor(who).filter(function (x) { return x.t >= Number(d.from) && x.t < Number(d.to); });
  return { ok: true, all: seesAll(who), more: r.length > 300, rows: r.slice(0, 300) };
}

/** The photos of at most 15 ids, only those this person may see: {id: base64}. */
function photos(who, d) {
  var may = {}, o = {};
  rowsFor(who).forEach(function (r) { may[r.id] = 1; });
  (Array.isArray(d.ids) ? d.ids : []).slice(0, 15).forEach(function (id) {
    if (may[id] === 1) try { o[id] = Utilities.base64Encode(DriveApp.getFileById(id).getBlob().getBytes()); } catch (x) { console.error(x); }
  });
  return { ok: true, photos: o };
}

/** Once a day: removes what was taken more than KEEP_DAYS days ago. The time is in the key; only files of this sheet are touched. */
function cleanup(p, sheet) {
  var today = Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd');
  if (!KEEP_DAYS || p.getProperty('lastCleanup') === today) return;
  p.setProperty('lastCleanup', today);
  var old = Date.now() - KEEP_DAYS * 86400000, last = sheet.getLastRow();
  var rows = last > 1 ? sheet.getRange(2, 10, last - 1, 2).getValues() : [];
  for (var i = rows.length - 1; i >= 0; i--) {
    var t = Number(String(rows[i][1]).split(' ').pop()), id = /[-\w]{25,}/.exec(rows[i][0]);
    if (!(t > 0) || t >= old) continue;
    if (id) try { DriveApp.getFileById(id[0]).setTrashed(true); } catch (x) { console.error(x); }
    sheet.deleteRow(i + 2);
  }
}

function month(folder, name) { var i = folder.getFoldersByName(name); return i.hasNext() ? i.next() : folder.createFolder(name); }
function clean(v) { v = String(v == null ? '' : v).slice(0, 200); return /^[=+\-@]/.test(v) ? "'" + v : v; }
function out(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }
