/**
 * Forest cover change (FCC) points of Amrabad Tiger Reserve from the department's TGFMIS portal, for the
 * Beat Information Book (atr-dbms/bib). Two public reports are read, for the circle "Amarabad TR" only:
 *   FSI  https://fmis.telangana.gov.in/FCCMIS/Reports/Fsidetailreport.aspx
 *   GEE  https://fmis.telangana.gov.in/FCCMIS/Reports/GEEDETAILED.aspx
 *
 * Stand-alone script of the account of the modules. It opens no Google file: the points are kept in the
 * script's own properties. Setup: run `setup` once (reads the portal and starts the timer, every 6 hours), then
 * Deploy > New deployment > Web app, Execute as: Me, Who has access: Anyone.
 *
 * The reports give no latitude or longitude, only the beat and compartment, so the beat is taken from the report.
 */
var REPORTS = 'https://fmis.telangana.gov.in/FCCMIS/Reports/';
var CIRCLE = '01', CIRCLE_NAME = 'Amarabad TR';
var KEEP = 'fcc-', PIECE = 8000;   // a script property holds at most 9 KB
var RUN_FOR = 4 * 60 * 1000;

/* beats the portal writes differently from the reserve's own list (area statement) */
var BEAT_NAMES = {
  bommanpalli: 'Bommanpally', yelloor: 'Yellore', padmanpalli: 'Padmanapally', srlapallin: 'Sarlapally (N)', srlapallis: 'Sarlapally (S)', komanpentae: 'Kommanpenta (E)', farhabad: 'Farahabad',
  jangamreddypallye: 'Jangamreddypalli (E)', jangamreddypallyw: 'Jangamreddypalli (W)', gorremadugsi: 'Gorremadugu S-I', gorremadugsii: 'Gorremadugu S-II',
  kakuntithanda: 'Kakunutithanda', kasarajupally: 'Kasarajupalli', nallachelumula: 'Nallachelamala', thunikinuthala: 'Tunikinuthala'
};

/** <link> gives the points, <link>?what=por the offence cases of por-cases.gs. */
function doGet(e) {
  var out, keep = e && e.parameter && e.parameter.what === 'por' ? POR_KEEP : KEEP;
  try { out = saved_(keep) || {error: 'The portal has not been read yet'}; } catch (x) { out = {error: String(x.message || x)}; }
  return ContentService.createTextOutput(JSON.stringify(out)).setMimeType(ContentService.MimeType.JSON);
}

function setup() {
  ScriptApp.getProjectTriggers().forEach(function (t) { if (t.getHandlerFunction() === 'refresh') ScriptApp.deleteTrigger(t); });
  ScriptApp.newTrigger('refresh').timeBased().everyHours(6).create();
  refresh();
}

/**
 * Reads the periods of both reports one after the other. Google stops a script after 6 minutes and the portal is slow, so a run
 * stops in time and the next one goes on from there; a period not read in this run, or not readable, keeps its last good points.
 */
function refresh() {
  var store = PropertiesService.getScriptProperties(), old = saved_(KEEP) || {points: []};
  var out = readAll(old.points, Number(store.getProperty('next') || 0), Date.now() + RUN_FOR);
  if (!out.points.length) throw new Error('Nothing could be read from the portal: ' + out.failed.join('; '));
  store.setProperty('next', String(out.next));
  delete out.next;
  save_(out, KEEP);
  Logger.log(out.points.length + ' points, ' + out.read + ' periods read now' + (out.waiting ? ', ' + out.waiting + ' never read yet: run refresh again' : '') +
    (out.failed.length ? '; not readable: ' + out.failed.join('; ') : ''));
}

