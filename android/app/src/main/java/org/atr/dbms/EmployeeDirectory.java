package org.atr.dbms;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Names, designations and places of working from the ATR Employee Database, offered when a person
 * fills in their details in the app. Read only: a new employee is saved by the login service (AddEmployeeForm).
 */
final class EmployeeDirectory {

    /** A place of working: division, range, section, beat (or an office). */
    static class Place {
        String place = "", division = "", range = "", section = "", beat = "", basecamp = "";

        /** "Behrapur beat, Behrapur section, Mannanur range"; an office shows its division or range. */
        String label() {
            List<String> a = new ArrayList<>();
            if (!basecamp.isEmpty()) a.add(basecamp + " basecamp");
            if (!beat.isEmpty()) a.add(beat + " beat");
            if (!section.isEmpty()) a.add(section + " section");
            if (!range.isEmpty()) a.add(with(range, "range"));
            if (a.isEmpty() && !division.isEmpty()) a.add(with(division, "division"));
            return a.isEmpty() ? place : android.text.TextUtils.join(", ", a);
        }

        private static String with(String name, String kind) {
            return name.toLowerCase(java.util.Locale.US).contains(kind) ? name : name + " " + kind;
        }

        /** Offices first, then ranges, sections, beats and basecamps. */
        int level() { return !basecamp.isEmpty() ? 5 : !beat.isEmpty() ? 4 : !section.isEmpty() ? 3 : !range.isEmpty() ? 2 : !division.isEmpty() ? 1 : 0; }

        /** First and second line of a suggestion: "Behrapur beat" / "Behrapur section, Mannanur range". */
        String title() { String l = label(); int i = l.indexOf(", "); return i < 0 ? l : l.substring(0, i); }
        String detail() { String l = label(); int i = l.indexOf(", "); return i < 0 ? "" : l.substring(i + 2); }

        @Override public String toString() { return label(); }
    }

    static final class Person extends Place {
        String id = "", name = "", designation = "";
        /** Additional incharge: further areas, each {division, range, section, beat}. Null: not known (read from the sheet). */
        JSONArray additional;

        @Override String title() { return name; }
        @Override String detail() { return designation + (designation.isEmpty() || label().isEmpty() ? "" : ", ") + label(); }

        @Override public String toString() {
            String w = label();
            return name + (designation.isEmpty() ? "" : " – " + designation) + (w.isEmpty() ? "" : ", " + w);
        }
    }

    final List<Person> people = new ArrayList<>();
    final List<Place> places = new ArrayList<>();
    final List<String> designations = new ArrayList<>();

    /** Downloads the list; null when it cannot be read (offline). Call off the main thread. */
    static EmployeeDirectory load(Context c) {
        SharedPreferences p = LiveService.prefs(c);
        if (p.getString("employeeUrl", "").isEmpty() && p.getString("employeeSheet", "").isEmpty()) LiveService.loadConfig(c);
        String url = p.getString("employeeUrl", ""), sheet = p.getString("employeeSheet", "");
        if (!url.isEmpty()) {
            try {
                JSONObject o = new JSONObject(LiveService.getText(url + "?action=getDirectory"));
                if (o.optBoolean("ok")) return fromService(o.getJSONObject("data"));
            } catch (Exception ignored) { /* data service without this action: read the sheet columns below */ }
        }
        if (sheet.isEmpty()) return null;
        try {
            // only these columns are asked for: no mobile, EPF or other details reach the phone
            return fromSheet(query(sheet, "employee data", "select A,C,D,E,I,J,K,L,M"),
                    query(sheet, "categries", "select B,C,F,G,H,I,J"));
        } catch (Exception e) { return null; }
    }

