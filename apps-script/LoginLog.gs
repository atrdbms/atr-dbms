/**
 * ATR-DBMS – Gmail OTP verification and login log.
 *
 * The dashboard (atrdbms.github.io/atr-dbms) calls this web app:
 *   action "send"   {email}                → emails a 6-digit OTP (valid 10 minutes)
 *   action "verify" {email, otp, …}        → checks the OTP, returns a device token
 *   action "login"  {email, token, …}      → appends a row to the login log. The app gets back the name and designation of
 *                                            the Users row with its Gmail and mobile number, and saves them on the
 *                                            phone, so a correction the office types there reaches the phone. The Gmail
 *                                            and mobile number never change this way. Only details changed in the app
 *                                            ("changed") go to the sheet.
 *   action "who"    {email, token, …}      → name and designation saved for this verified Gmail; the dashboard shows
 *                                            that officer's own area. With name, designation and mobile it saves them
 *                                            when they are in the Employee Database and the row has no name from there
 *                                            yet. Never "Admin": the office types that in the Users tab.
 *   action "access" {email, token}         → asked by the data service of a module without a password of its own (Tiger
 *                                            Monitoring): may this person open it? Name, designation and whether Admin
 *   action "check"  {email, name, designation, mobile} → is this person in the Employee Database? (app, first login)
 *   action "mobile" {mobile}             → the employee with this mobile number: name, post and place only
 *   action "posts"                         → posts and places of the "categries" tab, for "Add employee details"
 *   action "add"    {email, token, newEmployee} → adds a person who is not in the Employee Database
 *   action "notices" {email}               → messages of the Admin to all staff that are still to be shown
 *   action "noticeSend" / "noticeList" / "noticeStop" {email, token, …} → only for a Users row with name or designation
 *                                            "Admin": send a message to all staff, see the last ones, stop one
 *                                            noticeSend with "to" [ID No, …] goes only to these employees, with a siren.
 *                                            noticeList with staff: true also tells who is registered in the app, who
 *                                            is not on duty and who uploaded a patrol backup
 *   action "uploaded" {email, token, month, file} → the dashboard, after a patrol backup was saved in Drive
 *   action "patrolUpload" {email, token, file, rows} → only for the Admin: patrols of an M-STrIPES Excel file, read by the
 *                                            M-STrIPES page, are added to the M-STrIPES sheet. Patrols already there are left out
 *                                            obs: the observation file of M-STrIPES (animal signs), added in the same call
 *   action "patrolUsers" / "patrolUserSave" {email, token, users} → only for the Admin: which officer each M-STrIPES
 *                                            username is, for files that have only usernames
 *   action "device" {email, …}             → Android app: Gmail picked from the Google accounts
 *                                            signed in on the phone; returns a token without a code
 * The app registers only people who are in the Employee Database with this name, designation and mobile number; a
 * mobile number that is still blank there is accepted. Somebody who is not there sends "newEmployee" with send, verify
 * or device: the same details as the Add Employee form. It becomes a row of the "employee data" tab when the Gmail is
 * verified, marked in its last column "Added at login" for the office to check.
 *
 * The Android app also sends name, designation, mobile number, phone model and Android version with each call.
 *
 * Google Sheet (created automatically on first run, named "ATR-DBMS Login Log"):
 *   Login log : Date | Time | Email | Name | Designation | Mobile | Event | Platform | Browser / device |
 *               Phone model | Android version
 *   Users     : Email | Name | Designation | Mobile | Verified on | Last login | Logins | Token (hashed) |
 *               Phone model | Android version | Check | Mobile in Employee Database
 * The phone and Check columns are added by the script to a sheet made before they existed.
 *
 * One person, one row in Users. When the app registers a new Gmail with a mobile number that is already there under
 * the same name (app installed again, other Google account, new phone), that person's row gets the new Gmail and the
 * Login log notes the old one. The mobile number is typed, not verified, so with a different name the row is left
 * alone: the person gets a row of their own and both rows are marked in "Check" for someone to look at.
 *
 * A mobile number in Users goes to the Employee Database by itself when the person's number is still blank there. A
 * number that is already there is never replaced: the last column of Users says what the office has to check.
 *
 *   No access : Name | Designation | Stopped on
 * The office writes a person there, as in the Employee Database, to stop their login (blank designation = any). The app
 * and the website then ask them to verify again and refuse them. Deleting the row gives the access back. This tab is
 * private: the reason is not needed and is never shown.
 *
 * An officer with the Duty status "Retirement from Service" or "Death" in the Employee Database is refused in the same way, without
 * a row in this tab, and their phone also stops the hourly location ("track": false). Setting the officer back on duty
 * gives the access back; the phone then asks to verify the Gmail once. The answer never tells the reason.
 *
 *   Messages  : ID | Sent on | Sent by | Type | Title | Message | Show until | To
 * Messages of the Admin to all staff. The app asks for them every 10 minutes and shows a new one once, as a popup with a
 * beep. "To" is blank for a message to everyone. An alert about the patrol backup has there the Gmails of the officers it
 * is for: only they get it, with one siren instead of the beep. "Stop" in the app sets "Show until" to now: phones that have not shown the message yet will not show it.
 *
 *   Patrol backups : Uploaded on | Email | Name | Designation | Month | File
 * One row for every patrol backup uploaded with the dashboard, so that the Admin does not alert that officer again.
 *
 *   Patrol data : Uploaded on | Email | File | From | To | Added | Already there | Rows in the M-STrIPES sheet
 * One row for every upload of patrols (action "patrolUpload"). To take an upload back, delete these rows in the sheet.
 *
 *   M-STrIPES users : Username | ID No | Name | Designation | Saved on
 * ID No as in the Employee Database, from where name, designation and place are taken at every upload; the name here is only
 * for reading. To correct a username, change its ID No or delete the row: the next upload asks again. Keep this tab private.
 *
 * Setup (once):
 *   1. Go to https://script.google.com → New project → paste this file.
 *   2. Run the function "setup" once (Run ▸ setup) and allow the permissions.
 *      The log Sheet's link is printed in the execution log and is in your Drive.
 *   3. Deploy → New deployment → Web app → Execute as: Me,
 *      Who has access: Anyone → Deploy → copy the /exec URL.
 *   4. Put that URL in "loginApiUrl" in atr-dbms/app-config.json (used by the website and the app).
 * The account that deploys the script must be able to edit the Employee Database sheet.
 * OTP emails are sent from the Google account that deploys the script
 * (free Gmail accounts can send about 100 emails a day).
 */
