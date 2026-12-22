package org.atr.dbms;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Records that module forms save while the phone is offline (Basecamp report, Civil Works, Water Grid,
 * Tiger Monitoring photos, Employee…). Each one is kept as a file on the phone and sent to the same
 * Google Apps Script address as soon as the internet is back, even if the app is closed
 * (Android JobScheduler with a network condition).
 */
final class Outbox {
    static final int JOB_ID = 7301;
    private static final String CHANNEL = "offline_uploads";
    private static final int MAX_REJECTS = 3;      // the sheet refused it this many times: stop and show it as failed
    private static final AtomicBoolean busy = new AtomicBoolean(false);
    private static volatile boolean paused;

    interface Listener { void changed(int uploadedNow); }
    static volatile Listener listener;

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "outbox");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private static File[] files(Context c) {
        File[] f = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        if (f == null) return new File[0];
        Arrays.sort(f, (a, b) -> a.getName().compareTo(b.getName()));   // oldest first
        return f;
    }

    private static JSONObject read(File f) {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return new JSONObject(new String(o.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) { return null; }
    }

    private static void write(File f, JSONObject o) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        if (!tmp.renameTo(f)) throw new IOException("could not save");
    }

    /** Saves a record to send later. Returns its id, or "" if it could not be saved. */
    static synchronized String add(Context c, JSONObject item) {
        try {
            String url = item.optString("url");
            if (!url.startsWith("https://script.google.com/") && !url.startsWith("https://script.googleusercontent.com/")) return "";
            String id = System.currentTimeMillis() + "-" + Integer.toHexString((int) (Math.random() * 0xffff));
            item.put("id", id);
            item.put("created", System.currentTimeMillis());
            item.put("status", "waiting");
            item.put("attempts", 0);
            write(new File(dir(c), id + ".json"), item);
            schedule(c);
            if (OfflineCache.anyNetwork(c)) flushAsync(c);
            return id;
        } catch (Exception e) { return ""; }
    }

    static int pending(Context c) {
        int n = 0;
        for (File f : files(c)) { JSONObject o = read(f); if (o != null && !"failed".equals(o.optString("status"))) n++; }
        return n;
    }

    static int failed(Context c) {
        int n = 0;
        for (File f : files(c)) { JSONObject o = read(f); if (o != null && "failed".equals(o.optString("status"))) n++; }
        return n;
    }

    /** Short list for the "Offline records" dialog (no record bodies). */
    static List<JSONObject> summary(Context c) {
        List<JSONObject> out = new ArrayList<>();
        for (File f : files(c)) {
            JSONObject o = read(f);
            if (o == null) continue;
            try {
                out.add(new JSONObject().put("id", o.optString("id")).put("title", o.optString("title"))
                        .put("page", o.optString("page")).put("created", o.optLong("created"))
                        .put("status", o.optString("status")).put("error", o.optString("error"))
                        .put("attempts", o.optInt("attempts")));
            } catch (Exception ignored) { }
        }
        return out;
    }

    static synchronized void removeFailed(Context c) {
        for (File f : files(c)) { JSONObject o = read(f); if (o != null && "failed".equals(o.optString("status"))) //noinspection ResultOfMethodCallIgnored
            f.delete(); }
    }

    /** Failed records are tried again (e.g. after the Apps Script was fixed). */
    static synchronized void retryFailed(Context c) {
        for (File f : files(c)) {
            JSONObject o = read(f);
            if (o == null || !"failed".equals(o.optString("status"))) continue;
            try { o.put("status", "waiting"); o.put("attempts", 0); write(f, o); } catch (Exception ignored) { }
        }
    }

    // ------------------------------------------------------------------ sending

    static void schedule(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, OutboxJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build();
            js.schedule(job);
        } catch (Exception ignored) { }
    }

    static void flushAsync(Context c) {
        Context app = c.getApplicationContext();
        new Thread(() -> flush(app), "atr-outbox").start();
    }

    /** Before the app replaces itself: waits for a running upload to finish and holds back new ones. */
    static void pause(long maxWaitMs) {
        long end = System.currentTimeMillis() + maxWaitMs;
        while (!(paused = busy.compareAndSet(false, true)) && System.currentTimeMillis() < end) {
            try { Thread.sleep(200); } catch (InterruptedException e) { return; }
        }
    }

    /** The update did not happen: uploads go on. */
    static void resume(Context c) {
        if (!paused) return;
        paused = false;
        busy.set(false);
        flushAsync(c);
    }

    /** Result of a flush: true if records are still waiting because the network failed. */
    static boolean flush(Context c) {
        if (!busy.compareAndSet(false, true)) return true;
        int sent = 0, refused = 0;
        boolean networkFailed = false;
        String lastError = "";
        try {
            for (File f : files(c)) {
                JSONObject o = read(f);
                if (o == null) { //noinspection ResultOfMethodCallIgnored
                    f.delete(); continue; }
                if ("failed".equals(o.optString("status"))) continue;
                String result = send(o);
                if (result == null) {                       // accepted by the sheet
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                    sent++;
                } else if (result.startsWith("NET:")) {      // no connection: try again later, keep the order
                    networkFailed = true;
                    break;
                } else {                                     // the sheet answered with an error
                    int a = o.optInt("attempts") + 1;
                    o.put("attempts", a);
                    o.put("error", result);
                    if (a >= MAX_REJECTS) { o.put("status", "failed"); refused++; lastError = result; }
                    write(f, o);
                }
            }
        } catch (Exception ignored) {
        } finally {
            busy.set(false);
        }
        if (sent > 0 || refused > 0) notifyResult(c, sent, refused, lastError);
        Listener l = listener;
        if (l != null) l.changed(sent);
        return networkFailed;
    }

    /** Sends one record. Returns null when accepted, "NET:…" for a connection problem, otherwise the sheet's error. */
    private static String send(JSONObject o) {
        String url = o.optString("url");
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(90000);
            c.setRequestMethod(o.optString("method", "POST"));
            c.setDoOutput(true);
            String ct = o.optString("contentType", "");
            c.setRequestProperty("Content-Type", ct.isEmpty() ? "text/plain;charset=utf-8" : ct);
            try (OutputStream out = c.getOutputStream()) { out.write(o.optString("body").getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode();
            String text;
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                HttpURLConnection g = (HttpURLConnection) new URL(loc).openConnection();
                g.setConnectTimeout(20000); g.setReadTimeout(60000);
                code = g.getResponseCode();
                text = readText(code >= 400 ? g.getErrorStream() : g.getInputStream());
            } else {
                text = readText(code >= 400 ? c.getErrorStream() : c.getInputStream());
            }
            if (code >= 500) return "NET:server " + code;
            if (code >= 400) return "Server error " + code;
            return judge(text);
        } catch (IOException e) {
            return "NET:" + e.getMessage();
        } catch (Exception e) {
            return "Not sent: " + e.getMessage();
        }
    }

    /** Reads the Apps Script answer the same way the module pages do ({ok:false,error:…} means refused). */
    static String judge(String text) {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("{")) {
            try {
                JSONObject j = new JSONObject(t);
                if (j.optBoolean("auth")) return "Sign-in expired: " + j.optString("error", "please sign in again");
                if (j.has("ok") && !j.optBoolean("ok")) return j.optString("error", "The sheet did not accept the record");
                Object err = j.opt("error");
                if (err != null && err != JSONObject.NULL && !String.valueOf(err).isEmpty() && !"false".equals(String.valueOf(err)))
                    return j.optString("message", String.valueOf(err));
                return null;
            } catch (Exception e) { return null; }
        }
        if (t.startsWith("[")) return null;
        if (t.contains("<title>Error</title>") || t.contains("Script function not found")) return "The Google script returned an error";
        return null;
    }

    private static String readText(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void notifyResult(Context c, int sent, int refused, String error) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Offline record uploads", NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent open = new Intent(c, MainActivity.class).putExtra("showOutbox", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            String title, text;
            if (refused > 0) {
                title = refused + (refused == 1 ? " offline record was" : " offline records were") + " not accepted";
                text = (sent > 0 ? sent + " uploaded. " : "") + "Reason: " + error + ". Open ATR-DBMS to see it.";
            } else {
                title = sent + (sent == 1 ? " offline record uploaded" : " offline records uploaded");
                text = "Saved while offline, now sent to the Google Sheet.";
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            b.setSmallIcon(R.drawable.ic_track).setContentTitle(title).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi).setAutoCancel(true);
            nm.notify(7302, b.build());
        } catch (Exception ignored) { /* notifications off */ }
    }

    static JSONArray summaryJson(Context c) {
        JSONArray a = new JSONArray();
        for (JSONObject o : summary(c)) a.put(o);
        return a;
    }
}