    static EmployeeDirectory fromService(JSONObject data) throws Exception {
        EmployeeDirectory d = new EmployeeDirectory();
        JSONArray e = data.getJSONArray("employees"), m = data.getJSONArray("posts");
        for (int i = 0; i < e.length(); i++) {
            JSONObject o = e.getJSONObject(i);
            Person p = new Person();
            p.id = o.optString("id"); p.name = o.optString("name").trim(); p.designation = o.optString("desig");
            fill(p, o);
            p.additional = o.optJSONArray("additional") == null ? new JSONArray() : o.optJSONArray("additional");
            if (!p.name.isEmpty()) d.people.add(p);
        }
        List<Place> posts = new ArrayList<>();
        List<String> des = new ArrayList<>();
        for (int i = 0; i < m.length(); i++) {
            Place p = new Place();
            fill(p, m.getJSONObject(i));
            posts.add(p);
            des.add(m.getJSONObject(i).optString("desig"));
        }
        d.finish(posts, des);
        return d;
    }

    private static void fill(Place p, JSONObject o) {
        p.place = o.optString("place"); p.division = o.optString("division"); p.range = o.optString("range");
        p.section = o.optString("section"); p.beat = o.optString("beat"); p.basecamp = o.optString("basecamp");
    }

    /** The employee in an answer of the login service (apps-script/LoginLog.gs). */
    static Person person(JSONObject o) {
        Person p = new Person();
        p.id = o.optString("id"); p.name = o.optString("name").trim(); p.designation = o.optString("designation");
        fill(p, o);
        return p;
    }

    static EmployeeDirectory fromSheet(List<String[]> employees, List<String[]> posts) {
        EmployeeDirectory d = new EmployeeDirectory();
        for (String[] r : employees) {
            Person p = new Person();
            p.id = r[0]; p.name = r[1]; p.designation = r[2];
            fill(p, r, 3);
            if (!p.name.isEmpty()) d.people.add(p);
        }
        List<Place> all = new ArrayList<>();
        List<String> des = new ArrayList<>();
        for (String[] r : posts) {
            Place p = new Place();
            fill(p, r, 1);
            all.add(p);
            des.add(r[0]);
        }
        d.finish(all, des);
        return d;
    }

    private static void fill(Place p, String[] r, int i) {
        p.place = r[i]; p.division = r[i + 1]; p.range = r[i + 2]; p.section = r[i + 3]; p.beat = r[i + 4]; p.basecamp = r[i + 5];
    }

    private void finish(List<Place> posts, List<String> des) {
        Map<String, Place> byLabel = new LinkedHashMap<>();
        for (Place p : posts) if (!p.label().isEmpty() && !byLabel.containsKey(p.label())) byLabel.put(p.label(), p);
        places.addAll(byLabel.values());
        Collections.sort(places, (a, b) -> a.level() != b.level() ? a.level() - b.level() : a.label().compareToIgnoreCase(b.label()));
        Collections.sort(people, (a, b) -> a.name.compareToIgnoreCase(b.name));
        TreeSet<String> t = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String s : des) if (!s.trim().isEmpty()) t.add(s.trim());
        designations.addAll(t);
    }

    /** Rows of a Google Sheets query. */
    private static List<String[]> query(String sheet, String tab, String select) throws Exception {
        String t = LiveService.getText("https://docs.google.com/spreadsheets/d/" + sheet + "/gviz/tq?tqx=out:json&headers=1&sheet="
                + URLEncoder.encode(tab, "UTF-8") + "&tq=" + URLEncoder.encode(select, "UTF-8"));
        return parseQuery(t, select.split(",").length);
    }

    static List<String[]> parseQuery(String t, int cols) throws Exception {
        JSONObject o = new JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1));
        if ("error".equals(o.optString("status"))) throw new Exception("query");
        JSONArray rows = o.getJSONObject("table").getJSONArray("rows");
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONArray c = rows.getJSONObject(i).getJSONArray("c");
            String[] r = new String[cols];
            for (int k = 0; k < cols; k++) {
                JSONObject cell = c.optJSONObject(k);
                String v = cell == null || cell.isNull("v") ? "" : cell.optString("f", cell.optString("v"));
                r[k] = v.trim();
            }
            out.add(r);
        }
        return out;
    }
}