var TZ = 'Asia/Kolkata';
var OTP_MINUTES = 10;
var MAX_TRIES = 5;
var PHONE_COLS = ['Phone model', 'Android version'];
var CHECK_COL = 11;
var CHECK_TEXT = 'Same mobile number in another row';
var MOBILE_COL = 'Mobile in Employee Database';
var PATROL_SHEET_ID = '1TYnTFCx0BiQYlaupeiTu2tK5TpNIPA4FTTgSgzCbVHA';
var PATROL_COLS = ['Month', 'Division', 'Range', 'Name', 'Designation', 'Beat', 'Patrol Distance', 'Start Date', 'Start Longitude', 'Start Latitude', 'Animal sighting', 'Observation', 'Trackage', 'kml', 'Patrol Id'];
var PATROL_TIMES = ['Start Time', 'End Time'];   // columns Q and R, after the formula column P
var EMPLOYEE_SHEET_ID = '1tHgRWp41yk4ECGzmKRO0wG-FlKAvsSBQ5JXAGfz8a5A';
var LEVELS = ['Designation', 'Place of working', 'Circle', 'District', 'Division', 'Range', 'Section', 'Beat', 'Basecamp'];
var JOIN_COL = 'Date of joining present post';
var ADDED_COL = 'Added at login';
var STOPPED = 'The login is stopped for this name at present. Contact the office.';
var LEFT_SERVICE = ['Retirement from Service', 'Death'];   // the words of the Employee Database site (index.html)
var OFFICE = 'Ask the office to correct the Employee Database.';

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
    if (d.action === 'posts') return out(posts_());
    if (d.action === 'mobile') return out(mobile_(d.mobile));
    // before "Add employee details" opens, when no Gmail is typed yet
    if (d.action === 'check' && !d.email && !d.newEmployee) { var f = identify_('', d, employees_().rows); return out(f.ok ? { ok: true, employee: place_(f.employee) } : f); }
    var email = String(d.email || '').trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 100) return out({ ok: false, error: 'Enter a valid email address.' });
    // the app must send a 10-digit mobile number to register (website logins do not ask for one)
    if (/^(send|verify|device)$/.test(d.action) && isApp_(d) && !/^(\+91)?[6-9]\d{9}$/.test(String(d.mobile || '')))
      return out({ ok: false, error: 'Enter a 10-digit mobile number.' });
    if (d.action === 'check') { var c = admit_(email, d); return out(c.employee ? { ok: true, employee: place_(c.employee) } : c); }
    if (d.action === 'add') return add_(email, String(d.token || ''), d);
    if (/^(send|verify|device)$/.test(d.action) && isApp_(d)) {
      var a = admit_(email, d);
      if (!a.ok) return out(a);
      // whoever registers as Admin proves the Gmail with the emailed code
      if (a.admin && d.action === 'device') return out({ ok: false, error: 'Verify this Gmail with the emailed code.' });
    }
    if (d.action === 'send') return sendOtp_(email);
    if (d.action === 'verify') return verifyOtp_(email, String(d.otp || '').trim(), d);
    if (d.action === 'login') return login_(email, String(d.token || ''), d);
    if (d.action === 'notices') return out(notices_(email));
    if (/^notice(Send|List|Stop)$/.test(d.action)) return adminNotice_(email, String(d.token || ''), d);
    if (d.action === 'uploaded') return out(uploaded_(email, String(d.token || ''), d));
    if (d.action === 'patrolUpload') return out(patrolUpload_(email, String(d.token || ''), d));
    if (d.action === 'patrolUsers' || d.action === 'patrolUserSave') return out(patrolUsers_(email, String(d.token || ''), d));
    if (d.action === 'access') return out(access_(email, String(d.token || '')));
    if (d.action === 'who') return who_(email, String(d.token || ''), d);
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
  var token = Utilities.getUuid(), person = null;
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    if (isApp_(d)) {
      var a = admit_(email, d);   // again, inside the lock: nobody is added twice
      if (!a.ok) return out(a);
      person = a.add ? addEmployee_(email, a.add) : a.employee;
      if (a.add) event += ' - added to the Employee Database, ID ' + person['ID No'];
      if (person) { d.name = person['Name']; d.designation = person['Designation']; }
    } else d.name = d.designation = d.mobile = '';   // the website does not send them: never taken unchecked ("Admin")
    var ss = book_(), now = new Date();
    var users = ss.getSheetByName('Users');
    var row = findUser_(users, email);
    if (!row && isApp_(d)) {
      row = findPerson_(users, d.mobile, d.name);
      if (row) event += ' - Gmail changed from ' + users.getRange(row, 1).getValue();
    }
    var old = row ? users.getRange(row, 1, 1, 8).getValues()[0] : [email, '', '', '', '', '', 0, ''];
    users.getRange(row || users.getLastRow() + 1, 1, 1, 8).setValues([[email,
      clean(d.name) || old[1], clean(d.designation) || old[2], clean(d.mobile, 20) || old[3],
      stamp_(now), stamp_(now), Number(old[6] || 0) + 1, hash_(token)]]);
    savePhone_(users, row || findUser_(users, email), d);
    markSameMobile_(users);
    log_(ss, now, email, event, d);
    fillMobiles_(users);
    CacheService.getScriptCache().remove('reg:' + email);   // an officer back on duty must not be told to stop again
  } finally { lock.releaseLock(); }
  return out({ ok: true, token: token, employee: person ? place_(person) : undefined });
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
    if (stopped_(old[1], old[2])) return out({ ok: false, reverify: true, stopped: true, error: STOPPED });
    if (left_(old[1], old[2], old[3])) return out({ ok: false, reverify: true, stopped: true, track: false, error: STOPPED });
    if (d.changed && d.name && !officeRow_([old[1], old[2]])) {
      var a = find_(employees_().rows, d);
      if (!a.ok) return out(a);
      old[1] = a.employee['Name']; old[2] = a.employee['Designation']; old[3] = d.mobile;
    }
    // what the office typed in the sheet stays; blank cells are filled from the phone, except in Admin and Office rows
    var office = officeRow_([old[1], old[2]]);
    // only the details of an employee: nobody can become Admin by sending that word
    var mine = !office && (!old[1] || !old[2]) ? find_(employees_().rows, { name: old[1] || d.name, designation: old[2] || d.designation, mobile: d.mobile }) : {};
    var v = [old[1] || mine.ok && mine.employee['Name'], old[2] || mine.ok && mine.employee['Designation'], old[3] || d.mobile].map(function (x) { return x || ''; });
    v = [clean(v[0]), clean(v[1]), clean(v[2], 20)];
    users.getRange(row, 2, 1, 6).setValues([v.concat(old[4], stamp_(now), Number(old[6] || 0) + 1)]);
    savePhone_(users, row, d);
    markSameMobile_(users);
    var sameMobile = mobile10_(d.mobile) === mobile10_(v[2]);
    if (v[0]) d.name = v[0];
    if (v[1]) d.designation = v[1];
    if (!isApp_(d)) d.mobile = v[2];
    log_(ss, now, email, 'Login', d);
    // at most once an hour here: this also takes up what the office corrected in the Users tab
    var cache = CacheService.getScriptCache();
    if (!cache.get('mobiles')) { cache.put('mobiles', '1', 3600); fillMobiles_(users); }
    if (!isApp_(d) || !sameMobile || !office && !v[0]) return out({ ok: true });
    if (/^office\s*:/i.test(v[1])) return out({ ok: true });   // office logins are for a computer
    var person = office ? null : lookup_(employees_().rows, v[0], v[1], v[2]);
    return out({ ok: true, user: { name: v[0], designation: v[1] }, employee: person ? place_(person) : undefined });
  } finally { lock.releaseLock(); }
}

/** Name and designation of the holder of this token. The dashboard asks them to choose their name once. */
function who_(email, token, d) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var ss = book_(), users = ss.getSheetByName('Users'), row = findUser_(users, email);
    if (!row || !token || users.getRange(row, 8).getValue() !== hash_(token)) return out({ ok: false, reverify: true });
    var old = users.getRange(row, 2, 1, 3).getValues()[0], mobile = old.pop(), name = clean(d.name);
    if (stopped_(old[0], old[1]) || left_(old[0], old[1], mobile)) return out({ ok: false, reverify: true, stopped: true, error: STOPPED });
    if (name && !officeRow_(old) && (!String(old[0]).trim() || !inDatabase_(old))) {
      var a = find_(employees_().rows, d);
      if (!a.ok) return out(a);
      old = savePerson_(ss, users, row, email, a.employee, d, 'Name chosen from the Employee Database');
    }
    return out({ ok: true, name: String(old[0]).trim(), designation: String(old[1]).trim() });
  } finally { lock.releaseLock(); }
}

/**
 * May the holder of this token open a module that has no password of its own? Yes for the Admin, office logins and
 * people in the Employee Database. A record that somebody added at login themselves counts only after the office has
 * saved it on the Employee Database site, which empties its "Added at login".
 */
function access_(email, token) {
  var users = book_().getSheetByName('Users'), row = findUser_(users, email);
  if (!row || !token || users.getRange(row, 8).getValue() !== hash_(token)) return { ok: false, reverify: true, error: 'Close the app or page, open it again and verify your Gmail.' };
  var who = users.getRange(row, 2, 1, 3).getValues()[0], mobile = who.pop(), name = String(who[0]).trim(), post = String(who[1]).trim();
  if (stopped_(name, post) || left_(name, post, mobile)) return { ok: false, error: STOPPED };
  if (!officeRow_(who)) {
    var mine = name ? employees_().rows.filter(function (r) { return isPerson_(r, who); }) : [];
    if (!mine.length) return { ok: false, error: 'Your name is not in the Employee Database. ' + OFFICE };
    if (mine.every(function (r) { return r[ADDED_COL]; })) return { ok: false, error: 'You added your details at login. The office must check your record in the Employee Database first.' };
  }
  return { ok: true, access: true, name: name || post, designation: post, admin: who.some(function (v) { return /^\s*admin\s*$/i.test(v); }) };
}

