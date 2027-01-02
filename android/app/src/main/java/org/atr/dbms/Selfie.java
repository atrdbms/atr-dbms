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

/**
 * Selfie when an officer reaches the forest: LiveService says on every look whether the phone is inside or outside
 * the compartment boundary. It is asked at every entry, only inside; outside, a question still open goes away (user, 2027-01-03). A notification (and, where Android allows it, the screen itself) asks; the camera
 * opens only after the officer taps. The photo goes to apps-script/Selfie.gs, also later when there is no internet (Outbox).
 * On only with "selfie": {"on": true, "url": "..."} in app-config.json.
 */
final class Selfie {
    private static final String CHANNEL = "forest_selfie";
    private static final int NOTE_ID = 61;
    /** The photo must be taken; after this long the entry is over and the question goes away. */
    static final long VALID_MS = 12 * 3_600_000L;
    private static final long AGAIN_MS = 10 * 60_000L;

    private Selfie() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("atr_selfie", Context.MODE_PRIVATE); }

    static void saveConfig(SharedPreferences.Editor e, JSONObject o) {
        String url = o == null ? "" : o.optString("url", "");
        boolean on = o != null && o.optBoolean("on", false) && url.startsWith("https://script.google.com/");
        e.putString("selfieUrl", on ? url : "");
    }

    /** Asks once for each entry. An entry is new after the phone was over 500 m or 30 minutes outside: at the boundary GPS jumps. */
    static void inside(Context c, Location at) {
        SharedPreferences p = prefs(c);
        p.edit().remove("outAt").apply();
        if (!p.getBoolean("entry", true) || open(c) != null) return;
        if (LiveService.prefs(c).getString("selfieUrl", "").isEmpty() || !LiveService.emailVerified(c)) return;
        long now = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject().put("reached", now).put("inside", true)
                    .put("lat", at.getLatitude()).put("lon", at.getLongitude()).put("acc", Math.round(at.getAccuracy()));
            p.edit().putString("open", o.toString()).putBoolean("entry", false).apply();
        } catch (Exception e) { return; }
        show(c);
    }

    /** The phone is outside the forest: nothing is asked here. A question not answered yet is asked again at the next entry. */
    static void outside(Context c, boolean far) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis(), since = p.getLong("outAt", 0);
        if (since == 0) p.edit().putLong("outAt", since = now).apply();
        boolean waiting = p.contains("open");
        if (waiting || far || Math.abs(now - since) >= 30 * 60_000L) p.edit().putBoolean("entry", true).apply();
        if (!waiting) return;
        close(c);
        SelfieActivity.leave();
    }

    /** The selfie still asked for, or null. */
    static JSONObject open(Context c) {
        try {
            JSONObject o = new JSONObject(prefs(c).getString("open", ""));
            return Math.abs(System.currentTimeMillis() - o.getLong("reached")) < VALID_MS ? o : null;
        } catch (Exception e) { return null; }
    }

    /** The app was opened with the photo still not taken: asks again, at most every 10 minutes, so that the app stays usable. */
    static void remind(android.app.Activity a) {
        long now = System.currentTimeMillis();
        if (Math.abs(now - prefs(a).getLong("shown", 0)) < AGAIN_MS || open(a) == null) return;
        a.startActivity(new Intent(a, SelfieActivity.class));
    }

    /** The question is on the screen now, however it was opened. */
    static void shown(Context c) { prefs(c).edit().putLong("shown", System.currentTimeMillis()).apply(); }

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
                    .put("title", "Identity photo at the forest").put("page", "Forest selfie").put("body", b.toString())).isEmpty();
        } catch (Exception e) { return false; }
    }

    private static void show(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Intent screen = new Intent(c, SelfieActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (nm != null) {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Confirm your identity", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Asks for your photo when you are in the forest");
                nm.createNotificationChannel(ch);
            }
            PendingIntent pi = PendingIntent.getActivity(c, 61, screen, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL).setTimeoutAfter(VALID_MS)
                    : new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
            nm.cancel(NOTE_ID);
            nm.notify(NOTE_ID, b.setSmallIcon(R.drawable.ic_track).setColor(0xFF1B5E20)
                    .setContentTitle("Confirm your identity").setContentText("You have reached the forest. Tap here to take your photo.")
                    .setOngoing(true)
                    .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(pi).setFullScreenIntent(pi, true).build());
        }
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        boolean over = Settings.canDrawOverlays(c) && (km == null || !km.isKeyguardLocked());
        if (MainActivity.visible || over) try { c.startActivity(screen); } catch (Exception ignored) { }
    }
}
