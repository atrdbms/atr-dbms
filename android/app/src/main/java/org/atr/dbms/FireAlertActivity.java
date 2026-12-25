package org.atr.dbms;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** The fire alert popup: a small card with new FSI fire points in this officer's area. Opens over the lock screen. */
public class FireAlertActivity extends Activity {
    private static final int RED = 0xFFB71C1C, INK = 0xFF1B1F1C, MUTE = 0xFF5D665F;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // nobody there: let the screen go off after a minute, the popup stays
        getWindow().getDecorView().postDelayed(() -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON), 60_000);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        show();
    }

    /** On the screen now: a further fire is added to it at once. */
    static volatile boolean visible;

    @Override
    protected void onStart() { super.onStart(); visible = true; }

    @Override
    protected void onStop() { visible = false; super.onStop(); }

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
        b.setText(s); b.setAllCaps(false); b.setTextSize(15); b.setTextColor(color);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(23));
        b.setBackground(g); b.setStateListAnimator(null);
        b.setMinHeight(dp(46)); b.setMinimumHeight(dp(46));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        to.addView(b, lp);
        return b;
    }

    /** A small card in the middle of the screen; the screen behind it stays visible, dimmed. */
    private void show() {
        JSONArray fires = FireWatch.waiting(this);
        if (fires.length() == 0) { finish(); return; }
        boolean test = true;
        for (int i = 0; i < fires.length(); i++) test &= fires.optJSONObject(i).optBoolean("test");
        boolean only = fires.length() == 1;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x99000000);
        root.setFitsSystemWindows(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFF7F2EC); g.setCornerRadius(dp(26));
        card.setBackground(g);
        card.setElevation(dp(12));
        card.setPadding(dp(22), dp(20), dp(22), dp(12));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = line(head, "!", 18, 0xFFFFFFFF, true);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL); dot.setColor(RED);
        mark.setBackground(dot);
        mark.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView title = line(head, test ? "Test fire alert" : only ? "Forest fire alert" : fires.length() + " forest fire alerts", 20, INK, true);
        title.setPadding(dp(14), 0, 0, 0);
        card.addView(head);
        if (test) line(card, "This is only a test. There is no real fire.", 15, MUTE, false).setPadding(0, dp(8), 0, 0);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < fires.length(); i++) {
            JSONObject f = fires.optJSONObject(i);
            LinearLayout one = new LinearLayout(this);
            one.setOrientation(LinearLayout.VERTICAL);
            one.setPadding(0, dp(12), 0, 0);
            line(one, f.optString("beat"), 18, INK, true);
            String place = f.optString("section").isEmpty() ? "" : f.optString("section") + ", ";
            line(one, place + f.optString("range"), 15, INK, false);
            if (!f.optString("near").isEmpty()) line(one, "On the boundary with " + f.optString("near"), 15, INK, false);
            String d = f.optString("date");
            if (d.length() == 10) d = d.substring(8) + "-" + d.substring(5, 7) + "-" + d.substring(0, 4);
            line(one, d + ", " + f.optString("time"), 15, MUTE, false);
            TextView ll = line(one, "Latitude: " + f.optString("lat") + "\nLongitude: " + f.optString("lon"), 16, INK, true);
            ll.setTextIsSelectable(true);
            ll.setPadding(0, dp(6), 0, 0);
            String at = f.optString("lat") + "," + f.optString("lon");
            String name = f.optBoolean("test") ? "Test point" : "Fire: " + f.optString("beat");
            button(one, "Add to Geo Tracker", RED, 0xFFFFFFFF, v ->
                    // with more fires in the list, the notification stays so the popup can be opened again
                    open(new Intent(this, MainActivity.class).putExtra("goTo", at).putExtra("goToName", name)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), only));
            list.addView(one);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        button(card, "OK", 0x00FFFFFF, RED, v -> close());

        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(m.widthPixels - dp(48), dp(360)),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.topMargin = lp.bottomMargin = m.heightPixels / 10;   // a long list scrolls inside the card
        root.addView(card, lp);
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
