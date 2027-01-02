/**
 * ATR-DBMS app – employee live record.
 * Receives records from the ATR-DBMS Android app and writes them to the
 * "employee_liverecord" Google Sheet:
 *   Sheet1 : Name | Designation | Date | Time | Longitude | Latitude | Accuracy (m) | Device ID
 *   Staff  : Name | Designation | Registered on | Last seen | Last latitude | Last longitude | Device ID |
 *            Place of working | Division | Range | Section | Beat | Employee ID No
 *            Tracking
 *            (place columns are added by the script; chosen in the app from the Employee Database)
 *
 * Admin, District Forest Officers (DFO) and Forest Divisional Officers (FDO) are exempt: nothing is written for them.
 *
 * Retired (and deceased) officers: nothing is written from the day of "Retirement from Service" or "Death" in the Employee Database, and "Tracking"
 * in the Staff tab says "Stopped", so that the Live Tracker leaves them out. The reason is not written: this sheet is open.
 * The Employee Database is read every LEFT_MINUTES minutes, so the account that deploys must be able to read it.
 *
 * Only the last KEEP_MONTHS month(s) of Sheet1 are kept: the first record received each day also deletes
 * the older entries. The Staff tab (one row per person) is never cleaned.
 *
 * Setup (once): open the sheet → Extensions → Apps Script → paste this file → Deploy →
 * New deployment → Web app → Execute as: Me, Who has access: Anyone → Deploy → copy the /exec URL.
 */
var SHEET_ID = '1Tuu20MIC279drwWkGVW9ECoIPZTGixJMeKCjUt0Femk';
var TZ = 'Asia/Kolkata';
var KEEP_MONTHS = 2;
var EMPLOYEE_SHEET_ID = '1tHgRWp41yk4ECGzmKRO0wG-FlKAvsSBQ5JXAGfz8a5A';
var LEFT_SERVICE = ['Retirement from Service', 'Death'];   // the words of the Employee Database site (index.html)
var LEFT_MINUTES = 10;

function doPost(e) {
  var lock = LockService.getScriptLock();
  try {
    var d = JSON.parse(e.postData.contents);
    // Answered with ok, so that phones with an older app drop these records instead of sending them again.
    if (isExempt(d.name, d.designation)) return out({ ok: true, saved: 0, exempt: true });
    lock.waitLock(20000);
    var ss = SpreadsheetApp.openById(SHEET_ID);
    var recs = d.records || [d];               // the app may send several queued records at once
    var gone = leftPerson(leftList(ss), d);
    if (gone) {                                // records taken before the retirement and sent late are still kept
      recs = recs.filter(function (r) { return gone.from && r && Utilities.formatDate(new Date(Number(r.time) || Date.now()), TZ, 'yyyy-MM-dd') < gone.from; });
      if (!recs.length) return out({ ok: true, saved: 0 });   // ok, so that the phone drops them
    }
    var log = ss.getSheetByName('Sheet1') || ss.getSheets()[0];
    var rows = [], last = null;
    recs.forEach(function (r) {
      if (!r || !isFinite(r.lat) || !isFinite(r.lon)) return;
      var t = new Date(Number(r.time) || Date.now());
      rows.push([clean(d.name), clean(d.designation),
        Utilities.formatDate(t, TZ, 'dd-MM-yyyy'), Utilities.formatDate(t, TZ, 'HH:mm:ss'),
        Number(r.lon), Number(r.lat), Math.round(Number(r.acc) || 0), clean(d.device)]);
      last = { t: t, lat: Number(r.lat), lon: Number(r.lon) };
    });
    if (rows.length) {
      var at = log.getLastRow() + 1;
      ensureRows(log, at + rows.length - 1);
      log.getRange(at, 1, rows.length, rows[0].length).setValues(rows);
    }
    updateStaff(ss, d, last);
    // The records are saved by now, so a failed clean-up must not make the phone send them again.
    try { dailyCleanup(ss, log); } catch (x) { console.error('Clean-up failed: ' + x); }
    return out({ ok: true, saved: rows.length });
  } catch (err) {
    return out({ ok: false, error: String(err) });
  } finally {
    try { lock.releaseLock(); } catch (x) {}
  }
}

function doGet() { return out({ ok: true, service: 'ATR-DBMS live record', keepMonths: KEEP_MONTHS, exempt: 'Admin, DFO, FDO', retired: 'not recorded' }); }