/** "Add employee details" of somebody whose Gmail is already verified. */
function add_(email, token, d) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var ss = book_(), users = ss.getSheetByName('Users'), row = findUser_(users, email);
    if (!row || !token || users.getRange(row, 8).getValue() !== hash_(token)) return out({ ok: false, reverify: true });
    var old = users.getRange(row, 2, 1, 2).getValues()[0];
    if (officeRow_(old)) return out({ ok: false, error: 'This is an office login. It is not an employee.' });
    if (String(old[0]).trim() && inDatabase_(old)) return out({ ok: false, error: 'This Gmail already belongs to ' + old[0] + ' in the Employee Database.' });
    var a = newEmployee_(email, d.newEmployee, employees_().rows);
    if (!a.ok) return out(a);
    var person = addEmployee_(email, a.add);
    savePerson_(ss, users, row, email, person, { mobile: a.add['Mobile No'], platform: d.platform, ua: d.ua, model: d.model, android: d.android },
      'Added to the Employee Database, ID ' + person['ID No']);
    return out({ ok: true, name: person['Name'], designation: person['Designation'], employee: place_(person) });
  } finally { lock.releaseLock(); }
}

/** Name, designation and mobile of an employee into this Users row, with a line in the log. */
function savePerson_(ss, users, row, email, person, d, event) {
  var v = [clean(person['Name']), clean(person['Designation'])];
  users.getRange(row, 2, 1, 3).setValues([v.concat('+91' + mobile10_(d.mobile))]);
  markSameMobile_(users);
  d.name = v[0]; d.designation = v[1];
  log_(ss, new Date(), email, event, d);
  fillMobiles_(users);
  return v;
}

/** Rows the office typed in the Users tab: Admin, or "Office: Lingal Range". */
function officeRow_(v) { return /^\s*admin\s*$/i.test(v[0]) || /^\s*(admin\s*$|office\s*:)/i.test(v[1]); }

/* ---------- Messages of the Admin to all staff ---------- */

var NOTICE_TYPES = ['Meeting', 'Greeting', 'Important', 'Notice'];

/** Messages still to be shown, oldest first. For every registered Gmail; no token, because a person who uses the app and
 *  a computer has only the last token, and must not miss a meeting for that. */
function notices_(email) {
  var cache = CacheService.getScriptCache(), key = 'reg:' + email, reg = cache.get(key);
  if (!reg) {
    var users = book_().getSheetByName('Users'), row = findUser_(users, email);
    var v = row ? users.getRange(row, 2, 1, 3).getValues()[0] : null;
    reg = !v || stopped_(v[0], v[1]) ? 'no' : left_(v[0], v[1], v[2]) ? 'left' : 'yes';
    cache.put(key, reg, reg === 'yes' ? 3600 : 300);
  }
  if (reg === 'left') return { ok: false, track: false, error: STOPPED };   // the phone ends the login and the hourly location
  if (reg !== 'yes') return { ok: false, error: 'This Gmail is not registered.' };
  var now = Date.now(), list = JSON.parse(cache.get('notices') || 'null');
  if (!list) {
    list = noticeRows_().filter(function (n) { return n.until > now; }).slice(-20);
    try { cache.put('notices', JSON.stringify(list), 300); } catch (x) { }   // too long for the cache: read again next time
  }
  // an alert for some officers is given to nobody else, and its list of Gmails never leaves the script
  return { ok: true, notices: list.filter(function (n) {
    return n.until > now && (!n.to || n.to.split(', ').indexOf(email) >= 0);
  }).map(function (n) {
    var o = { id: n.id, type: n.type, title: n.title, text: n.text, at: n.at };
    if (n.to) o.siren = true;
    return o;
  }) };
}

