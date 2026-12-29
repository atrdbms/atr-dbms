package org.atr.dbms;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the result table of the FSI fire point search page. Columns are found by their headings. */
final class FirePoints {
    private FirePoints() { }

    static final class FormatException extends Exception {
        FormatException(String m) { super(m); }
    }

    static final class Fire {
        String date = "", time = "", source = "", lat = "", lon = "", circle = "", division = "", range = "", block = "", beat = "";
        String section = "", near = "";   // from the reserve's own map (FireDuty.name)

        String key() { return date + "|" + time + "|" + lat + "|" + lon + "|" + source; }

        JSONObject json() throws JSONException {
            return new JSONObject().put("date", date).put("time", time).put("source", source).put("lat", lat).put("lon", lon)
                    .put("division", division).put("range", range).put("section", section).put("beat", beat).put("near", near);
        }
    }

    private static final Pattern TABLE = Pattern.compile("<table[^>]*id=\"firepoint-search-dt\".*?</table>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern CELL = Pattern.compile("<t([hd])(?:\\s[^>]*)?>(.*?)</t[hd]>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern ATR = Pattern.compile("AMA?RABAD", Pattern.CASE_INSENSITIVE);

    /** Fire points of the Amrabad circle, in the portal's order (newest first). */
    static List<Fire> parse(String html) throws FormatException {
        Matcher t = TABLE.matcher(html);
        if (!t.find()) {
            // with no fire points the portal leaves the table out, but its script still names it
            if (html.contains("firepoint-search-dt")) return new ArrayList<>();
            throw new FormatException("no result table");
        }
        List<String> head = null;
        Map<String, Fire> out = new LinkedHashMap<>();
        Matcher r = ROW.matcher(t.group());
        while (r.find()) {
            List<String> cells = new ArrayList<>();
            boolean th = false;
            Matcher c = CELL.matcher(r.group(1));
            while (c.find()) { th |= c.group(1).equalsIgnoreCase("h"); cells.add(text(c.group(2))); }
            if (th) {
                head = new ArrayList<>();
                for (String s : cells) head.add(s.toLowerCase(Locale.US));
                for (String need : new String[]{"fire date", "time", "lat", "lon", "circle", "beat"})
                    if (!head.contains(need)) throw new FormatException("no column " + need);
                continue;
            }
            if (head == null) throw new FormatException("no headings");
            if (cells.size() < head.size()) continue;   // a "no records" line
            Fire f = new Fire();
            f.date = at(head, cells, "fire date"); f.time = at(head, cells, "time"); f.source = at(head, cells, "source");
            f.lat = at(head, cells, "lat"); f.lon = at(head, cells, "lon"); f.circle = at(head, cells, "circle");
            f.division = at(head, cells, "division"); f.range = at(head, cells, "range");
            f.block = at(head, cells, "block"); f.beat = at(head, cells, "beat");
            if (!f.date.matches("\\d{4}-\\d{2}-\\d{2}") || !f.lat.matches("-?[0-9.]+") || !f.lon.matches("-?[0-9.]+"))
                throw new FormatException("unexpected values");
            if (!ATR.matcher(f.circle).find()) continue;   // never alarm for another circle
            // a point on a boundary is listed once for each beat: one fire, both beat names
            add(out, java.util.Collections.singletonList(f));
        }
        return new ArrayList<>(out.values());
    }

    /** Adds the fires of one more page; a fire already there gets the other beat's name too. */
    static void add(Map<String, Fire> to, List<Fire> fires) {
        for (Fire f : fires) {
            Fire same = to.get(f.key());
            if (same == null) to.put(f.key(), f);
            else if (!(" / " + same.beat + " / ").contains(" / " + f.beat + " / ")) same.beat += " / " + f.beat;
        }
    }

    private static String at(List<String> head, List<String> cells, String name) {
        int i = head.indexOf(name);
        return i < 0 ? "" : cells.get(i);
    }

    private static String text(String s) {
        return s.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").replaceAll("\\s+", " ").trim();
    }
}