/** Posts whose location is not recorded. Keep in step with LiveService.exempt in the app. */
function isExempt(name, designation) {
  var admin = /^\s*admin\s*$/i;
  if (admin.test(String(name || '')) || admin.test(String(designation || ''))) return true;
  var post = String(designation || '').toUpperCase().replace(/[^A-Z]/g, '');
  return /^(DFO|FDO|DISTRICTFORESTOFFICER|DIVISIONALFORESTOFFICER|FORESTDIVISIONALOFFICER)$/.test(post);
}

function letters(v) { return String(v == null ? '' : v).toUpperCase().replace(/[^A-Z]/g, ''); }

/** "Forest Beat Officer" = "FBO". The same rule as samePost_ in LoginLog.gs. */
function postKey(v) {
  var d = letters(v), l = [['WATCHER', /^(BASE)?(CAMP)?WATCH?[AE]R$/], ['FBO', /^FBO$|BEATOFFICER/], ['DYRO', /^DY?RO$|DEPUTYRANGE/], ['FSO', /^FSO$|SECTIONOFFICER/],
    ['FRO', /^FRO$|RANGEOFFICER/]].filter(function (x) { return x[1].test(d); })[0];
  return l ? l[0] : d;
}

/** Retired officers in the rows of the Employee Database: [{id, name, post, from, twin}]. twin: somebody in service has the same name and post. */
function findLeft(values, today) {
  var h = values[0].map(function (x) { return String(x).trim(); });
  var col = function (r, n) { var i = h.indexOf(n); return i < 0 ? '' : String(r[i]).trim(); };
  var all = values.slice(1).filter(function (r) { return letters(col(r, 'Name')); }).map(function (r) {
    var m = /^(\d{1,2})[-\/](\d{1,2})[-\/](\d{4})$/.exec(col(r, 'Status from'));
    var from = m ? m[3] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[1]).slice(-2) : '';
    return { id: col(r, 'ID No'), name: letters(col(r, 'Name')), post: postKey(col(r, 'Designation')), from: from,
      left: LEFT_SERVICE.indexOf(col(r, 'Duty status')) >= 0 && from <= today };
  });
  return all.filter(function (p) { return p.left; }).map(function (p) {
    return { id: p.id, name: p.name, post: p.post, from: p.from, twin: all.some(function (q) { return !q.left && q.name === p.name && q.post === p.post; }) };
  });
}

/** The retired officer this phone belongs to, or null. With a twin in service only the ID No decides. */
function leftPerson(list, d) {
  var name = letters(d.name), post = postKey(d.designation), id = String(d.empId || '').trim();
  return list.filter(function (p) { return p.name === name && (id && id === p.id || !p.twin && p.post === post); })[0] || null;
}

/** Retired officers, read from the Employee Database at most every LEFT_MINUTES minutes. A failure never stops the
 *  records of the others: the last list that could be read is used. */