function readAll(old, first, until) {
  var jobs = [], failed = [], points = [], fresh = {}, read = 0, turn = 0;
  [['FSI', 'Fsidetailreport.aspx', readFsi], ['GEE', 'GEEDETAILED.aspx', readGee]].forEach(function (r) {
    try {
      var periods = periodsOf(UrlFetchApp.fetch(REPORTS + r[1]).getContentText());
      if (!periods.length) throw new Error('no periods listed');
      periods.forEach(function (p) { jobs.push({src: r[0], period: p, read: r[2]}); });
    } catch (e) {
      failed.push(r[0] + ': ' + (e.message || e));
      points = points.concat(old.filter(function (p) { return p.src === r[0]; }));
    }
  });
  var known = function (j) { return old.filter(function (p) { return p.src === j.src && p.period === tidy(j.period); }); };
  for (; turn < jobs.length && Date.now() < until; turn++) {
    var j = jobs[(first + turn) % jobs.length], name = j.src + ' ' + tidy(j.period);
    try {
      var now = twice(function () { return j.read(j.period); });
      if (known(j).length && !now.length) throw new Error('the report came back empty');
      fresh[name] = now;
      read++;
    } catch (e) { failed.push(name + ': ' + (e.message || e)); }
  }
  jobs.forEach(function (j) { points = points.concat(fresh[j.src + ' ' + tidy(j.period)] || known(j)); });
  return {checked: new Date().toISOString(), circle: CIRCLE_NAME, read: read, waiting: old.length ? 0 : jobs.length - turn, failed: failed, points: points,
    next: jobs.length ? (first + turn) % jobs.length : 0};
}

function twice(read) {
  try { return read(); } catch (e) { Utilities.sleep(5000); return read(); }
}

// ---------- portal ----------
function portalFetch(jar, page, options) {
  options = options || {};
  options.headers = {Cookie: Object.keys(jar).map(function (k) { return k + '=' + jar[k]; }).join('; ')};
  var r = UrlFetchApp.fetch(/^https:/.test(page) ? page : REPORTS + page, options), set = r.getAllHeaders()['Set-Cookie'] || [];
  [].concat(set).forEach(function (c) { var m = /^([^=]+)=([^;]*)/.exec(c); if (m) jar[m[1]] = m[2]; });
  return r;
}

