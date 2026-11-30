package org.atr.dbms;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.Locale;

/**
 * Foreground service that records the patrol track with GPS while the phone is locked
 * or another app is open. Shows a "Patrol tracking" notification while it runs.
 */
public class TrackingService extends Service implements LocationListener {
    public static final String ACTION_START = "org.atr.dbms.START";
    public static final String ACTION_STOP = "org.atr.dbms.STOP";
    private static final String CHANNEL = "patrol_tracking";
    private static final int NOTE_ID = 7;

    private LocationManager lm;
    private PowerManager.WakeLock wake;
    private boolean listening;
    private android.os.HandlerThread gpsThread;   // GPS work off the screen (UI) thread
    private long lastNote;

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, TrackingService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
    }

    public static void stop(Context ctx) {
        TrackStore.get(ctx).setOn(false);
        ctx.stopService(new Intent(ctx, TrackingService.class));
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        TrackStore store = TrackStore.get(this);
        String action = intent == null ? null : intent.getAction();
        // intent == null: Android restarted the service after killing it – resume if still on
        if (ACTION_STOP.equals(action) || (action == null && !store.isOn())) {
            stopTracking();
            return START_NOT_STICKY;
        }
        store.setOn(true);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTE_ID, buildNote(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NOTE_ID, buildNote());
            }
        } catch (Exception e) {
            // e.g. location permission missing – cannot run in the foreground
            store.setStatus("denied");
            store.setOn(false);
            stopSelf();
            return START_NOT_STICKY;
        }
        startListening();
        return START_STICKY;
    }

    private void startListening() {
        if (listening) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            TrackStore.get(this).setStatus("denied");
            return;
        }
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null) return;
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) TrackStore.get(this).setStatus("nogps");
        try {
            if (gpsThread == null) { gpsThread = new android.os.HandlerThread("patrol-gps"); gpsThread.start(); }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000, 3, this, gpsThread.getLooper());
            listening = true;
        } catch (SecurityException | IllegalArgumentException e) {
            TrackStore.get(this).setStatus("nogps");
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && wake == null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "atrdbms:patrol");
            wake.setReferenceCounted(false);
            wake.acquire(14L * 60 * 60 * 1000); // safety limit: 14 hours
        }
    }

    private void stopTracking() {
        TrackStore.get(this).setOn(false);
        if (lm != null && listening) lm.removeUpdates(this);
        listening = false;
        if (gpsThread != null) { gpsThread.quitSafely(); gpsThread = null; }
        if (wake != null && wake.isHeld()) wake.release();
        wake = null;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (lm != null && listening) lm.removeUpdates(this);
        listening = false;
        if (gpsThread != null) { gpsThread.quitSafely(); gpsThread = null; }
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override
    public void onLocationChanged(Location loc) {
        TrackStore store = TrackStore.get(this);
        if (!store.isOn()) return;
        float acc = loc.hasAccuracy() ? loc.getAccuracy() : 999;
        if (store.add(loc.getLatitude(), loc.getLongitude(), acc, System.currentTimeMillis())
                && System.currentTimeMillis() - lastNote > 30_000) {   // refresh the notification at most every 30 s
            lastNote = System.currentTimeMillis();
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTE_ID, buildNote());
        }
    }

    @Override public void onProviderEnabled(String provider) { TrackStore.get(this).setStatus(""); }
    @Override public void onProviderDisabled(String provider) { TrackStore.get(this).setStatus("nogps"); }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

    private Notification buildNote() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Patrol tracking", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shown while the patrol track is being recorded");
            nm.createNotificationChannel(ch);
        }
        TrackStore s = TrackStore.get(this);
        int n = s.size();
        long mins = n > 0 ? (System.currentTimeMillis() - s.startTime()) / 60000 : 0;
        String text = n < 2 ? "Recording… waiting for GPS signal"
                : String.format(Locale.US, "%.2f km · %d h %02d min · %d points", s.km(), mins / 60, mins % 60, n);

        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_track)
                .setContentTitle("Patrol track is recording")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
}
