package org.atr.dbms;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Outline of all compartments together (assets/forest-area.txt, made by android/tools/forest_area.py). The phone compares
 * its position with it by itself, also without internet. Keep `inside` in step with inForest in apps-script/LiveRecord.gs.
 */
final class ForestArea {
    /** Up to this far outside the boundary counts as near the forest: looked at more often, still never recorded. */
    static final double NEAR_M = 500;

    private final List<double[]> rings = new ArrayList<>();   // x, y, x, y ... in metres
    private static ForestArea loaded;

    static synchronized ForestArea get(Context c) {
        if (loaded != null) return loaded;
        try (InputStream in = c.getAssets().open("forest-area.txt")) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return loaded = new ForestArea(o.toString("UTF-8"));
        } catch (Exception e) { return null; }
    }

    ForestArea(String text) {
        for (String s : text.split("\n")) {
            if (s.isEmpty()) continue;
            List<Double> p = new ArrayList<>();
            int i = 0; int[] at = {0, 0};
            while (i < s.length()) {
                for (int k = 0; k < 2; k++) {
                    int v = 0, shift = 0, b;
                    do { b = s.charAt(i++) - 63; v |= (b & 31) << shift; shift += 5; } while (b >= 32);
                    at[k] += (v & 1) != 0 ? ~(v >> 1) : v >> 1;
                }
                p.add(x(at[1] / 1e5)); p.add(y(at[0] / 1e5));
            }
            double[] r = new double[p.size()];
            for (int j = 0; j < r.length; j++) r[j] = p.get(j);
            rings.add(r);
        }
        if (rings.isEmpty()) throw new IllegalArgumentException("empty outline");
    }

    private static double x(double lon) { return lon * 106790.6; }
    private static double y(double lat) { return lat * 110600; }

    /** Metres to the boundary: positive outside, negative inside. */
    double distance(double lat, double lon) {
        double x = x(lon), y = y(lat), near = Double.MAX_VALUE;
        boolean in = false;
        for (double[] r : rings) {
            for (int i = 2; i < r.length; i += 2) {
                double ax = r[i - 2], ay = r[i - 1], dx = r[i] - ax, dy = r[i + 1] - ay, len = dx * dx + dy * dy;
                if ((ay > y) != (r[i + 1] > y) && x < ax + dx * (y - ay) / dy) in = !in;
                double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len));
                double ex = ax + t * dx - x, ey = ay + t * dy - y;
                near = Math.min(near, ex * ex + ey * ey);
            }
        }
        return in ? -Math.sqrt(near) : Math.sqrt(near);
    }

    /** Surely inside: a rough position (over 100 m) near the boundary counts as outside. */
    static boolean inside(double distance, double accuracy) { return distance < 0 && (accuracy <= 100 || -distance >= accuracy); }

    /** True when a better position could not change what is done with this one; then GPS need not run on. */
    static boolean clearlyOutside(double distance, double accuracy) { return distance > NEAR_M + 2 * accuracy; }

    /**
     * Wait until the next look from outside the forest: the time a vehicle at 60 km/h needs to come within 500 m, at least
     * 5 minutes. On a phone that is not moving it doubles, up to 15 minutes, to save battery.
     */
    static long waitOutside(double distance, double before, long waited, long most) {
        long min = 5 * 60_000L, way = (long) ((distance - NEAR_M) / (60 / 3.6) * 1000);
        long still = before > 0 && Math.abs(distance - before) < 200 ? Math.min(2 * waited, 15 * 60_000L) : min;
        return Math.min(most, Math.max(min, Math.max(still, way)));
    }
}
