package org.atr.dbms;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The patrol track recorded by {@link TrackingService}. Kept in memory and saved to a file
 * after every point, so nothing is lost if Android stops the app.
 * Point format matches the Basecamp website: [lat, lon, timeMillis, accuracyMetres].
 */
public final class TrackStore {
    private static TrackStore instance;

    private final File file;
    private final List<double[]> pts = new ArrayList<>();
    private boolean on;
    private double[] last;          // latest fix even if not stored: lat, lon, acc, time
    private String status = "";     // "", "nogps", "denied"

    private TrackStore(Context ctx) {
        file = new File(ctx.getFilesDir(), "track.json");
        load();
    }

    public static synchronized TrackStore get(Context ctx) {
        if (instance == null) instance = new TrackStore(ctx.getApplicationContext());
        return instance;
    }

    public synchronized boolean isOn() { return on; }
    public synchronized int size() { return pts.size(); }

    public synchronized void setOn(boolean value) { on = value; if (!value) status = ""; save(); }
    public synchronized void setStatus(String s) { status = s == null ? "" : s; }

    public synchronized void clear() { pts.clear(); last = null; save(); }

    /** Same filter as the website: drop fixes worse than 50 m, and fixes that have not moved. */
    public synchronized boolean add(double lat, double lon, float acc, long time) {
        last = new double[]{lat, lon, acc, time};
        status = "";
        if (acc > 50) return false;
        if (!pts.isEmpty()) {
            double[] p = pts.get(pts.size() - 1);
            if (metres(p[0], p[1], lat, lon) < Math.max(5, acc / 2)) return false;
        }
        pts.add(new double[]{round6(lat), round6(lon), time, Math.round(acc)});
        save();
        return true;
    }

    public synchronized double km() {
        double m = 0;
        for (int i = 1; i < pts.size(); i++) {
            double[] a = pts.get(i - 1), b = pts.get(i);
            m += metres(a[0], a[1], b[0], b[1]);
        }
        return m / 1000.0;
    }

    public synchronized long startTime() { return pts.isEmpty() ? 0 : (long) pts.get(0)[2]; }

    public synchronized String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("on", on);
            o.put("status", status);
            o.put("pts", ptsArray());
            if (last != null) {
                JSONArray l = new JSONArray();
                l.put(last[0]); l.put(last[1]); l.put(last[2]); l.put((long) last[3]);
                o.put("last", l);
            }
            return o.toString();
        } catch (Exception e) {
            return "{\"on\":false,\"pts\":[]}";
        }
    }

    private JSONArray ptsArray() throws Exception {
        JSONArray arr = new JSONArray();
        for (double[] p : pts) {
            JSONArray a = new JSONArray();
            a.put(p[0]); a.put(p[1]); a.put((long) p[2]); a.put((long) p[3]);
            arr.put(a);
        }
        return arr;
    }

    private void save() {
        try {
            JSONObject o = new JSONObject();
            o.put("on", on);
            o.put("pts", ptsArray());
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(file);
        } catch (Exception ignored) { }
    }

    private void load() {
        if (!file.exists()) return;
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            JSONObject o = new JSONObject(new String(buf.toByteArray(), StandardCharsets.UTF_8));
            on = o.optBoolean("on", false);
            JSONArray arr = o.optJSONArray("pts");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONArray a = arr.getJSONArray(i);
                    pts.add(new double[]{a.getDouble(0), a.getDouble(1), a.getDouble(2), a.optDouble(3, 0)});
                }
            }
        } catch (Exception ignored) { }
    }

    private static double round6(double v) { return Math.round(v * 1e6) / 1e6; }

    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000, dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
