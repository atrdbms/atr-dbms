package org.atr.dbms;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;

/**
 * ATR-DBMS app: opens the ATR DBMS dashboard and every module (Basecamp, M-STrIPES, Tiger
 * Monitoring, Water Grid, Forest Fire, TCF, RoFR, Civil Works, Employee Database) inside the app,
 * and gives the Basecamp "Add Report" form GPS patrol tracking that keeps running in the background.
 */
public class MainActivity extends Activity {
    static final String HOME = "https://atrdbms.github.io/atr-dbms/";
    static final String OWN_HOST = "atrdbms.github.io";

    private PickedZip pickedZip;
    private static final int REQ_FILE = 11, REQ_CAMERA_FILE = 12, REQ_ACCOUNT = 13;
    // Gmail picked from the Google accounts signed in on this phone (needs no emailed code)
    private android.widget.EditText pickMailField;
    private String pickedAccount = "";
    private static final int PERM_TRACK = 21, PERM_GEO = 22, PERM_CAMERA = 23, PERM_CAMERA_FILE = 24, PERM_LIVE = 25, PERM_BG = 26;

    private WebView web;
    private ProgressBar bar;
    /** Back and Home, on every page except the dashboard itself. */
    private View nav;
    private boolean goingHome;
    private String failedUrl = "";
    private volatile String currentHost = OWN_HOST;
    /** The app is on the screen: a fire alert may open its popup directly. */
    static volatile boolean visible;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private ValueCallback<Uri[]> fileCallback;
    private Uri cameraUri;
    private WebChromeClient.FileChooserParams pendingChooser;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private PermissionRequest pendingMediaRequest;
    private boolean pendingTrackResume;

