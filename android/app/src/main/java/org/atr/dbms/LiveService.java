package org.atr.dbms;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/**
 * Employee live record: every hour takes one GPS fix and posts name, designation, latitude,
 * longitude, date and time to the "employee_liverecord" Google Sheet (via its Apps Script web app).
 * Runs as a foreground service with an "Hourly location sharing is on" notification.
 * Admin, DFO and FDO are exempt: on their phones it does not run and no location is taken.
 * It also ends when the login service says that the person has left the service (Employee Database: retirement).
 */
public class LiveService extends Service {
    static final String ACTION_TICK = "org.atr.dbms.LIVE_TICK";
    static final String CONFIG_URL = "https://atrdbms.github.io/atr-dbms/app-config.json";
    private static final String CHANNEL = "live_record";
    private static final int NOTE_ID = 8;
    private static final long FIX_TIMEOUT_MS = 90_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean busy;
    private PowerManager.WakeLock wake;

    // ------------------------------------------------------------------ profile

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("atr_live", MODE_PRIVATE); }
    static boolean hasProfile(Context c) { return !prefs(c).getString("name", "").isEmpty(); }
    static String name(Context c) { return prefs(c).getString("name", ""); }
    static String designation(Context c) { return prefs(c).getString("designation", ""); }

    /** Posts whose location is not recorded. Keep in step with isExempt in apps-script/LiveRecord.gs. */
    static boolean exempt(String name, String designation) {
        if (FireDuty.isAdmin(name) || FireDuty.isAdmin(designation)) return true;
        return designation.toUpperCase(Locale.US).replaceAll("[^A-Z]", "")
                .matches("DFO|FDO|DISTRICTFORESTOFFICER|DIVISIONALFORESTOFFICER|FORESTDIVISIONALOFFICER");
    }
    static boolean exempt(Context c) { return hasProfile(c) && exempt(name(c), designation(c)); }

    /** The login service ended the use of the app on this phone: no location, no alerts, and the app asks to verify again. */
    static boolean ended(Context c) { return prefs(c).getBoolean("ended", false); }

    /** "track": false in an answer of the login service. The server refuses the login until the office puts the officer back on duty. */
    static boolean endIfTold(Context c, JSONObject answer) {
        if (answer == null || answer.optBoolean("track", true)) return false;
        prefs(c).edit().putBoolean("ended", true).remove("emailToken").apply();
        stopFor(c);
        PhoneSettings.refresh(c);   // takes away "Location is off"
        return true;
    }

    /** The Gmail was verified: the app may be used, also again after it was ended. */
    static void saveToken(Context c, String token) {
        boolean again = ended(c);
        prefs(c).edit().putString("emailToken", token).remove("ended").apply();
        if (again) { FireWatch.schedule(c); NoticeWatch.schedule(c); }
    }

    /** Stops the hourly record on the phone of an officer who is exempt or has left, and drops records not sent yet. */
    private static void stopFor(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(c));
        prefs(c).edit().remove("queue").remove("missedOff").remove("problem").apply();
        c.stopService(new Intent(c, LiveService.class));
    }

    /** The hourly run reads app-config.json; where it does not run, the fire check does it, at most once an hour. */
    static void loadConfigIfExempt(Context c) {
        long now = System.currentTimeMillis();
        if (!exempt(c) || Math.abs(now - prefs(c).getLong("configTried", 0)) < 3_600_000L) return;
        prefs(c).edit().putLong("configTried", now).apply();
        loadConfig(c);
    }

    static String deviceId(Context c) {
        SharedPreferences p = prefs(c);
        String id = p.getString("device", "");
        if (id.isEmpty()) { id = UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.US); p.edit().putString("device", id).apply(); }
        return id;
    }

    static String mobile(Context c) { return prefs(c).getString("mobile", ""); }
    static String email(Context c) { return prefs(c).getString("email", ""); }
    /** True once the Gmail on this phone was confirmed with the emailed code. */
    static boolean emailVerified(Context c) { return !prefs(c).getString("emailToken", "").isEmpty(); }

    static void saveProfile(Context c, String name, String designation) {
        prefs(c).edit().putString("name", name.trim()).putString("designation", designation.trim()).apply();
    }

    static String placeLabel(Context c) { return prefs(c).getString("place", ""); }

    /** Place of working, and the employee's ID No when chosen from the Employee Database. */
    static void savePlace(Context c, String label, EmployeeDirectory.Place p, String employeeId) {
        prefs(c).edit().putString("place", label.trim())
                .putString("division", p == null ? "" : p.division).putString("range", p == null ? "" : p.range)
                .putString("section", p == null ? "" : p.section).putString("beat", p == null ? "" : p.beat)
                .putString("employeeId", employeeId).apply();
    }

    static void start(Context c) {
        if (!hasProfile(c)) return;
        if (exempt(c) || ended(c)) { stopFor(c); return; }
        Intent i = new Intent(c, LiveService.class).setAction(ACTION_TICK);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { /* not allowed right now; next app open starts it */ }
    }

    // ------------------------------------------------------------------ service

    @Override public IBinder onBind(Intent intent) { return null; }

    /** Location switched off: a notification asks to turn it on. Switched on again: a record that was missed is made up. */
    private final BroadcastReceiver locationSwitch = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            main.removeCallbacks(locationChanged);
            main.postDelayed(locationChanged, 3000);   // Android sends several of these at once
        }
    };
    private final Runnable locationChanged = () -> {
        PhoneSettings.refresh(this);
        if (PhoneSettings.locationOn(this) && prefs(this).getBoolean("missedOff", false)) tick();
    };

    @Override
    public void onCreate() {
        super.onCreate();
        registerReceiver(locationSwitch, new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, buildNote(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(NOTE_ID, buildNote());
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!hasProfile(this)) { stopSelf(); return START_NOT_STICKY; }
        if (exempt(this) || ended(this)) { stopFor(this); return START_NOT_STICKY; }
        scheduleNext();
        PhoneSettings.refresh(this);
        FireWatch.schedule(this);   // sets the fire checks again if Android dropped them
        long last = prefs(this).getLong("lastAttempt", 0);
        long every = prefs(this).getLong("everyMs", 3_600_000L);
        // tick when due (or first start); a restart within the hour does not post twice
        if (System.currentTimeMillis() - last >= every - 120_000) tick();
        return START_STICKY;
    }

    private void scheduleNext() {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null) return;
        long every = prefs(this).getLong("everyMs", 3_600_000L);
        long at = SystemClock.elapsedRealtime() + every;
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tickIntent(this));
    }

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, LiveService.class).setAction(ACTION_TICK);
        return Build.VERSION.SDK_INT >= 26
                ? PendingIntent.getForegroundService(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                : PendingIntent.getService(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void tick() {
        if (busy) return;
        busy = true;
        prefs(this).edit().putLong("lastAttempt", System.currentTimeMillis()).remove("missedOff").apply();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "atrdbms:live");
            wake.acquire(3 * 60_000L);
        }
        getFix(loc -> {
            if (exempt(this) || ended(this)) {   // changed while the location was being taken
                busy = false;
                if (wake != null && wake.isHeld()) wake.release();
                return;
            }
            if (loc != null) queue(loc);
            new Thread(() -> {
                loadConfig(this);
                boolean sent = flush();
                main.post(() -> {
                    if (sent) prefs(this).edit().putLong("lastSent", System.currentTimeMillis()).apply();
                    refreshNote();
                    busy = false;
                    if (wake != null && wake.isHeld()) wake.release();
                });
            }).start();
        });
    }

    interface FixCallback { void done(Location loc); }

    /** Best fix within 90 s (GPS + network); stops early on a fix better than 30 m. */
    private void getFix(FixCallback cb) {
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            prefs(this).edit().putString("problem", "Location permission is off").apply();
            cb.done(null);
            return;
        }
        final Location[] best = {null};
        final boolean[] finished = {false};
        final LocationListener[] holder = new LocationListener[1];
        Runnable finish = () -> {
            if (finished[0]) return;
            finished[0] = true;
            try { lm.removeUpdates(holder[0]); } catch (Exception ignored) { }
            Location b = best[0];
            if (b == null) {
                // fall back to a recent last-known fix (≤ 10 min old)
                try {
                    for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && System.currentTimeMillis() - l.getTime() < 600_000 && (b == null || l.getAccuracy() < b.getAccuracy())) b = l;
                    }
                } catch (SecurityException ignored) { }
            }
            prefs(this).edit().putString("problem", b == null ? "No GPS signal" : "").apply();
            cb.done(b);
        };
        holder[0] = new LocationListener() {
            @Override public void onLocationChanged(Location l) {
                if (best[0] == null || l.getAccuracy() < best[0].getAccuracy()) best[0] = l;
                if (l.getAccuracy() <= 30) finish.run();
            }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) { }
            @Override public void onStatusChanged(String p, int s, Bundle b) { }
        };
        boolean any = false;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (lm.isProviderEnabled(p)) { lm.requestLocationUpdates(p, 2000, 0, holder[0], Looper.getMainLooper()); any = true; }
            } catch (Exception ignored) { }
        }
        if (!any) { finish.run(); prefs(this).edit().putBoolean("missedOff", true).putString("problem", "GPS is off").apply(); return; }
        main.postDelayed(finish, FIX_TIMEOUT_MS);
    }

    // ------------------------------------------------------------------ sending (with offline queue)

    private synchronized void queue(Location l) {
        try {
            JSONArray q = new JSONArray(prefs(this).getString("queue", "[]"));
            JSONObject r = new JSONObject();
            r.put("lat", Math.round(l.getLatitude() * 1e6) / 1e6);
            r.put("lon", Math.round(l.getLongitude() * 1e6) / 1e6);
            r.put("acc", Math.round(l.getAccuracy()));
            r.put("time", System.currentTimeMillis());
            q.put(r);
            // keep at most 2 weeks of hourly records while offline
            while (q.length() > 336) q.remove(0);
            prefs(this).edit().putString("queue", q.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Sends every queued record. Returns true if the sheet accepted them. Runs off the main thread. */
    private boolean flush() {
        String url = prefs(this).getString("url", "");
        JSONArray q;
        synchronized (this) {
            try { q = new JSONArray(prefs(this).getString("queue", "[]")); } catch (Exception e) { q = new JSONArray(); }
        }
        if (q.length() == 0) return false;
        if (url.isEmpty()) { prefs(this).edit().putString("problem", "Sheet link not set up yet – records are kept on the phone").apply(); return false; }
        try {
            JSONObject body = new JSONObject();
            body.put("action", "live");
            body.put("name", name(this));
            body.put("designation", designation(this));
            body.put("device", deviceId(this));
            SharedPreferences sp = prefs(this);
            if (sp.contains("place")) {   // not asked yet on this phone: leave the sheet as it is
                body.put("place", placeLabel(this));
                for (String k : new String[]{"division", "range", "section", "beat"}) body.put(k, sp.getString(k, ""));
                body.put("empId", sp.getString("employeeId", ""));
            }
            body.put("app", MainActivity.BuildConfigVersion.name(this));
            body.put("records", q);
            if (post(url, body.toString())) {
                synchronized (this) {
                    // remove only what was sent (new records may have been queued meanwhile)
                    JSONArray now = new JSONArray(prefs(this).getString("queue", "[]")), rest = new JSONArray();
                    for (int i = q.length(); i < now.length(); i++) rest.put(now.get(i));
                    prefs(this).edit().putString("queue", rest.toString()).putString("problem", "").apply();
                }
                return true;
            }
            prefs(this).edit().putString("problem", "No internet – will send later").apply();
        } catch (Exception e) {
            prefs(this).edit().putString("problem", "No internet – will send later").apply();
        }
        return false;
    }

    static boolean post(String url, String json) throws Exception {
        return postText(url, json).contains("\"ok\":true");
    }

    /** Apps Script runs the POST, then redirects to the result; follow the redirect with GET. Returns "" on HTTP errors. */
    static String postText(String url, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(20000); c.setReadTimeout(30000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
        try (OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        String loc = c.getHeaderField("Location");
        String text;
        if (code >= 300 && code < 400 && loc != null) {
            c.disconnect();
            HttpURLConnection g = (HttpURLConnection) new URL(loc).openConnection();
            g.setConnectTimeout(20000); g.setReadTimeout(30000);
            code = g.getResponseCode();
            text = read(g);
        } else text = read(c);
        return code == 200 ? text : "";
    }

    /** GET as text; "" on HTTP errors. */
    static String getText(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(30000);
        return c.getResponseCode() == 200 ? read(c) : "";
    }

    private static String read(HttpURLConnection c) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder b = new StringBuilder(); String line;
            while ((line = r.readLine()) != null) b.append(line);
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    /** Sheet link and interval come from the website, so they can change without a new APK. */
    static void loadConfig(Context ctx) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(CONFIG_URL + "?t=" + System.currentTimeMillis()).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(15000);
            if (c.getResponseCode() != 200) return;
            JSONObject o = new JSONObject(read(c));
            SharedPreferences.Editor e = prefs(ctx).edit();
            String login = o.optString("loginApiUrl", "");
            if (login.startsWith("https://script.google.com/")) e.putString("loginUrl", login);
            String emp = o.optString("employeeApiUrl", "");
            if (emp.startsWith("https://script.google.com/")) e.putString("employeeUrl", emp);
            String sheet = o.optString("employeeSheetId", "");
            if (sheet.matches("[A-Za-z0-9_-]{20,}")) e.putString("employeeSheet", sheet);
            String url = o.optString("liveRecordUrl", "");
            if (url.startsWith("https://script.google.com/")) e.putString("url", url);
            FireWatch.saveConfig(ctx, o.optJSONObject("fireAlerts"));
            NoticeWatch.saveConfig(ctx, o.optJSONObject("notices"));
            int mins = o.optInt("liveRecordEveryMinutes", 60);
            if (mins >= 15 && mins <= 24 * 60) e.putLong("everyMs", mins * 60_000L);
            e.apply();
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ notification

    private void refreshNote() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTE_ID, buildNote());
    }

    private Notification buildNote() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Hourly location sharing", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shown while your location is shared every hour with the ATR employee live record");
            nm.createNotificationChannel(ch);
        }
        SharedPreferences p = prefs(this);
        long sent = p.getLong("lastSent", 0);
        String problem = p.getString("problem", "");
        String text = name(this) + " · " + designation(this)
                + (placeLabel(this).isEmpty() ? "" : " · " + placeLabel(this))
                + (sent > 0 ? " · last sent " + new SimpleDateFormat("dd MMM HH:mm", Locale.US).format(new Date(sent)) : "")
                + (problem.isEmpty() ? "" : " · " + problem);

        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_track)
                .setContentTitle("Hourly location sharing is on")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(locationSwitch);
        main.removeCallbacks(locationChanged);
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }
}