function hiddenFields(page) {
  var out = {}, re = /<input type="hidden" name="([^"]+)"[^>]{0,200}?value="([^"]*)"/g, m;
  while ((m = re.exec(page))) out[m[1]] = m[2].replace(/&#(\d+);/g, function (_, n) { return String.fromCharCode(n); }).replace(/&quot;/g, '"').replace(/&amp;/g, '&');
  return out;
}

function unescapeHtml(t) {
  return t.replace(/&#(\d+);/g, function (_, n) { return String.fromCharCode(n); }).replace(/&quot;/g, '"').replace(/&amp;/g, '&');
}

function periodsOf(page) {
  var list = /<select[^>]*ddYear"[^>]*>([\s\S]*?)<\/select>/.exec(page), out = [], re = /<option[^>]*value="([^"]*)"/g, m;
  while (list && (m = re.exec(list[1]))) if (m[1] !== '1') out.push(unescapeHtml(m[1]));
  return out;
}

/** Opens a report form, asks for one period of the circle, and gives the answered page. */
function askReport(jar, page, prefix, period) {
  var f = hiddenFields(portalFetch(jar, page).getContentText());
  f[prefix + 'ddYear'] = period;
  f[prefix + 'ddCircle'] = CIRCLE;
  ['ddDivision', 'ddRange', 'ddSection', 'ddBeat'].forEach(function (k) { f[prefix + k] = ''; });
  f[prefix + 'ddacceptance'] = '0';
  f[prefix + 'ddCircle_CascadingDropDown_ClientState'] = CIRCLE + ':::' + CIRCLE_NAME;
  f[prefix + 'btnGetAbReport'] = 'Get Report';
  return portalFetch(jar, page, {method: 'post', payload: f}).getContentText();
}

function readFsi(period) {
  var jar = {}, view = 'rFsidetailreport.aspx';
  askReport(jar, 'Fsidetailreport.aspx', 'ctl00$ContentPlaceHolder1$', period);
  var page = portalFetch(jar, view).getContentText();
  if (!/Amarabad(&nbsp;|\s)TR/.test(page)) throw new Error('the portal gave another circle');
  var f = hiddenFields(page);
  f.__EVENTTARGET = 'CrystalReportViewer1';
  f.__EVENTARGUMENT = 'export';
  f.exportformat = 'RecordToMSExcel';
  f.isRange = 'all';
  return fsiPoints(xlsRows(portalFetch(jar, view, {method: 'post', payload: f}).getContent()), period);
}

/** Columns of the exported file: remarks, serial no., division, range, section, beat, compartment, polygon ID, change, class, area,
 *  acceptance, reason, ground truthing name, designation, date, test checking name, designation, date. */
function fsiPoints(sheet, period) {
  var title = tidy((sheet[0] || [])[1]);
  if (title.slice(-tidy(period).length - 1) !== ' ' + tidy(period)) throw new Error('the portal gave another period: ' + title);
  var out = [], ids = {};
  sheet.slice(2).forEach(function (r) {
    if (!r || !tidy(r[2]) && !r[7]) return;   // a period without points has one empty row
    var id = String(r[7]);
    if (!/^\d+$/.test(id) || !/^(POSIT|NEGAT)IVE$/i.test(tidy(r[8])) || ids[id]) throw new Error('the report has changed');
    ids[id] = true;
    out.push(point('FSI', id, period, {division: r[2], range: r[3], section: r[4], beat: r[5], compt: r[6], change: r[8], cls: r[9], area: r[10],
      agreed: r[11], reason: r[12], remarks: r[0], by: r[13], byDesig: r[14], on: excelDate(r[15]), test: r[16], testDesig: r[17], testOn: excelDate(r[18])}));
  });
  return out;
}

function readGee(period) {
  var jar = {}, page = askReport(jar, 'GEEDETAILED.aspx', '', period);
  var link = /\/Reserved\.ReportViewerWebControl\.axd\?[^"']*OpType=Export[^"']*Format=/.exec(page);
  if (!link) throw new Error('the portal gave no report');
  var text = portalFetch(jar, 'https://fmis.telangana.gov.in' + unescapeHtml(link[0]) + 'CSV').getContentText('UTF-8').replace(/^\uFEFF/, '');
  return geePoints(Utilities.parseCsv(text), period);
}

function geePoints(rows, period) {
  var head = rows[0], seen = {}, out = [];
  ['circle_name', 'div_name', 'range_name', 'section_name', 'beat_name', 'Comp', 'Change', 'Class', 'Area_Ha', 'acceptance', 'reason', 'remarks',
    'gname', 'gdesignation1', 'gdate', 'tname', 'tdesignation', 'tdate'].forEach(function (h) { if (head.indexOf(h) < 0) throw new Error('the report has changed'); });
  rows.slice(1).forEach(function (r) {
    var g = function (h) { return r[head.indexOf(h)]; };
    if (!g('beat_name')) return;
    if (tidy(g('circle_name')) !== CIRCLE_NAME) throw new Error('the portal gave another circle');
    // this report gives no ID: the place, area and class name the point, and a number tells equal ones apart
    var id = [period, g('beat_name'), g('Comp'), g('Area_Ha'), g('Class')].map(key).join('-');
    seen[id] = (seen[id] || 0) + 1;
    out.push(point('GEE', id + (seen[id] > 1 ? '-' + seen[id] : ''), period, {division: g('div_name'), range: g('range_name'), section: g('section_name'),
      beat: g('beat_name'), compt: g('Comp'), change: g('Change'), cls: g('Class'), area: g('Area_Ha'), agreed: g('acceptance'), reason: g('reason'),
      remarks: g('remarks'), by: g('gname'), byDesig: g('gdesignation1'), on: isoDate(g('gdate')), test: g('tname'), testDesig: g('tdesignation'), testOn: isoDate(g('tdate'))}));
  });
  return out;
}

// ---------- one point ----------
function tidy(v) { return v === null || v === undefined ? '' : String(v).replace(/\s+/g, ' ').trim(); }
function key(v) { return tidy(v).toLowerCase().replace(/[^a-z0-9.]/g, ''); }

function point(src, id, period, v) {
  var p = {src: src, id: id, period: tidy(period)};
  Object.keys(v).forEach(function (k) { var t = tidy(v[k]); if (t && t !== '0') p[k] = t; });
  if (/^[A-J.]$/.test(p.remarks || '')) {   // some officers typed the reason letter as the remark
    if (!p.reason && p.remarks !== '.') p.reason = p.remarks;
    delete p.remarks;
  }
  if (p.remarks) p.remarks = withoutNames(p.remarks);
  p.change = tidy(p.change).toLowerCase();
  p.range = tidy(p.range).replace(/^WLM /i, '').replace(/^Nagarjuna Sagar$/i, 'Nagarjunasagar');
  p.beat = beatName(tidy(p.beat));
  return p;
}

function beatName(name) {
  var side = /^(.*[a-z])\s*(North|South|East|West)$/i.exec(name);
  if (side) name = side[1].charAt(0).toUpperCase() + side[1].slice(1).toLowerCase() + ' (' + side[2].charAt(0).toUpperCase() + ')';
  return BEAT_NAMES[name.toLowerCase().replace(/[^a-z0-9]/g, '')] || name;
}

/** The book is a public page: a remark that names a title holder or land owner is not passed on. */
function withoutNames(t) {
  if (!/\b[sdw]\s*\/\s*o|\br\s*\/\s*o\b|title holder name|\b(sri|smt)\b/i.test(t)) return t;
  return (/rofr/i.test(t) ? 'RoFR land' : /patta/i.test(t) ? 'Patta land' : 'Remark names a person') + ' (name and details are in TGFMIS)';
}

function isoDate(t) {
  var m = /^(\d\d)-(\d\d)-(\d{4})$/.exec(tidy(t));
  return m && m[3] > '1901' ? m[3] + '-' + m[2] + '-' + m[1] : '';
}

/** Excel day number; the portal gives 1 January 1900 for "no date". */
function excelDate(n) { return typeof n === 'number' && n > 1000 ? new Date(Math.round((n - 25569) * 864e5)).toISOString().slice(0, 10) : ''; }

// ---------- kept data ----------
function save_(out, keep) {
  var zip = Utilities.base64Encode(Utilities.gzip(Utilities.newBlob(JSON.stringify(out), 'application/json')).getBytes());
  var store = PropertiesService.getScriptProperties(), set = {}, n = Math.ceil(zip.length / PIECE), stamp = String(Date.now());
  for (var i = 0; i < n; i++) set[keep + stamp + '-' + i] = zip.substr(i * PIECE, PIECE);
  store.setProperties(set);
  store.setProperty(keep + 'now', stamp + '|' + n);   // the new reading counts only once all of it is stored
  store.getKeys().forEach(function (k) { if (k.indexOf(keep) === 0 && k !== keep + 'now' && k.indexOf(keep + stamp + '-') !== 0) store.deleteProperty(k); });
}

function saved_(keep) {
  var all = PropertiesService.getScriptProperties().getProperties(), now = (all[keep + 'now'] || '').split('|'), zip = '';
  if (now.length < 2) return null;
  for (var i = 0; i < Number(now[1]); i++) zip += all[keep + now[0] + '-' + i];
  return JSON.parse(Utilities.ungzip(Utilities.newBlob(Utilities.base64Decode(zip), 'application/x-gzip')).getDataAsString());
}

// ---------- old Excel file (same reader as forest-fire/apps-script/tgfmis-portal.gs) ----------
/** The first sheet of an old Excel file (.xls) as rows of text and numbers. */
function xlsRows(content) {
  var d = new Uint8Array(content), v = new DataView(d.buffer), out = [], strings = [];
  if (d.length < 512 || v.getUint32(0) !== 0xD0CF11E0) throw new Error('The portal gave no Excel file');
  var size = 1 << v.getUint16(30, true), fat = [], at = function (sector) { return (sector + 1) * size; };
  for (var i = 0; i < 109; i++) {
    var s = v.getInt32(76 + 4 * i, true);
    if (s >= 0) for (var j = 0; j < size / 4; j++) fat.push(v.getInt32(at(s) + 4 * j, true));
  }
  var chain = function (s) {
    var parts = [], n = 0, sectors = [];
    for (; s >= 0 && sectors.length <= fat.length; s = fat[s]) sectors.push(s);
    parts = new Uint8Array(sectors.length * size);
    sectors.forEach(function (x) { parts.set(d.subarray(at(x), at(x) + size), n); n += size; });
    return parts;
  };
  var dir = chain(v.getInt32(48, true)), dv = new DataView(dir.buffer), book = null;
  for (var e = 0; e < dir.length; e += 128) {
    var name = '';
    for (var k = 0; k < dv.getUint16(e + 64, true) - 2; k += 2) name += String.fromCharCode(dv.getUint16(e + k, true));
    if (name.toLowerCase() === 'workbook' && dv.getUint32(e + 120, true) >= 4096) book = chain(dv.getInt32(e + 116, true)).slice(0, dv.getUint32(e + 120, true));
  }
  if (!book) throw new Error('The portal gave an Excel file without a sheet');
  var b = new DataView(book.buffer), sheets = 0;
  var put = function (row, col, value) { while (out.length <= row) out.push([]); out[row][col] = value; };
  var rk = function (p) {
    var n = b.getInt32(p, true), x;
    if (n & 2) x = n >> 2;
    else { var t = new DataView(new ArrayBuffer(8)); t.setInt32(4, n & ~3, true); x = t.getFloat64(0, true); }
    return n & 1 ? x / 100 : x;
  };
  for (var p = 0; p + 4 <= book.length;) {
    var type = b.getUint16(p, true), len = b.getUint16(p + 2, true), q = p + 4;
    p = q + len;
    if (type === 0x809) { if (++sheets > 2) break; }   // the workbook itself, then its first sheet
    else if (type === 0xFC) {
      var blocks = [[q, q + len]];
      while (p + 4 <= book.length && b.getUint16(p, true) === 0x3C) { blocks.push([p + 4, p + 4 + b.getUint16(p + 2, true)]); p = blocks[blocks.length - 1][1]; }
      strings = sharedStrings(b, blocks);
    } else if (type === 0xFD) put(b.getUint16(q, true), b.getUint16(q + 2, true), strings[b.getUint32(q + 6, true)]);
    else if (type === 0x203) put(b.getUint16(q, true), b.getUint16(q + 2, true), b.getFloat64(q + 6, true));
    else if (type === 0x27E) put(b.getUint16(q, true), b.getUint16(q + 2, true), rk(q + 6));
    else if (type === 0xBD) for (var m = 0; m < (len - 6) / 6; m++) put(b.getUint16(q, true), b.getUint16(q + 2, true) + m, rk(q + 6 + 6 * m));
    else if (type === 0x204) {
      var text = '', wide = book[q + 8] & 1;
      for (var h = 0; h < b.getUint16(q + 6, true); h++) text += String.fromCharCode(wide ? b.getUint16(q + 9 + 2 * h, true) : book[q + 9 + h]);
      put(b.getUint16(q, true), b.getUint16(q + 2, true), text);
    }
  }
  if (!out.length) throw new Error('The portal gave an empty Excel file');
  return out;
}

/** The text table of the file. A text can go on in the next block, which then starts with a new width flag. */
function sharedStrings(b, blocks) {
  var n = 0, p = blocks[0][0] + 8, count = b.getUint32(blocks[0][0] + 4, true), out = [];
  var next = function () { if (p >= blocks[n][1]) { n++; p = blocks[n][0]; return true; } return false; };
  var skip = function (size) { while (size > 0) { next(); var step = Math.min(size, blocks[n][1] - p); p += step; size -= step; } };
  while (out.length < count) {
    next();
    var chars = b.getUint16(p, true), flags = b.getUint8(p + 2), text = [], extra = 0;
    p += 3;
    if (flags & 8) { extra += 4 * b.getUint16(p, true); p += 2; }
    if (flags & 4) { extra += b.getUint32(p, true); p += 4; }
    var wide = flags & 1;
    while (chars--) {
      if (next()) wide = b.getUint8(p++) & 1;
      text.push(String.fromCharCode(wide ? b.getUint16(p, true) : b.getUint8(p)));
      p += wide ? 2 : 1;
    }
    skip(extra);
    out.push(text.join(''));
  }
  return out;
}
