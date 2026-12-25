package org.atr.dbms;

import java.util.ArrayList;
import java.util.List;

/**
 * Which fires a member of staff is alerted to, from designation and place of working: a beat officer for the
 * beat, a section officer for every beat of the section, a range officer for the range, a divisional officer for
 * the division; Field Director, District Forest Officers and Admin for the whole reserve.
 */
final class FireDuty {
    static final int NONE = 0, BEAT = 1, SECTION = 2, RANGE = 3, DIVISION = 4, ALL = 5;

    int level = NONE;
    /** False: this officer is in charge of an area, but the place of working is not on the map, so all fires are shown. */
    boolean placed = true;
    private String division = "", range = "", section = "", beat = "";

    /** Only the word "Admin" itself, as the Live Tracker reads it: not "Administrative Officer" or a longer name. */
    static boolean isAdmin(String s) { return s != null && s.trim().equalsIgnoreCase("admin"); }

    private static int post(String designation) {
        String d = designation.toUpperCase(java.util.Locale.US).replaceAll("[^A-Z]", "");
        if (isAdmin(designation) || d.matches("FD|DFO|GISANALY.*") || d.contains("FIELDDIRECTOR") || d.contains("DEPUTYDIRECTOR") || d.contains("DISTRICTFOREST")) return ALL;
        if (d.equals("FDO") || d.contains("DIVISIONALOFFICER")) return DIVISION;
        if (d.matches("DY?RO") || d.contains("DEPUTYRANGE") || d.equals("FSO") || d.contains("SECTIONOFFICER")) return SECTION;
        if (d.equals("FRO") || d.contains("RANGEOFFICER")) return RANGE;
        if (d.matches("FBO|ABO") || d.contains("BEATOFFICER")) return BEAT;
        return NONE;   // watchers, drivers, office staff: not in charge of an area
    }

    static FireDuty of(BeatMap map, String designation, String division, String range, String section, String beat) {
        FireDuty d = new FireDuty();
        d.level = post(designation == null ? "" : designation);
        if (d.level == NONE || d.level == ALL) return d;
        // the smallest area of the post that is filled in and on the map; a section officer with only a range gets the range
        for (int l = d.level; l <= DIVISION; l++) {
            FireDuty t = new FireDuty();
            t.level = l;
            t.division = division; t.range = l <= RANGE ? range : ""; t.section = l <= SECTION ? section : ""; t.beat = l == BEAT ? beat : "";
            if (t.own().isEmpty()) continue;
            for (BeatMap.Beat b : map.beats) if (t.covers(b)) return t;
        }
        d.level = ALL;
        d.placed = false;
        return d;
    }

    private String own() { return level == BEAT ? beat : level == SECTION ? section : level == RANGE ? range : division; }

    boolean covers(BeatMap.Beat b) {
        if (level == ALL) return true;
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
        if (level == NONE) return false;
        if (fire.isEmpty()) return true;
        for (BeatMap.Beat b : fire) if (covers(b)) return true;
        return false;
    }

    /** "Sathapur beat", "Lingal range", "all of Amrabad Tiger Reserve". */
    String label() {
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
