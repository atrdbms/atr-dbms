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
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Messages from the Admin to all staff (meeting alerts, greetings, notices). Asks the login service (LoginLog.gs, action
 * "notices") every 10 minutes, also when the app is closed. A message this phone has not shown before opens a small
 * popup (NoticeActivity) with one short beep at the phone's notification volume: a silent phone stays silent.
 * An alert to some officers only ("siren": their patrol backup is not received) is given by the login service to their
 * phones alone; it sounds the fire alert's siren once instead of the beep, at the alarm volume, so in silent mode too.
 * Only the Admin can send one; the login service checks that. "notices" in app-config.json has the interval and an off switch.
 */
public class NoticeWatch extends BroadcastReceiver {
    private static final String ACTION_TICK = "org.atr.dbms.NOTICE_TICK";
    private static final String CHANNEL = "admin_message";
    private static final int NOTE_ID = 41;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object CHECK = new Object();

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("atr_notice", Context.MODE_PRIVATE); }
    private static long everyMs(Context c) { return prefs(c).getInt("everyMin", 10) * 60_000L; }

    /** "notices" of app-config.json. */
    static void saveConfig(Context c, JSONObject o) {
        if (o == null) return;
        prefs(c).edit().putBoolean("on", o.optBoolean("on", true))
                .putInt("everyMin", Math.max(5, Math.min(240, o.optInt("everyMinutes", 10)))).apply();
    }

    /** Only the button is shown by this; whether a message may be sent is decided by the login service. */
    static boolean isAdmin(Context c) {
        return FireDuty.isAdmin(LiveService.name(c)) || FireDuty.isAdmin(LiveService.designation(c));
    }

    /** Sets the next check. Safe to call often: a check that is already due soon is not pushed back. */
    static void schedule(Context c) {
        if (LiveService.ended(c)) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long wait = prefs(c).getLong("lastTry", 0) + everyMs(c) - System.currentTimeMillis();
        long at = SystemClock.elapsedRealtime() + Math.max(3_000, Math.min(everyMs(c), wait));
        PendingIntent pi = PendingIntent.getBroadcast(c, 41, new Intent(c, NoticeWatch.class).setAction(ACTION_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
        }
    }

    /** Checks now, unless the last check was less than {@code olderThanMs} ago (the app is opened, a fire check runs). */
    static void checkNow(Context c, long olderThanMs) {
        if (Math.abs(System.currentTimeMillis() - prefs(c).getLong("lastTry", 0)) < olderThanMs) return;
        c.sendBroadcast(new Intent(c, NoticeWatch.class).setAction(ACTION_TICK));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        if (!ACTION_TICK.equals(intent.getAction()) || LiveService.ended(c)) return;
        prefs(c).edit().putLong("lastTry", System.currentTimeMillis()).apply();
        schedule(c);
        if (!prefs(c).getBoolean("on", true)) return;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wake = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "atrdbms:notice");
        if (wake != null) wake.acquire(55_000);
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                int shown = check(c);
                if (shown > 0) SystemClock.sleep(shown == 2 ? FireWatch.ALARM_MS + 500 : 2_000);   // until the siren or beep has sounded
            } catch (Throwable t) {
                Log.w("ATRNotice", "check failed", t);
            } finally {
                if (wake != null && wake.isHeld()) wake.release();
                result.finish();
            }
        }, "atr-notice").start();
    }

    /** 0 = nothing new, 1 = a popup was shown with a beep, 2 = with the siren. */
    private static int check(Context c) throws Exception {
        String url = LiveService.prefs(c).getString("loginUrl", ""), email = LiveService.email(c);
        if (url.isEmpty() || email.isEmpty()) return 0;
        synchronized (CHECK) {
            String t = LiveService.postText(url, new JSONObject().put("action", "notices").put("email", email).toString());
            JSONObject r = t.isEmpty() ? null : new JSONObject(t);
            if (LiveService.endIfTold(c, r)) { MAIN.post(MainActivity::askAgain); return 0; }
            JSONArray list = r == null || !r.optBoolean("ok") ? null : r.optJSONArray("notices");
            if (list == null) return 0;
            return take(c, list);
        }
    }

    private static int take(Context c, JSONArray list) throws Exception {
        SharedPreferences p = prefs(c);
        JSONArray seen = new JSONArray(p.getString("seen", "[]")), waiting = waiting(c);
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        for (int i = 0; i < seen.length(); i++) ids.add(seen.optString(i));
        JSONObject newest = null;
        int fresh = 0;
        boolean siren = false;
        for (int i = 0; i < list.length(); i++) {   // oldest first
            JSONObject n = list.getJSONObject(i);
            if (!ids.add(n.getString("id"))) continue;
            waiting.put(n);
            newest = n;
            fresh++;
            siren |= n.optBoolean("siren");
        }
        if (newest == null) return 0;
        boolean open = MainActivity.visible || NoticeActivity.visible;
        if (!open && !canNotify(c)) return 0;   // nothing can be shown now: try again at the next check
        JSONArray keep = new JSONArray();
        int skip = Math.max(0, ids.size() - 200);
        for (String id : ids) if (skip-- <= 0) keep.put(id);
        p.edit().putString("seen", keep.toString()).putString("waiting", waiting.toString()).commit();

        Intent popup = new Intent(c, NoticeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (canNotify(c)) show(c, newest, fresh, popup);
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        // "Display over other apps" allowed: the popup opens while another app is in use too, not only the banner
        boolean over = android.provider.Settings.canDrawOverlays(c) && (km == null || !km.isKeyguardLocked());
        if (open || over) MAIN.post(() -> { try { c.startActivity(popup); } catch (Exception ignored) { } });
        boolean loud = siren;
        MAIN.post(() -> { if (loud) FireWatch.startAlarm(c); else beep(c); });
        return loud ? 2 : 1;
    }

    private static boolean canNotify(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT < 26) return true;
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        return ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    /** Messages waiting for the popup to be closed, oldest first. */
    static JSONArray waiting(Context c) {
        try { return new JSONArray(prefs(c).getString("waiting", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static void closed(Context c) {
        if (hasSiren(waiting(c))) FireWatch.stopAlarm();   // not for a greeting: a fire siren may be sounding
        prefs(c).edit().remove("waiting").apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) { nm.cancel(NOTE_ID); nm.cancel(NOTE_ID + 1); }
    }

    static boolean hasSiren(JSONArray list) {
        for (int i = 0; i < list.length(); i++) if (list.optJSONObject(i).optBoolean("siren")) return true;
        return false;
    }

    static String icon(JSONObject n) {
        if (n.optBoolean("siren")) return "\uD83D\uDEA8";
        switch (n.optString("type")) {
            case "Meeting": return "\uD83D\uDCC5";
            case "Greeting": return "\uD83C\uDF89";
            case "Important": return "\u2757";
            default: return "\uD83D\uDCE2";
        }
    }

    private static void show(Context c, JSONObject n, int fresh, Intent popup) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Messages from Admin", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Meeting alerts, greetings and notices sent to all staff");
            ch.setSound(null, null);   // the beep is played by beep()
            ch.setVibrationPattern(new long[]{0, 200});
            ch.enableVibration(true);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(c, 42, popup, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c).setPriority(Notification.PRIORITY_MAX).setVibrate(new long[]{0, 200});
        String text = n.optString("text") + (fresh > 1 ? "\n+ " + (fresh - 1) + " more" : "");
        b.setSmallIcon(R.drawable.ic_track).setColor(0xFF1B5E20)
                .setContentTitle(icon(n) + " " + n.optString("title")).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setWhen(System.currentTimeMillis()).setShowWhen(true)
                .setContentIntent(open)
                // opens by itself over the lock screen; while the phone is in use Android shows it as a banner on top
                .setFullScreenIntent(open, true);
        // a new notification each time: Android opens no popup over the lock screen for a change to one still showing
        int last = prefs(c).getInt("noteId", NOTE_ID), id = last == NOTE_ID ? NOTE_ID + 1 : NOTE_ID;
        nm.cancel(last);
        nm.notify(id, b.build());
        prefs(c).edit().putInt("noteId", id).apply();
    }

    /** One short beep at the notification volume. */
    private static void beep(Context c) {
        MediaPlayer m = new MediaPlayer();
        try (AssetFileDescriptor f = c.getResources().openRawResourceFd(R.raw.notice_beep)) {
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            m.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength());
            m.setOnCompletionListener(MediaPlayer::release);
            m.prepare();
            m.start();
        } catch (Exception e) { m.release(); Log.w("ATRNotice", "beep did not sound", e); }
    }
}