/** Send, list or stop. The Admin is known by the Users tab, which only the office can edit, and by the token. */
function adminNotice_(email, token, d) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var users = book_().getSheetByName('Users'), row = findUser_(users, email);
    if (!row || !token || users.getRange(row, 8).getValue() !== hash_(token)) return out({ ok: false, reverify: true, error: 'Close the app or page, open it again and verify your Gmail.' });
    var who = users.getRange(row, 2, 1, 2).getValues()[0];
    if (!who.some(function (v) { return /^\s*admin\s*$/i.test(v); })) return out({ ok: false, error: 'Only the Admin can send messages to all staff.' });
    var sheet = noticeSheet_(), rows = noticeRows_(), id = String(d.id || ''), now = new Date();
    var same = rows.filter(function (n) { return n.id === id; })[0], staff = d.staff === true || d.to !== undefined ? staffLogins_(users) : null, to = '';
    if (d.action === 'noticeSend' && !same) {   // the same id again: the answer was lost on the way, it is already sent
      var title = text_(d.title, 80).replace(/\s+/g, ' '), text = text_(d.text, 1000), days = Number(d.days);
      if (d.to !== undefined) {   // only these officers. An empty or wrong list must never become a message to everyone
        var ids = Array.isArray(d.to) ? d.to.map(String) : [], mails = [];
        staff.forEach(function (p) { if (ids.indexOf(p.id) >= 0 && mails.indexOf(p.email) < 0) mails.push(p.email); });
        if (!mails.length) return out({ ok: false, error: 'None of these officers is registered in the app. Nothing was sent.' });
        to = mails.join(', ');
      }
      if (!/^[a-z0-9]{8,40}$/.test(id)) return out({ ok: false, error: 'Could not send. Open the page again.' });
      if (!title || !text) return out({ ok: false, error: 'Type the heading and the message.' });
      if (!(days >= 1 && days <= 30)) return out({ ok: false, error: 'Choose for how many days the message is shown.' });
      var at = sheet.getLastRow() + 1;
      if (at > sheet.getMaxRows()) sheet.insertRowAfter(sheet.getMaxRows());
      // plain text: a heading like "1/1/2027" or "=..." stays as typed (noticeRows_ removes the space)
      sheet.getRange(at, 1, 1, 8).setNumberFormat('@').setValues([[id, stamp_(now), email, NOTICE_TYPES.indexOf(d.type) < 0 ? 'Notice' : d.type,
        title, text, stamp_(new Date(now.getTime() + days * 86400000)), to].map(function (v) { return /^[=+\-@']/.test(v) ? ' ' + v : v; })]);
    }
    if (d.action === 'noticeStop') {
      if (!same) return out({ ok: false, error: 'This message is not in the list any more.' });
      if (same.until > now.getTime()) sheet.getRange(same.row, 7).setNumberFormat('@').setValue(stamp_(now));
    }
    SpreadsheetApp.flush();
    if (d.action !== 'noticeList') CacheService.getScriptCache().remove('notices');
    var answer = { ok: true, notices: noticeRows_().slice(-15).reverse().map(function (n) {
      return { id: n.id, type: n.type, title: n.title, text: n.text, at: n.at, showing: n.until > now.getTime(), to: n.to ? n.to.split(', ').length : 0 };
    }) };
    if (d.staff === true) {
      var away = {};
      employees_().rows.forEach(function (r) { if (/\S/.test(r['Duty status'] || '')) away[r['ID No']] = true; });
      answer.staff = { registered: staff.map(function (p) { return p.id; }), away: Object.keys(away), uploads: uploads_(staff) };
    }
    return out(answer);
  } finally { lock.releaseLock(); }
}

/** Users rows that belong to an employee and may log in: [{email, id}]. Somebody with two Gmails has two. */
function staffLogins_(users) {
  var last = users.getLastRow(), rows = employees_().rows, no = book_().getSheetByName('No access'), stop = no && no.getLastRow() > 1;
  return last < 2 ? [] : users.getRange(2, 1, last - 1, 4).getValues().map(function (u) {
    var email = String(u[0]).trim().toLowerCase();
    if (!email || !String(u[1]).trim() || officeRow_([u[1], u[2]]) || stop && stopped_(u[1], u[2])) return null;
    var e = lookup_(rows, u[1], u[2], u[3]);
    return e && e['ID No'] && !isLeft_(e) ? { email: email, id: String(e['ID No']) } : null;
  }).filter(Boolean);
}

/* ---------- Patrol backups uploaded ---------- */

function uploadSheet_(make) {
  var ss = book_(), s = ss.getSheetByName('Patrol backups');
  if (!s && make) {
    s = ss.insertSheet('Patrol backups', ss.getSheets().length);
    s.appendRow(['Uploaded on', 'Email', 'Name', 'Designation', 'Month', 'File']);
    s.setFrozenRows(1); s.getRange('1:1').setFontWeight('bold');
  }
  return s;
}

/** The dashboard saved a patrol backup in Drive. month = "2026-12", the month chosen on the upload screen. */
function uploaded_(email, token, d) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var users = book_().getSheetByName('Users'), row = findUser_(users, email);
    if (!row || !token || users.getRange(row, 8).getValue() !== hash_(token)) return { ok: false, reverify: true };
    if (!/^20\d\d-(0[1-9]|1[0-2])$/.test(String(d.month))) return { ok: false, error: 'No month.' };
    var who = users.getRange(row, 2, 1, 2).getValues()[0], s = uploadSheet_(true), at = s.getLastRow() + 1;
    if (at > s.getMaxRows()) s.insertRowAfter(s.getMaxRows());
    s.getRange(at, 1, 1, 6).setNumberFormat('@').setValues([[stamp_(new Date()), email, clean(who[0]), clean(who[1]), d.month, clean(d.file, 120)]]);
    return { ok: true };
  } finally { lock.releaseLock(); }
}

/** {"2026-12": {"134": "02-01-2027"}}: who uploaded for which month, and when last. */
function uploads_(staff) {
  var s = uploadSheet_(false), last = s ? s.getLastRow() : 0, id = {}, o = {};
  staff.forEach(function (p) { id[p.email] = p.id; });
  if (last > 1) s.getRange(2, 1, last - 1, 5).getDisplayValues().slice(-3000).forEach(function (r) {
    var who = id[r[1].trim().toLowerCase()];
    if (who) (o[r[4]] = o[r[4]] || {})[who] = r[0].slice(0, 10);
  });
  return o;
}

/* ---------- Patrols of an M-STrIPES Excel file ---------- */

/**
 * Adds patrols below the last row of the M-STrIPES sheet. rows = [[division, range, name, designation, beat, km, "2026-12-31",
 * Patrol UID, place of working, start, end], …]; start and end, "2026-12-31 10:25", may be left out or "". A patrol is already there when the same officer has the same Patrol Id, or the same
 * distance on the same date, so a file sent twice adds nothing. Only its start and end time are written when the sheet has
 * none yet. All rows are checked before the first one is written.
 * obs = [[division, range, name, designation, "2026-12-31", longitude, latitude, species, sign, track age or "", Patrol UID,
 * place of working], …]: rows without beat and distance, as the sheet has them. Several signs belong to one patrol, so a sign is
 * already there when its patrol, location, species and kind of sign are the same.
 */
function patrolUpload_(email, token, d) {
  var who = access_(email, token);
  if (!who.ok) return who;
  if (!who.admin) return { ok: false, error: 'Only the Admin can upload patrol data.' };
  // every cell is checked: a missing or moved column must never reach the sheet
  var rows = Array.isArray(d.rows) ? d.rows : [], obs = Array.isArray(d.obs) ? d.obs : [], latest = Utilities.formatDate(new Date(Date.now() + 86400000), TZ, 'yyyy-MM-dd');
  if (!rows.length && !obs.length || rows.length > 5000 || obs.length > 5000) return { ok: false, error: 'No patrols were received.' };
  for (var i = 0; i < rows.length; i++) {
    var r = rows[i], full = Array.isArray(r) && (r.length === 9 || r.length === 11) && r.slice(0, 9).every(function (v) { return clean(v) !== ''; }), day = full ? String(r[6]) : '';
    if (!full || !/\d{6}/.test(r[7]) || !/^20\d\d-\d\d-\d\d$/.test(day) || isNaN(serial_(day)) || day > latest || typeof r[5] !== 'number' || !(r[5] >= 0 && r[5] <= 1000) ||
        r.slice(9).some(function (t) { return t !== '' && !/^20\d\d-\d\d-\d\d [0-2]\d:[0-5]\d$/.test(t); }))
      return { ok: false, error: 'Patrol ' + (i + 1) + ' has an empty or wrong column. Nothing was added.' };
  }
  for (i = 0; i < obs.length; i++) {
    var s = obs[i], whole = Array.isArray(s) && s.length === 12 && s.every(function (v, n) { return n === 9 || clean(v) !== ''; });
    if (!whole || !/\d{6}/.test(s[10]) || !/^20\d\d-\d\d-\d\d$/.test(s[4]) || isNaN(serial_(s[4])) || s[4] > latest || typeof s[5] !== 'number' || typeof s[6] !== 'number' ||
        !(s[5] > 76 && s[5] < 82 && s[6] > 14 && s[6] < 20))
      return { ok: false, error: 'Observation ' + (i + 1) + ' has an empty or wrong column. Nothing was added.' };
  }
  // not the script lock: reading 75,000 patrols takes a while and no login may wait for it. The web app runs as its owner,
  // so the user lock is one lock for all uploads
  var lock = LockService.getUserLock();
  lock.waitLock(120000);
  try {
    var ss = SpreadsheetApp.openById(PATROL_SHEET_ID), sheet = ss.getSheetByName('Patrol details'), width = PATROL_COLS.length;
    if (!sheet || sheet.getRange(1, 1, 1, width + 1).getValues()[0].join('|') !== PATROL_COLS.concat('Place of working').join('|'))
      return { ok: false, error: 'The columns of the M-STrIPES sheet are changed. Nothing was added.' };
    // column P is a formula down to the last row of the sheet, so the last patrol is the last row with a name
    var max = sheet.getMaxRows(), old = sheet.getRange(1, 4, max, 5).getValues(), ids = sheet.getRange(1, 15, max, 1).getValues(), last = max, have = {}, late = [], seen = {};
    while (last > 1 && !String(old[last - 1][0]).trim()) last--;
    // a row without distance is an observation: its Patrol Id does not show that the patrol itself is there
    for (i = 1; i < last; i++) if (old[i][3] !== '') patrolKeys_(old[i][0], old[i][4], old[i][3], ids[i][0]).forEach(function (k) { have[k] = have[k] || i + 1; });
    var fresh = rows.filter(function (r) {
      var keys = patrolKeys_(r[2], serial_(r[6]), r[5], r[7]);
      // the Patrol Id (last key) is surer than the distance
      var at = keys.reverse().map(function (k) { return have[k]; }).filter(Boolean)[0];
      if (at) { if (at > 0 && r[9] && r[10]) late.push([at, r[9], r[10]]); return false; }
      keys.forEach(function (k) { have[k] = -1; });   // -1: new in this file, so it has no row yet
      return true;
    });
    if (obs.length) {
      var marks = sheet.getRange(1, 9, last, 4).getValues();   // longitude, latitude, species, sign
      for (i = 1; i < last; i++) if (old[i][3] === '' && marks[i][2] !== '') { var mark = signKey_(ids[i][0], marks[i][0], marks[i][1], marks[i][2], marks[i][3]); seen[mark] = (seen[mark] || 0) + 1; }
    }
    // the same sign can be twice in one file: only as many as the sheet has are left out
    var signs = obs.filter(function (o) { var k = signKey_(o[10], o[5], o[6], o[7], o[8]); if (seen[k] > 0) { seen[k]--; return false; } return true; });
    var add = fresh.length + signs.length;
    if (add) {
      if (last + add > max) sheet.insertRowsAfter(max, last + add - max);
      // dates as day numbers: no time zone can move them to another day
      sheet.getRange(last + 1, 1, add, width).setValues(fresh.map(function (r) {
        return [serial_(r[6].slice(0, 8) + '01'), clean(r[0]), clean(r[1]), clean(r[2]), clean(r[3]), clean(r[4]), r[5], serial_(r[6]), '', '', '', '', '', '', clean(r[7])];
      }).concat(signs.map(function (o) {
        return [serial_(o[4].slice(0, 8) + '01'), clean(o[0]), clean(o[1]), clean(o[2]), clean(o[3]), '', '', serial_(o[4]), o[5], o[6], clean(o[7]), clean(o[8]), clean(o[9]), '', clean(o[10])];
      })));
      [1, 8].forEach(function (c) { sheet.getRange(last + 1, c, add, 1).setNumberFormat('dd/mm/yyyy'); });
      fresh.forEach(function (r, n) { if (r[9] && r[10]) late.push([last + 1 + n, r[9], r[10]]); });
      patrolPlaces_(ss, fresh.concat(signs.map(function (o) { return ['', '', o[2], o[3], '', 0, o[4], '', o[11]]; })));
      var days = fresh.map(function (r) { return r[6]; }).concat(signs.map(function (o) { return o[4]; })).sort(), book = book_(), log = book.getSheetByName('Patrol data');
      if (!log) {
        log = book.insertSheet('Patrol data', book.getSheets().length);
        log.appendRow(['Uploaded on', 'Email', 'File', 'From', 'To', 'Added', 'Already there', 'Rows in the M-STrIPES sheet']);
        log.setFrozenRows(1); log.getRange('1:1').setFontWeight('bold');
      }
      if (log.getMaxColumns() < 10) log.insertColumnsAfter(log.getMaxColumns(), 10 - log.getMaxColumns());
      if (!log.getRange(1, 9).getValue()) log.getRange(1, 9, 1, 2).setValues([['Observations added', 'Observations already there']]).setFontWeight('bold');
      log.appendRow([stamp_(new Date()), email, clean(d.file, 200), days[0], days[days.length - 1], fresh.length, rows.length - fresh.length, (last + 1) + ' to ' + (last + add), signs.length, obs.length - signs.length]);
    }
    var times = patrolTimes_(sheet, width + 2, late);
    SpreadsheetApp.flush();
    return { ok: true, added: fresh.length, already: rows.length - fresh.length, times: times, obsAdded: signs.length, obsAlready: obs.length - signs.length };
  } finally { lock.releaseLock(); }
}

/** Writes start and end times, late = [[sheet row, start, end], …], into empty cells of columns Q and R. Returns how many. */
function patrolTimes_(sheet, col, late) {
  if (!late.length) return 0;
  var head = sheet.getRange(1, col, 1, 2), have = head.getValues()[0].join('|'), n = 0;
  if (have === '|') head.setValues([PATROL_TIMES]);
  else if (have !== PATROL_TIMES.join('|')) return 0;   // the columns are used for something else
  var at = late.map(function (t) { return t[0]; }), from = Math.min.apply(null, at), to = Math.max.apply(null, at);
  var range = sheet.getRange(from, col, to - from + 1, 2), v = range.getDisplayValues();
  late.forEach(function (t) {
    var c = v[t[0] - from];
    if (!c[0] && !c[1]) { c[0] = t[1]; c[1] = t[2]; n++; }
  });
  if (n) { range.setNumberFormat('@'); range.setValues(v); }   // as text: no time zone or country setting can change them
  return n;
}

/** An officer who is new in the sheet gets a line in its tab "Place of working", from which column P is filled. */
function patrolPlaces_(ss, fresh) {
  var tab = ss.getSheetByName('Place of working'), known = {}, add = [];
  if (!tab) return;
  var key = function (n, p) { return (String(n).trim() + '|' + String(p).trim()).toLowerCase(); };
  tab.getDataRange().getValues().forEach(function (r) { known[key(r[0], r[1])] = true; });
  fresh.forEach(function (r) {
    var k = key(r[2], r[3]);
    if (known[k] || !clean(r[8])) return;
    known[k] = true;
    add.push([clean(r[2]), clean(r[3]), clean(r[8])]);
  });
  if (add.length) tab.getRange(tab.getLastRow() + 1, 1, add.length, 3).setValues(add);
}

/** Date cell, or "2026-12-31", as the day number of Google Sheets; NaN when it is no date. */
function serial_(v) {
  if (typeof v === 'number') return Math.floor(v);
  if (v instanceof Date) return Math.floor((v.getTime() + 19800000) / 86400000) + 25569;   // midnight in India; formatDate is too slow for 75,000 rows
  var t = String(v).split('-'), d = new Date(Date.UTC(+t[0], t[1] - 1, +t[2]));
  return t.length === 3 && d.getUTCDate() === +t[2] ? d.getTime() / 86400000 + 25569 : NaN;
}

function patrolKeys_(name, day, km, id) {
  var n = letters_(name), s = serial_(day), keys = [];
  if (!isNaN(s) && km !== '' && !isNaN(km)) keys.push(n + '|' + s + '|' + Number(km).toFixed(3));
  id = String(id).trim();
  if (id) keys.push(/^p_/.test(id) ? id : n + '|' + id);   // a new Patrol UID (p_…) belongs to one patrol; the older ids repeat
  return keys;
}

function signKey_(id, lon, lat, animal, sign) {
  return [String(id).trim(), Number(lon).toFixed(5), Number(lat).toFixed(5), letters_(animal), letters_(sign)].join('|');
}

/**
 * Which officer is a username of M-STrIPES? Answers the whole list, [[username, ID No], …]. "patrolUserSave" first saves
 * users = [[username, ID No], …]: every ID No must be in the Employee Database, or nothing is saved.
 */
function patrolUsers_(email, token, d) {
  var who = access_(email, token);
  if (!who.ok) return who;
  if (!who.admin) return { ok: false, error: 'Only the Admin can upload patrol data.' };
  // capitals count: "Shiva" and "shiva" are two usernames of two officers
  var key = function (v) { return String(v == null ? '' : v).replace(/\s+/g, ' ').trim(); };
  var lock = LockService.getUserLock();
  lock.waitLock(120000);
  try {
    var book = book_(), tab = book.getSheetByName('M-STrIPES users');
    if (!tab) {
      tab = book.insertSheet('M-STrIPES users', book.getSheets().length);
      tab.appendRow(['Username', 'ID No', 'Name', 'Designation', 'Saved on']);
      tab.setFrozenRows(1); tab.getRange('1:1').setFontWeight('bold');
    }
    var last = tab.getLastRow(), list = last < 2 ? [] : tab.getRange(2, 1, last - 1, 5).getDisplayValues();
    if (d.action === 'patrolUserSave') {
      var users = Array.isArray(d.users) ? d.users : [], staff = {}, at = {};
      if (!users.length || users.length > 1000) return { ok: false, error: 'No usernames were received.' };
      employees_().rows.forEach(function (r) { staff[r['ID No']] = r; });
      for (var i = 0; i < users.length; i++) if (!Array.isArray(users[i]) || !key(users[i][0]) || !staff[String(users[i][1])])
        return { ok: false, error: 'Username ' + clean(users[i] && users[i][0]) + ': this officer is not in the Employee Database. Nothing was saved.' };
      list.forEach(function (r, n) { at[key(r[0])] = n; });
      users.forEach(function (u) {
        var e = staff[String(u[1])], k = key(u[0]);
        if (at[k] === undefined) { at[k] = list.length; list.push([]); }
        list[at[k]] = [clean(u[0]), String(u[1]), clean(e['Name']), clean(e['Designation']), stamp_(new Date())];
      });
      if (list.length + 1 > tab.getMaxRows()) tab.insertRowsAfter(tab.getMaxRows(), list.length + 1 - tab.getMaxRows());
      tab.getRange(2, 1, list.length, 5).setNumberFormat('@').setValues(list);
      SpreadsheetApp.flush();
    }
    return { ok: true, users: list.filter(function (r) { return r[0] && r[1]; }).map(function (r) { return [r[0], r[1]]; }) };
  } finally { lock.releaseLock(); }
}

/** Text as typed, with its line breaks. */
function text_(v, max) {
  return String(v == null ? '' : v).replace(/\r\n?/g, '\n').replace(/[\u0000-\u0009\u000b-\u001f]/g, ' ').replace(/\n{3,}/g, '\n\n').trim().slice(0, max);
}

function noticeSheet_() {
  var ss = book_(), s = ss.getSheetByName('Messages');
  if (!s) {
    s = ss.insertSheet('Messages', ss.getSheets().length);
    s.appendRow(['ID', 'Sent on', 'Sent by', 'Type', 'Title', 'Message', 'Show until', 'To']);
    s.setFrozenRows(1); s.getRange('1:1').setFontWeight('bold');
  } else if (s.getRange(1, 8).getValue() !== 'To') s.getRange(1, 8).setValue('To').setFontWeight('bold');   // a tab made before alerts
  return s;
}

function noticeRows_() {
  var s = noticeSheet_(), last = s.getLastRow();
  var ms = function (v) { try { return Utilities.parseDate(v, TZ, 'dd-MM-yyyy HH:mm:ss').getTime(); } catch (x) { return 0; } };
  return last < 2 ? [] : s.getRange(2, 1, last - 1, 8).getDisplayValues().map(function (r, i) {
    return { row: i + 2, id: r[0], at: ms(r[1]), type: r[3], title: r[4].trim(), text: r[5].trim(), until: ms(r[6]), to: r[7].trim() };
  }).filter(function (n) { return n.id && n.title; });
}

/* ---------- Employee Database ---------- */

/** {sheet, headers, rows}: one object per employee, keys = the headers of row 1. */
function table_(tab) {
  var sheet = SpreadsheetApp.openById(EMPLOYEE_SHEET_ID).getSheetByName(tab);
  var v = sheet.getDataRange().getDisplayValues();
  var headers = v[0].map(function (h) { return h.trim(); });
  return { sheet: sheet, headers: headers, rows: v.slice(1).map(function (r) {
    var o = {};
    headers.forEach(function (h, i) { if (h) o[h] = r[i].trim(); });
    return o;
  }) };
}

function employees_() {
  var t = table_('employee data');
  t.rows = t.rows.filter(function (r) { return r['Name']; });
  return t;
}

/** What the app may know about an employee: the same fields that the open staff list gives. */
function place_(r) {
  return { id: r['ID No'] || '', name: r['Name'], designation: r['Designation'] || '', place: r['Place of working'] || '', division: r['Division'] || '',
    range: r['Range'] || '', section: r['Section'] || '', beat: r['Beat'] || '', basecamp: r['Basecamp'] || '' };
}

function posts_() {
  var cols = ['Category'].concat(LEVELS);
  return { ok: true, columns: cols, rows: table_('categries').rows.filter(function (r) { return r['Category'] && r['Designation']; })
    .map(function (r) { return cols.map(function (c) { return r[c] || ''; }); }) };
}

function letters_(s) { return String(s == null ? '' : s).toUpperCase().replace(/[^A-Z]/g, ''); }
function ident_(s) { return String(s == null ? '' : s).toUpperCase().replace(/[^A-Z0-9]/g, ''); }

/** "Forest Beat Officer" = "FBO". */
function samePost_(a, b) {
  var key = function (p) {
    var d = letters_(p), l = [['WATCHER', /^(BASE)?(CAMP)?WATCH?[AE]R$/], ['FBO', /^FBO$|BEATOFFICER/], ['DYRO', /^DY?RO$|DEPUTYRANGE/], ['FSO', /^FSO$|SECTIONOFFICER/],
      ['FRO', /^FRO$|RANGEOFFICER/], ['FDO', /^FDO$|DIVISIONALOFFICER/]].filter(function (x) { return x[1].test(d); })[0];
    return l ? l[0] : d;
  };
  return !!letters_(a) && key(a) === key(b);
}

/** "SURESH MYATHARI" = "M Suresh": the rule of assets/atr-scope.js, so that the dashboard finds the same person. */
function shortName_(a, b) {
  var words = function (s) {
    return String(s == null ? '' : s).toUpperCase().split(/[^A-Z]+/).filter(function (w) { return w && !/^(DR|SRI|SMT|MR|MRS)$/.test(w); })
      .map(function (w) { return w.replace(/Y/g, 'I').replace(/TH/g, 'T').replace(/(.)\1+/g, '$1'); });
  };
  var x = words(a), y = words(b), full = 0;
  if (x.length > y.length) { var t = x; x = y; y = t; }
  return x.sort(function (p, q) { return q.length - p.length; }).every(function (w) {
    var i = y.indexOf(w);
    if (i >= 0) { if (w.length > 3) full++; }
    else i = y.findIndex(function (v) { return (w.length === 1 || v.length === 1) && v[0] === w[0]; });
    if (i < 0) return false;
    y.splice(i, 1);
    return true;
  }) && full > 0;
}

/** The employee with this name, designation and mobile number: {ok, employee}, or {ok: false, why, error}. */
function find_(rows, d) {
  var m = mobile10_(d.mobile), n = letters_(d.name);
  if (!n) return { ok: false, why: 'none', error: 'Enter your name.' };
  if (!m) return { ok: false, why: 'mobile', error: 'Enter a 10-digit mobile number.' };
  var exact = rows.filter(function (r) { return letters_(r['Name']) === n; });
  var post = function (r) { return samePost_(r['Designation'], d.designation); };
  var hit = (exact.length ? exact : rows.filter(function (r) { return shortName_(d.name, r['Name']); })).filter(post);
  if (!hit.length && exact.length) return { ok: false, why: 'post', error: 'The designation of ' + exact[0]['Name'] + ' in the Employee Database is ' +
    exact.map(function (r) { return r['Designation']; }).join(' or ') + '. Choose that, or add your details if you are another person.' };
  if (!hit.length) {
    // a spelling mistake: the same mobile number, or nearly the same name
    var owner = rows.filter(function (r) { return mobile10_(r['Mobile No']) === m; })[0];
    if (owner) return { ok: false, why: 'known', error: known_('mobile number', owner['Name']) };
    var like = rows.filter(function (r) { return post(r) && alike_(d.name, r['Name']); }).slice(0, 5);
    if (like.length) return { ok: false, why: 'none', near: true, error: 'This name is not in the Employee Database. Nearly the same: ' +
      like.map(function (r) { return r['Name'] + (r['Range'] ? ' (' + r['Range'] + ')' : ''); }).join(', ') + '. If one of them is you, choose that name.' };
    return { ok: false, why: 'none', error: 'This name and designation are not in the Employee Database.' };
  }
  // the number itself is never told, and only a few wrong ones may be tried
  var cache = CacheService.getScriptCache(), key = 'mob:' + n.slice(0, 100), tries = Number(cache.get(key) || 0);
  if (tries >= 10) return { ok: false, why: 'mobile', error: 'Too many wrong mobile numbers for this name. Try again in an hour.' };
  var same = hit.filter(function (r) { return mobile10_(r['Mobile No']) === m; });
  if (same.length) return allowed_(same[0]);
  if (hit.length === 1 && !mobile10_(hit[0]['Mobile No'])) return allowed_(hit[0]);
  cache.put(key, String(tries + 1), 3600);
  if (hit.length > 1) return { ok: false, why: 'mobile', error: 'More than one employee has this name and designation, and none has this mobile number. ' + OFFICE };
  return { ok: false, why: 'mobile', near: !exact.length, error: 'This mobile number is not the one in the Employee Database for ' + hit[0]['Name'] + '. Check the number. If it has changed: ' + OFFICE };
}

/** The answer for an employee who was found: let in, unless the office stopped their login. */
function allowed_(r) {
  return isLeft_(r) || stopped_(r['Name'], r['Designation']) ? { ok: false, why: 'stopped', error: STOPPED } : { ok: true, employee: r };
}

/** Has this employee retired or died? From the day in "Status from"; without a date, at once. Same rule as in LiveRecord.gs. */
function isLeft_(r) {
  if (LEFT_SERVICE.indexOf(r['Duty status']) < 0) return false;
  var m = /^(\d{1,2})[-\/](\d{1,2})[-\/](\d{4})$/.exec(r['Status from'] || '');
  return !m || m[3] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[1]).slice(-2) <= Utilities.formatDate(new Date(), TZ, 'yyyy-MM-dd');
}

