package org.atr.dbms;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.graphics.Color;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Add employee details" for a person who is not in the Employee Database: Regular or Outsourcing, then designation and
 * place of working from its list of posts, then the person's own details. The same choices as Add Employee on the
 * Employee Database site and on the dashboard's login. The login service checks the record again and saves it.
 */
final class AddEmployeeForm {

    interface Done { void done(JSONObject record); }

    private static final String JOIN = "Date of joining present post";
    /** The sheet keeps short codes; people see the full posts. */
    private static final Map<String, String> FULL = new LinkedHashMap<>();
    static {
        FULL.put("FDO", "Forest Divisional Officer"); FULL.put("FRO", "Forest Range Officer"); FULL.put("DyRO", "Deputy Range Officer");
        FULL.put("FSO", "Forest Section Officer"); FULL.put("FBO", "Forest Beat Officer");
    }
    /** Cadre order, the same for Regular and Outsourcing. Other posts follow, A to Z. */
    private static final List<String> CADRE = Arrays.asList("Field Director", "Deputy Director", "District Forest Officer", "FDO", "FRO", "DyRO", "FSO", "FBO",
            "Basecamp watcher", "Animal Tracker", "Protection watcher", "Tiger Tracker", "Administrative Officer", "Technical Officer", "GIS Analysis", "Biologist",
            "Educational Officer", "Field Assistant", "Technical Assistant", "Senior Assistant", "Junior Assistant", "Office subordinate", "Driver", "Sweeper", "Night watchmen");

    static int byCadre(String a, String b) {
        int i = rank(a), k = rank(b);
        return i != k ? i - k : a.compareToIgnoreCase(b);
    }

    private static int rank(String post) {
        String p = post.trim();
        if (p.equalsIgnoreCase("DFO")) p = "District Forest Officer";
        if (p.equalsIgnoreCase("ABO")) p = "FBO";
        for (int i = 0; i < CADRE.size(); i++) {
            String c = CADRE.get(i);
            if (c.equalsIgnoreCase(p) || p.equalsIgnoreCase(FULL.get(c))) return i;
        }
        return 99;
    }

    private final Activity activity;
    private final int pad;
    /** Column names (Category, Designation, Place of working … Basecamp) and one row per post. */
    private final List<String> columns = new ArrayList<>();
    private final List<String[]> posts = new ArrayList<>();
    private String category = "";
    /** The choice at each column; [0] is the category. */
    private String[] value;
    private Spinner[] lists;
    private View[] rows;
    private boolean filling;

    AddEmployeeForm(Activity activity, JSONObject answer) throws Exception {
        this.activity = activity;
        pad = (int) (20 * activity.getResources().getDisplayMetrics().density);
        JSONArray c = answer.getJSONArray("columns"), r = answer.getJSONArray("rows");
        for (int i = 0; i < c.length(); i++) columns.add(c.getString(i));
        for (int i = 0; i < r.length(); i++) {
            String[] row = new String[columns.size()];
            for (int k = 0; k < row.length; k++) row[k] = r.getJSONArray(i).optString(k);
            posts.add(row);
        }
        value = blank();
    }

    private String[] blank() { String[] v = new String[columns.size()]; Arrays.fill(v, ""); return v; }

    // ---- which choices are left (the rules of the form on the website)

    private boolean fits(String[] row, int except) {
        if (!row[0].equals(category)) return false;
        for (int k = 1; k < value.length; k++) if (k != except && !value[k].isEmpty() && !row[k].equals(value[k])) return false;
        return true;
    }

    private boolean fitsAbove(String[] row, int level) {
        if (!row[0].equals(category)) return false;
        for (int k = 1; k < level; k++) if (!value[k].isEmpty() && !row[k].equals(value[k])) return false;
        return true;
    }

    /** The choices of a level follow the levels above it, so that a higher level can always be changed. */
    private List<String> options(int level) {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        for (String[] r : posts) if (fitsAbove(r, level) && !r[level].isEmpty()) s.add(r[level]);
        List<String> l = new ArrayList<>(s);
        Collections.sort(l, level == 1 ? AddEmployeeForm::byCadre : String.CASE_INSENSITIVE_ORDER);
        return l;
    }

    /** The only possible value of a level, or null. A level that some fitting post leaves empty is not filled in. */
    private String only(int level) {
        String v = null;
        for (String[] r : posts) if (fits(r, level)) {
            if (r[level].isEmpty() || v != null && !v.equals(r[level])) return null;
            v = r[level];
        }
        return v;
    }

