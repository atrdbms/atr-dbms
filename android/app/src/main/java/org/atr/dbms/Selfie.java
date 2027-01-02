package org.atr.dbms;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Selfie when an officer reaches the forest: LiveService calls `ask` when the phone comes from farther away to within 500 m of
 * the compartment boundary, or inside it. A notification (and, where Android allows it, the screen itself) asks; the camera
 * opens only after the officer taps. The photo goes to apps-script/Selfie.gs, also later when there is no internet (Outbox).
 * On only with "selfie": {"on": true, "url": "...", "times": "entry" or "day"} in app-config.json.
 */
final class Selfie {
    private static final String CHANNEL = "forest_selfie";
    private static final int NOTE_ID = 61;
    /** After this the question goes away: the officer is somewhere else by then. */
    static final long VALID_MS = 2 * 3_600_000L;

    private Selfie() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("atr_selfie", Context.MODE_PRIVATE); }

    static void saveConfig(SharedPreferences.Editor e, JSONObject o) {
        String url = o == null ? "" : o.optString("url", "");
        boolean on = o != null && o.optBoolean("on", false) && url.startsWith("https://script.google.com/");
        e.putString("selfieUrl", on ? url : "").putBoolean("selfieDaily", on && "day".equals(o.optString("times", "entry")));
    }

    private static String day(long t) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(new Date(t));
    }

    /** `at` is the position, given only when it is inside the forest: no position outside it is kept or sent. */
    static void ask(Context c, boolean inside, Location at) {
        SharedPreferences live = LiveService.prefs(c), p = prefs(c);
        if (live.getString("selfieUrl", "").isEmpty() || !LiveService.emailVerified(c)) return;
        long now = System.currentTimeMillis();
        if (live.getBoolean("selfieDaily", false) && day(now).equals(p.getString("day", ""))) return;
        try {
            JSONObject o = new JSONObject().put("reached", now).put("inside", inside);
            if (inside && at != null) o.put("lat", at.getLatitude()).put("lon", at.getLongitude()).put("acc", Math.round(at.getAccuracy()));
            p.edit().putString("open", o.toString()).putString("day", day(now)).apply();
        } catch (Exception e) { return; }
        show(c);
    }

    /** The selfie still asked for, or null. */
    static JSONObject open(Context c) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("open", ""));
            return Math.abs(System.currentTimeMillis() - o.getLong("reached")) < VALID_MS ? o : null;
        } catch (Exception e) { return null; }
    }

    static void close(Context c) {
        prefs(c).edit().remove("open").apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTE_ID);
    }

    /** Puts the photo in the line of records to send. False: it could not be saved. */
    static boolean send(Context c, JSONObject asked, byte[] jpeg, long taken) {
        SharedPreferences live = LiveService.prefs(c);
        try {
            JSONObject b = new JSONObject(asked.toString()).put("action", "selfie").put("taken", taken)
                    .put("email", LiveService.email(c)).put("token", live.getString("emailToken", ""))
                    .put("place", LiveService.placeLabel(c)).put("photo", Base64.encodeToString(jpeg, Base64.NO_WRAP));
            return !Outbox.add(c, new JSONObject().put("url", live.getString("selfieUrl", "")).put("method", "POST")
                    .put("title", "Selfie at the forest").put("page", "Forest selfie").put("body", b.toString())).isEmpty();
        } catch (Exception e) { return false; }
    }

    private static void show(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Intent screen = new Intent(c, SelfieActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (nm != null) {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Selfie at the forest", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Asks for a selfie when you reach the forest boundary");
                nm.createNotificationChannel(ch);
            }
            PendingIntent pi = PendingIntent.getActivity(c, 61, screen, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL).setTimeoutAfter(VALID_MS)
                    : new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
            nm.cancel(NOTE_ID);
            nm.notify(NOTE_ID, b.setSmallIcon(R.drawable.ic_track).setColor(0xFF1B5E20)
                    .setContentTitle("You have reached the forest").setContentText("Tap here to take your selfie.")
                    .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(pi).setFullScreenIntent(pi, true).build());
        }
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        boolean over = Settings.canDrawOverlays(c) && (km == null || !km.isKeyguardLocked());
        if (MainActivity.visible || over) try { c.startActivity(screen); } catch (Exception ignored) { }
    }
}
