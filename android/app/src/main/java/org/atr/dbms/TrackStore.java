package org.atr.dbms;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The patrol track recorded by {@link TrackingService}. Kept in memory; each new point is
 * appended as one short line to a file (no full rewrite), so a long patrol stays fast and
 * nothing is lost if Android stops the app.
 * Point format matches the Basecamp website: [lat, lon, timeMillis, accuracyMetres].
 */
public final class TrackStore {
    private static TrackStore instance;

    private final File file, stateFile;
    private final List<double[]> pts = new ArrayList<>();
    private boolean on;
    private double metres;          // running total, so the distance is not recomputed per point
    private double[] last;          // latest fix even if not stored: lat, lon, acc, time
    private String status = "";     // "", "nogps", "denied"
    private int generation;         // changes when the track is cleared, so the page reloads it

    private TrackStore(Context ctx) {
        file = new File(ctx.getFilesDir(), "track.csv");
        stateFile = new File(ctx.getFilesDir(), "track.on");
        load();
    }

    public static synchronized TrackStore get(Context ctx) {
        if (instance == null) instance = new TrackStore(ctx.getApplicationContext());
        return instance;
    }

    public synchronized boolean isOn() { return on; }
    public synchronized int size() { return pts.size(); }
    public synchronized double km() { return metres / 1000.0; }
    public synchronized long startTime() { return pts.isEmpty() ? 0 : (long) pts.get(0)[2]; }

    public synchronized void setOn(boolean value) {
        on = value;
        if (!value) status = "";
        try {
            if (value) { //noinspection ResultOfMethodCallIgnored
                stateFile.createNewFile();
            } else { //noinspection ResultOfMethodCallIgnored
                stateFile.delete();
            }
        } catch (Exception ignored) { }
    }

    public synchronized void setStatus(String s) { status = s == null ? "" : s; }

    public synchronized void clear() {
        pts.clear(); last = null; metres = 0; generation++;
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /** Same filter as the website: drop fixes worse than 50 m, and fixes that have not moved. */
    public synchronized boolean add(double lat, double lon, float acc, long time) {
        last = new double[]{lat, lon, acc, time};
        status = "";
        if (acc > 50) return false;
        double step = 0;
        if (!pts.isEmpty()) {
            double[] p = pts.get(pts.size() - 1);
            step = metres(p[0], p[1], lat, lon);
            if (step < Math.max(5, acc / 2)) return false;
        }
        double[] np = {round6(lat), round6(lon), time, Math.round(acc)};
        pts.add(np);
        metres += step;
        try (FileWriter w = new FileWriter(file, true)) {
            w.write(line(np));
        } catch (Exception ignored) { }
        return true;
    }

    /** Whole track as JSON. */
    public String toJson() { return toJsonSince(0, -1); }

    /**
     * Only the points from index {@code from} on, so the page can poll often without copying
     * the whole track each time. If the track was cleared since (generation differs) the page
     * gets everything again.
     */
    public synchronized String toJsonSince(int from, int gen) {
        if (gen != generation || from < 0 || from > pts.size()) from = 0;
        StringBuilder b = new StringBuilder(64 + (pts.size() - from) * 44);
        b.append("{\"on\":").append(on)
                .append(",\"status\":\"").append(status).append('"')
                .append(",\"gen\":").append(generation)
                .append(",\"from\":").append(from)
                .append(",\"total\":").append(pts.size())
                .append(",\"km\":").append(String.format(Locale.US, "%.4f", metres / 1000.0))
                .append(",\"pts\":[");
        for (int i = from; i < pts.size(); i++) {
            double[] p = pts.get(i);
            if (i > from) b.append(',');
            b.append(String.format(Locale.US, "[%.6f,%.6f,%d,%d]", p[0], p[1], (long) p[2], (long) p[3]));
        }
        b.append(']');
        if (last != null) b.append(String.format(Locale.US, ",\"last\":[%.6f,%.6f,%.0f,%d]", last[0], last[1], last[2], (long) last[3]));
        return b.append('}').toString();
    }

    private static String line(double[] p) {
        return String.format(Locale.US, "%.6f,%.6f,%d,%d\n", p[0], p[1], (long) p[2], (long) p[3]);
    }

    private void load() {
        on = stateFile.exists();
        if (!file.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String s;
            while ((s = r.readLine()) != null) {
                String[] a = s.split(",");
                if (a.length < 4) continue;
                try {
                    double[] p = {Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3])};
                    if (!pts.isEmpty()) { double[] q = pts.get(pts.size() - 1); metres += metres(q[0], q[1], p[0], p[1]); }
                    pts.add(p);
                } catch (NumberFormatException ignored) { }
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