    private void choose(int changed) {
        if (changed > 0) for (int k = changed + 1; k < value.length; k++) if (!value[k].isEmpty() && !options(k).contains(value[k])) value[k] = "";
        for (boolean more = true; more; ) {
            more = false;
            for (int k = 1; k < value.length; k++) if (value[k].isEmpty()) {
                String v = only(k);
                if (v != null) { value[k] = v; more = true; }
            }
        }
        filling = true;
        for (int k = 1; k < value.length; k++) {
            List<String> o = options(k), shown = new ArrayList<>();
            shown.add("Select");
            for (String s : o) shown.add(FULL.containsKey(s) ? FULL.get(s) : s);
            lists[k].setTag(o);
            lists[k].setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, shown));
            lists[k].setSelection(o.indexOf(value[k]) + 1, false);
            rows[k].setVisibility(o.isEmpty() || k > 1 && value[1].isEmpty() ? View.GONE : View.VISIBLE);
        }
        // the lists report these selections later, on the main thread: they are not choices of the person
        lists[1].post(() -> filling = false);
    }

    /** What is still to be chosen, or null when the choices are one post of the list. */
    private String missing() {
        if (value[1].isEmpty()) return columns.get(1);
        for (String[] r : posts) {
            boolean same = r[0].equals(category);
            for (int k = 1; same && k < value.length; k++) same = r[k].equals(value[k]);
            if (same) return null;
        }
        for (int k = 1; k < value.length; k++) if (value[k].isEmpty() && !options(k).isEmpty()) return columns.get(k);
        return columns.get(2);
    }

    // ---- the screen

    private TextView label(LinearLayout box, String text) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextColor(0xFF1B5E20);
        t.setPadding(0, pad / 2, 0, 0);
        box.addView(t);
        return t;
    }

    private EditText field(LinearLayout box, String text, int type, String v) {
        label(box, text);
        EditText e = new EditText(activity);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setText(v);
        e.setContentDescription(text);
        box.addView(e);
        return e;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(activity);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    void show(String name, String mobile, android.text.InputFilter tenDigits, Done done) {
        LinearLayout box = column(), rest = column();
        box.setPadding(pad, pad / 2, pad, 0);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        TextView info = new TextView(activity);
        info.setText("For staff who are not in the Employee Database. The office checks these details.");
        info.setTextColor(Color.DKGRAY);
        box.addView(info);

        RadioGroup kinds = new RadioGroup(activity);
        LinkedHashSet<String> names = new LinkedHashSet<>(Arrays.asList("Regular", "Outsourcing"));
        for (String[] r : posts) names.add(r[0]);
        for (String k : names) {
            RadioButton b = new RadioButton(activity);
            b.setId(View.generateViewId());
            b.setText(k);
            kinds.addView(b);
        }
        box.addView(kinds);
        rest.setVisibility(View.GONE);
        box.addView(rest);

        lists = new Spinner[columns.size()];
        rows = new View[columns.size()];
        for (int k = 1; k < columns.size(); k++) {
            LinearLayout row = column();
            label(row, columns.get(k));
            Spinner s = new Spinner(activity);
            s.setMinimumHeight(pad * 2);
            s.setContentDescription(columns.get(k));
            final int level = k;
            s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onNothingSelected(AdapterView<?> p) { }
                @Override public void onItemSelected(AdapterView<?> p, View v, int i, long id) {
                    if (filling) return;
                    List<?> o = (List<?>) s.getTag();
                    String now = i == 0 || o == null ? "" : String.valueOf(o.get(i - 1));
                    if (now.equals(value[level])) return;
                    value[level] = now;
                    choose(level);
                }
            });
            row.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            rest.addView(row);
            lists[k] = s;
            rows[k] = row;
        }
        int plain = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS;
        EditText nm = field(rest, "Name", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, name);
        EditText mob = field(rest, "Mobile number (10 digits, without +91)", InputType.TYPE_CLASS_PHONE, mobile);
        mob.setFilters(new android.text.InputFilter[]{tenDigits});
        EditText emp = field(rest, "Employee ID (if any)", plain, "");
        EditText epf = field(rest, "EPF No (if any)", plain, "");
        LinearLayout schemeRow = column();
        EditText scheme = field(schemeRow, "Scheme (if any)", InputType.TYPE_CLASS_TEXT, "");
        rest.addView(schemeRow);
        label(rest, JOIN + " (if known)");
        Button join = new Button(activity);
        join.setAllCaps(false);
        join.setText("Choose date");
        final String[] joined = {""};
        join.setOnClickListener(v -> {
            Calendar c = Calendar.getInstance();
            DatePickerDialog d = new DatePickerDialog(activity, (p, y, m, day) -> {
                joined[0] = String.format(Locale.US, "%02d-%02d-%04d", day, m + 1, y);
                join.setText(joined[0]);
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
            d.getDatePicker().setMaxDate(System.currentTimeMillis());
            d.setButton(DatePickerDialog.BUTTON_NEUTRAL, "Clear", (x, w) -> { joined[0] = ""; join.setText("Choose date"); });
            d.show();
        });
        rest.addView(join);
        TextView err = new TextView(activity);
        err.setTextColor(0xFFC0392B);
        err.setPadding(0, pad / 2, 0, pad / 2);
        box.addView(err);

        kinds.setOnCheckedChangeListener((g, id) -> {
            category = ((RadioButton) g.findViewById(id)).getText().toString();
            value = blank();
            schemeRow.setVisibility(category.equals("Regular") ? View.GONE : View.VISIBLE);
            rest.setVisibility(View.VISIBLE);
            err.setText("");
            choose(0);
        });

        AlertDialog d = new AlertDialog.Builder(activity)
                .setTitle("Add employee details")
                .setView(scroll)
                .setCancelable(false)
                .setPositiveButton("Continue", null)
                .setNegativeButton("Back", null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String n = nm.getText().toString().trim(), m = mob.getText().toString(), lack = category.isEmpty() ? "" : missing(), why = null;
            if (category.isEmpty()) why = "Choose Regular or Outsourcing.";
            else if (lack != null) why = "Choose: " + lack + ".";
            else if (n.length() < 2) why = "Enter your name.";
            else if (!m.matches("[6-9][0-9]{9}")) why = "Enter a 10-digit mobile number.";
            if (why != null) { err.setText(why); scroll.post(() -> scroll.smoothScrollTo(0, err.getBottom())); return; }
            JSONObject o = new JSONObject();
            try {
                o.put("Category", category);
                for (int k = 1; k < value.length; k++) o.put(columns.get(k), value[k]);
                o.put("Name", n);
                o.put("Mobile No", m);
                o.put("Employee ID", emp.getText().toString().trim());
                o.put("EPF No", epf.getText().toString().trim());
                o.put("Scheme", category.equals("Regular") ? "" : scheme.getText().toString().trim());
                o.put(JOIN, joined[0]);
            } catch (Exception e) { return; }
            d.dismiss();
            done.done(o);
        }));
        d.show();
    }
}