/** Is the person of a Users row retired? Not when it is unclear which of two employees it is. */
function left_(name, post, mobile) {
  if (!letters_(name) || officeRow_([name, post])) return false;
  var rows = employees_().rows, e = lookup_(rows, name, post, mobile);
  if (!e) {   // another designation in the Users row: the same name and the same mobile number
    var m = mobile10_(mobile);
    e = m && rows.filter(function (r) { return letters_(r['Name']) === letters_(name) && mobile10_(r['Mobile No']) === m; })[0];
  }
  return !!e && isLeft_(e);
}

/** Is this person in the "No access" tab? alike: also the short form of the name and spelling mistakes. */
function stopped_(name, post, alike) {
  var sheet = book_().getSheetByName('No access'), last = sheet.getLastRow();
  if (last < 2 || !letters_(name)) return false;
  return sheet.getRange(2, 1, last - 1, 2).getValues().some(function (s) {
    return letters_(s[0]) && (!String(s[1]).trim() || samePost_(s[1], post)) &&
      (letters_(s[0]) === letters_(name) || !!alike && (shortName_(s[0], name) || alike_(s[0], name)));
  });
}

/** The one employee with this name and designation; of several, the one with this mobile number. Else null. */
function lookup_(rows, name, post, mobile) {
  var hit = rows.filter(function (r) { return letters_(r['Name']) === letters_(name); });
  if (!hit.length) hit = rows.filter(function (r) { return shortName_(name, r['Name']); });
  hit = hit.filter(function (r) { return samePost_(r['Designation'], post); });
  if (hit.length > 1) hit = hit.filter(function (r) { return mobile10_(r['Mobile No']) && mobile10_(r['Mobile No']) === mobile10_(mobile); });
  return hit.length === 1 ? hit[0] : null;
}

