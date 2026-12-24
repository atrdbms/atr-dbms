package org.atr.dbms;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Keeps a copy on the phone of everything the app opens while online (dashboard and module pages,
 * their scripts, the Google Sheet data they read and the map tiles that were viewed), so the
 * app opens and shows the last saved data when there is no network.
 *
 * Pages and data: network first (fresh when online), saved copy when offline or the network fails.
 * Map tiles and versioned libraries: saved copy first, they do not change.
 */
final class OfflineCache {
    private static final long MAX_BYTES = 600L * 1024 * 1024;   // whole cache, oldest files removed first
    private static final int MAX_ITEM = 25 * 1024 * 1024;       // larger responses are not kept
    private static OfflineCache instance;

    private final Context app;
    private final File dir;

    static synchronized OfflineCache get(Context c) {
        if (instance == null) instance = new OfflineCache(c.getApplicationContext());
        return instance;
    }

    private OfflineCache(Context c) {
        app = c;
        dir = new File(c.getFilesDir(), "offline");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    // ------------------------------------------------------------------ network state

    /** True when the phone has a working internet connection (not just a network with no data). */
    static boolean online(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception e) { return true; }
    }

    /** True when there is any network at all (it may still have no data). */
    static boolean anyNetwork(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm == null || cm.getActiveNetwork() != null;
        } catch (Exception e) { return true; }
    }

    // ------------------------------------------------------------------ keys and files

    /** Cache-busting parameters (?t=1734690000000) are left out of the key, so the saved copy is found offline. */
    private static final List<String> BUSTERS = Arrays.asList("t", "_", "ts", "time", "nocache", "cb", "cachebust", "rnd", "rand", "r", "nc");

    /** JSONP callback name in a request (gviz responseHandler:xyz, callback=xyz), or "" if none. */
    static String jsonpName(String url) {
        java.util.regex.Matcher m = JSONP.matcher(url);
        return m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)) : "";
    }
    private static final java.util.regex.Pattern JSONP =
            java.util.regex.Pattern.compile("responseHandler(?::|%3A)([A-Za-z0-9_$.]+)|[?&](?:callback|jsonp)=([A-Za-z0-9_$.]+)");

    static String normalize(String url) {
        // a fresh callback name each time (rofrCb1734…) must not hide the saved copy
        String cb = jsonpName(url);
        if (!cb.isEmpty()) url = url.replace(cb, "__cb");
        // map tiles come from several mirror servers (mt0…mt3.google.com, a/b/c.tile.openstreetmap.org)
        url = url.replaceFirst("^https://mt[0-3]\\.google\\.com/", "https://mt.google.com/")
                .replaceFirst("^https://khms?[0-3]\\.google\\.com/", "https://khm.google.com/")
                .replaceFirst("^https://[abc]\\.tile\\.openstreetmap\\.org/", "https://tile.openstreetmap.org/");
        return normalizeQuery(url);
    }

    private static String normalizeQuery(String url) {
        try {
            Uri u = Uri.parse(url);
            String q = u.getEncodedQuery();
            if (q == null || q.isEmpty()) return stripFragment(url);
            StringBuilder keep = new StringBuilder();
            for (String part : q.split("&")) {
                int eq = part.indexOf('=');
                String name = eq < 0 ? part : part.substring(0, eq);
                String val = eq < 0 ? "" : part.substring(eq + 1);
                if (BUSTERS.contains(name.toLowerCase(Locale.US)) && val.matches("[0-9.]{6,}")) continue;
                if (keep.length() > 0) keep.append('&');
                keep.append(part);
            }
            Uri.Builder b = u.buildUpon().encodedQuery(keep.length() == 0 ? null : keep.toString()).fragment(null);
            return b.build().toString();
        } catch (Exception e) { return url; }
    }

    private static String stripFragment(String url) {
        int h = url.indexOf('#');
        return h < 0 ? url : url.substring(0, h);
    }

    private static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(Locale.US, "%02x", x));
            return b.toString();
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }

    private File body(String key) { return new File(dir, hash(key) + ".b"); }
    private File meta(String key) { return new File(dir, hash(key) + ".m"); }

    /** Google Sheet data answered from the saved copy: key -> when that copy was saved. Cleared by a fresh answer. */
    private final Map<String, Long> answeredFromCopy = new java.util.concurrent.ConcurrentHashMap<>();

    /** When the copy last given for this address was saved, or 0 if the last answer came from the internet. */
    long savedAt(String url) {
        Long t = answeredFromCopy.get(normalize(url));
        return t == null ? 0 : t;
    }

    boolean has(String url) { return body(normalize(url)).exists(); }

    private static byte[] readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            o.write(buf, 0, n);
            total += n;
            if (limit > 0 && total > limit) throw new IOException("too large");
        }
        return o.toByteArray();
    }

    private static void writeAtomic(File f, byte[] data) throws IOException {
        File tmp = new File(f.getPath() + ".tmp" + Thread.currentThread().getId());
        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(data); }
        if (!tmp.renameTo(f)) { //noinspection ResultOfMethodCallIgnored
            tmp.delete(); throw new IOException("rename failed"); }
    }

    private void store(String key, byte[] data, JSONObject m) {
        try {
            writeAtomic(body(key), data);
            writeAtomic(meta(key), m.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { /* storage full: carry on without a copy */ }
    }

    /** Saved text for a key (used for data that pages read with POST, e.g. Tiger Monitoring and Employee). */
    String getText(String key) {
        File f = body("text:" + key);
        if (!f.exists()) return null;
        try (InputStream in = new FileInputStream(f)) {
            //noinspection ResultOfMethodCallIgnored
            f.setLastModified(System.currentTimeMillis());
            return new String(readAll(in, 0), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    void putText(String key, String text) {
        if (text == null || text.length() > MAX_ITEM) return;
        try {
            JSONObject m = new JSONObject().put("ct", "application/json").put("t", System.currentTimeMillis());
            store("text:" + key, text.getBytes(StandardCharsets.UTF_8), m);
        } catch (Exception ignored) { }
    }

    /** Removes the oldest files when the cache is larger than MAX_BYTES. Run off the main thread. */
    void trim() {
        File[] files = dir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) {
            if (f.getName().contains(".tmp")) { //noinspection ResultOfMethodCallIgnored
                f.delete(); continue; }
            total += f.length();
        }
        if (total <= MAX_BYTES) return;
        Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : files) {
            if (total <= MAX_BYTES * 8 / 10) break;
            if (!f.getName().endsWith(".b")) continue;
            String base = f.getName().substring(0, f.getName().length() - 2);
            total -= f.length();
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            File m = new File(dir, base + ".m");
            total -= m.length();
            //noinspection ResultOfMethodCallIgnored
            m.delete();
        }
    }

    long sizeBytes() {
        File[] files = dir.listFiles();
        long t = 0;
        if (files != null) for (File f : files) t += f.length();
        return t;
    }

    // ------------------------------------------------------------------ whole module sites

    private static final List<String> SITE_SKIP_EXT = Arrays.asList("gs", "py", "md", "apk", "zip", "pdf", "xlsx", "xls", "docx", "mp4", "psd");
    private static final List<String> IMAGE_EXT = Arrays.asList("png", "jpg", "jpeg", "webp", "gif");

    /**
     * Saves every file of a module site (e.g. https://atrdbms.github.io/Watergrid/) on the phone, including
     * files a page only loads when a button is used (boundary layers that fill in range/section/beat from a
     * photo's latitude and longitude, beat lists, KML layers…). The file list comes from the module's public
     * GitHub repository. Files that have not changed since the last run are skipped. Run off the main thread.
     * Returns the number of files downloaded, or -1 if the list could not be read.
     */
    int saveSite(String siteUrl, String owner) {
        try {
            Uri u = Uri.parse(siteUrl);
            List<String> seg = u.getPathSegments();
            if (seg == null || seg.isEmpty()) return -1;
            String repo = seg.get(0);
            StringBuilder prefix = new StringBuilder();
            for (int i = 1; i < seg.size(); i++) {
                String x = seg.get(i);
                if (i == seg.size() - 1 && x.contains(".")) break;      // a file name, not a folder
                prefix.append(x).append('/');
            }
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + owner + "/" + repo
                    + "/git/trees/HEAD?recursive=1").openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            if (c.getResponseCode() != 200) return -1;
            JSONObject tree;
            try (InputStream in = c.getInputStream()) { tree = new JSONObject(new String(readAll(in, 0), StandardCharsets.UTF_8)); }
            org.json.JSONArray items = tree.optJSONArray("tree");
            if (items == null) return -1;
            int images = 0;
            for (int i = 0; i < items.length(); i++) {
                String path = items.getJSONObject(i).optString("path");
                if (IMAGE_EXT.contains(ext(path))) images++;
            }
            boolean manyImages = images > 400;     // map tile folders (e.g. RoFR): those are saved as they are viewed
            long budget = 80L * 1024 * 1024;
            int saved = 0;
            String base = u.getScheme() + "://" + u.getHost() + "/" + repo + "/";
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                if (!"blob".equals(it.optString("type"))) continue;
                String path = it.optString("path");
                long size = it.optLong("size");
                String e = ext(path);
                if (!path.startsWith(prefix.toString()) && !path.startsWith("assets/")) continue;
                if (path.startsWith(".") || path.contains("/.") || path.startsWith("android/") || path.startsWith("apps-script/")) continue;
                if (SITE_SKIP_EXT.contains(e) || !path.contains(".")) continue;
                if (IMAGE_EXT.contains(e) && (manyImages || size > 4L * 1024 * 1024)) continue;   // keeps map backgrounds like encroachment/enc/base_2026.jpg
                if (size > 15L * 1024 * 1024 || size > budget) continue;
                if (!online(app)) break;
                String url = base + Uri.encode(path, "/");
                String key = normalize(url);
                String sha = it.optString("sha");
                String dirKey = null;                                      // folder/index.html is opened as folder/
                if (path.equals("index.html") || path.endsWith("/index.html"))
                    dirKey = normalize(base + Uri.encode(path.substring(0, path.length() - "index.html".length()), "/"));
                if (sha.equals(metaField(key, "sha")) && (dirKey == null || body(dirKey).exists())) continue;
                if (download(url, key, sha)) {
                    saved++; budget -= size;
                    if (dirKey != null) copyEntry(key, dirKey);
                }
            }
            return saved;
        } catch (Exception e) { return -1; }
    }

    private void copyEntry(String from, String to) {
        try {
            byte[] b, m;
            try (InputStream in = new FileInputStream(body(from))) { b = readAll(in, 0); }
            try (InputStream in = new FileInputStream(meta(from))) { m = readAll(in, 0); }
            writeAtomic(body(to), b);
            writeAtomic(meta(to), m);
        } catch (Exception ignored) { }
    }

    private static String ext(String path) {
        int d = path.lastIndexOf('.'), s = path.lastIndexOf('/');
        return d > s ? path.substring(d + 1).toLowerCase(Locale.US) : "";
    }

    private String metaField(String key, String field) {
        File m = meta(key);
        if (!m.exists()) return null;
        try (InputStream in = new FileInputStream(m)) {
            return new JSONObject(new String(readAll(in, 0), StandardCharsets.UTF_8)).optString(field, null);
        } catch (Exception e) { return null; }
    }

    private boolean download(String url, String key, String sha) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            if (c.getResponseCode() != 200) { c.disconnect(); return false; }
            String ct = c.getContentType();
            if (ct == null || ct.isEmpty()) ct = guessType(url);
            byte[] data;
            try (InputStream in = c.getInputStream()) { data = readAll(in, MAX_ITEM); }
            String acao = c.getHeaderField("Access-Control-Allow-Origin");
            c.disconnect();
            JSONObject m = new JSONObject().put("ct", ct).put("t", System.currentTimeMillis()).put("url", url).put("sha", sha);
            if (acao != null) m.put("acao", acao);
            store(key, data, m);
            return true;
        } catch (Exception e) { return false; }
    }

    // ------------------------------------------------------------------ WebView requests

    /** Map tiles and versioned libraries never change: use the saved copy first. */
    static boolean cacheFirst(Uri u) {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
        String path = u.getPath() == null ? "" : u.getPath();
        if (path.contains("/tile/") || path.matches(".*/\\d{1,2}/\\d+/\\d+(\\.(png|jpe?g|webp|pbf))?$")) return true;
        if (host.contains("arcgisonline.com") || host.contains("maptiles.arcgis.com") || host.startsWith("mt")
                && host.endsWith(".google.com") || host.contains("tile.openstreetmap") || host.contains("tiles.")) return true;
        return host.equals("unpkg.com") || host.equals("cdn.jsdelivr.net") || host.equals("cdnjs.cloudflare.com")
                || host.equals("fonts.gstatic.com");
    }

    private static boolean skip(Uri u, String url) {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.US);
        if (host.equals("accounts.google.com") || host.endsWith("duckdns.org")) return true;
        String l = url.toLowerCase(Locale.US);
        return l.endsWith(".apk") || l.contains("apk-version.json") || l.endsWith(".mp4") || l.endsWith(".webm");
    }

    /**
     * Answers a GET request from the saved copy or the network (saving a copy). Returns null to let the
     * WebView load it itself (not a GET, not cacheable, or no copy while offline).
     * {@code shim} is put at the top of ATR pages (offline record queue), may be null.
     */
    WebResourceResponse intercept(WebResourceRequest req, String ownHost, String shim) {
        try {
            if (!"GET".equalsIgnoreCase(req.getMethod())) return null;
            Uri u = req.getUrl();
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.US);
            if (!scheme.equals("https") && !scheme.equals("http")) return null;
            String url = u.toString();
            Map<String, String> h = req.getRequestHeaders();
            if (h != null) for (String k : h.keySet()) if ("range".equalsIgnoreCase(k)) return null;
            if (skip(u, url)) return null;
            boolean own = ownHost.equalsIgnoreCase(u.getHost());
            if (own && u.getPath() != null && (u.getPath().startsWith(CARTOSAT) || u.getPath().startsWith(SENTINEL2))) {
                // Cartosat and Sentinel-2 maps of the reserve built into the app: always use them, online or not (they never change)
                WebResourceResponse r = fromBundle(u, null);
                if (r != null) return r;
            }
            String key = normalize(url);
            boolean online = online(app);

            if (cacheFirst(u) || !online) {
                WebResourceResponse r = fromCache(key, own ? shim : null, url);
                if (r == null && !online && own) r = fromBundle(u, shim);
                if (r == null && !own) r = libFromBundle(key);
                if (r != null) return r;
                if (!online && !anyNetwork(app)) return null;
            }
            try {
                return fromNetwork(req, url, key, own, own ? shim : null);
            } catch (Exception netError) {
                WebResourceResponse r = fromCache(key, own ? shim : null, url);   // weak signal: fall back to the saved copy
                return r != null || !own ? r : fromBundle(u, shim);
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Cartosat-1 tiles of the reserve (RoFR site layer), built into the APK as assets/www/atr-rofr/cartosat/{z}/{x}/{y}.webp. */
    static final String CARTOSAT = "/atr-rofr/cartosat/";
    /** Sentinel-2 colour tiles of the reserve (repo assets/s2/, bundled with the dashboard as assets/www/atr-dbms/assets/s2/). */
    static final String SENTINEL2 = "/atr-dbms/assets/s2/";

    /**
     * Files built into the APK: the dashboard (assets/www/atr-dbms/…), every module site (assets/www/<repo>/…,
     * copied by the build from each module's repository), which work offline even before the first online
     * visit, and the Cartosat map tiles (assets/www/atr-rofr/cartosat/…). A newer saved copy is used first.
     */
    private WebResourceResponse fromBundle(Uri u, String shim) {
        String path = u.getPath() == null ? "" : u.getPath();
        if (!path.startsWith("/") || path.length() < 2 || path.contains("..")) return null;
        if (path.endsWith("/")) path += "index.html";
        byte[] data = asset("www" + path);
        if (data == null && path.lastIndexOf('.') < path.lastIndexOf('/')) {   // folder link without the final "/"
            path += "/index.html";
            data = asset("www" + path);
        }
        if (data == null) return null;
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        headers.put("X-ATR-Offline", "built into the app");
        headers.put("Access-Control-Allow-Origin", "*");
        return respond(guessType(path), data, headers, shim);
    }

    /**
     * Map, chart and sheet libraries that modules load from unpkg, jsDelivr and cdnjs, built into the APK as
     * assets/cdn/<SHA-1 of the address> (tools/bundle_modules.py), so maps work on a phone that has not saved the modules yet.
     */
    private WebResourceResponse libFromBundle(String key) {
        byte[] data = asset("cdn/" + hash(key));
        if (data == null) return null;
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        headers.put("X-ATR-Offline", "built into the app");
        headers.put("Access-Control-Allow-Origin", "*");
        return respond(guessType(key), data, headers, null);
    }

    /** True when the page is built into the app (works offline even if never saved). */
    boolean inBundle(String url) {
        try {
            Uri u = Uri.parse(url);
            if (!"atrdbms.github.io".equalsIgnoreCase(u.getHost())) return false;
            String p = u.getPath() == null ? "/" : u.getPath();
            if (p.endsWith("/")) p += "index.html";
            if (p.contains("..")) return false;
            if (asset("www" + p) != null) return true;
            return p.lastIndexOf('.') < p.lastIndexOf('/') && asset("www" + p + "/index.html") != null;
        } catch (Exception e) { return false; }
    }

    private byte[] asset(String name) {
        try (InputStream in = app.getAssets().open(name)) { return readAll(in, 0); } catch (Exception e) { return null; }
    }

    private WebResourceResponse fromCache(String key, String shim) { return fromCache(key, shim, null); }

    private WebResourceResponse fromCache(String key, String shim, String requestUrl) {
        File b = body(key), m = meta(key);
        if (!b.exists() || !m.exists()) return null;
        try {
            JSONObject meta;
            try (InputStream in = new FileInputStream(m)) { meta = new JSONObject(new String(readAll(in, 0), StandardCharsets.UTF_8)); }
            byte[] data;
            try (InputStream in = new FileInputStream(b)) { data = readAll(in, 0); }
            //noinspection ResultOfMethodCallIgnored
            b.setLastModified(System.currentTimeMillis());
            String savedCb = meta.optString("cb", ""), wantCb = requestUrl == null ? "" : jsonpName(requestUrl);
            if (!savedCb.isEmpty() && !wantCb.isEmpty() && !savedCb.equals(wantCb)) {
                String t = new String(data, StandardCharsets.UTF_8);
                int at = t.indexOf(savedCb);
                if (at >= 0) data = (t.substring(0, at) + wantCb + t.substring(at + savedCb.length())).getBytes(StandardCharsets.UTF_8);
            }
            if (requestUrl != null && requestUrl.contains(".google.com/") && (requestUrl.contains("/spreadsheets/") || requestUrl.contains("/macros/")))
                answeredFromCopy.put(key, meta.optLong("t"));
            Map<String, String> headers = new HashMap<>();
            if (meta.has("acao")) headers.put("Access-Control-Allow-Origin", meta.optString("acao"));
            if (meta.has("acac")) headers.put("Access-Control-Allow-Credentials", meta.optString("acac"));
            headers.put("Cache-Control", "no-store");
            headers.put("X-ATR-Offline", "saved copy");
            return respond(meta.optString("ct", "application/octet-stream"), data, headers, shim);
        } catch (Exception e) { return null; }
    }

    private WebResourceResponse fromNetwork(WebResourceRequest req, String url, String key, boolean own, String shim) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        boolean main = req.isForMainFrame();
        // page navigations must keep their real address (relative links), so the WebView follows those redirects itself
        c.setInstanceFollowRedirects(!main);
        boolean haveCopy = body(key).exists();
        c.setConnectTimeout(haveCopy ? 8000 : 15000);
        c.setReadTimeout(haveCopy ? 15000 : 30000);
        Map<String, String> rh = req.getRequestHeaders();
        if (rh != null) for (Map.Entry<String, String> e : rh.entrySet()) {
            String k = e.getKey();
            if (k == null || k.equalsIgnoreCase("accept-encoding") || k.equalsIgnoreCase("cookie")) continue;
            c.setRequestProperty(k, e.getValue());
        }
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
        int code = c.getResponseCode();
        if (code >= 300 && code < 400) { c.disconnect(); return null; }   // WebView handles the redirect
        Map<String, List<String>> hf = c.getHeaderFields();
        if (hf != null) {
            List<String> sc = hf.get("Set-Cookie");
            if (sc != null) for (String s : sc) CookieManager.getInstance().setCookie(url, s);
        }
        String ct = c.getContentType();
        if (ct == null || ct.isEmpty()) ct = guessType(url);
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        byte[] data = in == null ? new byte[0] : readAll(in, 0);
        String acao = c.getHeaderField("Access-Control-Allow-Origin");
        String acac = c.getHeaderField("Access-Control-Allow-Credentials");
        String reason = c.getResponseMessage();
        c.disconnect();
        if (code >= 500 && haveCopy) {
            WebResourceResponse saved = fromCache(key, shim, url);
            if (saved != null) return saved;
        }
        Map<String, String> headers = new HashMap<>();
        if (acao != null) headers.put("Access-Control-Allow-Origin", acao);
        if (acac != null) headers.put("Access-Control-Allow-Credentials", acac);
        headers.put("Cache-Control", "no-store");
        if (code == 200 && data.length > 0 && data.length <= MAX_ITEM) {
            JSONObject m = new JSONObject().put("ct", ct).put("t", System.currentTimeMillis()).put("url", url);
            if (!jsonpName(url).isEmpty()) m.put("cb", jsonpName(url));
            if (acao != null) m.put("acao", acao);
            if (acac != null) m.put("acac", acac);
            store(key, data, m);
        }
        answeredFromCopy.remove(key);
        WebResourceResponse r = respond(ct, data, headers, shim);
        if (code != 200) {
            r.setStatusCodeAndReasonPhrase(code, reason == null || reason.isEmpty() ? "Error" : reason);
        }
        return r;
    }

    private static String guessType(String url) {
        String l = url.toLowerCase(Locale.US);
        if (l.endsWith(".js")) return "application/javascript";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".json") || l.endsWith(".geojson")) return "application/json";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".svg")) return "image/svg+xml";
        if (l.endsWith(".html") || l.endsWith("/")) return "text/html; charset=utf-8";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return "image/jpeg";
        if (l.endsWith(".webp")) return "image/webp";
        if (l.endsWith(".wasm")) return "application/wasm";
        if (l.endsWith(".gz") || l.endsWith(".bin")) return "application/octet-stream";
        if (l.endsWith(".kml")) return "text/xml; charset=utf-8";
        if (l.endsWith(".csv") || l.endsWith(".txt")) return "text/plain; charset=utf-8";
        return "text/html; charset=utf-8";
    }

    private static WebResourceResponse respond(String contentType, byte[] data, Map<String, String> headers, String shim) {
        String mime = contentType, enc = null;
        int semi = contentType.indexOf(';');
        if (semi >= 0) {
            mime = contentType.substring(0, semi).trim();
            String rest = contentType.substring(semi + 1);
            int cs = rest.toLowerCase(Locale.US).indexOf("charset=");
            if (cs >= 0) enc = rest.substring(cs + 8).trim().replace("\"", "");
        }
        if (mime.equalsIgnoreCase("text/html")) {
            if (enc == null) enc = "utf-8";
            if (shim != null) data = inject(data, enc, shim);
        }
        WebResourceResponse r = new WebResourceResponse(mime, enc, new ByteArrayInputStream(data));
        r.setResponseHeaders(headers);
        return r;
    }

    /** Puts the offline script first in the page's head, before the page's own scripts run. */
    private static byte[] inject(byte[] html, String enc, String shim) {
        try {
            String s = new String(html, enc);
            String tag = "<script>" + shim + "</script>";
            String lower = s.length() > 4096 ? s.substring(0, 4096).toLowerCase(Locale.US) : s.toLowerCase(Locale.US);
            int at = -1;
            int head = lower.indexOf("<head");
            if (head >= 0) at = lower.indexOf('>', head) + 1;
            if (at <= 0) {
                int doctype = lower.indexOf("<!doctype");
                at = doctype >= 0 ? lower.indexOf('>', doctype) + 1 : 0;
            }
            // keep <meta charset> in the first bytes of the page
            int metaCs = lower.indexOf("<meta charset");
            if (metaCs >= 0 && metaCs >= at) at = lower.indexOf('>', metaCs) + 1;
            return (s.substring(0, at) + tag + s.substring(at)).getBytes(enc);
        } catch (Exception e) { return html; }
    }
}
