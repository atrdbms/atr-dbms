package org.atr.dbms;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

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
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;

/**
 * App update from inside the app: "Update now" downloads the new APK (continuing a broken download),
 * checks that it is complete and really is ATR-DBMS, and hands it to Android's installer.
 *
 * Android 12 and newer install it without another question once "install unknown apps" is allowed for
 * ATR-DBMS (asked once); older versions always show their own Update / Cancel screen. The new version
 * replaces the app only: files, records waiting to upload and saved pages are kept by Android.
 */
final class Updater {
    static final String VERSION_URL = MainActivity.HOME + "apk-version.json";
    static final String RELEASES = "https://github.com/atrdbms/atr-dbms/releases/download/";
    static final String BROWSER_URL = MainActivity.HOME + "get-app.html";
    static final String ACTION_STATUS = "org.atr.dbms.UPDATE_STATUS";

    private static final String PREFS = "atr_update", CHANNEL = "app_update";
    private static final long PERMISSION_WAIT_MS = 15 * 60 * 1000L;
    private static final int TRIES = 6;

    /** The screen that started the update, told about the installer's answers. */
    private static Updater current;
    /** The install that is running now; answers about older, given-up ones are not about this update. */
    private static volatile int session = -1;

    private final Activity act;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean resumed, closed, running;
    private boolean askedPermission, confirmShown;
    private JSONObject info;               // the version being installed
    private File readyFile;                // checked file, waiting for the app to be on screen
    private Intent pendingConfirm;         // Android's own Update screen, waiting for the app to be on screen
    private volatile int run;              // raised to cancel; a worker only goes on while its own number is current
    private Thread worker;
    private AlertDialog progress;
    private ProgressBar progressBar;
    private TextView progressText;

    Updater(Activity a) { act = a; current = this; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "update");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    static long versionCode(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return codeOf(p);
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    private static long codeOf(PackageInfo p) { return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode; }

    // ------------------------------------------------------------------ is there a new version?

    /**
     * Some phones close the app when "install unknown apps" is switched on. If that happened a moment
     * ago, carry on with the update the person already asked for. Returns true if it did.
     */
    boolean continueAfterPermission() {
        SharedPreferences p = prefs(act);
        String saved = p.getString("waiting", "");
        long age = System.currentTimeMillis() - p.getLong("waitingSince", 0);
        p.edit().remove("waiting").remove("waitingSince").apply();
        if (saved.isEmpty() || age < 0 || age > PERMISSION_WAIT_MS || !canInstall()) return false;
        try {
            JSONObject o = new JSONObject(saved);
            if (o.optLong("versionCode") <= versionCode(act)) return false;
            start(o);
            return true;
        } catch (Exception e) { return false; }
    }

    /** Looks for a newer version; {@code asked} = the person tapped the Android app button, so always answer. */
    void check(boolean asked) {
        if (running) return;
        new Thread(() -> {
            JSONObject found = null;
            boolean failed = false;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(VERSION_URL + "?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(15000); c.setReadTimeout(15000);
                c.setUseCaches(false);
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream o = new ByteArrayOutputStream();
                    byte[] b = new byte[4096]; int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    found = new JSONObject(new String(o.toByteArray(), StandardCharsets.UTF_8));
                }
            } catch (Exception e) { failed = true; /* offline: check next time */ }
            JSONObject o = found;
            boolean noAnswer = failed;
            if (o != null && o.optLong("versionCode") <= versionCode(act)) removeFiles();   // left from the last update
            ui.post(() -> {
                if (gone() || running) return;
                if (noAnswer) { if (asked) toast("Could not check for an update. Please check the internet connection."); return; }
                if (o.optLong("versionCode") <= versionCode(act)) { if (asked) toast("You already have the latest version of ATR-DBMS."); return; }
                offer(o);
            });
        }, "atr-update-check").start();
    }

    private static boolean usable(JSONObject o) {
        return o.optString("apk").startsWith(RELEASES) && o.optLong("size") > 0
                && o.optString("sha256").toLowerCase(Locale.US).matches("[0-9a-f]{64}");
    }

    private void offer(JSONObject o) {
        boolean direct = usable(o);
        new AlertDialog.Builder(act)
                .setTitle("Update available")
                .setMessage("A new version of the ATR-DBMS app (build " + o.optLong("versionCode") + ") is available"
                        + (direct ? ", " + mb(o.optLong("size")) + " MB" : "") + ". "
                        + "Your details, saved pages and records waiting to upload stay on the phone.")
                .setPositiveButton("Update now", (d, w) -> { if (direct) start(o); else openBrowser(); })
                .setNegativeButton("Later", null)
                .show();
    }

    // ------------------------------------------------------------------ permission, download

