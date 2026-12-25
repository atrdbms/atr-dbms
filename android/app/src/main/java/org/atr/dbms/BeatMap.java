package org.atr.dbms;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** ATR beat boundaries (assets/map/beats.js, built into the app): finds the beat, section, range and division of a point. */
final class BeatMap {
    static final class Beat {
        String division = "", range = "", section = "", beat = "";
        private double[][] rings;                       // x0,y0,x1,y1... ; the first ring is the outline, others are holes
        private double minX = 180, minY = 90, maxX = -180, maxY = -90;
    }

    private static final class Near { Beat beat; boolean inside; double metres; }

    /** A satellite point this close to a boundary can belong to either beat; the FSI portal lists both too. */
    private static final double EDGE_M = 200;
    /** A point outside every beat goes to the nearest one, if it is not farther than this. */
    private static final double OUTSIDE_M = 2000;

    final List<Beat> beats = new ArrayList<>();

    static BeatMap parse(String js) throws JSONException {
        JSONArray f = new JSONObject(js.substring(js.indexOf('{'), js.lastIndexOf('}') + 1)).getJSONArray("features");
        BeatMap m = new BeatMap();
        for (int i = 0; i < f.length(); i++) {
            JSONObject p = f.getJSONObject(i).getJSONObject("properties"), g = f.getJSONObject(i).getJSONObject("geometry");
            JSONArray c = g.getJSONArray("coordinates");
            boolean multi = "MultiPolygon".equals(g.getString("type"));
            for (int k = 0; k < (multi ? c.length() : 1); k++) {
                Beat b = new Beat();
                b.division = p.optString("division"); b.range = p.optString("range");
                b.section = p.optString("section"); b.beat = p.optString("beat");
                JSONArray poly = multi ? c.getJSONArray(k) : c;
                b.rings = new double[poly.length()][];
                for (int r = 0; r < poly.length(); r++) {
                    JSONArray ring = poly.getJSONArray(r);
                    double[] v = new double[ring.length() * 2];
                    for (int n = 0; n < ring.length(); n++) {
                        double x = v[2 * n] = ring.getJSONArray(n).getDouble(0), y = v[2 * n + 1] = ring.getJSONArray(n).getDouble(1);
                        b.minX = Math.min(b.minX, x); b.maxX = Math.max(b.maxX, x);
                        b.minY = Math.min(b.minY, y); b.maxY = Math.max(b.maxY, y);
                    }
                    b.rings[r] = v;
                }
                m.beats.add(b);
            }
        }
        return m;
    }

    /** The beat holding the point first, then beats whose boundary is within 200 m; empty if far outside the reserve. */
    List<Beat> at(double lat, double lon) {
        List<Near> near = new ArrayList<>();
        double pad = 0.02;   // a little over 2 km
        for (Beat b : beats) {
            if (lon < b.minX - pad || lon > b.maxX + pad || lat < b.minY - pad || lat > b.maxY + pad) continue;
            Near n = new Near();
            n.beat = b; n.metres = Double.MAX_VALUE;
            for (int r = 0; r < b.rings.length; r++) {
                if (inside(b.rings[r], lon, lat)) n.inside = r == 0;
                n.metres = Math.min(n.metres, distance(b.rings[r], lon, lat));
            }
            if (n.inside || n.metres <= OUTSIDE_M) near.add(n);
        }
        Collections.sort(near, (a, b) -> a.inside != b.inside ? (a.inside ? -1 : 1) : Double.compare(a.metres, b.metres));
        List<Beat> out = new ArrayList<>();
        if (near.isEmpty()) return out;
        double limit = near.get(0).inside ? EDGE_M : near.get(0).metres + EDGE_M;
        for (Near n : near) if (n.inside || n.metres <= limit) out.add(n.beat);
        return out;
    }

    private static boolean inside(double[] r, double x, double y) {
        boolean in = false;
        for (int i = 0, j = r.length - 2; i < r.length; j = i, i += 2)
            if ((r[i + 1] > y) != (r[j + 1] > y) && x < (r[j] - r[i]) * (y - r[i + 1]) / (r[j + 1] - r[i + 1]) + r[i]) in = !in;
        return in;
    }

    private static double distance(double[] r, double x, double y) {
        double kx = Math.cos(Math.toRadians(y)) * 111320, ky = 110574, best = Double.MAX_VALUE;
        for (int i = 2; i < r.length; i += 2) {
            double ax = (r[i - 2] - x) * kx, ay = (r[i - 1] - y) * ky, dx = (r[i] - x) * kx - ax, dy = (r[i + 1] - y) * ky - ay;
            double len = dx * dx + dy * dy, t = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
            best = Math.min(best, Math.hypot(ax + t * dx, ay + t * dy));
        }
        return best;
    }

    /** "Rampur (W)", "RAMPUR W BEAT" and "Rampur W" are the same name. */
    static String key(String s) {
        return s == null ? "" : s.toUpperCase(Locale.US).replaceAll("\\b(BEAT|SECTION|RANGE|DIVISION)\\b", "").replaceAll("[^A-Z0-9]", "");
    }
}
