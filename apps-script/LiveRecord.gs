/**
 * ATR-DBMS app – employee live record.
 * Receives records from the ATR-DBMS Android app and writes them to the
 * "employee_liverecord" Google Sheet:
 *   Sheet1 : Name | Designation | Date | Time | Longitude | Latitude | Accuracy (m) | Device ID
 *   Staff  : Name | Designation | Registered on | Last seen | Last latitude | Last longitude | Device ID |
 *            Place of working | Division | Range | Section | Beat | Employee ID No
 *            (place columns are added by the script; chosen in the app from the Employee Database)
 *
 * Setup (once): open the sheet → Extensions → Apps Script → paste this file → Deploy →
 * New deployment → Web app → Execute as: Me, Who has access: Anyone → Deploy → copy the /exec URL.
 */
var SHEET_ID = '1Tuu20MIC279drwWkGVW9ECoIPZTGixJMeKCjUt0Femk';
var TZ = 'Asia/Kolkata';

function doPost(e) {
  var lock = LockService.getScriptLock();
  try {
    var d = JSON.parse(e.postData.contents);
    lock.waitLock(20000);
    var ss = SpreadsheetApp.openById(SHEET_ID);
    var recs = d.records || [d];               // the app may send several queued records at once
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
    if (rows.length) log.getRange(log.getLastRow() + 1, 1, rows.length, rows[0].length).setValues(rows);
    updateStaff(ss, d, last);
    return out({ ok: true, saved: rows.length });
  } catch (err) {
    return out({ ok: false, error: String(err) });
  } finally {
    try { lock.releaseLock(); } catch (x) {}
  }
}

function doGet() { return out({ ok: true, service: 'ATR-DBMS live record' }); }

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
