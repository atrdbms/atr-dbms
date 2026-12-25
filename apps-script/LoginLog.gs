/**
 * ATR-DBMS – Gmail OTP verification and login log.
 *
 * The dashboard (atrdbms.github.io/atr-dbms) calls this web app:
 *   action "send"   {email}                → emails a 6-digit OTP (valid 10 minutes)
 *   action "verify" {email, otp, …}        → checks the OTP, returns a device token
 *   action "login"  {email, token, …}      → appends a row to the login log
 *   action "device" {email, …}             → Android app: Gmail picked from the Google accounts
 *                                            signed in on the phone; returns a token without a code
 * The Android app also sends name, designation, mobile number, phone model and Android version with each call.
 *
 * Google Sheet (created automatically on first run, named "ATR-DBMS Login Log"):
 *   Login log : Date | Time | Email | Name | Designation | Mobile | Event | Platform | Browser / device |
 *               Phone model | Android version
 *   Users     : Email | Name | Designation | Mobile | Verified on | Last login | Logins | Token (hashed) |
 *               Phone model | Android version
 * The two phone columns are added by the script to a sheet made before they existed.
 *
 * Setup (once):
 *   1. Go to https://script.google.com → New project → paste this file.
 *   2. Run the function "setup" once (Run ▸ setup) and allow the permissions.
 *      The log Sheet's link is printed in the execution log and is in your Drive.
 *   3. Deploy → New deployment → Web app → Execute as: Me,
 *      Who has access: Anyone → Deploy → copy the /exec URL.
 *   4. Put that URL in "loginApiUrl" in atr-dbms/app-config.json (used by the website and the app).
 * OTP emails are sent from the Google account that deploys the script
 * (free Gmail accounts can send about 100 emails a day).
 */
var TZ = 'Asia/Kolkata';
var OTP_MINUTES = 10;
var MAX_TRIES = 5;
var PHONE_COLS = ['Phone model', 'Android version'];

function setup() {
  var ss = book_();
  Logger.log('Login log sheet: ' + ss.getUrl());
}

function doGet() {
  return out({ ok: true, service: 'ATR-DBMS login' });
}

function doPost(e) {
  try {
    var d = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    var email = String(d.email || '').trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 100) return out({ ok: false, error: 'Enter a valid email address.' });
    // the app must send a 10-digit mobile number to register (website logins do not ask for one)
    if (/^(send|verify|device)$/.test(d.action) && isApp_(d) && !/^(\+91)?[6-9]\d{9}$/.test(String(d.mobile || '')))
      return out({ ok: false, error: 'Enter a 10-digit mobile number.' });
    if (d.action === 'send') return sendOtp_(email);
    if (d.action === 'verify') return verifyOtp_(email, String(d.otp || '').trim(), d);
    if (d.action === 'login') return login_(email, String(d.token || ''), d);
    if (d.action === 'device' && isApp_(d)) return register_(email, d, 'Verified (Google account on phone)');
    return out({ ok: false, error: 'Unknown action.' });
  } catch (err) {
    return out({ ok: false, error: 'Server error: ' + err });
  }
}

function isApp_(d) { return /^Android app/.test(String(d.platform || '')); }

/** [phone model, Android version]. App versions that do not send them still give the model inside "ua". */
function phone_(d) {
  if (!isApp_(d)) return ['', ''];
  var old = /^Device \S+ · (.+)$/.exec(String(d.ua || ''));
  return [clean(d.model || (old ? old[1] : '')), clean(d.android, 40)];
}

function sendOtp_(email) {
  var cache = CacheService.getScriptCache();
  if (cache.get('wait:' + email)) return out({ ok: false, error: 'Please wait a minute before asking for a new code.' });
  var n = Number(cache.get('count:' + email) || 0);
  if (n >= 5) return out({ ok: false, error: 'Too many codes asked for this email. Try again in an hour.' });
  var otp = String(Math.floor(100000 + Math.random() * 900000));
  cache.put('otp:' + email, JSON.stringify({ h: hash_(email + ':' + otp), tries: 0 }), OTP_MINUTES * 60);
  cache.put('wait:' + email, '1', 60);
  cache.put('count:' + email, String(n + 1), 3600);
  MailApp.sendEmail({
    to: email,
    subject: 'ATR-DBMS login code: ' + otp,
    htmlBody: '<p>Your ATR-DBMS verification code is</p><p style="font-size:26px;font-weight:bold;letter-spacing:4px">' + otp +
      '</p><p>It is valid for ' + OTP_MINUTES + ' minutes. If you did not try to sign in to the Amrabad Tiger Reserve ' +
      'Database Monitoring System, ignore this email.</p>',
    name: 'ATR-DBMS'
  });
  return out({ ok: true });
}

function verifyOtp_(email, otp, d) {
  var cache = CacheService.getScriptCache();
  var rec = JSON.parse(cache.get('otp:' + email) || 'null');
  if (!rec) return out({ ok: false, error: 'The code has expired. Ask for a new one.' });
  if (rec.tries >= MAX_TRIES) { cache.remove('otp:' + email); return out({ ok: false, error: 'Too many wrong tries. Ask for a new code.' }); }
  if (hash_(email + ':' + otp) !== rec.h) {
    rec.tries++;
    cache.put('otp:' + email, JSON.stringify(rec), OTP_MINUTES * 60);
    return out({ ok: false, error: 'Wrong code. ' + (MAX_TRIES - rec.tries) + ' tries left.' });
  }
  cache.remove('otp:' + email);
  return register_(email, d, 'Verified (first login)');
}

