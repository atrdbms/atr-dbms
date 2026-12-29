package org.atr.dbms;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When the FSI portal is read next: often in the hours when new satellite fire points are published, once an hour
 * at other times. The hours are India time, whatever the phone is set to.
 */
final class FireTimes {
    private static final long MIN = 60_000L, DAY = 24 * 60, INDIA = 330 * MIN;
    private static final Pattern ONE = Pattern.compile("([01]?\\d|2[0-3]):([0-5]\\d)-([01]?\\d|2[0-3]):([0-5]\\d)");

    private final List<int[]> windows = new ArrayList<>();   // minutes of the day, start and end

    /** "09:30-11:30,21:30-02:30"; a part that cannot be read is left out. Nothing readable = often all day. */
    FireTimes(String text) {
        for (String s : text.split(",")) {
            Matcher m = ONE.matcher(s.trim());
            if (m.matches()) windows.add(new int[]{minute(m, 1), minute(m, 3)});
        }
    }

    private static int minute(Matcher m, int g) { return Integer.parseInt(m.group(g)) * 60 + Integer.parseInt(m.group(g + 1)); }

    /** True in a window; one that ends before it starts runs past midnight. */
    boolean often(long time) {
        if (windows.isEmpty()) return true;
        long t = Math.floorMod((time + INDIA) / MIN, DAY);
        for (int[] w : windows) if (w[0] <= w[1] ? t >= w[0] && t <= w[1] : t >= w[0] || t <= w[1]) return true;
        return false;
    }

    /** Time of the check after one at `last`: `often` later inside a window, else at the next window's start, at most `rare` later. */
    long next(long last, long often, long rare) {
        if (often(last + often)) return last + often;
        for (long t = (last + often) / MIN * MIN + MIN; t < last + rare; t += MIN) if (often(t)) return t;
        return last + Math.max(often, rare);
    }

    /** "9:30 AM to 11:30 AM" for each window. */
    List<String> labels() {
        List<String> out = new ArrayList<>();
        for (int[] w : windows) out.add(clock(w[0]) + " to " + clock(w[1]));
        return out;
    }

    private static String clock(int m) {
        int h = m / 60;
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m % 60, h < 12 ? "AM" : "PM");
    }
}