function inDatabase_(old) {
  return employees_().rows.some(function (r) { return isPerson_(r, old); });
}

/** Is this employee the person of a Users row [name, designation]? */
function isPerson_(r, old) {
  return letters_(r['Name']) === letters_(old[0]) || samePost_(r['Designation'], old[1]) && shortName_(old[0], r['Name']);
}

/** The login screen shows a person's own record once the mobile number is typed. Asked before the Gmail is verified, so it
 *  tells only what the open staff list has (name, post, place), and stops for an hour after many unknown numbers. */
function mobile_(mobile) {
  var m = mobile10_(mobile);
  if (!m) return { ok: false, error: 'Enter a 10-digit mobile number.' };
  var cache = CacheService.getScriptCache(), hour = 'miss:' + Math.floor(Date.now() / 3600000), misses = Number(cache.get(hour) || 0);
  if (misses >= 200) return { ok: false, why: 'busy', error: 'Type your name and designation.' };
  var rows = employees_().rows, hit = rows.filter(function (r) { return mobile10_(r['Mobile No']) === m; });
  if (!hit.length) {
    // no number in the Employee Database: the number this employee registered with in the app
    var users = book_().getSheetByName('Users'), last = users.getLastRow();
    (last < 2 ? [] : users.getRange(2, 1, last - 1, 4).getValues()).forEach(function (u) {
      var e = mobile10_(u[3]) === m && String(u[1]).trim() ? lookup_(rows, u[1], u[2], u[3]) : null;
      if (e && !mobile10_(e['Mobile No']) && hit.indexOf(e) < 0) hit.push(e);
    });
  }
  if (hit.length === 1) {
    var a = allowed_(hit[0]);
    return a.ok ? { ok: true, employee: place_(hit[0]) } : a;
  }
  if (!hit.length) cache.put(hour, String(misses + 1), 3600);
  return { ok: false, why: hit.length ? 'many' : 'none', error: hit.length ? 'More than one employee has this mobile number. Choose your name.' :
    'This mobile number is not in the Employee Database. Type and choose your name.' };
}