    private boolean canInstall() {
        return Build.VERSION.SDK_INT < 26 || act.getPackageManager().canRequestPackageInstalls();
    }

    private void start(JSONObject o) {
        if (running || gone()) return;
        info = o;
        if (!canInstall()) { askPermission(); return; }
        running = true;
        int me = ++run;
        Thread before = worker;
        showProgress();
        worker = new Thread(() -> {
            String error;
            try {
                if (before != null) before.join();              // a cancelled download lets go of the file first
                File f = download(o, me);
                show("Checking the update…", -1);
                error = problemWith(f, o);
                if (error == null) { ui.post(() -> { if (me == run && !gone()) { readyFile = f; installWhenVisible(); } }); return; }
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            } catch (Exception e) {
                error = e instanceof NoSpace ? e.getMessage() : "The download stopped. What is already downloaded is kept, so it continues from there.";
            }
            String msg = error;
            ui.post(() -> { if (me == run && !gone()) { stop(); failed(msg); } });
        }, "atr-update");
        worker.start();
    }

    private void askPermission() {
        new AlertDialog.Builder(act)
                .setTitle("Allow updates once")
                .setMessage("Android needs your permission before ATR-DBMS can install its own updates. "
                        + "On the next screen switch on \"Allow from this source\", then press Back. "
                        + "The update continues by itself, and this is not asked again.")
                .setPositiveButton("Open settings", (d, w) -> {
                    // kept on disk because some phones restart the app when this is switched on
                    prefs(act).edit().putString("waiting", info.toString()).putLong("waitingSince", System.currentTimeMillis()).commit();
                    askedPermission = true;
                    try { act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName()))); }
                    catch (Exception e) { askedPermission = false; openBrowser(); }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private static final class NoSpace extends IOException { NoSpace(String m) { super(m); } }

    /** Downloads the APK, continuing a partly downloaded one; tries again after a dropped connection. */
    private File download(JSONObject o, int me) throws Exception {
        long size = o.getLong("size");
        File done = new File(dir(act), "ATR-DBMS-" + o.getLong("versionCode") + ".apk");
        File part = new File(done.getPath() + ".part");
        File[] old = dir(act).listFiles();
        if (old != null) for (File f : old) if (!f.equals(done) && !f.equals(part)) //noinspection ResultOfMethodCallIgnored
            f.delete();
        if (done.length() == size) return done;
        // the file itself and Android's own copy while installing
        if (dir(act).getUsableSpace() < 2 * size - part.length() + 50L * 1024 * 1024)
            throw new NoSpace("There is not enough free space on the phone. Please free about " + mb(3 * size) + " MB and try again.");
        for (int attempt = 1; ; attempt++) {
            long before = part.length();
            try {
                fetch(o.getString("apk"), part, size, me);
                break;
            } catch (IOException e) {
                if (me != run) throw e;
                if (part.length() > before) attempt = 1;            // moving forward: keep trying
                if (attempt >= TRIES) throw e;
                show("Waiting for the internet…", -1);
                Thread.sleep(3000L * attempt);
                if (me != run) throw e;
            }
        }
        if (!part.renameTo(done)) throw new IOException("could not save");
        return done;
    }

