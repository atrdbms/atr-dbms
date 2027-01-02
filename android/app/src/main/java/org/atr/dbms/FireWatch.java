package org.atr.dbms;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Forest fire alerts: every 5 minutes around the satellite passes and once an hour at other times (FireTimes), day and
 * night, reads the public fire point search of the Forest Survey of India (fsiforestfire.gov.in) for the Amrabad Tiger Reserve circle. A fire point this phone has not shown
 * before opens a popup (FireAlertActivity) and sounds the siren once, about 8 seconds. Only the staff in charge of the
 * place are alerted (FireDuty): the fire is placed on the reserve's own beat map, and the member of staff's post and
 * place of working come from the Employee Database, or from the details typed in the app.
 *
 * Runs from an exact alarm, so it does not need the app to be open. Intervals, hours, circle number and an off switch
 * come from "fireAlerts" in app-config.json, so they can change without a new APK.
 */
public class FireWatch extends BroadcastReceiver {
    static final String ACTION_TICK = "org.atr.dbms.FIRE_TICK";
    static final String ACTION_SILENCE = "org.atr.dbms.FIRE_SILENCE";
    static final String PORTAL = "https://fsiforestfire.gov.in/FirePointSearch/Search";
    /** The base camp list of the Basecamp module: camp, division, range, section, beat. */
    private static final String CAMPS = "https://docs.google.com/spreadsheets/d/1sFS9bRkFnqrS4IPnY9_iSrOwjoUwXeNBJxYrRMW4dCU/gviz/tq?tqx=out:csv&headers=1&gid=1507566460";
    static final String PAGE = "https://atrdbms.github.io/forest-fire/#alerts";
    private static final String CHANNEL = "fire_alert";
    private static final int NOTE_ID = 21;
    static final long ALARM_MS = 10_000;   // longest the siren and vibration may last
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object CHECK = new Object();

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("atr_fire", Context.MODE_PRIVATE); }
    static boolean isOn(Context c) { return prefs(c).getBoolean("on", true); }
    private static long everyMs(SharedPreferences p) { return p.getInt("everyMin", 5) * 60_000L; }
    private static long otherMs(SharedPreferences p) { return Math.max(everyMs(p), p.getInt("otherMin", 60) * 60_000L); }
    private static FireTimes times(SharedPreferences p) { return new FireTimes(p.getString("windows", "")); }

    /** "fireAlerts" of app-config.json. */
    static void saveConfig(Context c, JSONObject o) {
        if (o == null) return;
        int min = o.optInt("everyMinutes", 5), state = o.optInt("state", 32), circle = o.optInt("circle", 272);
        JSONArray w = o.optJSONArray("windows");
        StringBuilder windows = new StringBuilder();
        for (int i = 0; w != null && i < w.length(); i++) windows.append(i > 0 ? "," : "").append(w.optString(i));
        prefs(c).edit().putBoolean("on", o.optBoolean("on", true)).putString("windows", windows.toString())
                .putInt("otherMin", Math.max(5, Math.min(240, o.optInt("otherMinutes", 60))))
                .putInt("everyMin", Math.max(5, Math.min(120, min)))
                .putInt("state", state).putInt("circle", circle).apply();
    }

    // ------------------------------------------------------------------ schedule

    /** Sets the next check. Safe to call often: a check that is already due soon is not pushed back. */
    static void schedule(Context c) {
        if (LiveService.ended(c)) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        SharedPreferences p = prefs(c);
        long last = p.getLong("lastTry", 0);
        // a check that failed (no internet, portal not answering) is repeated soon at any hour
        long next = p.getString("error", "").isEmpty() ? times(p).next(last, everyMs(p), otherMs(p)) : last + everyMs(p);
        long wait = Math.max(3_000, Math.min(otherMs(p), next - System.currentTimeMillis()));
        PendingIntent pi = PendingIntent.getBroadcast(c, 21, new Intent(c, FireWatch.class).setAction(ACTION_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long at = SystemClock.elapsedRealtime() + wait;
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (ACTION_SILENCE.equals(intent.getAction())) { stopAlarm(); return; }
        if (!ACTION_TICK.equals(intent.getAction()) || LiveService.ended(c)) return;
        prefs(c).edit().putLong("lastTry", System.currentTimeMillis()).apply();
        schedule(c);
        PhoneSettings.refresh(c);
        NoticeWatch.checkNow(c, 4 * 60_000L);   // the phone is awake anyway: fewer alarms of its own
        if (!isOn(c)) return;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wake = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "atrdbms:fire");
        if (wake != null) wake.acquire(55_000);
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                long t0 = SystemClock.elapsedRealtime();
                if (dutyStale(c)) refreshDuty(c);
                if (SystemClock.elapsedRealtime() - t0 > 18_000) {
                    // slow network used up the time Android gives: check in a moment, in a new run
                    prefs(c).edit().putLong("lastTry", 0).apply();
                    schedule(c);
                    return;
                }
                // stay alive until the alarm has finished sounding
                boolean alarm = check(c);
                schedule(c);   // again, now that it is known whether the check worked
                if (alarm) SystemClock.sleep(ALARM_MS + 500);
                else LiveService.loadConfigIfExempt(c);
            } catch (Throwable ignored) {
            } finally {
                if (wake != null && wake.isHeld()) wake.release();
                result.finish();
            }
        }, "atr-fire").start();
    }

    // ------------------------------------------------------------------ check

    private static SimpleDateFormat day() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f;
    }

    // ------------------------------------------------------------------ who is alerted

    private static java.lang.ref.SoftReference<BeatMap> mapRef;

    /** Beat boundaries built into the app; null if they cannot be read. */
    private static synchronized BeatMap map(Context c) {
        BeatMap m = mapRef == null ? null : mapRef.get();
        if (m != null) return m;
        try (InputStream in = c.getAssets().open("www/atr-dbms/assets/map/beats.js")) {
            m = BeatMap.parse(text(in));
            mapRef = new java.lang.ref.SoftReference<>(m);
            return m;
        } catch (Exception e) { Log.w("ATRFire", "beat map not read", e); return null; }
    }

    /** Changes when the person changes the details in the app. */
    private static String profileKey(Context c) {
        SharedPreferences l = LiveService.prefs(c);
        return LiveService.name(c) + "|" + LiveService.designation(c) + "|" + LiveService.placeLabel(c) + "|" + l.getString("employeeId", "");
    }

    private static boolean dutyStale(Context c) {
        if (!LiveService.hasProfile(c)) return false;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        boolean known = profileKey(c).equals(p.getString("dutyFor", ""));
        // once a day; after a failed try, or for changed details, once an hour
        return now - p.getLong("dutyTry", 0) > 3_600_000L && (!known || now - p.getLong("dutyAt", 0) > 86_400_000L)
                || !known && !profileKey(c).equals(p.getString("dutyTriedFor", ""));
    }

    /** Post and place of working from the Employee Database, so a transfer reaches the phone within a day. */
    private static void refreshDuty(Context c) {
        SharedPreferences p = prefs(c);
        String key = profileKey(c), id = LiveService.prefs(c).getString("employeeId", ""), name = plain(LiveService.name(c));
        p.edit().putLong("dutyTry", System.currentTimeMillis()).putString("dutyTriedFor", key).apply();
        EmployeeDirectory d = EmployeeDirectory.load(c);
        if (d == null) return;
        EmployeeDirectory.Person hit = null;
        int names = 0;
        for (EmployeeDirectory.Person x : d.people) if (!id.isEmpty() && id.equals(x.id)) hit = x;
        if (hit == null) for (EmployeeDirectory.Person x : d.people) if (plain(x.name).equals(name)) { hit = x; names++; }
        if (names > 1) hit = null;   // two people with this name: keep what was typed in the app
        String[] at = hit == null ? null : new String[]{hit.division, hit.range, hit.section, hit.beat};
        if (hit != null && FireDuty.isWatcher(hit.designation) && !hit.basecamp.isEmpty()) {
            try {
                BeatMap map = map(c);
                String[] camp = FireDuty.camp(map == null ? new BeatMap() : map, page(CAMPS), hit.basecamp);
                if (camp != null) at = camp;
            } catch (Exception x) { return; }   // no answer: keep what is known, try again in an hour
        }
        // the sheet itself does not give the additional areas: keep those known for this person
        JSONArray extra = hit == null ? null : hit.additional != null ? hit.additional
                : key.equals(p.getString("dutyFor", "")) ? extra(p) : new JSONArray();
        SharedPreferences.Editor e = p.edit().putString("dutyFor", key).putLong("dutyAt", System.currentTimeMillis()).putBoolean("dutyFound", hit != null);
        if (hit != null) e.putString("dutyPost", hit.designation).putString("dutyDivision", at[0]).putString("dutyRange", at[1])
                .putString("dutySection", at[2]).putString("dutyBeat", at[3])
                .putString("dutyExtra", extra.toString());
        e.apply();
    }

    private static String plain(String s) { return s.toUpperCase(Locale.US).replaceAll("[^A-Z]", ""); }

    private static JSONArray extra(SharedPreferences p) {
        try { return new JSONArray(p.getString("dutyExtra", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static FireDuty duty(Context c, BeatMap map) {
        SharedPreferences p = prefs(c), l = LiveService.prefs(c);
        // a phone registered as Admin (name or designation) gets every beat, whatever the Employee Database says
        if (FireDuty.isAdmin(LiveService.name(c)) || FireDuty.isAdmin(LiveService.designation(c))) return FireDuty.of(map, "Admin", "", "", "", "");
        if (p.getBoolean("dutyFound", false) && profileKey(c).equals(p.getString("dutyFor", "")))
            return FireDuty.of(map, p.getString("dutyPost", ""), p.getString("dutyDivision", ""), p.getString("dutyRange", ""),
                    p.getString("dutySection", ""), p.getString("dutyBeat", "")).with(map, extra(p));
        return FireDuty.of(map, LiveService.designation(c), l.getString("division", ""), l.getString("range", ""),
                l.getString("section", ""), l.getString("beat", ""));
    }

    /** Looks for fire points not shown yet. Returns true if an alarm was started. Runs off the main thread. */
    static boolean check(Context c) {
        synchronized (CHECK) {
            SharedPreferences p = prefs(c);
            long now = System.currentTimeMillis();
            BeatMap map = map(c);
            if (map == null) map = new BeatMap();   // no map: officers get every fire rather than none
            FireDuty duty = duty(c, map);
            if (duty.none()) {      // not in charge of an area: no alerts, no need to ask the portal
                p.edit().putString("error", "").apply();
                return false;
            }
            String today = day().format(new Date(now)), yesterday = day().format(new Date(now - 86_400_000L));
            List<FirePoints.Fire> fires;
            try {
                // yesterday too: points of a night pass can reach the portal after midnight
                fires = fetch(c, yesterday, today);
            } catch (Exception e) {
                p.edit().putString("error", errorText(e)).apply();
                return false;
            }
            p.edit().putLong("lastOk", now).putString("error", "").apply();
            try {
                JSONObject seen = new JSONObject(p.getString("seen", "{}")), keep = new JSONObject();
                String oldest = day().format(new Date(now - 4 * 86_400_000L));
                for (java.util.Iterator<String> i = seen.keys(); i.hasNext(); ) {
                    String k = i.next();
                    if (k.compareTo(oldest) >= 0) keep.put(k, 1);   // keys start with the date
                }
                boolean first = !p.contains("seen");
                JSONArray fresh = new JSONArray();
                for (FirePoints.Fire f : fires) {
                    if (keep.has(f.key())) continue;
                    // a phone that has just got the app: today's fires only
                    if (!(first && !f.date.equals(today)) && mine(f, map, duty)) fresh.put(f.json());
                    keep.put(f.key(), 1);
                }
                if (fresh.length() == 0) { p.edit().putString("seen", keep.toString()).apply(); return false; }
                if (!alert(c, fresh)) {
                    // nothing can be shown now (notifications are off): try again at the next check
                    p.edit().putString("error", "Notifications are off for ATR-DBMS on this phone").apply();
                    return false;
                }
                p.edit().putString("seen", keep.toString()).apply();
                return true;
            } catch (Exception e) {
                p.edit().putString("error", errorText(e)).apply();
                return false;
            }
        }
    }

    /** Names the fire's beat from the reserve's map; true if this member of staff is in charge of it. */
    private static boolean mine(FirePoints.Fire f, BeatMap map, FireDuty duty) {
        List<BeatMap.Beat> at = map.at(Double.parseDouble(f.lat), Double.parseDouble(f.lon));
        FireDuty.name(f, at);
        return duty.covers(at);
    }

    /** Fire points with the reserve's own beat names, for the Forest Fire module's list. */
    static List<FirePoints.Fire> named(Context c, List<FirePoints.Fire> fires) {
        BeatMap map = map(c);
        if (map != null) for (FirePoints.Fire f : fires) FireDuty.name(f, map.at(Double.parseDouble(f.lat), Double.parseDouble(f.lon)));
        return fires;
    }

    private static String errorText(Exception e) {
        if (e instanceof FirePoints.FormatException) return "The FSI portal page has changed";
        if (e instanceof java.net.UnknownHostException) return "No internet";
        return "The FSI portal did not answer";
    }

    static List<FirePoints.Fire> fetch(Context c, String from, String to) throws Exception {
        SharedPreferences p = prefs(c);
        // the portal shows 10 fire points a page unless asked for more
        String url = PORTAL + "?PageSize=100&FromDate=" + from + "&__Invariant=FromDate&ToDate=" + to + "&__Invariant=ToDate"
                + "&Source=Both&State=" + p.getInt("state", 32) + "&Circle=" + p.getInt("circle", 272) + "&Division=";
        java.util.Map<String, FirePoints.Fire> all = new java.util.LinkedHashMap<>();
        for (int n = 1; n <= 30; n++) {
            String html = page(n == 1 ? url : url + "&page=" + n);
            FirePoints.add(all, FirePoints.parse(html));
            if (!html.contains(";page=" + (n + 1) + "\"") && !html.contains("&page=" + (n + 1) + "\"")) break;
        }
        return new java.util.ArrayList<>(all.values());
    }

    private static String page(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(12_000); h.setReadTimeout(15_000);
            h.setUseCaches(false);
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            try (InputStream in = h.getInputStream()) { return text(in); }
        } finally { h.disconnect(); }
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384]; int n;
        while ((n = in.read(b)) > 0) {
            o.write(b, 0, n);
            if (o.size() > MAX_BYTES) throw new IOException("Too large");
        }
        return new String(o.toByteArray(), StandardCharsets.UTF_8);
    }

    /** State for the Forest Fire module's "FSI alerts" page. */
    static String status(Context c) {
        SharedPreferences p = prefs(c);
        try {
            BeatMap map = map(c);
            FireDuty d = duty(c, map == null ? new BeatMap() : map);
            boolean db = p.getBoolean("dutyFound", false) && profileKey(c).equals(p.getString("dutyFor", ""));
            return new JSONObject().put("area", d.label()).put("placed", d.placed).put("name", LiveService.name(c))
                    .put("post", db ? p.getString("dutyPost", "") : LiveService.designation(c)).put("overlay", android.provider.Settings.canDrawOverlays(c))
                    .put("on", isOn(c)).put("everyMin", p.getInt("everyMin", 5))
                    .put("otherMin", otherMs(p) / 60_000L).put("times", new JSONArray(times(p).labels()))
                    .put("lastOk", p.getLong("lastOk", 0)).put("lastTry", p.getLong("lastTry", 0))
                    .put("error", p.getString("error", "")).put("notifications", canNotify(c)).toString();
        } catch (Exception e) { return "{}"; }
    }

    // ------------------------------------------------------------------ popup and alarm

    private static boolean canNotify(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT < 26) return true;
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        return ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    /** Fires waiting for the popup to be closed, newest first. */
    static JSONArray waiting(Context c) {
        try { return new JSONArray(prefs(c).getString("waiting", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static void closed(Context c) {
        stopAlarm();
        prefs(c).edit().remove("waiting").apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) { nm.cancel(NOTE_ID); nm.cancel(NOTE_ID + 1); }
    }

    /** Shows the popup and starts the siren; false if this phone lets the app show nothing. */
    private static boolean alert(Context c, JSONArray fresh) throws Exception {
        boolean open = MainActivity.visible || FireAlertActivity.visible;
        if (!open && !canNotify(c)) return false;
        JSONArray all = new JSONArray(), old = waiting(c);
        for (int i = 0; i < fresh.length(); i++) all.put(fresh.get(i));
        for (int i = 0; i < old.length() && all.length() < 60; i++) all.put(old.get(i));
        prefs(c).edit().putString("waiting", all.toString()).commit();

        Intent popup = new Intent(c, FireAlertActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (canNotify(c)) notifyFires(c, fresh, popup);
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        // "Display over other apps" allowed: the popup opens while another app is in use too, not only the banner
        boolean over = android.provider.Settings.canDrawOverlays(c) && (km == null || !km.isKeyguardLocked());
        if (open || over) MAIN.post(() -> { try { c.startActivity(popup); } catch (Exception ignored) { } });
        MAIN.post(() -> startAlarm(c));
        return true;
    }

    private static void notifyFires(Context c, JSONArray fresh, Intent popup) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Forest fire alerts", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("New fire points of Amrabad Tiger Reserve on the FSI portal");
            ch.setSound(null, null);          // the siren is played by startAlarm
            ch.enableVibration(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        int n = fresh.length();
        JSONObject f = fresh.optJSONObject(0);
        boolean test = f.optBoolean("test");
        String title = test ? "TEST fire alert" : n == 1 ? "FOREST FIRE: " + f.optString("beat") : "FOREST FIRE: " + n + " new fire points";
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(n, 6); i++) {
            JSONObject x = fresh.optJSONObject(i);
            if (i > 0) text.append('\n');
            text.append(x.optString("beat")).append(", ").append(x.optString("range")).append(" · ")
                    .append(x.optString("date")).append(' ').append(x.optString("time"));
        }
        if (n > 6) text.append("\nand ").append(n - 6).append(" more");
        PendingIntent open = PendingIntent.getActivity(c, 22, popup, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent silence = PendingIntent.getBroadcast(c, 23, new Intent(c, FireWatch.class).setAction(ACTION_SILENCE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c).setPriority(Notification.PRIORITY_MAX);
        b.setSmallIcon(R.drawable.ic_track).setColor(0xFFC62828)
                .setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setWhen(System.currentTimeMillis()).setShowWhen(true)
                .setContentIntent(open).setDeleteIntent(silence)
                // opens by itself over the lock screen; while the phone is in use Android shows it as a banner on top
                .setFullScreenIntent(open, true);
        // a new notification each time: Android opens no popup over the lock screen for a change to one still showing
        int last = prefs(c).getInt("noteId", NOTE_ID), id = last == NOTE_ID ? NOTE_ID + 1 : NOTE_ID;
        nm.cancel(last);
        nm.notify(id, b.build());
        prefs(c).edit().putInt("noteId", id).apply();
    }

    private static MediaPlayer player;
    private static Vibrator vibrator;
    private static final Runnable STOP = FireWatch::stopAlarm;

    /** A siren at the phone's alarm volume (heard in silent mode too), with vibration, played once. */
    @SuppressWarnings("deprecation")
    static void startAlarm(Context c) {
        stopAlarm();
        AudioAttributes attr = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        // the siren the reserve chose, built into the app: a phone may have no alarm tone set
        MediaPlayer m = new MediaPlayer();
        try (AssetFileDescriptor f = c.getResources().openRawResourceFd(R.raw.fire_siren)) {
            m.setAudioAttributes(attr);
            m.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength());
            m.setOnCompletionListener(x -> stopAlarm());   // once only (about 8 seconds)
            m.prepare();
            m.start();
            player = m;
        } catch (Exception e) { m.release(); Log.w("ATRFire", "alarm sound did not start", e); }
        try {
            vibrator = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            long[] pattern = {0, 700, 300};
            if (vibrator != null) {
                if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0), attr);
                else vibrator.vibrate(pattern, 0, attr);
            }
        } catch (Exception ignored) { }
        MAIN.postDelayed(STOP, ALARM_MS);
    }

    static void stopAlarm() {
        if (Looper.myLooper() != Looper.getMainLooper()) { MAIN.post(STOP); return; }
        MAIN.removeCallbacks(STOP);
        if (player != null) { try { player.stop(); } catch (Exception ignored) { } player.release(); player = null; }
        if (vibrator != null) { vibrator.cancel(); vibrator = null; }
    }

    /** "Test alarm" button: the same popup and alarm with a sample point, after 5 seconds (time to lock the phone). */
    static void test(Context context) {
        Context c = context.getApplicationContext();
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wake = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "atrdbms:firetest");
        if (wake != null) wake.acquire(20_000);   // released by its timeout, after the alarm
        MAIN.postDelayed(() -> {
            try {
                String[] now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()).split(" ");
                FirePoints.Fire f = new FirePoints.Fire();
                f.date = now[0]; f.time = now[1]; f.source = "TEST"; f.lat = "16.3800"; f.lon = "78.8300";
                f.division = "Test only"; f.range = "No real fire"; f.beat = "Test alert";
                alert(c, new JSONArray().put(f.json().put("test", true)));
            } catch (Exception ignored) { }
        }, 5_000);
    }
}