    // offline: saved copies of pages/data/map tiles, and records waiting to upload
    private OfflineCache cache;
    private String shim;
    private android.net.ConnectivityManager.NetworkCallback netCallback;
    private WebView prefetchView;
    private volatile String prefetchHost = "";
    private Updater updater;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        pickedZip = new PickedZip(this);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor("#1b5e20"));

        android.widget.LinearLayout root = new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        nav = navBar();
        root.addView(nav);
        FrameLayout page = new FrameLayout(this);
        root.addView(page, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        web = new WebView(this);
        page.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 8);
        page.addView(bar, lp);
        setContentView(root);
        if (BuildConfig.PLAY && Build.VERSION.SDK_INT >= 35) {
            // made for Android 16: the app is drawn behind the status bar, the navigation bar and the keyboard
            root.setBackgroundColor(Color.parseColor("#1b5e20"));
            root.setOnApplyWindowInsetsListener((v, in) -> {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return android.view.WindowInsets.CONSUMED;
            });
        }

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false); // target=_blank links open in this same window
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " ATR-DBMS-App/" + BuildConfigVersion.name(this));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        cache = OfflineCache.get(this);
        shim = loadAsset("offline-shim.js");
        web.addJavascriptInterface(new Bridge(), "ATRApp");
        web.addJavascriptInterface(new OfflineBridge(() -> currentHost, true), "ATROffline");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, ua, disposition, mime, length) -> download(url, ua, disposition, mime));

        if (saved != null) web.restoreState(saved);
        else web.loadUrl(startPage(getIntent(), HOME));
        FireWatch.schedule(this);
        NoticeWatch.schedule(this);

        // tracking was on when the app was closed: keep it running
        // patrol track was removed from Basecamp (30 Nov 2026): stop one left running by an older build
        if (TrackStore.get(this).isOn()) { TrackingService.stop(this); TrackStore.get(this).clear(); }

        // employee live record: ask name, designation, mobile number and Gmail the first time
        // (Gmail confirmed by an emailed code), then record the location hourly inside the forest
        if (!LiveService.hasProfile(this) || getIntent().getBooleanExtra("editProfile", false)) showProfileDialog();
        else {
            requestLivePermissions();
            if (saved == null) {
                // phones registered before the place of working was asked: ask once, it can be cancelled
                if (OfflineCache.online(this) && LiveService.emailVerified(this) && !LiveService.mobile(this).isEmpty()
                        && !LiveService.prefs(this).contains("place") && !LiveService.prefs(this).getBoolean("placeAsked", false)) {
                    LiveService.prefs(this).edit().putBoolean("placeAsked", true).apply();
                    showProfileDialog();
                }
                checkLoginProfile();
            }
        }
        updater = new Updater(this);
        ui.postDelayed(() -> {
            if (isFinishing()) return;
            if (!updater.continueAfterPermission() && saved == null) updater.check(false);
        }, 4000);
        startOffline();
        if (getIntent().getBooleanExtra("showOutbox", false)) ui.postDelayed(this::showOutboxDialog, 800);
    }

    // ------------------------------------------------------------------ offline support

    private String loadAsset(String name) {
        try (java.io.InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return new String(o.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    private void startOffline() {
        Outbox.listener = uploaded -> ui.post(() -> {
            if (isFinishing()) return;
            web.evaluateJavascript("window.__atrOutboxChanged&&window.__atrOutboxChanged(" + uploaded + ")", null);
            if (uploaded > 0) toast(uploaded + (uploaded == 1 ? " offline record uploaded" : " offline records uploaded"));
        });
        // internet back: send the waiting records and refresh the badge
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCallback = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) { Outbox.flushAsync(MainActivity.this); refreshBadge(); }
                @Override public void onLost(android.net.Network n) { refreshBadge(); }
                @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities c) {
                    if (c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        Outbox.flushAsync(MainActivity.this);
                        ui.postDelayed(MainActivity.this::prefetchModules, 5000);   // finish saving modules if it was cut off
                    }
                    refreshBadge();
                }
            };
            if (cm != null) cm.registerDefaultNetworkCallback(netCallback);
        } catch (Exception ignored) { netCallback = null; }
        new Thread(() -> {
            if (Outbox.pending(this) > 0) { Outbox.schedule(this); Outbox.flush(this); }
            cache.trim();
        }, "atr-offline-start").start();
    }

    // ------------------------------------------------------------------ GPS for pages (offline-safe)

    private final Map<Integer, android.location.LocationListener> geoWatches = new HashMap<>();

    @SuppressLint("MissingPermission")
    private void startNativeGeo(int id) {
        if (isFinishing() || geoWatches.containsKey(id) || !hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) return;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null) { geoError(id, 2, "Location is not available on this phone."); return; }
        boolean gpsOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        boolean netOn = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        if (!gpsOn && !netOn) { geoError(id, 2, "Location (GPS) is off. Turn it on in the phone settings."); return; }
        android.location.LocationListener l = new android.location.LocationListener() {
            @Override public void onLocationChanged(android.location.Location loc) { geoSend(id, loc); }
            @Override public void onStatusChanged(String p, int st, Bundle b) { }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) {
                if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                    geoError(id, 2, "Location (GPS) was turned off.");
            }
        };
        geoWatches.put(id, l);
        try {
            // a recent fix shows straight away; GPS satellites keep it updated (no internet needed)
            android.location.Location best = null;
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    android.location.Location k = lm.getLastKnownLocation(p);
                    if (k != null && (best == null || k.getTime() > best.getTime())) best = k;
                } catch (Exception ignored) { }
            }
            if (best != null && System.currentTimeMillis() - best.getTime() < 5 * 60 * 1000) geoSend(id, best);
            if (gpsOn) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, l, Looper.getMainLooper());
            if (netOn) lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 0, l, Looper.getMainLooper());
        } catch (Exception e) {
            geoWatches.remove(id);
            geoError(id, 2, "Location is not available right now.");
        }
    }

    private android.location.Location lastGpsFix;

    private void geoSend(int id, android.location.Location loc) {
        if (!geoWatches.containsKey(id)) return;
        // network (cell/Wi-Fi) fixes are rough: don't let one replace a recent GPS fix
        if (!LocationManager.GPS_PROVIDER.equals(loc.getProvider()) && lastGpsFix != null
                && loc.getTime() - lastGpsFix.getTime() < 20000 && loc.getAccuracy() > lastGpsFix.getAccuracy()) return;
        if (LocationManager.GPS_PROVIDER.equals(loc.getProvider())) lastGpsFix = loc;
        String js = String.format(java.util.Locale.US, "window.__atrGeo&&window.__atrGeo(%d,%.7f,%.7f,%.1f,%s,%s,%s,%d)",
                id, loc.getLatitude(), loc.getLongitude(), loc.hasAccuracy() ? loc.getAccuracy() : 50f,
                loc.hasAltitude() ? String.format(java.util.Locale.US, "%.1f", loc.getAltitude()) : "null",
                loc.hasSpeed() ? String.format(java.util.Locale.US, "%.2f", loc.getSpeed()) : "null",
                loc.hasBearing() ? String.format(java.util.Locale.US, "%.1f", loc.getBearing()) : "null",
                loc.getTime());
        web.evaluateJavascript(js, null);
    }

    private void geoError(int id, int code, String msg) {
        web.evaluateJavascript("window.__atrGeoErr&&window.__atrGeoErr(" + id + "," + code + "," + jsString(msg) + ")", null);
    }

    private void stopNativeGeo(int id) {
        android.location.LocationListener l = geoWatches.remove(id);
        if (l == null) return;
        try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(l); } catch (Exception ignored) { }
    }

    private void stopAllNativeGeo() {
        for (Integer id : new ArrayList<>(geoWatches.keySet())) stopNativeGeo(id);
    }

    private long lastBadge;

    private void refreshBadge() {
        long now = System.currentTimeMillis();
        if (now - lastBadge < 1500) return;
        lastBadge = now;
        ui.post(() -> { if (!isFinishing()) web.evaluateJavascript("window.__atrOutboxChanged&&window.__atrOutboxChanged(0)", null); });
    }

    /** JavaScript interface window.ATROffline, used by offline-shim.js on ATR pages. */
    private class OfflineBridge {
        private final java.util.function.Supplier<String> host;
        private final boolean mainView;
        OfflineBridge(java.util.function.Supplier<String> host) { this(host, false); }
        OfflineBridge(java.util.function.Supplier<String> host, boolean mainView) { this.host = host; this.mainView = mainView; }
        private boolean allowed() { return OWN_HOST.equalsIgnoreCase(host.get()); }

        /** Location straight from the phone's GPS (works with no internet); false = page uses the WebView's own. */
        @JavascriptInterface public boolean geoAvailable() { return mainView && allowed() && hasPerm(Manifest.permission.ACCESS_FINE_LOCATION); }
        @JavascriptInterface public void geoStart(int id) { if (mainView && allowed()) ui.post(() -> startNativeGeo(id)); }
        @JavascriptInterface public void geoStop(int id) { ui.post(() -> stopNativeGeo(id)); }

        @JavascriptInterface public boolean isOffline() { return !OfflineCache.online(MainActivity.this); }
        @JavascriptInterface public String cacheGet(String key) { return allowed() && key != null ? cache.getText(key) : null; }
        @JavascriptInterface public void cachePut(String key, String text) { if (allowed() && key != null) cache.putText(key, text); }
        /** True if a copy of this address is saved on the phone (used by pages to show what works offline). */
        @JavascriptInterface public boolean hasCopy(String url) { return allowed() && url != null && (cache.has(url) || cache.inBundle(url)); }
        /** When the data last given to a page for this address was saved, in ms; 0 if it came fresh from the internet. */
        @JavascriptInterface public String savedAt(String url) { return allowed() && url != null ? String.valueOf(cache.savedAt(url)) : "0"; }
        @JavascriptInterface public int pending() { return allowed() ? Outbox.pending(MainActivity.this) : 0; }
        @JavascriptInterface public int failed() { return allowed() ? Outbox.failed(MainActivity.this) : 0; }

        /** Keeps a record the page could not send; returns its id ("" if not kept). */
        @JavascriptInterface public String queue(String json) {
            if (!allowed() || json == null) return "";
            try {
                String id = Outbox.add(MainActivity.this, new JSONObject(json));
                if (!id.isEmpty()) ui.post(() -> toast("No internet: record saved on this phone. It uploads automatically when the internet is back."));
                return id;
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface public void showQueue() { if (allowed()) ui.post(MainActivity.this::showOutboxDialog); }
    }

    /** List of records saved offline, with Upload now / Try failed again / Remove failed. */
    private void showOutboxDialog() {
        if (isFinishing()) return;
        new Thread(() -> {
            List<JSONObject> items = Outbox.summary(this);
            long bytes = cache.sizeBytes();
            ui.post(() -> {
                if (isFinishing()) return;
                StringBuilder b = new StringBuilder();
                int failed = 0;
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH);
                for (JSONObject o : items) {
                    boolean bad = "failed".equals(o.optString("status"));
                    if (bad) failed++;
                    String title = o.optString("title");
                    if (title.isEmpty()) title = Uri.parse(o.optString("page")).getPath();
                    b.append(bad ? "⚠ " : "⬆ ").append(title).append(" · ").append(f.format(new java.util.Date(o.optLong("created"))));
                    if (bad) b.append("\n    Not accepted: ").append(o.optString("error"));
                    else if (!o.optString("error").isEmpty()) b.append("\n    Last try: ").append(o.optString("error"));
                    b.append("\n\n");
                }
                String net = OfflineCache.online(this) ? "Internet: connected" : "Internet: not available";
                String msg = (items.isEmpty() ? "No records are waiting. Everything saved offline has been uploaded.\n\n" : b.toString())
                        + net + "\nSaved for offline use on this phone: " + (bytes / (1024 * 1024)) + " MB "
                        + "(pages, sheet data and the map areas you have viewed)."
                        + (prefetchView != null ? "\nSaving modules for offline use now: " + (prefetchStep + 1) + " of " + prefetchTotal + "." : "");
                final int nFailed = failed;
                AlertDialog.Builder d = new AlertDialog.Builder(this)
                        .setTitle(items.isEmpty() ? "Offline records" : items.size() + (items.size() == 1 ? " offline record" : " offline records"))
                        .setMessage(msg)
                        .setNegativeButton("Close", null);
                if (items.size() > nFailed) d.setPositiveButton("Upload now", (x, w) -> {
                    if (!OfflineCache.anyNetwork(this)) { toast("No internet yet. Records upload by themselves when it is back."); return; }
                    toast("Uploading…");
                    Outbox.flushAsync(this);
                });
                else if (nFailed > 0) d.setPositiveButton("Try again", (x, w) -> {
                    new Thread(() -> { Outbox.retryFailed(this); Outbox.flush(this); }).start();
                    toast("Trying again…");
                });
                if (nFailed > 0) d.setNeutralButton("Remove failed", (x, w) -> new AlertDialog.Builder(this)
                        .setTitle("Remove " + nFailed + (nFailed == 1 ? " record?" : " records?"))
                        .setMessage("These records were not accepted by the Google Sheet and will be deleted from this phone. Enter them again in the module if needed.")
                        .setPositiveButton("Remove", (y, z) -> new Thread(() -> {
                            Outbox.removeFailed(this);
                            refreshBadge();
                        }).start())
                        .setNegativeButton("Cancel", null).show());
                d.show();
            });
        }).start();
    }

    /**
     * Once a day, when online, opens every module in a hidden view so its pages, scripts and sheet data
     * are saved on the phone, and work offline even if they were not opened recently.
     */
    private void prefetchModules() {
        SharedPreferences sp = getSharedPreferences("atr", MODE_PRIVATE);
        // a new app version saves every module again at once (it may save more than the old one did)
        String ver = BuildConfigVersion.name(this);
        if (!ver.equals(sp.getString("prefetchVer", ""))) sp.edit().putLong("prefetchAt", 0).putString("prefetchVer", ver).apply();
        long last = sp.getLong("prefetchAt", 0);
        if (prefetchView != null || System.currentTimeMillis() - last < 20L * 3600 * 1000 || !OfflineCache.online(this)) return;
        String now = web.getUrl();
        if (now == null || !now.startsWith(HOME)) return;
        web.evaluateJavascript("(function(){try{var s={};[].forEach.call(document.querySelectorAll('a[href]'),function(a){"
                + "var h=a.href.split('#')[0];if(h.indexOf('https://" + OWN_HOST + "/')===0&&h!=='" + HOME + "'&&h.indexOf('?')<0&&!/\\.(apk|pdf|zip|kml|xlsx?)$/i.test(h))s[h]=1});"
                + "return Object.keys(s).slice(0,30)}catch(e){return[]}})()", v -> {
            try {
                org.json.JSONArray a = new org.json.JSONArray(v);
                if (a.length() == 0) return;
                List<String> urls = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) urls.add(a.getString(i));
                // modules already saved in an earlier, interrupted run are done first only if missing
                List<String> todo = new ArrayList<>();
                for (String u : urls) if (!cache.has(u)) todo.add(u);
                for (String u : urls) if (cache.has(u)) todo.add(u);
                prefetchTotal = urls.size();
                // also every file of each module (boundary layers, beat lists…) that pages load only on demand
                new Thread(() -> {
                    for (String u : urls) { if (!OfflineCache.online(this)) break; cache.saveSite(u, "atrdbms"); }
                }, "atr-save-sites").start();
                toast("Saving all modules on this phone for offline use. Keep the app open for a few minutes.");
                runPrefetch(todo, 0);
            } catch (Exception ignored) { }
        });
    }

    private int prefetchTotal, prefetchStep;
    private List<String> prefetchQueue;
    private Runnable prefetchNext;

    @SuppressLint("SetJavaScriptEnabled")
    private void runPrefetch(List<String> urls, int i) {
        if (isFinishing()) return;
        if (prefetchNext != null) ui.removeCallbacks(prefetchNext);
        if (i >= urls.size()) {
            // finished every module: next full run tomorrow
            getSharedPreferences("atr", MODE_PRIVATE).edit().putLong("prefetchAt", System.currentTimeMillis()).apply();
            endPrefetch();
            toast("All modules are saved on this phone and will open offline.");
            return;
        }
        if (!OfflineCache.online(this)) { endPrefetch(); return; }   // stopped: continues next time online
        prefetchStep = i;
        prefetchQueue = urls;
        if (prefetchView == null) {
            prefetchView = new WebView(this);
            WebSettings s = prefetchView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setUserAgentString(web.getSettings().getUserAgentString());
            prefetchView.addJavascriptInterface(new OfflineBridge(() -> prefetchHost), "ATROffline");
            prefetchView.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onJsAlert(WebView v, String u, String m, android.webkit.JsResult r) { r.cancel(); return true; }
                @Override public boolean onJsConfirm(WebView v, String u, String m, android.webkit.JsResult r) { r.cancel(); return true; }
                @Override public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback cb) { cb.invoke(o, false, false); }
            });
            prefetchView.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !isOwn(r.getUrl()); }
                @Override public void onPageStarted(WebView v, String url, Bitmap fav) {
                    Uri u = Uri.parse(url); prefetchHost = u.getHost() == null ? "" : u.getHost();
                }
                @Override public void onPageFinished(WebView v, String url) {
                    // also save the module's own sub-pages (e.g. Forest Area: encroachment/, rf-blocks/, topo-maps/)
                    Uri pu = Uri.parse(url);
                    List<String> seg = pu.getPathSegments();
                    if (isOwn(pu) && seg != null && !seg.isEmpty() && prefetchQueue != null) {
                        String root = "https://" + OWN_HOST + "/" + seg.get(0) + "/";
                        v.evaluateJavascript("(function(){var s={};[].forEach.call(document.querySelectorAll('a[href]'),function(a){"
                                + "var h=a.href.split('#')[0].split('?')[0];if(h.indexOf(" + jsString(root) + ")===0&&/\\/$/.test(h))s[h]=1});"
                                + "return Object.keys(s).slice(0,10)})()", r -> {
                            try {
                                org.json.JSONArray a = new org.json.JSONArray(r);
                                List<String> q = prefetchQueue;
                                for (int k = 0; q != null && k < a.length() && q.size() < 60; k++) {
                                    String h = a.getString(k);
                                    if (!q.contains(h)) { q.add(h); prefetchTotal = q.size(); }
                                }
                            } catch (Exception ignored) { }
                        });
                    }
                    // page loaded: give its scripts a few seconds to read their sheet data, then the next module
                    if (prefetchNext != null) { ui.removeCallbacks(prefetchNext); ui.postDelayed(prefetchNext, 8000); }
                }
                @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                    return cache.intercept(r, OWN_HOST, shim);
                }
            });
            ((ViewGroup) web.getParent()).addView(prefetchView, 0, new FrameLayout.LayoutParams(720, 1280));
            prefetchView.setVisibility(View.INVISIBLE);
        }
        prefetchNext = () -> runPrefetch(urls, i + 1);
        prefetchView.loadUrl(urls.get(i));
        ui.postDelayed(prefetchNext, 40000);   // slow connection: move on after 40 s at most
    }

    private void endPrefetch() {
        if (prefetchNext != null) { ui.removeCallbacks(prefetchNext); prefetchNext = null; }
        if (prefetchView == null) return;
        try {
            ((ViewGroup) prefetchView.getParent()).removeView(prefetchView);
            prefetchView.destroy();
        } catch (Exception ignored) { }
        prefetchView = null;
    }

    @Override
    protected void onDestroy() {
        Outbox.listener = null;
        updater.onDestroy();
        stopAllNativeGeo();
        endPrefetch();
        if (netCallback != null) {
            try { ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCallback); }
            catch (Exception ignored) { }
        }
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra("editProfile", false)) showProfileDialog();
        if (intent.getBooleanExtra("showOutbox", false)) showOutboxDialog();
        String page = startPage(intent, null);
        if (page != null) web.loadUrl(page);
    }

    /** Page asked for by a popup: a point in the Geo Tracker, the FSI alerts page, or the upload of the patrol backup. */
    private static String startPage(Intent i, String otherwise) {
        String to = i.getStringExtra("goTo"), name = i.getStringExtra("goToName");
        if (to != null && to.matches("-?\\d{1,3}(\\.\\d+)?,-?\\d{1,3}(\\.\\d+)?"))
            return HOME + "#map?to=" + to + (name == null ? "" : "&name=" + Uri.encode(name));
        if (i.getBooleanExtra("openUpload", false)) return HOME + "#upload";
        return i.getBooleanExtra("openFire", false) ? FireWatch.PAGE : otherwise;
    }

    // ------------------------------------------------------------------ employee live record

    private static final String[] DESIGNATIONS = {
            "Field Director", "Deputy Director", "FDO", "FRO", "DyRO", "FSO", "FBO", "ABO",
            "Basecamp watcher", "Animal Tracker", "Protection watcher", "Tiger Tracker", "Driver", "Office staff"};

    /** Existing users: ask for mobile + Gmail once the login service is set up; verified users: log this app start. */
    private void checkLoginProfile() {
        // already known that verification is on: ask straight away, even offline (mandatory)
        if (!LiveService.prefs(this).getString("loginUrl", "").isEmpty()
                && (!LiveService.emailVerified(this) || LiveService.mobile(this).isEmpty())) {
            showProfileDialog();
            return;
        }
        new Thread(() -> {
            LiveService.loadConfig(this);
            String url = LiveService.prefs(this).getString("loginUrl", "");
            if (url.isEmpty()) return;
            if (!LiveService.emailVerified(this) || LiveService.mobile(this).isEmpty()) {
                ui.post(() -> { if (!isFinishing()) showProfileDialog(); });
                return;
            }
            try {
                JSONObject body = loginBody("login");
                body.put("token", LiveService.prefs(this).getString("emailToken", ""));
                JSONObject r = new JSONObject(LiveService.postText(url, body.toString()));
                if (r.optBoolean("reverify")) {
                    if (!LiveService.endIfTold(this, r)) LiveService.prefs(this).edit().remove("emailToken").apply();
                    ui.post(() -> { if (isFinishing()) return; if (LiveService.ended(this)) askIfEnded(); else showProfileDialog(); });
                } else if (r.optBoolean("ok")) ui.post(() -> { if (!isFinishing()) takeCorrection(r); });
            } catch (Exception ignored) { /* offline: not logged this time */ }
        }).start();
    }

    /** The office corrected the name or designation in the Users tab of the Login Log, in the row with this Gmail and
     *  mobile number: use it on this phone. The Gmail and mobile number stay. */
    private void takeCorrection(JSONObject r) {
        JSONObject u = r.optJSONObject("user");
        if (u == null) return;
        String n = u.optString("name").trim(), g = u.optString("designation").trim();
        if (n.isEmpty()) n = LiveService.name(this);
        if (g.isEmpty()) g = LiveService.designation(this);
        String before = LiveService.name(this) + "|" + LiveService.designation(this) + "|" + LiveService.placeLabel(this);
        JSONObject e = r.optJSONObject("employee");
        if (e != null) saveEmployee(e);
        LiveService.saveProfile(this, n, g);   // as the office typed them
        if (before.equals(n + "|" + g + "|" + LiveService.placeLabel(this))) return;
        toast("Your details were updated by the office: " + n + " · " + g);
        requestLivePermissions();   // the new post may start or stop the hourly record
        web.evaluateJavascript("window.atrProfileSaved&&atrProfileSaved()", null);
    }

    /** Details changed in the app go to the Users tab. */
    private void sendChange() {
        try {
            JSONObject body = loginBody("login");
            body.put("token", LiveService.prefs(this).getString("emailToken", ""));
            body.put("changed", true);
            callLoginApi(body, (r, offline) -> { });
        } catch (Exception ignored) { }
    }

    /** Details typed in "Add employee details", sent with the registration until the login service has saved them. */
    private JSONObject newEmployee;

    private JSONObject loginBody(String action) throws Exception {
        JSONObject o = new JSONObject();
        o.put("action", action);
        o.put("email", LiveService.email(this));
        o.put("name", LiveService.name(this));
        o.put("designation", LiveService.designation(this));
        o.put("mobile", LiveService.mobile(this));
        o.put("platform", "Android app " + BuildConfigVersion.name(this));
        o.put("ua", "Device " + LiveService.deviceId(this) + " · " + Build.MANUFACTURER + " " + Build.MODEL);
        o.put("model", phoneModel());
        if (newEmployee != null) o.put("newEmployee", newEmployee);
        o.put("android", "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        return o;
    }

    /** Maker and model without repeating the maker, e.g. "samsung SM-A146B". */
    private static String phoneModel() {
        String maker = String.valueOf(Build.MANUFACTURER), model = String.valueOf(Build.MODEL);
        return model.toLowerCase(java.util.Locale.US).startsWith(maker.toLowerCase(java.util.Locale.US)) ? model : maker + " " + model;
    }

    private interface ApiDone { void done(JSONObject result, boolean offline); }

    /** Calls the login web app off the main thread; the answer comes back on the main thread. */
    private void callLoginApi(JSONObject body, ApiDone cb) {
        new Thread(() -> {
            JSONObject r = null;
            try {
                String url = LiveService.prefs(this).getString("loginUrl", "");
                if (url.isEmpty()) LiveService.loadConfig(this);
                url = LiveService.prefs(this).getString("loginUrl", "");
                if (!url.isEmpty()) {
                    String t = LiveService.postText(url, body.toString());
                    if (!t.isEmpty()) r = new JSONObject(t);
                }
            } catch (Exception ignored) { }
            final JSONObject res = r;
            ui.post(() -> { if (!isFinishing()) cb.done(res, res == null); });
        }).start();
    }

    private android.widget.EditText field(android.widget.LinearLayout box, String hint, int type, String value) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setText(value);
        box.addView(e);
        return e;
    }

    /** Mobile number box: digits only, never more than 10. A pasted or autofilled +91 / 0 number keeps its last 10 digits. */
    private static CharSequence tenDigits(CharSequence src, int start, int end, android.text.Spanned dest, int dstart, int dend) {
        String digits = src.subSequence(start, end).toString().replaceAll("[^0-9]", "");
        if (digits.length() > 10) digits = digits.substring(digits.length() - 10);
        int room = 10 - (dest.length() - (dend - dstart));
        return digits.substring(0, Math.max(0, Math.min(room, digits.length())));
    }

    private android.widget.AutoCompleteTextView suggestField(android.widget.LinearLayout box, String hint, String value, int letters) {
        android.widget.AutoCompleteTextView e = new android.widget.AutoCompleteTextView(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setThreshold(letters);
        e.setText(value);
        box.addView(e);
        return e;
    }

    /** Suggestions on two lines (name, then designation and place), so people with the same name can be told apart. */
    private <T extends EmployeeDirectory.Place> android.widget.ArrayAdapter<T> wrappedList(List<T> items) {
        final int pad = (int) (12 * getResources().getDisplayMetrics().density);
        return new android.widget.ArrayAdapter<T>(this, android.R.layout.simple_list_item_1, items) {
            private android.widget.TextView line(android.widget.LinearLayout row, int size, int color) {
                android.widget.TextView t = new android.widget.TextView(MainActivity.this);
                t.setTextSize(size);
                t.setTextColor(color);
                row.addView(t, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return t;
            }
            @Override public View getView(int i, View old, ViewGroup parent) {
                android.widget.LinearLayout row = (android.widget.LinearLayout) old;
                if (row == null) {
                    row = new android.widget.LinearLayout(MainActivity.this);
                    row.setOrientation(android.widget.LinearLayout.VERTICAL);
                    row.setPadding(pad, pad * 2 / 3, pad, pad * 2 / 3);
                    line(row, 16, Color.BLACK);
                    line(row, 13, Color.DKGRAY);
                }
                T item = getItem(i);
                android.widget.TextView more = (android.widget.TextView) row.getChildAt(1);
                ((android.widget.TextView) row.getChildAt(0)).setText(item.title());
                more.setText(item.detail());
                more.setVisibility(item.detail().isEmpty() ? View.GONE : View.VISIBLE);
                return row;
            }
        };
    }

    /** The employee found or added by the login service: name, designation and place as the Employee Database has them. */
    private void saveEmployee(JSONObject o) {
        if (o == null) return;
        EmployeeDirectory.Person p = EmployeeDirectory.person(o);
        LiveService.saveProfile(this, p.name, p.designation);
        LiveService.savePlace(this, p.label(), p, p.id);
    }

    /** Registered or changed: the dashboard reads the person's area again. */
    private void profileDone() {
        newEmployee = null;
        web.evaluateJavascript("window.atrProfileSaved&&atrProfileSaved()", null);
        requestLivePermissions();
    }

    /** Opens "Add employee details" with the posts of the Employee Database. */
    private void openAddEmployee(android.widget.Button btn, String name, String mobile, AddEmployeeForm.Done done) {
        CharSequence label = btn.getText();
        btn.setEnabled(false); btn.setText("Loading the list of posts…");
        JSONObject body = new JSONObject();
        try { body.put("action", "posts"); } catch (Exception ignored) { }
        callLoginApi(body, (r, offline) -> {
            btn.setEnabled(true); btn.setText(label);
            try {
                if (offline || !r.optBoolean("ok")) throw new Exception();
                new AddEmployeeForm(this, r).show(name, mobile, MainActivity::tenDigits, done);
            } catch (Exception e) { toast("The list of posts cannot be read. Check the internet connection and try again."); }
        });
    }

    /** The app that is open now, for an answer that comes in the background. */
    private static java.lang.ref.WeakReference<MainActivity> opened = new java.lang.ref.WeakReference<>(null);
    private boolean endedAsked;

    static void askAgain() {
        MainActivity a = opened.get();
        if (a != null && visible) a.askIfEnded();
    }

    /** The office ended the login of this phone: once over the page, the dialog that cannot be closed without verifying. */
    private void askIfEnded() {
        if (!LiveService.ended(this)) endedAsked = false;
        else if (!endedAsked && !isFinishing()) showProfileDialog();
    }

    private void showProfileDialog() {
        endedAsked = LiveService.ended(this);
        boolean first = !LiveService.hasProfile(this);
        boolean needVerify = !first && (!LiveService.emailVerified(this) || LiveService.mobile(this).isEmpty());
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        scroll.addView(box);
        android.widget.TextView info = new android.widget.TextView(this);
        info.setText(endedAsked ? "The login is stopped for this name at present. Contact the office. If the office has opened it again, verify your details here."
                : needVerify ? "Please check your name and designation, and add your mobile number and Gmail address. A 6-digit code will be emailed to your Gmail to verify it."
                : "Enter your name, designation, mobile number and Gmail. They are checked with the ATR Employee Database. A 6-digit code is emailed to your Gmail to verify it. "
                + "ATR-DBMS will record your location (latitude, longitude, date and time) "
                + "once every hour in the ATR employee live record sheet. A notification shows while this is on. "
                + "The location of Admin, DFO and FDO is not recorded.");
        info.setTextColor(Color.DKGRAY);
        box.addView(info);
        android.widget.TextView dirInfo = new android.widget.TextView(this);
        dirInfo.setTextColor(0xFF1B5E20);
        dirInfo.setPadding(0, pad / 2, 0, 0);
        dirInfo.setText("Loading names from the ATR Employee Database…");
        box.addView(dirInfo);
        String m0 = LiveService.mobile(this);
        android.widget.EditText mob = field(box, "Mobile number (10 digits, without +91)", android.text.InputType.TYPE_CLASS_PHONE,
                m0.startsWith("+91") ? m0.substring(3) : m0);
        mob.setFilters(new android.text.InputFilter[]{MainActivity::tenDigits});
        android.widget.AutoCompleteTextView name = suggestField(box, "Name", LiveService.name(this), 2);
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        android.widget.AutoCompleteTextView des = suggestField(box, "Designation", LiveService.designation(this), 0);
        des.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, DESIGNATIONS));
        des.setOnClickListener(v -> des.showDropDown());
        name.setOnItemClickListener((list, v, i, id) -> {
            EmployeeDirectory.Person p = (EmployeeDirectory.Person) list.getItemAtPosition(i);
            name.setText(p.name, false);
            name.setSelection(p.name.length());
            if (!p.designation.isEmpty()) des.setText(p.designation, false);
            name.setError(null); des.setError(null);
        });
        new Thread(() -> {
            EmployeeDirectory d = EmployeeDirectory.load(this);
            ui.post(() -> {
                if (isFinishing()) return;
                if (d == null) { if (dirInfo.getText().toString().startsWith("Loading")) dirInfo.setText("The employee list cannot be read now. Type your name as it is in the Employee Database."); return; }
                if (dirInfo.getText().toString().startsWith("Loading"))
                    dirInfo.setText("Enter your mobile number: if it is in the Employee Database, your record is shown by itself. If not, type the first letters of your name and choose it. If it is not in the list, tap Add employee details.");
                name.setAdapter(wrappedList(d.people));
                java.util.TreeSet<String> all = new java.util.TreeSet<>(AddEmployeeForm::byCadre);
                all.addAll(d.designations);
                all.addAll(java.util.Arrays.asList(DESIGNATIONS));
                des.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, new ArrayList<>(all)));
                // letters typed before the list arrived: offer the matches now
                if (name.hasFocus() && name.enoughToFilter()) name.setText(name.getText());
                name.setSelection(name.getText().length());
            });
        }).start();
        android.widget.EditText mail = field(box, "Gmail address",
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, LiveService.email(this));
        android.widget.Button pick = new android.widget.Button(this);
        pick.setText("Use Gmail signed in on this phone");
        pick.setAllCaps(false);
        pick.setOnClickListener(v -> {
            pickMailField = mail;
            try {
                startActivityForResult(android.accounts.AccountManager.newChooseAccountIntent(
                        null, null, new String[]{"com.google"}, null, null, null, null), REQ_ACCOUNT);
            } catch (Exception e) { toast("No Google account found on this phone. Type your Gmail instead."); }
        });
        box.addView(pick);
        android.widget.Button add = new android.widget.Button(this);
        add.setText("Not in the list? Add employee details");
        add.setAllCaps(false);
        box.addView(add);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(first ? "Welcome to ATR-DBMS" : needVerify ? "Verify your details" : "Change your details")
                .setView(scroll)
                .setCancelable(false)
                .setPositiveButton(first || needVerify ? "Send code" : "Save", null);
        // mobile number + verified Gmail are mandatory: no way past this dialog until done (only "Change details" can cancel)
        if (!first && !needVerify) b.setNegativeButton("Cancel", null);
        AlertDialog d = b.create();
        // what the Employee Database check answered, in red above the fields
        java.util.function.Consumer<String> problem = t -> {
            dirInfo.setTextColor(0xFFC0392B);
            dirInfo.setText(t);
            scroll.post(() -> scroll.smoothScrollTo(0, dirInfo.getTop()));
        };
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = name.getText().toString().trim(), g = des.getText().toString().trim();
            String m = mob.getText().toString();
            String e = mail.getText().toString().trim().toLowerCase(java.util.Locale.US);
            if (n.length() < 2) { name.setError("Enter your name"); return; }
            if (g.length() < 2) { des.setError("Enter your designation"); return; }
            if (!m.matches("[6-9][0-9]{9}")) { mob.setError("Enter a 10-digit mobile number"); return; }
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()) { mail.setError("Enter your Gmail address"); return; }
            // details added before for another name or number are not used
            if (newEmployee != null && !(n.equals(newEmployee.optString("Name")) && g.equals(newEmployee.optString("Designation"))
                    && m.equals(newEmployee.optString("Mobile No")))) newEmployee = null;
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            confirmMobile(m, mob, () -> checkEmployee(ok, n, g, m, e, problem, found -> {
                boolean sameMail = e.equals(LiveService.email(this)) && LiveService.emailVerified(this);
                LiveService.saveProfile(this, n, g);
                saveEmployee(found);
                SharedPreferences.Editor ed = LiveService.prefs(this).edit()
                        .putString("mobile", "+91" + m).putString("email", e).putLong("nextDue", 0); // send a record now
                if (!sameMail) ed.remove("emailToken");
                ed.apply();
                Runnable done = () -> { d.dismiss(); profileDone(); };
                Runnable byCode = () -> sendCode(ok, mail, done, () -> { d.dismiss(); showOtpDialog(); });
                if (sameMail && newEmployee != null) { addVerified(ok, problem, done, byCode); return; }
                if (sameMail) { toast("Saved: " + LiveService.name(this) + " · " + LiveService.designation(this)); sendChange(); done.run(); return; }
                if (e.equals(pickedAccount)) verifyPhoneAccount(ok, done, byCode);
                else byCode.run();
            }));
        }));
        // a mobile number of the Employee Database brings that person's record by itself
        final String[] asked = {mob.getText().toString()};
        mob.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int n) { }
            public void onTextChanged(CharSequence s, int a, int c, int n) { }
            public void afterTextChanged(android.text.Editable s) {
                String m = s.toString();
                if (m.equals(asked[0]) || newEmployee != null && m.equals(newEmployee.optString("Mobile No"))) return;
                asked[0] = m;
                if (!m.matches("[6-9][0-9]{9}")) return;
                JSONObject body = new JSONObject();
                try { body.put("action", "mobile"); body.put("mobile", "+91" + m); } catch (Exception x) { return; }
                dirInfo.setTextColor(0xFF1B5E20);
                dirInfo.setText("Checking the mobile number…");
                callLoginApi(body, (r, offline) -> {
                    if (!m.equals(mob.getText().toString()) || !d.isShowing()) return;
                    JSONObject o = offline ? null : r.optJSONObject("employee");
                    if (o == null) { dirInfo.setText(offline ? "No internet. Type your name and designation." : r.optString("error", "Type and choose your name.")); return; }
                    EmployeeDirectory.Person p = EmployeeDirectory.person(o);
                    name.setText(p.name, false);
                    des.setText(p.designation, false);
                    name.setError(null); des.setError(null); mob.setError(null);
                    dirInfo.setText("Your record: " + p.name + ", " + p.detail() + ". If it is correct, check the Gmail address and tap "
                            + d.getButton(AlertDialog.BUTTON_POSITIVE).getText() + ".");
                    scroll.post(() -> scroll.smoothScrollTo(0, dirInfo.getTop()));
                });
            }
        });
        // the database is asked first: the add form opens only for a person it does not have
        final String[] warned = {""};
        Runnable openForm = () -> openAddEmployee(add, name.getText().toString().trim(), mob.getText().toString(), rec -> {
            newEmployee = rec;
            name.setText(rec.optString("Name"), false);
            des.setText(rec.optString("Designation"), false);
            mob.setText(rec.optString("Mobile No"));
            name.setError(null); des.setError(null); mob.setError(null);
            dirInfo.setTextColor(0xFF1B5E20);
            dirInfo.setText("Your details are ready. Check the Gmail address, then tap " + d.getButton(AlertDialog.BUTTON_POSITIVE).getText() + ".");
            if (!mail.getText().toString().trim().isEmpty()) d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            else mail.requestFocus();
        });
        add.setOnClickListener(v -> {
            String n = name.getText().toString().trim(), g = des.getText().toString().trim(), m = mob.getText().toString();
            if (n.length() < 2 || g.length() < 2 || !m.matches("[6-9][0-9]{9}")) {
                problem.accept("First fill in your name, designation and 10-digit mobile number. They are checked with the Employee Database.");
                return;
            }
            JSONObject body = new JSONObject();
            try { body.put("action", "check"); body.put("name", n); body.put("designation", g); body.put("mobile", "+91" + m); } catch (Exception x) { return; }
            CharSequence label = add.getText();
            add.setEnabled(false); add.setText("Checking…");
            callLoginApi(body, (r, offline) -> {
                add.setEnabled(true); add.setText(label);
                if (offline) { problem.accept("No internet. Connect to mobile data or Wi-Fi once, so that your details can be checked with the Employee Database."); return; }
                String why = r.optString("why"), key = n + "|" + g + "|" + m;
                boolean maybe = why.equals("post") || r.optBoolean("near");   // somebody else may have a similar name
                if (r.optBoolean("ok")) problem.accept("You are already in the Employee Database. Tap " + d.getButton(AlertDialog.BUTTON_POSITIVE).getText() + ".");
                else if (why.equals("none") && !maybe || maybe && key.equals(warned[0])) openForm.run();
                else {
                    if (maybe) warned[0] = key;
                    problem.accept(r.optString("error", "Your details could not be checked. Try again.") + (maybe ? " If you are another person, tap Add employee details again." : ""));
                }
            });
        });
        d.show();
    }

    private interface Found { void found(JSONObject employee); }

    /** Name, designation and mobile number must be in the Employee Database, or the details of a new employee must be right.
     *  Nothing is saved on the phone before that. */
    private void checkEmployee(android.widget.Button btn, String n, String g, String m, String e,
                               java.util.function.Consumer<String> problem, Found next) {
        JSONObject body;
        try {
            body = loginBody("check");
            body.put("name", n); body.put("designation", g); body.put("mobile", "+91" + m); body.put("email", e);
        } catch (Exception x) { return; }
        CharSequence label = btn.getText();
        btn.setEnabled(false); btn.setText("Checking…");
        callLoginApi(body, (r, offline) -> {
            btn.setEnabled(true); btn.setText(label);
            if (offline) {
                if (LiveService.prefs(this).getString("loginUrl", "").isEmpty()) next.found(null);
                else problem.accept("No internet. Connect to mobile data or Wi-Fi once, so that your details can be checked with the Employee Database.");
            } else if (r.optBoolean("ok")) next.found(r.optJSONObject("employee"));
            else {
                String why = r.optString("why"), t = r.optString("error", "Your details could not be checked. Try again.");
                problem.accept(why.equals("none") ? t + " Choose your name from the list, or tap Add employee details below." : t);
            }
        });
    }

    /** Adds the new employee for a Gmail that is already verified on this phone. */
    private void addVerified(android.widget.Button btn, java.util.function.Consumer<String> problem, Runnable done, Runnable byCode) {
        JSONObject body;
        try { body = loginBody("add"); body.put("token", LiveService.prefs(this).getString("emailToken", "")); } catch (Exception e) { return; }
        CharSequence label = btn.getText();
        btn.setEnabled(false); btn.setText("Saving…");
        callLoginApi(body, (r, offline) -> {
            btn.setEnabled(true); btn.setText(label);
            if (offline) problem.accept("No internet. Your details are not saved yet. Try again.");
            else if (r.optBoolean("ok")) { saveEmployee(r.optJSONObject("employee")); toast("Saved in the Employee Database"); done.run(); }
            else if (r.optBoolean("reverify")) { LiveService.prefs(this).edit().remove("emailToken").apply(); byCode.run(); }
            else problem.accept(r.optString("error", "Your details could not be saved. Try again."));
        });
    }

    /** Shows the typed mobile number and asks if it is correct; nothing is saved until the answer is yes.
     *  A number already saved on this phone is not asked again. */
    private void confirmMobile(String m, android.widget.EditText field, Runnable yes) {
        if (("+91" + m).equals(LiveService.mobile(this)) && LiveService.emailVerified(this)) { yes.run(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Is this mobile number correct?")
                .setMessage("+91 " + m.substring(0, 5) + " " + m.substring(5) + "\n\nPlease check every digit.")
                .setCancelable(false)
                .setPositiveButton("Yes, correct", (x, w) -> yes.run())
                .setNegativeButton("No, change it", (x, w) -> { field.requestFocus(); field.setSelection(field.length()); })
                .show();
    }

    /** Gmail chosen from the phone's own Google accounts: register it without an emailed code.
     *  An older login script without this action falls back to the emailed code. */
    private void verifyPhoneAccount(android.widget.Button btn, Runnable done, Runnable byCode) {
        JSONObject body;
        try { body = loginBody("device"); } catch (Exception e) { byCode.run(); return; }
        CharSequence label = btn.getText();
        btn.setEnabled(false); btn.setText("Verifying…");
        callLoginApi(body, (r, offline) -> {
            btn.setEnabled(true); btn.setText(label);
            if (offline) {
                if (LiveService.prefs(this).getString("loginUrl", "").isEmpty()) { toast("Details saved"); done.run(); }
                else toast("No internet. Connect to mobile data or Wi-Fi once to verify your Gmail, then try again.");
            } else if (r.optBoolean("ok") && !r.optString("token").isEmpty()) {
                LiveService.saveToken(this, r.optString("token"));
                saveEmployee(r.optJSONObject("employee"));
                toast("Gmail verified: " + LiveService.email(this));
                done.run();
            } else byCode.run();
        });
    }

    /** Emails a code to the saved Gmail. Service not set up: carry on. Offline: stay and ask to retry (verification is mandatory). */
    private void sendCode(android.widget.Button btn, android.widget.EditText mailField, Runnable skip, Runnable sent) {
        CharSequence label = btn != null ? btn.getText() : "";
        if (btn != null) { btn.setEnabled(false); btn.setText("Sending…"); }
        JSONObject body;
        try { body = loginBody("send"); } catch (Exception e) { skip.run(); return; }
        callLoginApi(body, (r, offline) -> {
            if (btn != null) { btn.setEnabled(true); btn.setText(label); }
            if (offline) {
                if (LiveService.prefs(this).getString("loginUrl", "").isEmpty()) { toast("Details saved"); skip.run(); }
                else toast("No internet. Connect to mobile data or Wi-Fi once to verify your Gmail, then tap Send code again.");
            } else if (r.optBoolean("ok")) {
                sent.run();
            } else {
                String msg = r.optString("error", "Could not send the code");
                if (mailField != null) mailField.setError(msg); else toast(msg);
            }
        });
    }

    private void showOtpDialog() {
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        android.widget.TextView info = new android.widget.TextView(this);
        info.setText("We sent a 6-digit code to " + LiveService.email(this) + ". Check your inbox (and Spam), then enter it here.");
        info.setTextColor(Color.DKGRAY);
        box.addView(info);
        android.widget.EditText code = field(box, "6-digit code", android.text.InputType.TYPE_CLASS_NUMBER, "");
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Verify your Gmail")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("Verify", null)
                .setNeutralButton("Resend code", null)
                .setNegativeButton("Change email", (x, w) -> showProfileDialog())
                .create();
        d.setOnShowListener(x -> {
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> sendCode(null, null, () -> { },
                    () -> toast("A new code was sent to " + LiveService.email(this))));
            ok.setOnClickListener(v -> {
                String c = code.getText().toString().trim();
                if (!c.matches("[0-9]{6}")) { code.setError("Enter the 6-digit code from the email"); return; }
                JSONObject body;
                try { body = loginBody("verify"); body.put("otp", c); } catch (Exception e) { return; }
                ok.setEnabled(false); ok.setText("Checking…");
                callLoginApi(body, (r, offline) -> {
                    ok.setEnabled(true); ok.setText("Verify");
                    if (offline) { code.setError("No internet. Try again."); return; }
                    if (!r.optBoolean("ok") || r.optString("token").isEmpty()) {
                        code.setError(r.optString("error", "Wrong code")); return;
                    }
                    LiveService.saveToken(this, r.optString("token"));
                    saveEmployee(r.optJSONObject("employee"));
                    d.dismiss();
                    toast("Gmail verified: " + LiveService.email(this));
                    profileDone();
                });
            });
        });
        d.show();
    }

    private void requestLivePermissions() {
        List<String> need = new ArrayList<>();
        if (!hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) && !LiveService.exempt(this)) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && !hasPerm(Manifest.permission.POST_NOTIFICATIONS)) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (need.isEmpty()) { liveReady(); return; }
        Runnable ask = () -> requestPermissions(need.toArray(new String[0]), PERM_LIVE);
        if (BuildConfig.PLAY && need.contains(Manifest.permission.ACCESS_FINE_LOCATION)) tellAboutLocation(ask);
        else ask.run();
    }

    private boolean tellingLocation;

    /** Google Play rule: say what the location is used for, and get a yes, before Android's own question. */
    private void tellAboutLocation(Runnable yes) {
        if (isFinishing() || tellingLocation) return;
        tellingLocation = true;
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Your location is recorded")
                .setMessage("ATR-DBMS collects location data to enable the staff live record of Amrabad Tiger Reserve inside the forest, even when the app is closed or not in use.\n\n"
                        + "Inside the forest area (compartment boundaries), every hour your location is sent with your name, designation and place of working to the reserve office. "
                        + "Outside the forest your location is not saved or sent: the phone only checks by itself how far the forest is. "
                        + "A notification is shown all the time while this is on.\n\n"
                        + "Location is also used for maps, patrol and field records that you add yourself.")
                .setPositiveButton("I agree", (x, w) -> yes.run())
                .setNegativeButton("No", (x, w) -> toast("Location is not recorded. You will be asked again when the app is opened next."))
                .setNeutralButton("Privacy policy", null)
                .setCancelable(false).create();
        d.setOnDismissListener(x -> tellingLocation = false);
        d.show();
        // read the policy without closing this box
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(HOME + "privacy.html"))); }
            catch (Exception e) { toast(HOME + "privacy.html"); }
        });
    }

    private void liveReady() {
        if (!hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) && !LiveService.exempt(this)) {
            toast("Location permission is needed for the live record in the forest");
            return;
        }
        LiveService.start(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    // ------------------------------------------------------------------ Back and Home buttons

    private View navBar() {
        float dp = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout b = new android.widget.LinearLayout(this);
        b.setBackgroundColor(Color.parseColor("#1b5e20"));
        b.setVisibility(View.GONE);
        b.addView(navButton("Back", R.drawable.ic_nav_back, v -> goBack()));
        b.addView(new View(this), new android.widget.LinearLayout.LayoutParams(0, 1, 1));
        b.addView(navButton("Home", R.drawable.ic_nav_home, v -> goHome()));
        b.setMinimumHeight((int) (48 * dp));
        return b;
    }

    private View navButton(String text, int icon, View.OnClickListener tap) {
        float dp = getResources().getDisplayMetrics().density;
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        t.setCompoundDrawablePadding((int) (6 * dp));
        t.setPadding((int) (14 * dp), 0, (int) (18 * dp), 0);
        t.setMinHeight((int) (48 * dp));
        android.util.TypedValue press = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, press, true);
        t.setBackgroundResource(press.resourceId);
        t.setOnClickListener(tap);
        return t;
    }

    /** The dashboard with its own menu (any tab), not a module or a page under it such as the Beat Book. */
    private static boolean isDashboard(String url) {
        if (url == null) return false;
        String p = url.split("[?#]")[0];
        return p.equals(HOME) || p.equals(HOME + "index.html");
    }

    private void showNav(String url) { nav.setVisibility(isDashboard(url) ? View.GONE : View.VISIBLE); }

    private static final String NO_PAGE = "No internet connection";

    /** One page back. False: there is no earlier page. */
    private boolean pageBack() {
        if (!web.canGoBack()) return false;
        int step = -1;
        if (NO_PAGE.equals(web.getTitle())) {
            // "No internet connection" stands over the page that failed: going to that page would only show it again
            android.webkit.WebBackForwardList h = web.copyBackForwardList();
            int at = h.getCurrentIndex();
            String here = h.getItemAtIndex(at).getUrl();
            while (at + step >= 0 && (here.equals(h.getItemAtIndex(at + step).getUrl())
                    || failedUrl.equals(h.getItemAtIndex(at + step).getUrl()))) step--;
            if (at + step < 0) return false;
        }
        web.goBackOrForward(step);
        return true;
    }

    /** Back button on the screen: a module opened by a popup has no earlier page, then the dashboard opens. */
    private void goBack() { if (!pageBack()) goHome(); }

    private void goHome() {
        goingHome = true;
        web.loadUrl(HOME);
    }

    @Override
    public void onBackPressed() {
        if (pageBack()) return;
        if (TrackStore.get(this).isOn()) moveTaskToBack(true); // keep recording
        else super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        opened = new java.lang.ref.WeakReference<>(this);
        askIfEnded();
        web.onResume();
        updater.onResume();
        Selfie.remind(this);
        NoticeWatch.checkNow(this, 60_000L);
        ui.removeCallbacks(askSettings);
        ui.postDelayed(askSettings, getIntent().getBooleanExtra(PhoneSettings.EXTRA, false) ? 300 : 2500);
    }

    /** Location off, or battery not "Unrestricted": asks with Android's own box. */
    private final Runnable askSettings = () -> {
        if (isFinishing() || !visible) return;
        boolean now = getIntent().getBooleanExtra(PhoneSettings.EXTRA, false);   // came from the "Location is off" notification
        getIntent().removeExtra(PhoneSettings.EXTRA);
        PhoneSettings.ask(this, now);
    };

    @Override
    protected void onPause() {
        visible = false;
        web.onPause(); // pauses the page only; the tracking service keeps running
        updater.onPause();
        super.onPause();
    }

    // ------------------------------------------------------------------ navigation

    private boolean isOwn(Uri u) {
        return u != null && OWN_HOST.equalsIgnoreCase(u.getHost());
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            return route(req.getUrl());
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return route(Uri.parse(url));
        }

        private boolean route(Uri u) {
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
            if ((scheme.equals("http") || scheme.equals("https")) && isOwn(u)) {          // all ATR modules stay in the app
                // "Android app" button of the dashboard: update inside the app instead of downloading a file
                if (u.toString().split("[?#]")[0].equals(Updater.BROWSER_URL)) { updater.check(true); return true; }
                // offline: atrdbms.github.io/module is saved as atrdbms.github.io/module/ (GitHub Pages redirect)
                String url = u.toString();
                if (!OfflineCache.online(MainActivity.this) && !cache.has(url) && u.getQuery() == null
                        && !url.endsWith("/") && (cache.has(url.split("#")[0] + "/") || cache.inBundle(url.split("#")[0] + "/"))) {
                    web.loadUrl(url.split("#")[0] + "/");
                    return true;
                }
                return false;
            }
            if (scheme.equals("blob") || scheme.equals("data") || scheme.equals("about") || scheme.equals("javascript")) return false;
            openExternal(u);
            return true;
        }

        @Override
        public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            return cache.intercept(req, OWN_HOST, shim);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            Uri u = Uri.parse(url);
            currentHost = u.getHost() == null ? "" : u.getHost();
            stopAllNativeGeo();   // the new page starts its own location watch
            showNav(url);
            bar.setVisibility(View.VISIBLE);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            bar.setVisibility(View.GONE);
            showNav(view.getUrl());
            // Home is the start again: the phone's Back button then closes the app instead of going through old pages
            if (goingHome && isDashboard(url)) view.clearHistory();
            goingHome = false;
            view.evaluateJavascript(DOWNLOAD_HOOK, null);
            // dashboard open and online: save all modules for offline use (once a day)
            if (url.startsWith(HOME) && !url.contains("next=")) ui.postDelayed(MainActivity.this::prefetchModules, 15000);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            Uri u = Uri.parse(url);
            currentHost = u.getHost() == null ? "" : u.getHost();
            showNav(url);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
            if (!req.isForMainFrame()) return;
            String failed = failedUrl = req.getUrl().toString();
            String html = "<html><head><title>" + NO_PAGE + "</title><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                    + "<body style='font-family:sans-serif;text-align:center;padding:40px 20px;color:#1b5e20'>"
                    + "<h2>No internet connection</h2><p style='color:#555'>This page is not saved on this phone yet. "
                    + "Pages and data you open once with internet are kept, and then work offline. "
                    + "Records you add offline upload by themselves when the internet is back."
                    + (TrackStore.get(MainActivity.this).isOn() ? "<br><b>Your patrol track is still recording.</b>" : "")
                    + "</p><p><a href='" + failed.replace("'", "%27") + "' style='display:inline-block;padding:12px 24px;background:#2e7d32;color:#fff;border-radius:6px;text-decoration:none'>Try again</a></p>"
                    + (failed.startsWith(HOME) ? "" : "<p><a href='" + HOME + "' style='color:#2e7d32'>Open the ATR-DBMS dashboard</a></p>")
                    + "</body></html>";
            view.loadDataWithBaseURL(failed, html, "text/html", "utf-8", failed);
        }
    }

    private void openExternal(Uri u) {
        try {
            Intent i;
            if ("intent".equalsIgnoreCase(u.getScheme())) i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME);
            else i = new Intent(Intent.ACTION_VIEW, u);
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(i);
        } catch (Exception e) {
            toast("No app found to open this link");
        }
    }

    // ------------------------------------------------------------------ web permissions, camera, files

    private class Chrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int p) { bar.setProgress(p); }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
            if (hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) { cb.invoke(origin, true, false); return; }
            geoCallback = cb; geoOrigin = origin;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, PERM_GEO);
        }

        @Override
        public void onPermissionRequest(PermissionRequest req) {
            ui.post(() -> {
                if (!isOwn(req.getOrigin())) { req.deny(); return; }
                boolean wantsCam = false;
                for (String r : req.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsCam = true;
                if (!wantsCam) { req.deny(); return; }
                if (hasPerm(Manifest.permission.CAMERA)) { req.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE}); return; }
                pendingMediaRequest = req;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, PERM_CAMERA);
            });
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = cb;
            if (params.isCaptureEnabled() && acceptsImages(params)) {
                if (hasPerm(Manifest.permission.CAMERA)) openCamera();
                else { pendingChooser = params; requestPermissions(new String[]{Manifest.permission.CAMERA}, PERM_CAMERA_FILE); }
            } else {
                openPicker(params);
            }
            return true;
        }
    }

    private static boolean acceptsImages(WebChromeClient.FileChooserParams p) {
        String[] a = p.getAcceptTypes();
        if (a == null || a.length == 0) return true;
        for (String t : a) if (t != null && (t.startsWith("image/") || t.isEmpty())) return true;
        return false;
    }

    private void openPicker(WebChromeClient.FileChooserParams p) {
        boolean imagesOnly = true;
        String[] a = p.getAcceptTypes();
        if (a == null || a.length == 0) imagesOnly = false;
        else for (String t : a) if (t == null || !t.startsWith("image/")) imagesOnly = false;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(imagesOnly ? "image/*" : "*/*");
        if (p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(Intent.createChooser(i, "Choose file"), REQ_FILE);
        } catch (ActivityNotFoundException e) {
            fileCallback.onReceiveValue(null); fileCallback = null;
        }
    }

    private void openCamera() {
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, "ATR_" + System.currentTimeMillis() + ".jpg");
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ATR-DBMS");
            cameraUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_CAMERA_FILE);
        } catch (Exception e) {
            toast("Camera is not available");
            if (fileCallback != null) { fileCallback.onReceiveValue(null); fileCallback = null; }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PhoneSettings.REQ_LOCATION) { PhoneSettings.refresh(this); if (res != RESULT_OK) PhoneSettings.stillOff(this); return; }
        if (req == REQ_ACCOUNT) {
            String acc = (res == RESULT_OK && data != null) ? data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME) : null;
            if (acc != null && pickMailField != null) {
                pickedAccount = acc.trim().toLowerCase(java.util.Locale.US);
                pickMailField.setText(pickedAccount);
                pickMailField.setError(null);
            }
            return;
        }
        if (fileCallback == null) return;
        Uri[] result = null;
        if (req == REQ_CAMERA_FILE) {
            if (res == RESULT_OK && cameraUri != null) result = new Uri[]{cameraUri};
            else if (cameraUri != null) { try { getContentResolver().delete(cameraUri, null, null); } catch (Exception ignored) { } }
            cameraUri = null;
        } else if (req == REQ_FILE && res == RESULT_OK && data != null) {
            List<Uri> list = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int k = 0; k < data.getClipData().getItemCount(); k++) list.add(data.getClipData().getItemAt(k).getUri());
            } else if (data.getData() != null) list.add(data.getData());
            if (!list.isEmpty()) result = list.toArray(new Uri[0]);
        }
        pickedZip.set(req == REQ_FILE && result != null && result.length == 1 ? result[0] : null);
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        switch (req) {
            case PERM_GEO:
                if (geoCallback != null) geoCallback.invoke(geoOrigin, hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) || hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION), false);
                geoCallback = null;
                break;
            case PERM_CAMERA:
                if (pendingMediaRequest != null) {
                    if (hasPerm(Manifest.permission.CAMERA)) pendingMediaRequest.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                    else pendingMediaRequest.deny();
                }
                pendingMediaRequest = null;
                break;
            case PERM_CAMERA_FILE:
                if (hasPerm(Manifest.permission.CAMERA)) openCamera();
                else if (pendingChooser != null) openPicker(pendingChooser);
                pendingChooser = null;
                break;
            case PERM_LIVE:
                liveReady();
                break;
            case PERM_TRACK:
                if (hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) beginTracking(pendingTrackResume);
                else {
                    TrackStore.get(this).setStatus("denied");
                    toast("Location permission is needed to record the patrol track");
                }
                break;
        }
    }

    private boolean hasPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------------ patrol tracking

    private void requestTracking(boolean resume) {
        List<String> need = new ArrayList<>();
        if (!hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && !hasPerm(Manifest.permission.POST_NOTIFICATIONS)) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (need.isEmpty()) { beginTracking(resume); return; }
        pendingTrackResume = resume;
        requestPermissions(need.toArray(new String[0]), PERM_TRACK);
    }

    private void beginTracking(boolean resume) {
        TrackStore store = TrackStore.get(this);
        if (!resume) store.clear();
        store.setOn(true);
        TrackingService.start(this);
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm != null && !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            new AlertDialog.Builder(this).setTitle("Turn on GPS")
                    .setMessage("GPS (Location) is off. Turn it on to record the patrol track.")
                    .setPositiveButton("Open settings", (d, x) -> {
                        try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (Exception ignored) { }
                    })
                    .setNegativeButton("Later", null).show();
        } else {
            askBatteryExemptionOnce();
        }
    }

    /** Some phones (Xiaomi, Vivo, Oppo, Realme…) stop background apps to save battery. Ask once to allow ATR-DBMS. */
    @SuppressLint("BatteryLife")
    private void askBatteryExemptionOnce() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        SharedPreferences sp = getSharedPreferences("atr", MODE_PRIVATE);
        if (sp.getBoolean("batteryAsked", false)) return;
        sp.edit().putBoolean("batteryAsked", true).apply();
        new AlertDialog.Builder(this).setTitle("Keep tracking in the background")
                .setMessage("So the phone does not stop the patrol track to save battery, allow ATR-DBMS to run in the background on the next screen.")
                .setPositiveButton("OK", (d, x) -> {
                    try {
                        if (BuildConfig.PLAY) startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                        else startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton("Skip", null).show();
    }

    /** JavaScript interface: window.ATRApp. Only answers pages from atrdbms.github.io. */
    private class Bridge {
        private boolean allowed() { return OWN_HOST.equalsIgnoreCase(currentHost); }

        @JavascriptInterface public String version() { return BuildConfigVersion.name(MainActivity.this); }
        /** The dashboard's "Enter my details", for a name that is not in the Employee Database. */
        @JavascriptInterface public void editProfile() { if (allowed()) ui.post(MainActivity.this::showProfileDialog); }
        @JavascriptInterface public boolean canTrack() { return allowed(); }

        @JavascriptInterface public void startTracking(boolean resume) {
            if (!allowed()) return;
            ui.post(() -> requestTracking(resume));
        }

        @JavascriptInterface public void stopTracking() {
            if (!allowed()) return;
            TrackingService.stop(MainActivity.this);
        }

        @JavascriptInterface public void clearTracking() {
            if (!allowed()) return;
            TrackingService.stop(MainActivity.this);
            TrackStore.get(MainActivity.this).clear();
        }

        @JavascriptInterface public boolean isTracking() {
            return allowed() && TrackStore.get(MainActivity.this).isOn();
        }

        @JavascriptInterface public String getTrack() {
            if (!allowed()) return "{\"on\":false,\"pts\":[]}";
            return TrackStore.get(MainActivity.this).toJson();
        }

        /** Only points from index {@code from} on (fast polling during long patrols). */
        @JavascriptInterface public String getTrackSince(int from, int gen) {
            if (!allowed()) return "{\"on\":false,\"pts\":[]}";
            return TrackStore.get(MainActivity.this).toJsonSince(from, gen);
        }

        /** The file picked last, read by the app when the web view refuses it (Upload patrol backup). */
        @JavascriptInterface public String pickedInfo() { return allowed() ? pickedZip.info() : "{}"; }
        @JavascriptInterface public String pickedRead(double start, int len) { return allowed() ? pickedZip.read((long) start, len) : "!not allowed"; }
        @JavascriptInterface public void pickedClose() { if (allowed()) pickedZip.close(); }

        /** Saves a file made by the page (Excel, CSV, KML, PDF…) into the phone's Downloads folder. */
        @JavascriptInterface public void saveFile(String dataUrl, String name, String mime) {
            if (!allowed()) return;
            ui.post(() -> writeDataUrl(dataUrl, name, mime));
        }

        /** Same as saveFile; name used by the dashboard's KML Track export. */
        @JavascriptInterface public void saveDataUrl(String dataUrl, String name, String mime) {
            saveFile(dataUrl, name, mime);
        }

        /** Fingerprint / face / screen-lock unlock for the dashboard password gate. */
        @JavascriptInterface public boolean biometricAvailable() { return allowed() && canBiometric(); }
        @JavascriptInterface public boolean biometricEnabled() {
            return allowed() && getSharedPreferences("atr", MODE_PRIVATE).getBoolean("bioEnabled", false);
        }
        @JavascriptInterface public void offerBiometric() { if (allowed()) ui.post(MainActivity.this::offerBiometricDialog); }
        @JavascriptInterface public void authenticate(String callback) {
            if (!allowed() || callback == null || !callback.matches("[A-Za-z_$][A-Za-z0-9_$]*")) return;
            ui.post(() -> showBiometric(callback));
        }

        /** Forest Fire module, "FSI alerts" page: state of the 5-minute checks. */
        @JavascriptInterface public String fireStatus() { return allowed() ? FireWatch.status(MainActivity.this) : "{}"; }

        /** Fire points of the ATR circle between two dates (yyyy-MM-dd); answers window.__atrFires(id, list or null). */
        @JavascriptInterface public void fireFetch(int id, String from, String to) {
            if (!allowed() || from == null || to == null || !from.matches("\\d{4}-\\d{2}-\\d{2}") || !to.matches("\\d{4}-\\d{2}-\\d{2}")) return;
            new Thread(() -> {
                String list;
                try {
                    org.json.JSONArray a = new org.json.JSONArray();
                    for (FirePoints.Fire f : FireWatch.named(MainActivity.this, FireWatch.fetch(MainActivity.this, from, to))) a.put(f.json());
                    list = jsString(a.toString());
                } catch (Exception e) { list = "null"; }
                String js = "window.__atrFires&&window.__atrFires(" + id + "," + list + ")";
                ui.post(() -> { if (!isFinishing() && allowed()) web.evaluateJavascript(js, null); });
            }, "atr-fire-list").start();
        }

        /** Android's "Display over other apps" switch, for the popup while another app is in use. */
        @JavascriptInterface public void fireOverlay() {
            if (!allowed()) return;
            ui.post(() -> {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { toast("Open the phone settings and allow ATR-DBMS to display over other apps."); }
            });
        }

        @JavascriptInterface public void fireTest() {
            if (!allowed()) return;
            ui.post(() -> { toast("Test alarm in 5 seconds. You can lock the phone now."); FireWatch.test(MainActivity.this); });
        }

        /** Message to all staff: the dashboard shows its button only on the Admin's phone. */
        @JavascriptInterface public boolean noticeAdmin() { return allowed() && NoticeWatch.isAdmin(MainActivity.this); }

        /** Sends, lists or stops messages with this phone's own login; answers window.__atrNotice(id, answer or null). */
        @JavascriptInterface public void noticeCall(int id, String json) {
            if (!allowed() || json == null) return;
            ui.post(() -> {
                try {
                    JSONObject o = new JSONObject(json);
                    if (!o.optString("action").matches("notice(List|Send|Stop)")) return;
                    o.put("email", LiveService.email(MainActivity.this));
                    o.put("token", LiveService.prefs(MainActivity.this).getString("emailToken", ""));
                    callLoginApi(o, (r, offline) -> {
                        if (allowed()) web.evaluateJavascript("window.__atrNotice&&window.__atrNotice(" + id + ","
                                + (r == null ? "null" : jsString(r.toString())) + ")", null);
                        if (r != null && r.optBoolean("ok") && "noticeSend".equals(o.optString("action"))) NoticeWatch.checkNow(MainActivity.this, 0);
                    });
                } catch (Exception ignored) { }
            });
        }

        /** This phone's own login {email, token}, for a module whose data service checks the registration (Tiger Monitoring).
         *  The same as the dashboard keeps in a browser; only for our own pages. */
        @JavascriptInterface public String moduleLogin() {
            if (!allowed()) return "{}";
            try {
                return new JSONObject().put("email", LiveService.email(MainActivity.this))
                        .put("token", LiveService.prefs(MainActivity.this).getString("emailToken", "")).toString();
            } catch (Exception e) { return "{}"; }
        }

        /** Used by the dashboard's KML Track: keep the screen on while recording. */
        @JavascriptInterface public void keepScreenOn(boolean on) {
            if (!allowed()) return;
            ui.post(() -> {
                if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }
    }

    // ------------------------------------------------------------------ biometric unlock

    private boolean canBiometric() {
        if (Build.VERSION.SDK_INT < 28) return false;
        if (Build.VERSION.SDK_INT >= 30) {
            android.hardware.biometrics.BiometricManager bm = getSystemService(android.hardware.biometrics.BiometricManager.class);
            return bm != null && bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS;
        }
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        return km != null && km.isDeviceSecure();
    }

    private void offerBiometricDialog() {
        new AlertDialog.Builder(this).setTitle("Use fingerprint?")
                .setMessage("Unlock the ATR DBMS dashboard with your fingerprint (or face / phone screen lock) next time, instead of typing the password.")
                .setPositiveButton("Yes", (d, w) -> {
                    getSharedPreferences("atr", MODE_PRIVATE).edit().putBoolean("bioEnabled", true).apply();
                    toast("Fingerprint unlock is on");
                })
                .setNegativeButton("No", null).show();
    }

    private boolean bioShowing;

    private void showBiometric(String callback) {
        if (Build.VERSION.SDK_INT < 28 || bioShowing) return;
        android.hardware.biometrics.BiometricPrompt.Builder b = new android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("Unlock ATR DBMS")
                .setSubtitle("Amrabad Tiger Reserve – Database Monitoring System");
        java.util.concurrent.Executor ex = getMainExecutor();
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else if (Build.VERSION.SDK_INT == 29) {
            b.setDeviceCredentialAllowed(true);
        } else {
            b.setNegativeButton("Use password", ex, (d, w) -> { });
        }
        bioShowing = true;
        try {
            b.build().authenticate(new android.os.CancellationSignal(), ex, new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) {
                    bioShowing = false;
                    web.evaluateJavascript("window." + callback + "&&window." + callback + "()", null);
                }
                @Override public void onAuthenticationError(int code, CharSequence msg) { bioShowing = false; }
            });
        } catch (Exception e) {
            bioShowing = false;
            toast("Fingerprint is not available: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ downloads

    /** Pages create Excel/CSV/KML files as blob: links, which Android WebView cannot download by itself. */
    private static final String DOWNLOAD_HOOK =
            "(function(){if(window.__atrDl||!window.ATRApp)return;window.__atrDl=1;" +
            "var rv=URL.revokeObjectURL.bind(URL);URL.revokeObjectURL=function(u){setTimeout(function(){rv(u)},60000)};" +
            "function save(u,n){fetch(u).then(function(r){return r.blob()}).then(function(b){var f=new FileReader();" +
            "f.onload=function(){ATRApp.saveFile(f.result,n||'download',b.type||'')};f.readAsDataURL(b)})" +
            ".catch(function(e){alert('Could not save the file: '+e)})}" +
            "function h(a){var u=a.href||'';if(!a.hasAttribute('download')&&u.indexOf('blob:')!==0)return false;" +
            "if(u.indexOf('blob:')!==0&&u.indexOf('data:')!==0)return false;save(u,a.getAttribute('download'));return true}" +
            "var oc=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){if(h(this))return;return oc.apply(this,arguments)};" +
            "document.addEventListener('click',function(e){var a=e.target&&e.target.closest&&e.target.closest('a[href]');" +
            "if(a&&h(a)){e.preventDefault();e.stopPropagation()}},true);" +
            "window.__atrSave=save;})();";

    private void download(String url, String ua, String disposition, String mime) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            String name = URLUtil.guessFileName(url, disposition, mime);
            web.evaluateJavascript("window.__atrSave&&window.__atrSave(" + jsString(url) + "," + jsString(name) + ")", null);
            return;
        }
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setMimeType(mime);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) r.addRequestHeader("Cookie", cookies);
            r.addRequestHeader("User-Agent", ua);
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            dm.enqueue(r);
            toast("Downloading " + name);
        } catch (Exception e) {
            openExternal(Uri.parse(url));
        }
    }

    private void writeDataUrl(String dataUrl, String name, String mime) {
        try {
            int comma = dataUrl.indexOf(',');
            String meta = comma > 0 ? dataUrl.substring(0, comma) : "";
            String body = comma > 0 ? dataUrl.substring(comma + 1) : dataUrl;
            byte[] bytes = meta.contains(";base64") ? Base64.decode(body, Base64.DEFAULT) : Uri.decode(body).getBytes("UTF-8");
            if (mime == null || mime.isEmpty()) mime = meta.startsWith("data:") ? meta.substring(5).split(";")[0] : "application/octet-stream";
            if (mime.isEmpty()) mime = "application/octet-stream";
            String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            Uri saved;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                saved = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (saved == null) throw new Exception("storage not available");
                try (OutputStream out = getContentResolver().openOutputStream(saved)) {
                    if (out == null) throw new Exception("storage not available");
                    out.write(bytes);
                }
            } else {
                File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                File f = new File(dir, safe);
                try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); }
                saved = Uri.fromFile(f);
            }
            toast("Saved to Downloads: " + safe);
        } catch (Exception e) {
            toast("Could not save the file: " + e.getMessage());
        }
    }

    private static String jsString(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'";
    }

    private void toast(String t) {
        Toast.makeText(this, t, Toast.LENGTH_LONG).show();
    }

    /** Version name from the package (avoids depending on generated BuildConfig). */
    static final class BuildConfigVersion {
        private static final Map<String, String> cache = new HashMap<>();
        static String name(Context c) {
            String v = cache.get("v");
            if (v != null) return v;
            try { v = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { v = "2"; }
            cache.put("v", v);
            return v;
        }
    }
}