function leftList(ss) {
  var cache = CacheService.getScriptCache(), hit = cache.get('left');
  if (hit) return JSON.parse(hit);
  var list;
  try {
    var sheet = SpreadsheetApp.openById(EMPLOYEE_SHEET_ID).getSheetByName('employee data');
    list = findLeft(sheet.getDataRange().getDisplayValues(), Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd'));
    cache.put('leftBefore', JSON.stringify(list), 21600);
    markStaff(ss, list);
  } catch (x) {
    console.error('Retired officers not read: ' + x);
    list = list || JSON.parse(cache.get('leftBefore') || '[]');
  }
  cache.put('left', JSON.stringify(list), LEFT_MINUTES * 60);
  return list;
}

/** Column "Tracking" of the Staff tab: "Stopped" for retired officers, blank for the others. */
function markStaff(ss, list) {
  var sh = ss.getSheetByName('Staff'), last = sh ? sh.getLastRow() : 0, at = 8 + PLACE_COLS.length;
  if (last < 2) return;
  ensurePlaceCols(sh);
  if (sh.getMaxColumns() < at) sh.insertColumnsAfter(sh.getMaxColumns(), at - sh.getMaxColumns());
  var v = sh.getRange(1, 1, last, at).getValues();
  var marks = v.map(function (r, i) { return [i ? (leftPerson(list, { name: r[0], designation: r[1], empId: r[at - 2] }) ? 'Stopped' : '') : 'Tracking']; });
  if (marks.some(function (m, i) { return m[0] !== v[i][at - 1]; })) sh.getRange(1, at, last, 1).setValues(marks);
}

/** Makes sure the sheet has at least `need` rows; writing below the last row of the grid fails. */
function ensureRows(sh, need) {
  var max = sh.getMaxRows();
  if (need > max) sh.insertRowsAfter(max, need - max + 500);
}

/** Runs the clean-up once a day. The day is noted first, so a failure is retried the next day, not on every record. */
function dailyCleanup(ss, log) {
  var props = PropertiesService.getScriptProperties();
  var today = Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd');
  if (props.getProperty('lastCleanup') === today) return;
  props.setProperty('lastCleanup', today);
  var n = deleteBefore(ss, log, monthsBefore(today, KEEP_MONTHS));
  if (n) console.log('Clean-up deleted ' + n + ' old entries');
}

/** Same day `months` earlier, as yyyy-MM-dd; the last day of that month when it is shorter (31 Mar -> 28 Feb). */
function monthsBefore(day, months) {
  var p = day.split('-').map(Number);
  var lastDay = new Date(Date.UTC(p[0], p[1] - months, 0)).getUTCDate();
  return new Date(Date.UTC(p[0], p[1] - 1 - months, Math.min(p[2], lastDay))).toISOString().slice(0, 10);
}

/** Date cell as yyyy-MM-dd, or '' when it is not a date. */
function dayOf(v, tz) {
  if (v instanceof Date) return Utilities.formatDate(v, tz, 'yyyy-MM-dd');
  var m = /^(\d{2})-(\d{2})-(\d{4})$/.exec(String(v).trim());
  return m ? m[3] + '-' + m[2] + '-' + m[1] : '';
}

/** Deletes the entries dated before `cutoff` (yyyy-MM-dd). Rows without a readable date are kept. */
function deleteBefore(ss, log, cutoff) {
  var lastRow = log.getLastRow();
  if (lastRow < 2) return 0;
  ensureRows(log, lastRow + 1);                // a sheet cannot lose all its rows below the header
  var tz = ss.getSpreadsheetTimeZone();
  var old = log.getRange(2, 3, lastRow - 1, 1).getValues().map(function (r) {
    var day = dayOf(r[0], tz);
    return day !== '' && day < cutoff;
  });
  var n = 0;
  // Late records from offline phones are not in date order, so delete each run of old rows, from the bottom up.
  for (var end = old.length - 1; end >= 0; end--) {
    if (!old[end]) continue;
    var start = end;
    while (start > 0 && old[start - 1]) start--;
    log.deleteRows(start + 2, end - start + 1);
    n += end - start + 1;
    end = start;
  }
  return n;
}

var PLACE_COLS = ['Place of working', 'Division', 'Range', 'Section', 'Beat', 'Employee ID No'];

/** Place values sent by the app, or null from app versions that do not send them. */
function placeRow(d) {
  if (d.place === undefined) return null;
  return [d.place, d.division, d.range, d.section, d.beat, d.empId].map(clean);
}

/** Adds the place-of-working headers to a Staff tab made before they existed. */
function ensurePlaceCols(sh) {
  var need = 7 + PLACE_COLS.length;
  if (sh.getMaxColumns() < need) sh.insertColumnsAfter(sh.getMaxColumns(), need - sh.getMaxColumns());
  var head = sh.getRange(1, 8, 1, PLACE_COLS.length);
  if (head.getValues()[0].join('|') !== PLACE_COLS.join('|')) head.setValues([PLACE_COLS]);
}

function updateStaff(ss, d, last) {
  var sh = ss.getSheetByName('Staff');
  if (!sh) { sh = ss.insertSheet('Staff'); sh.appendRow(['Name', 'Designation', 'Registered on', 'Last seen', 'Last latitude', 'Last longitude', 'Device ID']); }
  ensurePlaceCols(sh);
  var place = placeRow(d);
  var now = Utilities.formatDate(new Date(), TZ, 'dd-MM-yyyy HH:mm');
  var seen = last ? Utilities.formatDate(last.t, TZ, 'dd-MM-yyyy HH:mm') : '';
  var ids = sh.getRange(1, 7, Math.max(sh.getLastRow(), 1), 1).getValues();
  for (var i = 1; i < ids.length; i++) {
    if (String(ids[i][0]) === String(d.device)) {
      sh.getRange(i + 1, 1, 1, 2).setValues([[clean(d.name), clean(d.designation)]]);
      if (place) sh.getRange(i + 1, 8, 1, place.length).setValues([place]);
      if (last) sh.getRange(i + 1, 4, 1, 3).setValues([[seen, last.lat, last.lon]]);
      return;
    }
  }
  sh.appendRow([clean(d.name), clean(d.designation), now, seen, last ? last.lat : '', last ? last.lon : '', clean(d.device)].concat(place || []));
}

function clean(v) { v = String(v == null ? '' : v).slice(0, 120); return /^[=+\-@]/.test(v) ? "'" + v : v; }
function out(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }
