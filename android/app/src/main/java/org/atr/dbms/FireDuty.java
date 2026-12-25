package org.atr.dbms;

import java.util.ArrayList;
import java.util.List;

/**
 * Which fires a member of staff is alerted to, from designation and place of working: a beat officer for the
 * beat, a section officer for every beat of the section, a range officer for the range, a divisional officer for
 * the division, a basecamp watcher for the beat the basecamp stands in; Field Director, District Forest Officers and Admin for the whole reserve.
 */
final class FireDuty {
    static final int NONE = 0, BEAT = 1, SECTION = 2, RANGE = 3, DIVISION = 4, ALL = 5;

    int level = NONE;
    /** False: this officer is in charge of an area, but the place of working is not on the map: officers get all fires, basecamp watchers none. */
    boolean placed = true;
    /** Additional incharge: areas besides the officer's own. */
    private final List<FireDuty> extra = new ArrayList<>();
    private String division = "", range = "", section = "", beat = "";

    /** Only the word "Admin" itself, as the Live Tracker reads it: not "Administrative Officer" or a longer name. */
    static boolean isAdmin(String s) { return s != null && s.trim().equalsIgnoreCase("admin"); }

    /** A basecamp watcher ("Watcher", "Camp watcher" too): only the beat of the basecamp, never a larger area. */
    static boolean isWatcher(String s) { return s != null && s.toUpperCase(java.util.Locale.US).replaceAll("[^A-Z]", "").matches("(BASE)?(CAMP)?WATCHER"); }

    /**
     * Division, range, section and beat of a basecamp in the base camp list (CSV), taken from its latitude and
     * longitude on the beat map; the written ones only if the position is missing or off the map. Null if not listed.
     */
    static String[] camp(BeatMap map, String csv, String name) {
        String want = campKey(name);
        if (want.isEmpty()) return null;
        for (String line : csv.split("\\r?\\n")) {
            String[] x = line.replaceAll("^\"", "").split("\",\"", -1);
            if (x.length < 8 || !campKey(x[0]).equals(want)) continue;
            try {
                List<BeatMap.Beat> at = map.at(Double.parseDouble(x[6].trim()), Double.parseDouble(x[7].trim()));
                if (!at.isEmpty()) { BeatMap.Beat b = at.get(0); return new String[]{b.division, b.range, b.section, b.beat}; }
            } catch (NumberFormatException ignored) { }
            if (!x[4].trim().isEmpty()) return new String[]{x[1], x[2], x[3], x[4]};
        }
        return null;
    }

    private static String campKey(String s) { return BeatMap.key(s).replaceAll("(BASE)?CAMP$", ""); }

    private static int post(String designation) {
        String d = designation.toUpperCase(java.util.Locale.US).replaceAll("[^A-Z]", "");
        if (isAdmin(designation) || d.matches("FD|DFO|GISANALY.*") || d.contains("FIELDDIRECTOR") || d.contains("DEPUTYDIRECTOR") || d.contains("DISTRICTFOREST")) return ALL;
        if (d.equals("FDO") || d.contains("DIVISIONALOFFICER")) return DIVISION;
        if (d.matches("DY?RO") || d.contains("DEPUTYRANGE") || d.equals("FSO") || d.contains("SECTIONOFFICER")) return SECTION;
        if (d.equals("FRO") || d.contains("RANGEOFFICER")) return RANGE;
        if (d.matches("FBO|ABO") || d.contains("BEATOFFICER") || isWatcher(designation)) return BEAT;
        return NONE;   // trackers, drivers, office staff: not in charge of an area
    }

    static FireDuty of(BeatMap map, String designation, String division, String range, String section, String beat) {
        FireDuty d = new FireDuty();
        d.level = post(designation == null ? "" : designation);
        if (d.level == NONE || d.level == ALL) return d;
        boolean watcher = isWatcher(designation);
        // the smallest area of the post that is filled in and on the map; a section officer with only a range gets the range
        for (int l = d.level; l <= (watcher ? BEAT : DIVISION); l++) {
            FireDuty t = new FireDuty();
            t.level = l;
            t.division = division; t.range = l <= RANGE ? range : ""; t.section = l <= SECTION ? section : ""; t.beat = l == BEAT ? beat : "";
            if (t.own().isEmpty()) continue;
            for (BeatMap.Beat b : map.beats) if (t.covers(b)) return t;
        }
        d.level = watcher ? NONE : ALL;
        d.placed = false;
        return d;
    }

    /** Adds the areas of additional incharge from the Employee Database: a beat, a section or a range each. */
    FireDuty with(BeatMap map, org.json.JSONArray additional) {
        for (int i = 0; i < additional.length(); i++) {
            org.json.JSONObject o = additional.optJSONObject(i);
            if (o == null) continue;
            FireDuty t = new FireDuty();
            t.division = o.optString("division").trim(); t.range = o.optString("range").trim();
            t.section = o.optString("section").trim(); t.beat = o.optString("beat").trim();
            t.level = !t.beat.isEmpty() ? BEAT : !t.section.isEmpty() ? SECTION : !t.range.isEmpty() ? RANGE : !t.division.isEmpty() ? DIVISION : NONE;
            if (t.level == NONE) continue;
            t.placed = false;
            for (BeatMap.Beat b : map.beats) if (t.covers(b)) { t.placed = true; break; }
            extra.add(t);
        }
        return this;
    }

    /** True for staff who get no fire alerts: not in charge of any area. */
    boolean none() { return level == NONE && extra.isEmpty(); }

    private String own() { return level == BEAT ? beat : level == SECTION ? section : level == RANGE ? range : division; }

    boolean covers(BeatMap.Beat b) {
        if (level == ALL) return true;
        for (FireDuty e : extra) if (e.covers(b)) return true;
        if (level == NONE) return false;
        return same(division, b.division, level == DIVISION) && (level > RANGE || same(range, b.range, level == RANGE))
                && (level > SECTION || same(section, b.section, level == SECTION)) && (level > BEAT || same(beat, b.beat, true));
    }

    /** Names of larger areas may be left blank; the officer's own area may not. */
    private static boolean same(String mine, String map, boolean own) {
        String m = BeatMap.key(mine);
        return m.isEmpty() ? !own : m.equals(BeatMap.key(map));
    }

    /** Beats of the fire: any one in this officer's area. A fire that could not be placed is shown to everyone in charge. */
    boolean covers(List<BeatMap.Beat> fire) {
        if (none()) return false;
        if (fire.isEmpty()) return true;
        for (BeatMap.Beat b : fire) if (covers(b)) return true;
        return false;
    }

    /** "Sathapur beat", "Lingal range", "all of Amrabad Tiger Reserve"; with the areas of additional incharge. */
    String label() {
        StringBuilder a = new StringBuilder(ownLabel());
        for (FireDuty e : extra) a.append(a.length() == 0 ? "" : ", ").append(e.ownLabel())
                .append(e.placed ? " (additional incharge)" : " (additional incharge, not on the beat map)");
        return a.toString();
    }

    private String ownLabel() {
        if (level == NONE) return "";
        if (level == ALL) return "all of Amrabad Tiger Reserve";
        return own() + (level == BEAT ? " beat" : level == SECTION ? " section" : level == RANGE ? " range" : " division");
    }

    /** Puts the reserve's own names on a fire point, in place of the portal's spellings. */
    static void name(FirePoints.Fire f, List<BeatMap.Beat> at) {
        if (at.isEmpty()) return;
        BeatMap.Beat b = at.get(0);
        f.division = b.division + " division"; f.range = b.range + " range"; f.section = b.section + " section"; f.beat = b.beat + " beat";
        List<String> near = new ArrayList<>();
        for (int i = 1; i < at.size(); i++) if (!near.contains(at.get(i).beat) && !at.get(i).beat.equals(b.beat)) near.add(at.get(i).beat);
        f.near = near.isEmpty() ? "" : android.text.TextUtils.join(", ", near);
    }
}