    private void fetch(String url, File part, long size, int me) throws IOException {
        long have = part.length();
        if (have > size) { //noinspection ResultOfMethodCallIgnored
            part.delete(); have = 0; }
        if (have == size) return;
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(20000); c.setReadTimeout(30000);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
            int code = c.getResponseCode();
            if (code != 200 && code != 206) throw new IOException("HTTP " + code);
            if (code == 200) have = 0;                              // the server sent the whole file again
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part, code == 206)) {
                byte[] b = new byte[64 * 1024];
                int n; long shown = 0;
                while ((n = in.read(b)) > 0) {
                    if (me != run) throw new IOException("cancelled");
                    out.write(b, 0, n);
                    have += n;
                    if (have > size) throw new IOException("too long");
                    long now = System.currentTimeMillis();
                    if (now - shown > 250) {
                        shown = now;
                        show("Downloading " + mb(have) + " of " + mb(size) + " MB", (int) (have * 100 / size));
                    }
                }
                out.getFD().sync();
            }
        } finally { c.disconnect(); }
        if (have != size) throw new IOException("incomplete");
    }

    /** Null when the file is complete, is this app, is newer, and carries the same signature; otherwise the reason. */
    private String problemWith(File f, JSONObject o) {
        try {
            if (f.length() != o.getLong("size") || !sha256(f).equalsIgnoreCase(o.getString("sha256")))
                return "The downloaded file is damaged. It was removed. Please try again.";
            PackageManager pm = act.getPackageManager();
            PackageInfo p = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
            if (p == null || !act.getPackageName().equals(p.packageName) || codeOf(p) <= versionCode(act))
                return "The downloaded file is not a newer ATR-DBMS app. It was removed and nothing was installed.";
            // Android refuses a different signature too; checking here gives a clear message before anything starts
            Signature[] mine = pm.getPackageInfo(act.getPackageName(), PackageManager.GET_SIGNATURES).signatures;
            if (p.signatures != null && p.signatures.length > 0
                    && !new HashSet<>(Arrays.asList(p.signatures)).equals(new HashSet<>(Arrays.asList(mine))))
                return "The downloaded file is not signed by ATR-DBMS. It was removed and nothing was installed.";
            return null;
        } catch (Exception e) { return "The downloaded file could not be checked. It was removed. Please try again."; }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[64 * 1024]; int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte x : md.digest()) s.append(String.format(Locale.US, "%02x", x));
        return s.toString();
    }

    // ------------------------------------------------------------------ install

    /** Installing closes the app, so it only happens while the person is looking at the progress box. */
    private void installWhenVisible() {
        if (readyFile == null || !resumed || gone()) return;
        File f = readyFile;
        readyFile = null;
        show("Installing… ATR-DBMS closes for a moment. Open it again from its icon or the notification.", -1);
        new Thread(() -> {
            // let a record that is being uploaded finish first, so that it is not sent twice
            Outbox.pause(90_000);
            try { commit(f); }
            catch (Exception e) {
                Outbox.resume(act);
                ui.post(() -> { stop(); failed("Android could not start the update."); });
            }
        }, "atr-update-install").start();
    }

    private void commit(File f) throws Exception {
        PackageInstaller pi = act.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo s : pi.getMySessions()) {
            try { pi.abandonSession(s.getSessionId()); } catch (Exception ignored) { }
        }
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(act.getPackageName());
        sp.setSize(f.length());
        if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("ATR-DBMS.apk", 0, f.length())) {
                byte[] b = new byte[64 * 1024]; int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                s.fsync(out);
            }
            prefs(act).edit().putLong("installing", info.optLong("versionCode")).commit();
            Intent i = new Intent(act, StatusReceiver.class).setAction(ACTION_STATUS);
            // Android fills in the result, so this one has to be mutable; it can only reach our own receiver
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            IntentSender sender = PendingIntent.getBroadcast(act, 4, i, flags).getIntentSender();
            session = id;
            s.commit(sender);
        } catch (Exception e) {
            try { pi.abandonSession(id); } catch (Exception ignored) { }
            throw e;
        }
    }

    /** Answers from Android's installer. */
    public static final class StatusReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            if (!ACTION_STATUS.equals(i.getAction())) return;
            // starting an update gives up one left from before, and Android reports that as "not installed" too
            if (session != -1 && i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, session) != session) return;
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            Updater u = current;
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                if (u != null && !u.gone()) { u.pendingConfirm = i.getParcelableExtra(Intent.EXTRA_INTENT); u.confirmWhenVisible(); }
                return;
            }
            if (status == PackageInstaller.STATUS_SUCCESS) return;   // the new version is already starting (see installed())
            prefs(c).edit().remove("installing").apply();
            Outbox.resume(c);
            if (u != null && !u.gone()) u.refused(status, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }

    private void confirmWhenVisible() {
        if (pendingConfirm == null || !resumed || gone()) return;
        Intent i = pendingConfirm;
        pendingConfirm = null;
        confirmShown = true;
        try { act.startActivity(i); }
        catch (Exception e) { stop(); Outbox.resume(act); failed("Android could not open its Update screen."); }
    }

    private void refused(int status, String detail) {
        stop();
        String reason = detail == null || detail.isEmpty() ? "" : "\n\nAndroid's answer: " + detail;
        if (detail != null && detail.contains("Self update is blocked")) { selfUpdateBlocked(); return; }
        if (status == PackageInstaller.STATUS_FAILURE_ABORTED && reason.contains("User rejected"))
            failed("Android's install screen was closed before the update was installed. Tap Try again, then choose Update or Install on Android's screen.");
        else if (status == PackageInstaller.STATUS_FAILURE_ABORTED)     // also Android's code for a refusal by the safety check
            failed("Android stopped the update. This can be Google Play Protect or a security setting of the phone." + reason);
        else if (status == PackageInstaller.STATUS_FAILURE_STORAGE) failed("There is not enough free space on the phone to install the update.");
        else if (status == PackageInstaller.STATUS_FAILURE_BLOCKED) failed("This phone blocked the update.");
        else failed("Android did not install the update" + (detail == null || detail.isEmpty() ? "." : " (" + detail + ")."));
    }

    /** Called in the new version right after it replaced the old one. */
    static void installed(Context c) {
        long to = prefs(c).getLong("installing", 0);
        prefs(c).edit().remove("installing").apply();
        File[] old = dir(c).listFiles();
        if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
            f.delete();
        if (to == 0 || versionCode(c) < to) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_HIGH));
            Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 5, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
            b.setSmallIcon(R.drawable.ic_track).setContentTitle("ATR-DBMS is updated").setContentText("Tap to open the new version.")
                    .setContentIntent(pi).setAutoCancel(true);
            nm.notify(7303, b.build());
        } catch (Exception ignored) { /* notifications off */ }
    }

    // ------------------------------------------------------------------ screen

    void onResume() {
        resumed = true;
        if (askedPermission) {
            askedPermission = false;
            prefs(act).edit().remove("waiting").remove("waitingSince").apply();
            if (canInstall()) start(info);
            else toast("The permission is still off, so the update was not started.");
            return;
        }
        if (confirmShown) {
            // back from Android's Update screen: it is installing now (this app is about to be replaced), or it
            // reports that it was cancelled. If neither happens, let the person use the app again.
            confirmShown = false;
            int me = run;
            ui.postDelayed(() -> { if (me == run && running && !gone()) { stop(); Outbox.resume(act); } }, 90_000);
        }
        confirmWhenVisible();
        installWhenVisible();
    }

    void onPause() { resumed = false; }

    void onDestroy() {
        closed = true;
        run++;
        if (progress != null) { try { progress.dismiss(); } catch (Exception ignored) { } progress = null; }
        if (current == this) current = null;
    }

    private boolean gone() { return closed || act.isFinishing(); }

    private void showProgress() {
        int pad = (int) (20 * act.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, 0);
        progressText = new TextView(act);
        progressText.setText("Starting the download…");
        box.addView(progressText);
        progressBar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setIndeterminate(true);
        box.addView(progressBar);
        progress = new AlertDialog.Builder(act).setTitle("Updating ATR-DBMS").setView(box).setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> { run++; stop(); })
                .show();
        if (progress.getWindow() != null) progress.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** percent below 0 = moving bar without a number. */
    private void show(String text, int percent) {
        ui.post(() -> {
            if (progress == null) return;
            progressText.setText(text);
            progressBar.setIndeterminate(percent < 0);
            if (percent >= 0) progressBar.setProgress(percent);
            if (text.startsWith("Installing")) progress.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        });
    }

    private void stop() {
        running = false;
        readyFile = null;
        if (progress != null) { try { progress.dismiss(); } catch (Exception ignored) { } progress = null; }
    }

    private void failed(String why) {
        if (gone()) return;
        JSONObject o = info;
        new AlertDialog.Builder(act)
                .setTitle("Update not installed")
                .setMessage(why + "\n\nThe app you have keeps working.")
                .setPositiveButton("Try again", (d, w) -> start(o))
                .setNeutralButton("Use the browser", (d, w) -> openBrowser())
                .setNegativeButton("Later", null)
                .show();
    }

    /**
     * Samsung's Auto Blocker does not let an app update itself ("Self update is blocked by unknown source
     * package"). Trying again gives the same answer, so this box offers the ways that can work instead.
     */
    private void selfUpdateBlocked() {
        if (gone()) return;
        new AlertDialog.Builder(act)
                .setTitle("Update with the browser")
                .setMessage("This phone does not let apps update themselves. On Samsung phones this is the Auto Blocker setting.\n\n"
                        + "1. Tap \"Use the browser\". When the file has downloaded, open it and choose Update.\n\n"
                        + "2. If the phone blocks that too, open Settings, Security and privacy, Auto Blocker and switch it off. "
                        + "Install the update, then switch Auto Blocker on again.\n\n"
                        + "Do not uninstall ATR-DBMS: records waiting to upload would be lost. The app you have keeps working.")
                .setPositiveButton("Use the browser", (d, w) -> openBrowser())
                .setNeutralButton("Open settings", (d, w) -> openSecuritySettings())
                .setNegativeButton("Later", null)
                .show();
    }

    private void openSecuritySettings() {
        try { act.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
        catch (Exception e) { toast("Open Settings, then Security and privacy, then Auto Blocker"); }
    }

    /** The old way: the browser downloads the file and the person opens it. */
    private void openBrowser() {
        try { act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(BROWSER_URL))); }
        catch (Exception e) { toast("Open " + BROWSER_URL + " in a browser"); }
    }

    private void removeFiles() {
        File[] f = dir(act).listFiles();
        if (f != null) for (File x : f) //noinspection ResultOfMethodCallIgnored
            x.delete();
    }

    private static long mb(long bytes) { return Math.round(bytes / 1048576.0); }

    private void toast(String t) { Toast.makeText(act, t, Toast.LENGTH_LONG).show(); }
}
