package org.atr.dbms;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** The fire alert popup: new FSI fire points of Amrabad Tiger Reserve. Opens over the lock screen. */
public class FireAlertActivity extends Activity {
    private static final int RED = 0xFFB71C1C, INK = 0xFF1B1F1C, MUTE = 0xFF5D665F;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(RED);
        show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        show();
    }

    @Override
    public void onBackPressed() { close(); }

    private void close() {
        FireWatch.closed(this);
        finish();
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView line(ViewGroup to, String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        to.addView(t);
        return t;
    }

    private Button button(ViewGroup to, String s, int fill, int color, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setTextSize(16); b.setTextColor(color);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(10)); g.setStroke(dp(1), RED);
        b.setBackground(g); b.setStateListAnimator(null);
        b.setMinHeight(dp(50));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        to.addView(b, lp);
        return b;
    }

    private void show() {
        JSONArray fires = FireWatch.waiting(this);
        if (fires.length() == 0) { finish(); return; }
        boolean test = true;
        for (int i = 0; i < fires.length(); i++) test &= fires.optJSONObject(i).optBoolean("test");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF4F2EE);
        root.setFitsSystemWindows(true);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackgroundColor(RED);
        head.setPadding(dp(18), dp(20), dp(18), dp(18));
        line(head, test ? "TEST FIRE ALERT" : "FOREST FIRE ALERT", 26, 0xFFFFFFFF, true);
        line(head, test ? "This is only a test. There is no real fire."
                : (fires.length() == 1 ? "1 fire point" : fires.length() + " fire points") + " in Amrabad Tiger Reserve", 16, 0xFFFFFFFF, false);
        root.addView(head);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(6), dp(14), dp(14));
        for (int i = 0; i < fires.length(); i++) {
            JSONObject f = fires.optJSONObject(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xFFFFFFFF); g.setCornerRadius(dp(12)); g.setStroke(dp(1), 0xFFE2DED6);
            card.setBackground(g);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            line(card, f.optString("beat"), 20, INK, true);
            line(card, f.optString("range") + "\n" + f.optString("division"), 16, INK, false);
            String d = f.optString("date");
            if (d.length() == 10) d = d.substring(8) + "-" + d.substring(5, 7) + "-" + d.substring(0, 4);
            line(card, "Seen by satellite: " + d + ", " + f.optString("time") + " (" + f.optString("source") + ")", 15, MUTE, false);
            String at = f.optString("lat") + "," + f.optString("lon");
            TextView ll = line(card, "Latitude: " + f.optString("lat") + "\nLongitude: " + f.optString("lon"), 18, INK, true);
            ll.setTextIsSelectable(true);
            ll.setPadding(0, dp(6), 0, 0);
            String name = (f.optBoolean("test") ? "Test point" : "Fire: " + f.optString("beat"));
            boolean only = fires.length() == 1;
            button(card, "Add to Geo Tracker", RED, 0xFFFFFFFF, v ->
                    // with more fires in the list, the notification stays so the popup can be opened again
                    open(new Intent(this, MainActivity.class).putExtra("goTo", at).putExtra("goToName", name)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), only));
            button(card, "Open in Google Maps", 0xFFFFFFFF, RED, v -> {
                open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=" + at)), false);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            list.addView(card, lp);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(14), 0, dp(14), dp(14));
        button(foot, "Open Forest Fire module", 0xFFFFFFFF, RED, v ->
                open(new Intent(this, MainActivity.class).putExtra("openFire", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), true));
        button(foot, "OK, I have seen this", RED, 0xFFFFFFFF, v -> close());
        root.addView(foot);
        setContentView(root);
    }

    /** Opens a screen; on a locked phone Android first asks for the fingerprint, PIN or pattern. */
    private void open(Intent i, boolean thenClose) {
        FireWatch.stopAlarm();
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && km != null && km.isKeyguardLocked()) {
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override public void onDismissSucceeded() { start(i, thenClose); }
            });
        } else start(i, thenClose);
    }

    private void start(Intent i, boolean thenClose) {
        try { startActivity(i); if (thenClose) close(); } catch (Exception e) {
            android.widget.Toast.makeText(this, "No app can open this", android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
