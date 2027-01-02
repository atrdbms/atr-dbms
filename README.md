# Amrabad Tiger Reserve – Database Monitoring System (ATR DBMS)

Dashboard linking the ATR monitoring systems:

- [M-STrIPES Monitoring System](https://atrdbms.github.io/amrabad-mstripes/)
- [Tiger Monitoring System](https://atrdbms.github.io/amrabad-tigermonitoring/)
- [Tiger photo upload](https://atrdbms.github.io/amrabad-tigermonitoring/upload/)
- [Water Grid Management System](https://atrdbms.github.io/Watergrid/)
- [Basecamp Monitoring System](https://atrdbms.github.io/amrabad-basecamp/)
- [Forest Fire Management System](https://atrdbms.github.io/forest-fire/#reports)
- [Tiger Conservation Foundation (TCF)](https://atrdbms.github.io/tcf-atr/)
- [RoFR – Recognition of Forest Rights](https://atrdbms.github.io/atr-rofr/)
- [Beat Information Book](https://atrdbms.github.io/atr-dbms/bib/) (source in `bib/`)
- [App guide in Telugu](https://atrdbms.github.io/atr-dbms/guide/): video and steps (source in `guide/`). The dashboard offers it once on each phone; the గైడ్ button opens it again.
- [Forest Area Management](https://atrdbms.github.io/forest-area-database/)
- [Forest Civil Works](https://atrdbms.github.io/civil-works/)
- [ATR Employee Database](https://atrdbms.github.io/atr-employee/)
- [Employee Live Tracker](https://atrdbms.github.io/employee-live-tracker/)
- [ATR SERVER](https://atrdbms.duckdns.org/)

Live site: https://atrdbms.github.io/atr-dbms/

Static site (index.html + assets/), served by GitHub Pages from the main branch root.

## ATR-DBMS Android app

`android/` is the source of the ATR-DBMS Android app. It opens this dashboard and every module
inside the app, and records the Basecamp **Add Report → Patrol track** with GPS in the background
(screen locked or other apps open), showing a "Patrol track is recording" notification.

- Download: [get-app.html](https://atrdbms.github.io/atr-dbms/get-app.html), always the newest build (also the **📱 Android app** button on the dashboard).
  The old link `/ATR-DBMS.apk` is now a folder whose page forwards to the same file; never commit an APK there.
- Every push that changes `android/` builds a new APK with GitHub Actions
  (`.github/workflows/android-apk.yml`), publishes it as the GitHub release `build-N`, and writes the
  build number, file address, size and SHA-256 to `apk-version.json`.
- Back and Home buttons: a green bar at the top of every page except the dashboard (`navBar()` in `MainActivity.java`).
  Home clears the page history, so the phone's Back button then closes the app.
- Updates: on start the app compares itself with `apk-version.json`. **Update now** (`Updater.java`) downloads
  the APK inside the app, checks it (size, SHA-256, package, version, signature) and installs it. Android 12+
  asks nothing more once "Allow from this source" is on for ATR-DBMS; older versions show their own Update screen.
- Signing: add the repo secrets `ATR_KEYSTORE_B64` (base64 of the keystore, alias `atr-dbms`) and
  `ATR_KEYSTORE_PASSWORD` so every build is signed with the same key and installs as an update.
  Without them a temporary debug key is used.
- The web pages talk to the app through `window.ATRApp` (`startTracking`, `stopTracking`, `clearTracking`,
  `getTrack`, `saveFile`/`saveDataUrl`, `keepScreenOn`). It only answers pages from atrdbms.github.io.

### Google Play version

Build type `play` (`android/app/src/play`): no in-app updater (`src/direct` has it for all other builds), Android 16, a location notice
before Android's question, versionCode from 10000. Run the workflow **Build ATR-DBMS for Google Play** by hand; it puts the `.aab` in the
release `play-N` for uploading in Play Console. The app signing key in Play Console must be the one in `ATR_KEYSTORE_B64`, or the Play
version will not install over the version staff already have. Privacy policy: `privacy.html`.

### Forest fire alerts (FSI portal)

`FireWatch.java` reads the public fire point search of the Forest Survey of India (fsiforestfire.gov.in) for
Telangana, Amrabad TR circle, every 5 minutes around the satellite passes and once an hour at other times (`FireTimes.java`), also when the app is closed. After a failed check it tries again in 5 minutes. A fire point the phone has not shown
before opens a popup (`FireAlertActivity.java`, a small card; over the lock screen, or as a banner while another app is in use unless "Display over other apps" is allowed) and
sounds the siren once (`res/raw/fire_siren.mp3`, about 8 seconds).

- The popup shows latitude and longitude. **Add to Geo Tracker** opens `#map?to=lat,long&name=...` on the dashboard, which sets that point as the Geo Tracker target.
- Only staff in charge of the place are alerted (`FireDuty.java`): beat officers for their beat, section officers for the
  section, range officers for the range, divisional officers for the division, Field Director, District Forest Officers and
  GIS Analysis for all, and a phone registered with the name or designation "Admin" too. The beat comes from the point's position on the beat map (`BeatMap.java`; within 200 m of a boundary both beats
  count), the post and place of working from the Employee Database (read once a day), or the details typed in the app.
  Areas of additional incharge (`additional` of an employee in `getDirectory`) are alerted besides the own area.
  An officer whose place is not on the map gets every fire. Basecamp watchers get the beat of their
  basecamp (its latitude and longitude in the base camp list, placed on the beat map), or none if no listed basecamp is set. Trackers, drivers and office staff get none.
- `fireAlerts` in `app-config.json` sets the on/off switch, `everyMinutes` inside the `windows` (India time, "21:30-02:30" may pass midnight; none = all day), `otherMinutes` outside them, and the portal's state and circle numbers; no new APK needed.
- `PhoneSettings.java`: when the app is opened it asks with Android's own box to turn location on, or (once a day) to let the app run without battery limits. While location is off a notification asks to turn it on. Android lets no ordinary app change these by itself.
- `FirePoints.java` reads the result table by its headings. If the portal changes its page, the Forest Fire
  module's **FSI alerts** page says so.
- `res/xml/network_security.xml` adds the portal's root certificate (Sectigo R46), which older Android versions lack.
- That page (forest-fire repo, `#alerts`) shows the last check, a **Test alarm** button and past fire points.

### Upload patrol Excel (Admin only)
The dashboard button opens `amrabad-mstripes/#upload`. The page reads the `.xlsx`, stops the whole file when one of the nine needed
columns or any cell of them is missing, and sends the patrols to `apps-script/LoginLog.gs` (action `patrolUpload`). The script checks
the Admin, the rows and the columns of the M-STrIPES sheet again, leaves out patrols already there and notes each upload in the tab
`Patrol data` with its row numbers, so that it can be taken back.

The Admin can choose the two files of the M-STrIPES software as they are: the patrol file and the observation file (animal signs,
one row each without beat and distance). They have only usernames. The private Login Log tab `M-STrIPES users` holds the ID No of
each username, and name, designation and place are taken from the Employee Database. A username that is not there stops the
upload until the Admin has chosen the officer once. Both files are saved in one call: everything or nothing.

### Messages from the Admin to all staff

A person whose row in the `Users` tab of the Login Log has the name or designation "Admin" sees **📢 Message to all staff** on
the dashboard (app and computer): meeting alerts, greetings, notices. `apps-script/LoginLog.gs` checks this again, so nobody
else can send, and keeps the messages in the tab `Messages`.

- `NoticeWatch.java` asks for new messages every 10 minutes (`notices` in `app-config.json`), also when the app is closed, and when the app is opened. Each message
  is shown once: a small popup (`NoticeActivity.java`; over the lock screen, or as a banner while another app is in use
  unless "Display over other apps" is allowed) with one short beep at the notification volume.
- On a computer the open dashboard asks every 5 minutes.
- **🚨 Alert: patrol backup not received** (Admin only) opens the M-STrIPES page with the officers who have no patrol in the M-STrIPES sheet for the month.
  Only the ticked officers get the alert (column `To` of the tab `Messages`): popup, one siren, and a button to the upload screen. Uploads made with
  **Upload patrol backup** are noted in the tab `Patrol backups`, so those officers are not ticked again. App versions before this one beep instead.
- **Stop** keeps a message from phones that have not shown it yet; it cannot be taken back from the others.

### Employee live record (hourly location)

On first launch the app offers names from the ATR Employee Database (`EmployeeDirectory.java`, read only:
name, designation and place of working; `employeeApiUrl` / `employeeSheetId` in `app-config.json`). Name, designation
and mobile number must be in the Employee Database (checked by `apps-script/LoginLog.gs`); someone who is not there uses
**Add employee details** (`AddEmployeeForm.java`), which adds them to it. The place of working is kept in the `Staff` tab. The app then posts one location record every
hour (Name, Designation, Date, Time, Longitude, Latitude, Accuracy, Device ID) to the
`employee_liverecord` Google Sheet (`Sheet1`; one row per person in `Staff`). A "Hourly location
sharing is on" notification shows while it runs; records are kept on the phone while offline.

- Sheet writer: `apps-script/LiveRecord.gs`, deployed as a web app from the sheet.
- Admin, DFO and FDO are exempt: the app takes no location on their phones (`LiveService.exempt`) and the script writes
  nothing for them (`isExempt`), also when an older app version still sends it. Keep the two lists the same.
- Retired officers (Duty status "Retirement from Service", or "Death", in the Employee Database) are not recorded from that day
  (`leftList` in the script, read every 10 minutes), and `Tracking` in `Staff` says "Stopped", which the Live Tracker reads
  to leave them out. `LoginLog.gs` refuses their login and answers `"track": false`; the app then ends the hourly record,
  the alerts and the login on that phone (`LiveService.endIfTold`). Back on duty: the officer verifies the Gmail once.
- Only the last two months of `Sheet1` are kept (`KEEP_MONTHS`): the first record received each day deletes older entries.
  `Staff` is not cleaned. Opening the web-app URL shows `keepMonths` when the deployed version has the clean-up.
- The web-app URL and interval live in `app-config.json` (`liveRecordUrl`, `liveRecordEveryMinutes`),
  read by the app at every hourly run, so changing them needs no new APK.