/** find_, and when the name is not found: is this Gmail or mobile number already registered for an employee? */
function identify_(email, d, rows) {
  var f = find_(rows, d), k = !f.ok && f.why === 'none' && registered_(email, d.mobile, rows);
  return k ? { ok: false, why: 'known', error: k } : f;
}

/** Users tab: another registration with this Gmail or mobile number that belongs to an employee. '' or the message. */
function registered_(email, mobile, rows) {
  var users = book_().getSheetByName('Users'), last = users.getLastRow(), m = mobile10_(mobile);
  if (last < 2) return '';
  var v = users.getRange(2, 1, last - 1, 4).getValues();
  for (var i = 0; i < v.length; i++) {
    var mail = !!email && String(v[i][0]).toLowerCase() === email;
    if ((mail || m && mobile10_(v[i][3]) === m) && String(v[i][1]).trim()) {
      var e = lookup_(rows, v[i][1], v[i][2], v[i][3]);
      if (e) return known_(mail ? 'Gmail' : 'mobile number', e['Name']);
    }
  }
  return '';
}

/** The name is only hinted at ("M. Ha… Na…"): anybody can send a number here. */
function known_(what, name) {
  return 'This ' + what + ' already belongs to an employee in the Employee Database: ' + String(name).replace(/([A-Za-z]{2})[A-Za-z]+/g, '$1…') +
    '. If this is you, choose your name from the list. If not, check the ' + what + '.';
}

/** Nearly the same letters: "Hanmanthu Nayak" and "Hanumanthu Naik". One letter in five may differ. */
function alike_(a, b) {
  a = letters_(a); b = letters_(b);
  var max = Math.floor(Math.max(a.length, b.length) / 5);
  if (!max || Math.abs(a.length - b.length) > max) return false;
  var row = [];
  for (var j = 0; j <= b.length; j++) row[j] = j;
  for (var i = 1; i <= a.length; i++) {
    var diag = row[0];
    row[0] = i;
    for (j = 1; j <= b.length; j++) {
      var up = row[j];
      row[j] = Math.min(up + 1, row[j - 1] + 1, diag + (a[i - 1] === b[j - 1] ? 0 : 1));
      diag = up;
    }
  }
  return row[b.length] <= max;
}

/** May this person register in the app? {ok, employee}, {ok, add: new record}, {ok, admin} or {ok: false, why, error}. */
function admit_(email, d) {
  var users = book_().getSheetByName('Users'), row = findUser_(users, email);
  if (row && users.getRange(row, 2, 1, 2).getValues()[0].some(function (v) { return /^\s*admin\s*$/i.test(v); })) return { ok: true, admin: true };
  var rows = employees_().rows;
  return d.newEmployee ? newEmployee_(email, d.newEmployee, rows) : identify_(email, d, rows);
}