function register_(email, d, event) {
  var token = Utilities.getUuid();
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var ss = book_(), now = new Date();
    var users = ss.getSheetByName('Users');
    var row = findUser_(users, email);
    var old = row ? users.getRange(row, 1, 1, 8).getValues()[0] : [email, '', '', '', '', '', 0, ''];
    users.getRange(row || users.getLastRow() + 1, 1, 1, 8).setValues([[email,
      clean(d.name) || old[1], clean(d.designation) || old[2], clean(d.mobile, 20) || old[3],
      stamp_(now), stamp_(now), Number(old[6] || 0) + 1, hash_(token)]]);
    savePhone_(users, row || findUser_(users, email), d);
    log_(ss, now, email, event, d);
  } finally { lock.releaseLock(); }
  return out({ ok: true, token: token });
}

function login_(email, token, d) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var ss = book_(), now = new Date();
    var users = ss.getSheetByName('Users');
    var row = findUser_(users, email);
    if (!row || !token || users.getRange(row, 8).getValue() !== hash_(token)) return out({ ok: false, reverify: true });
    var old = users.getRange(row, 1, 1, 8).getValues()[0];
    users.getRange(row, 2, 1, 6).setValues([[clean(d.name) || old[1], clean(d.designation) || old[2],
      clean(d.mobile, 20) || old[3], old[4], stamp_(now), Number(old[6] || 0) + 1]]);
    savePhone_(users, row, d);
    if (!d.name) { d.name = old[1]; d.designation = old[2]; d.mobile = old[3]; }
    log_(ss, now, email, 'Login', d);
  } finally { lock.releaseLock(); }
  return out({ ok: true });
}

/** Users tab: the phone last used. A website login leaves it as it is. */
function savePhone_(users, row, d) {
  var p = phone_(d);
  if (p[0]) users.getRange(row, 9, 1, 2).setValues([p]);
}

/** Adds the phone headers after column `after` when they are not there yet. */
function phoneCols_(sh, after) {
  if (sh.getMaxColumns() < after + 2) sh.insertColumnsAfter(sh.getMaxColumns(), after + 2 - sh.getMaxColumns());
  var head = sh.getRange(1, after + 1, 1, 2);
  if (head.getValues()[0].join('|') !== PHONE_COLS.join('|')) head.setValues([PHONE_COLS]).setFontWeight('bold');
}

function log_(ss, now, email, event, d) {
  ss.getSheetByName('Login log').appendRow([Utilities.formatDate(now, TZ, 'dd-MM-yyyy'),
    Utilities.formatDate(now, TZ, 'HH:mm:ss'), email, clean(d.name), clean(d.designation), clean(d.mobile, 20),
    event, clean(d.platform), clean(d.ua, 200)].concat(phone_(d)));
}

function book_() {
  var props = PropertiesService.getScriptProperties();
  var id = props.getProperty('SHEET_ID'), ss = null;
  if (id) try { ss = SpreadsheetApp.openById(id); } catch (x) { ss = null; }
  if (!ss) {
    ss = SpreadsheetApp.create('ATR-DBMS Login Log');
    props.setProperty('SHEET_ID', ss.getId());
  }
  if (!ss.getSheetByName('Login log')) {
    var s = ss.getSheets()[0];
    s.setName('Login log');
    s.appendRow(['Date', 'Time', 'Email', 'Name', 'Designation', 'Mobile', 'Event', 'Platform', 'Browser / device']);
    s.setFrozenRows(1); s.getRange('1:1').setFontWeight('bold');
  }
  if (!ss.getSheetByName('Users')) {
    var u = ss.insertSheet('Users');
    u.appendRow(['Email', 'Name', 'Designation', 'Mobile', 'Verified on', 'Last login', 'Logins', 'Token (hashed)']);
    u.setFrozenRows(1); u.getRange('1:1').setFontWeight('bold');
  }
  phoneCols_(ss.getSheetByName('Login log'), 9);
  phoneCols_(ss.getSheetByName('Users'), 8);
  return ss;
}

function findUser_(sheet, email) {
  var last = sheet.getLastRow();
  if (last < 2) return 0;
  var col = sheet.getRange(2, 1, last - 1, 1).getValues();
  for (var i = 0; i < col.length; i++) if (String(col[i][0]).toLowerCase() === email) return i + 2;
  return 0;
}

function stamp_(t) { return Utilities.formatDate(t, TZ, 'dd-MM-yyyy HH:mm:ss'); }

function hash_(s) {
  return Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, 'atr-dbms-login:' + s)
    .map(function (b) { return ('0' + (b & 255).toString(16)).slice(-2); }).join('');
}

function clean(v, max) {
  v = String(v == null ? '' : v).replace(/[\r\n\t]+/g, ' ').trim();
  if (/^[=+\-@]/.test(v)) v = "'" + v;               // stop spreadsheet formulas
  return v.slice(0, max || 80);
}

function out(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}
