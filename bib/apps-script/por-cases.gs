/**
 * Offence cases (POR) of Amrabad Tiger Reserve from the department's TGFMIS portal, for the register "Offence cases register (POR)"
 * of the Beat Information Book. One public report is read, for the circle "Amarabad TR" only:
 *   https://fmis.telangana.gov.in/FPMIS/ReportView/RPTOFFENSE_REGISTER_ABS.aspx
 *
 * Second file of the project of fcc-points.gs, which it needs (portal, Excel reader, beat names, kept data, doGet).
 * Setup: run `setupPor` once (reads the portal and starts the timer, every 6 hours). The web app gives the cases at <link>?what=por
 *
 * The report names no accused person and gives no compartment.
 */
var POR_PAGES = 'https://fmis.telangana.gov.in/FPMIS/ReportView/';
var POR_KEEP = 'por-';
var POR_COLUMNS = ['SLNo', 'Section', 'Beat', 'POR NO', 'File No', 'Por Date', 'Details', 'CFEES', 'Reported By'];

function setupPor() {
  ScriptApp.getProjectTriggers().forEach(function (t) { if (t.getHandlerFunction() === 'refreshPor') ScriptApp.deleteTrigger(t); });
  ScriptApp.newTrigger('refreshPor').timeBased().everyHours(6).create();
  refreshPor();
}

function refreshPor() {
  var old = saved_(POR_KEEP), cases = twice(readPor);
  // cases are added over time: a much shorter list is a bad answer of the portal, not a change in the register
  if (old && cases.length < old.cases.length * 0.8) throw new Error('The portal gave only ' + cases.length + ' cases, ' + old.cases.length + ' were read before');
  save_({checked: new Date().toISOString(), circle: CIRCLE_NAME, cases: cases}, POR_KEEP);
  Logger.log(cases.length + ' offence cases');
}

function readPor() {
  var jar = {}, form = POR_PAGES + 'RPTOFFENSE_REGISTER_ABS.aspx', view = POR_PAGES + 'Offense_Register_Abstract.aspx', prefix = 'ctl00$ContentPlaceHolder1$';
  var from = '01/01/1990', to = '12/31/' + (new Date().getFullYear() + 1);   // the portal wants month/day/year
  var f = hiddenFields(portalFetch(jar, form).getContentText());
  f[prefix + 'ddCircle'] = CIRCLE;
  f[prefix + 'ddDivision'] = f[prefix + 'ddRange'] = '';
  f[prefix + 'ddCircle_CascadingDropDown_ClientState'] = CIRCLE + ':::' + CIRCLE_NAME;
  f[prefix + 'txtFromDate'] = from;
  f[prefix + 'txtToDate'] = to;
  f[prefix + 'btnReport'] = '<< View Report >>';
  portalFetch(jar, form, {method: 'post', payload: f});
  var page = portalFetch(jar, view).getContentText(), text = page.replace(/<[^>]*>|&#?\w+;/g, '').replace(/[^\w\/]/g, '');
  if (text.indexOf(CIRCLE_NAME.replace(' ', '')) < 0 || text.indexOf(from) < 0 || text.indexOf(to) < 0) throw new Error('the portal gave another circle or period');
  f = hiddenFields(page);
  f.__EVENTTARGET = 'CrystalReportViewer1';
  f.__EVENTARGUMENT = 'export';
  f.exportformat = 'RecordToMSExcel';
  f.isRange = 'all';
  return porCases(xlsRows(portalFetch(jar, view, {method: 'post', payload: f}).getContent()));
}

/** The report has one row for each item seized; the rows of one file are joined to one case. */
function porCases(sheet) {
  if (POR_COLUMNS.some(function (h, i) { return tidy(sheet[0][i]) !== h; })) throw new Error('the report has changed');
  var cases = {}, order = [];
  sheet.slice(1).forEach(function (r) {
    if (!r || !tidy(r[3])) return;
    var d = /^(.*)\r(.*)\rOthers :([\d.]+): Rs :([\d.]+)\rLOGS :([\d.]+): Rs :([\d.]+)\rSIZES :([\d.]+): Rs :([\d.]+)\s*$/.exec(String(r[6]).replace(/\r?\n/g, '\r'));
    var date = excelDate(r[5]);
    if (!d || !date) throw new Error('the report has changed: POR ' + tidy(r[3]));
    // the same file is typed as 02/OR/Ach/2023-24 and 2/OR/ACH/2023-24
    var file = tidy(r[4]), id = [r[2], r[3], file].map(function (v) { return tidy(v).toLowerCase().replace(/\s/g, '').replace(/(^|[^\d])0+(?=\d)/g, '$1'); }).join('|');
    var c = cases[id], fees = String(r[7] || '').replace(/\r?\n/g, '\r');
    if (!c) { c = cases[id] = {id: id, por: tidy(r[3]), section: tidy(r[1]), beat: beatName(tidy(r[2])), kinds: [], items: []}; order.push(id); }
    if (!c.date || fees) { c.date = date; c.file = file; c.by = staffName_(r[8]) || c.by || ''; }
    var kind = tidy(d[1]).replace(/Tresspass/g, 'Trespass').replace(/Encoachment/g, 'Encroachment').replace(/Offense/g, 'Offence');
    if (c.kinds.indexOf(kind) < 0) c.kinds.push(kind);
    var item = {what: tidy(d[2]), qty: Number(d[3]), logs: Number(d[5]), sizes: Number(d[7]), value: Math.round((Number(d[4]) + Number(d[6]) + Number(d[8])) * 100) / 100};
    if (!c.items.some(function (x) { return JSON.stringify(x) === JSON.stringify(item); })) c.items.push(item);
    if (fees) {
      var e = /^DATE OF DISPOSAL :(\d\d-\d\d-\d{4})\r(.*)\rC FEES IMPOSED :([\d.]+)\rC FEES COLLECTED :([\d.]+)\s*$/.exec(fees);
      if (!e) throw new Error('the report has changed: C fees of POR ' + tidy(r[3]));
      c.disposed = isoDate(e[1]);
      c.outcome = tidy(e[2]);
      c.imposed = Number(e[3]);
      c.collected = Number(e[4]);
    }
  });
  return order.map(function (id) {
    var c = cases[id], real = c.items.filter(function (x) { return x.qty || x.logs || x.sizes || x.value; });
    if (real.length) c.items = real;
    // two ranges have a beat of this name
    if (c.beat.toLowerCase() === 'bollaram') c.range = /chintapally/i.test(c.section) ? 'Kollapur' : 'Devarakonda';
    return c;
  });
}

function staffName_(v) { return tidy(v).replace(/\s*,\s*/g, ', ').replace(/^, |, $/g, ''); }
