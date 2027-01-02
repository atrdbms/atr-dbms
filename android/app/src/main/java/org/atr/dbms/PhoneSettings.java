package org.atr.dbms;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import com.google.android.gms.common.api.ResolvableApiException;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.Priority;

import java.util.Calendar;

/**
 * Location (GPS) on, and battery "Unrestricted" for ATR-DBMS. Android lets no ordinary app change these two by itself,
 * so the app asks with Android's own one-tap boxes when it is opened, and shows a notification while location is off.
 */
final class PhoneSettings {
    static final int REQ_LOCATION = 31;
    static final String EXTRA = "turnOnLocation";
    private static final String CHANNEL = "location_off";
    private static final int NOTE_ID = 9;
    private static final long HOUR = 3_600_000L;

    private PhoneSettings() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("atr_phone", Context.MODE_PRIVATE); }

    static boolean locationOn(Context c) {
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return true;   // nothing to turn on
        if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    private static boolean unrestricted(Context c) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    /** Only for staff registered on this phone who have allowed location to the app; exempt officers need no location. */
    private static boolean registered(Context c) {
        return LiveService.hasProfile(c) && !LiveService.ended(c) && (LiveService.exempt(c) || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED);
    }

    // ------------------------------------------------------------------ boxes, when the app is opened

    /** Asks for one thing at a time: location if it is off, else battery (once a day until it is allowed). */
    static void ask(Activity a, boolean now) {
        Log.i("ATRPhone", "ask: now=" + now + " location=" + locationOn(a) + " registered=" + registered(a));
        if (!registered(a)) return;
        SharedPreferences p = prefs(a);
        long t = System.currentTimeMillis();
        if (!locationOn(a) && !LiveService.exempt(a)) {
            if (!now && t - p.getLong("locationAsked", 0) < 10 * 60_000L) return;
            p.edit().putLong("locationAsked", t).apply();
            askLocation(a);
            return;
        }
        if (unrestricted(a) || t - p.getLong("batteryAsked", 0) < 24 * HOUR) return;
        p.edit().putLong("batteryAsked", t).apply();
        askBattery(a);
    }

    /** Google's box to turn location on; if it does not come (no Google Play services), a box that opens the location settings. */
    private static void askLocation(Activity a) {
        Handler main = new Handler(Looper.getMainLooper());
        boolean[] done = {false};
        Runnable page = () -> {   // Google gave no box, or no answer in 4 seconds
            if (done[0]) return;
            done[0] = true;
            if (!a.isFinishing() && MainActivity.visible && !locationOn(a)) locationPage(a);
        };
        main.postDelayed(page, 4000);
        try {
            LocationRequest r = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, HOUR).build();
            LocationServices.getSettingsClient(a)
                    .checkLocationSettings(new LocationSettingsRequest.Builder().addLocationRequest(r).setAlwaysShow(true).build())
                    .addOnCompleteListener(t -> {
                        Exception e = t.getException();
                        Log.i("ATRPhone", "location box: " + (e == null ? "nothing to change" : e));
                        if (done[0]) return;
                        if (e instanceof ResolvableApiException && !a.isFinishing() && MainActivity.visible) {
                            done[0] = true;
                            try { ((ResolvableApiException) e).startResolutionForResult(a, REQ_LOCATION);
                                // the box covers the app; still in front after a while = it did not open
                                main.postDelayed(() -> { if (MainActivity.visible) stillOff(a); }, 5000);
                                return;
                            }
                            catch (Exception x) { done[0] = false; }
                        }
                        page.run();
                    });
        } catch (Throwable t) { page.run(); }
    }

    /** After Google's box: refused, or closed by itself. */
    static void stillOff(Activity a) {
        if (a.isFinishing() || locationOn(a) || pageOpen) return;
        locationPage(a);
    }

    private static boolean pageOpen;

    private static void locationPage(Activity a) {
        pageOpen = true;
        new AlertDialog.Builder(a).setTitle("Turn on location")
                .setMessage("Location (GPS) is off on this phone. ATR-DBMS needs it to know when you are in the forest. Your location is recorded only there. Switch it on in the next screen.")
                .setOnDismissListener(d -> pageOpen = false)
                .setPositiveButton("Turn on", (d, x) -> open(a, new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)))
                .setNegativeButton("Not now", null).show();
    }

    @SuppressLint("BatteryLife")
    private static void askBattery(Activity a) {
        Uri app = Uri.parse("package:" + a.getPackageName());
        ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
        if (Build.VERSION.SDK_INT >= 28 && am != null && am.isBackgroundRestricted()) {
            // set to "Restricted" by hand: Android's box does not undo that
            new AlertDialog.Builder(a).setTitle("Fire alerts may not come")
                    .setMessage("Battery is set to Restricted for ATR-DBMS on this phone. In the next screen, open Battery and choose Unrestricted.")
                    .setPositiveButton("Open", (d, x) -> open(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)))
                    .setNegativeButton("Not now", null).show();
            return;
        }
        if (BuildConfig.PLAY) {   // Google Play does not allow Android's one-tap battery box for this app
            new AlertDialog.Builder(a).setTitle("Let fire alerts come on time")
                    .setMessage("The phone may stop ATR-DBMS to save battery. In the next screen, open Battery and choose Unrestricted.")
                    .setPositiveButton("Open", (d, x) -> open(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)))
                    .setNegativeButton("Not now", null).show();
            return;
        }
        if (!open(a, new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)))
            open(a, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
    }

    private static boolean open(Activity a, Intent i) {
        try { a.startActivity(i); return true; } catch (ActivityNotFoundException | SecurityException e) { return false; }
    }

    // ------------------------------------------------------------------ notification while location is off

    /** Shows or removes the notification. Called when location is switched, and at every fire check. */
    static void refresh(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        SharedPreferences p = prefs(c);
        if (locationOn(c) || !registered(c) || LiveService.exempt(c)) {
            if (p.contains("noted")) { nm.cancel(NOTE_ID); p.edit().remove("noted").apply(); }
            return;
        }
        long t = System.currentTimeMillis(), last = p.getLong("noted", 0);
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        // sounds again every hour in the day, not at night
        if (last != 0 && (t - last < HOUR || h < 6 || h >= 21)) return;
        p.edit().putLong("noted", t).apply();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Location is off", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Shown while location (GPS) is switched off on this phone");
            nm.createNotificationChannel(ch);
        }
        Intent i = new Intent(c, MainActivity.class).putExtra(EXTRA, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 24, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = "ATR-DBMS cannot see when you are in the forest. Tap here to turn it on.";
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL)
                : new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        nm.cancel(NOTE_ID);   // a new one, so it is heard and seen again
        nm.notify(NOTE_ID, b.setSmallIcon(R.drawable.ic_track).setColor(0xFFC62828)
                .setContentTitle("Location (GPS) is off").setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true).setContentIntent(pi).build());
    }
}