/** Checks the details of "Add employee details" like the Add Employee form does: {ok, add: record} or {ok: false, error}. */
function newEmployee_(email, x, rows) {
  x = x || {};
  var no = function (error) { return { ok: false, why: 'new', error: error }; }, rec = {};
  ['Category', 'Name', 'Mobile No', 'Employee ID', 'EPF No', 'Scheme', JOIN_COL].concat(LEVELS).forEach(function (c) { rec[c] = clean(x[c], 100).replace(/^'/, ''); });
  if (letters_(rec['Name']).length < 2 || /^admin$/i.test(rec['Name'])) return no('Enter your name.');
  if (stopped_(rec['Name'], rec['Designation'], true)) return no(STOPPED);
  rec['Mobile No'] = mobile10_(rec['Mobile No']);
  if (!/^[6-9]\d{9}$/.test(rec['Mobile No'])) return no('Enter a 10-digit mobile number.');
  if (!rec['Designation'] || !rec['Place of working']) return no('Choose the designation and the place of working.');
  if (rec[JOIN_COL] && !/^\d\d-\d\d-(19|20)\d\d$/.test(rec[JOIN_COL])) return no('Enter the date of joining as dd-mm-yyyy.');
  if (rec['Category'] === 'Regular') rec['Scheme'] = '';
  // every level must be chosen as far as the posts list has it: two different posts must not fit
  var fit = table_('categries').rows.filter(function (r) {
    return ['Category'].concat(LEVELS).every(function (c) { return (r[c] || '') === rec[c]; });
  });
  if (!fit.length) return no('Choose the full place of working: division, range, section and beat, as far as the lists offer them.');
  for (var i = 0; i < rows.length; i++) {
    var r = rows[i], same = function (c) { return !!ident_(rec[c]) && ident_(rec[c]) === ident_(r[c]); };
    var differs = function (c) { return !!ident_(rec[c]) && !!ident_(r[c]) && ident_(rec[c]) !== ident_(r[c]); };
    if (mobile10_(r['Mobile No']) === rec['Mobile No']) return no(known_('mobile number', r['Name']));
    if (same('Employee ID') || same('EPF No')) return no('This ' + (same('EPF No') ? 'EPF No' : 'Employee ID') + ' is already in the Employee Database. Choose your name from the list.');
    // the same name in any place, or its short or long form in the same range
    if (samePost_(r['Designation'], rec['Designation']) && !differs('Employee ID') && !differs('EPF No') && (letters_(r['Name']) === letters_(rec['Name']) ||
        shortName_(r['Name'], rec['Name']) && ident_(r['Range']) === ident_(rec['Range'])))
      return no('Double entry: ' + r['Name'] + ', ' + r['Designation'] + ' is already in the Employee Database. Go back and choose that name. If you are another person: ask the office to add you.');
    if ((r[ADDED_COL] || '').toLowerCase().indexOf(email) >= 0) return no('This Gmail already added ' + r['Name'] + '. ' + OFFICE);
  }
  var reg = registered_(email, rec['Mobile No'], rows);
  if (reg) return no(reg);
  var held = holder_(rec, rows);
  if (held) return no('Double entry: ' + held.post + ' already has an officer in the Employee Database: ' + held.row['Name'] + ', ' + held.row['Designation'] +
    '. If this is you, go back and choose that name. If you have taken over this post, ask the office to correct the old record first.');
  return { ok: true, add: rec };
}

/** The officer who already holds the beat, section, range or division of a new record: {post, row}, or null.
 *  One beat has one FBO, one section one FSO or DyRO, one range one FRO, one division one FDO. Additional incharge does
 *  not count, nor does a retired officer. Other posts can have several people in one place (watchers, drivers, office staff). */
function holder_(rec, rows) {
  var kinds = [[['FBO'], 'Beat', ['Beat', 'Section', 'Range', 'Division']], [['FSO', 'DyRO'], 'Section', ['Section', 'Range', 'Division']],
    [['FRO'], 'Range', ['Range', 'Division']], [['FDO'], 'Division', ['Division']]];
  var is = function (r, posts) { return posts.some(function (p) { return samePost_(r['Designation'], p); }); };
  var kind = kinds.filter(function (k) { return is(rec, k[0]); })[0];
  if (!kind || !ident_(rec[kind[1]])) return null;
  var row = rows.filter(function (r) {
    return !isLeft_(r) && is(r, kind[0]) && kind[2].every(function (l) { return ident_(r[l]) === ident_(rec[l]); });
  })[0];
  return row ? { post: rec[kind[1]] + ' ' + kind[1], row: row } : null;
}

/** One row at the end of "employee data" with the next ID No. "Added at login" is emptied when the office saves the record on the Employee Database site. */
function addEmployee_(email, rec) {
  var t = employees_(), sheet = t.sheet, headers = t.headers;
  if (headers.indexOf(ADDED_COL) < 0) {
    if (sheet.getMaxColumns() <= headers.length) sheet.insertColumnAfter(sheet.getMaxColumns());
    sheet.getRange(1, headers.length + 1).setValue(ADDED_COL).setFontWeight('bold');
    headers.push(ADDED_COL);
  }
  rec['ID No'] = String(t.rows.reduce(function (m, r) { return Math.max(m, Number(r['ID No']) || 0); }, 0) + 1);
  rec[ADDED_COL] = stamp_(new Date()) + ', ' + email;
  var row = sheet.getLastRow() + 1;
  if (row > sheet.getMaxRows()) sheet.insertRowAfter(sheet.getMaxRows());
  headers.forEach(function (h, i) {
    if (['Mobile No', 'EPF No', 'Employee ID', JOIN_COL, ADDED_COL].indexOf(h) >= 0) sheet.getRange(row, i + 1).setNumberFormat('@');
  });
  sheet.getRange(row, 1, 1, headers.length).setValues([headers.map(function (h) { return clean(rec[h], 160); })]);
  SpreadsheetApp.flush();
  return rec;
}

/** Users tab: the phone last used. A website login leaves it as it is. */
function savePhone_(users, row, d) {
  var p = phone_(d);
  if (p[0]) users.getRange(row, 9, 1, 2).setValues([p]);
}

/** Last 10 digits of a mobile number, or '' when there are fewer. */
function mobile10_(v) {
  var m = String(v == null ? '' : v).replace(/\D/g, '');
  return m.length < 10 ? '' : m.slice(-10);
}

/** Same person's name written in two ways: "N.Kumar", "Kumar N" and "Kumar" match; "N.Kumar" and "S.Kumar" do not. */
function sameName_(a, b) {
  var words = function (v) { return String(v == null ? '' : v).toLowerCase().split(/[\s.,'-]+/).filter(String); };
  var x = words(a), y = words(b);
  if (x.length > y.length) { var t = x; x = y; y = t; }
  return x.some(function (w) { return w.length > 2; }) && x.every(function (w) { return y.indexOf(w) >= 0; });
}

/** Users row with this mobile number and the same name (the latest one), or 0. */
function findPerson_(users, mobile, name) {
  var m = mobile10_(mobile), last = users.getLastRow();
  if (!m || last < 2) return 0;
  var v = users.getRange(2, 1, last - 1, 4).getValues();
  for (var i = v.length - 1; i >= 0; i--) if (mobile10_(v[i][3]) === m && sameName_(v[i][1], name)) return i + 2;
  return 0;
}

/** Fills the Check column: rows that share a mobile number are marked, the others are cleared. */
function markSameMobile_(users) {
  var last = users.getLastRow();
  if (last < 2) return;
  var count = {};
  var mobiles = users.getRange(2, 4, last - 1, 1).getValues().map(function (r) { return mobile10_(r[0]); });
  mobiles.forEach(function (m) { if (m) count[m] = (count[m] || 0) + 1; });
  var range = users.getRange(2, CHECK_COL, last - 1, 1);
  var marks = mobiles.map(function (m) { return [m && count[m] > 1 ? CHECK_TEXT : '']; });
  if (range.getValues().join('|') !== marks.join('|')) range.setValues(marks);
}

/** Users tab to Employee Database: fills a mobile number that is blank there, and notes in the last column of Users what
 *  was found. Only for an exact name with one employee, and a number that nobody else has. A login never fails on this. */
function fillMobiles_(users) {
  try {
    var last = users.getLastRow();
    if (last < 2) return;
    var t = table_('employee data'), col = t.headers.indexOf('Mobile No') + 1, nameCol = t.headers.indexOf('Name') + 1;
    if (!col || !nameCol) return;
    var rows = t.rows.filter(function (r, i) { r.row = i + 2; return r['Name']; });
    var list = users.getRange(2, 1, last - 1, 4).getValues().map(function (u) {
      var m = mobile10_(u[3]), ok = m && String(u[1]).trim() && !officeRow_([u[1], u[2]]);
      return { name: u[1], mobile: m, use: ok, person: ok ? lookup_(rows, u[1], u[2], u[3]) : null };
    });
    var notes = list.map(function (u) {
      if (!u.use) return [''];
      var p = u.person, has = p && mobile10_(p['Mobile No']);
      if (!p) return ['Not found by name and designation: check'];
      if (has === u.mobile) return ['Same number'];
      if (has) return ['Different number there: check'];
      if (String(p['Mobile No']).trim()) return ['The number there is not complete: check'];
      if (rows.some(function (r) { return mobile10_(r['Mobile No']) === u.mobile; })) return ['Another employee has this number: check'];
      if (list.some(function (o) { return o.use && (o.person === p) !== (o.mobile === u.mobile); })) return ['Two numbers for one person, or two persons with one number: check'];
      if (letters_(u.name) !== letters_(p['Name'])) return ['Name there: ' + p['Name'] + '. If it is the same person, write that name here'];
      // the row may have moved since it was read
      if (letters_(t.sheet.getRange(p.row, nameCol).getValue()) !== letters_(p['Name'])) return [''];
      t.sheet.getRange(p.row, col).setNumberFormat('@').setValue(u.mobile);
      p['Mobile No'] = u.mobile;
      return ['Saved on ' + stamp_(new Date()).slice(0, 10)];
    });
    var range = users.getRange(2, CHECK_COL + 1, last - 1, 1), old = range.getValues();
    // "Saved on" stays until something else has to be said
    notes = notes.map(function (n, i) { return [n[0] === 'Same number' && /^Saved on/.test(old[i][0]) ? old[i][0] : n[0]]; });
    if (old.join('|') !== notes.join('|')) range.setValues(notes);
  } catch (x) { console.error('fillMobiles_: ' + x); }
}

/** Adds the headers `names` after column `after` when they are not there yet. */
function addCols_(sh, after, names) {
  var need = after + names.length;
  if (sh.getMaxColumns() < need) sh.insertColumnsAfter(sh.getMaxColumns(), need - sh.getMaxColumns());
  var head = sh.getRange(1, after + 1, 1, names.length);
  if (head.getValues()[0].join('|') !== names.join('|')) head.setValues([names]).setFontWeight('bold');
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
  if (!ss.getSheetByName('No access')) {
    var n = ss.insertSheet('No access', ss.getSheets().length);
    n.appendRow(['Name', 'Designation', 'Stopped on']);
    n.setFrozenRows(1); n.getRange('1:1').setFontWeight('bold');
  }
  addCols_(ss.getSheetByName('Login log'), 9, PHONE_COLS);
  addCols_(ss.getSheetByName('Users'), 8, PHONE_COLS.concat('Check', MOBILE_COL));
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
