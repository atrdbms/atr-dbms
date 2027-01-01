package org.atr.dbms;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** The popup of a message from the Admin (NoticeWatch): a small card with OK. Opens over the lock screen. */
public class NoticeActivity extends Activity {
    private static final int GREEN = 0xFF1B5E20, INK = 0xFF1B1F1C, MUTE = 0xFF5D665F;

    /** On the screen now: a further message is added to it at once. */
    static volatile boolean visible;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        show();
    }

    @Override protected void onStart() { super.onStart(); visible = true; }
    @Override protected void onStop() { visible = false; super.onStop(); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); show(); }
    @Override public void onBackPressed() { close(); }

    private void close() {
        NoticeWatch.closed(this);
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

    private void button(LinearLayout card, String text, int ink, int color, android.view.View.OnClickListener tap) {
        Button b = new Button(this);
        b.setText(text); b.setAllCaps(false); b.setTextSize(16); b.setTextColor(ink);
        b.setBackground(round(color, dp(23))); b.setStateListAnimator(null);
        b.setOnClickListener(tap);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        p.topMargin = dp(card.getChildCount() > 2 ? 10 : 16);
        card.addView(b, p);
    }

    /** Opens the upload screen of the dashboard; on a locked phone Android first asks for the fingerprint, PIN or pattern. */
    private void upload() {
        FireWatch.stopAlarm();
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && km != null && km.isKeyguardLocked()) {
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override public void onDismissSucceeded() { openUpload(); }
            });
        } else openUpload();
    }

    private void openUpload() {
        startActivity(new Intent(this, MainActivity.class).putExtra("openUpload", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
        close();
    }

    private static GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(radius);
        return g;
    }

    private void show() {
        JSONArray all = NoticeWatch.waiting(this);
        if (all.length() == 0) { finish(); return; }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(0xFFF7F4EC, dp(26)));
        card.setElevation(dp(12));
        card.setPadding(dp(22), dp(20), dp(22), dp(16));
        line(card, "Amrabad Tiger Reserve", 13, MUTE, true);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        SimpleDateFormat f = new SimpleDateFormat("d MMM yyyy, h:mm a", Locale.ENGLISH);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        for (int i = all.length() - 1; i >= 0; i--) {   // newest on top
            JSONObject n = all.optJSONObject(i);
            line(list, NoticeWatch.icon(n) + "  " + n.optString("title"), 20, GREEN, true).setPadding(0, dp(12), 0, 0);
            TextView text = line(list, n.optString("text"), 17, INK, false);
            text.setPadding(0, dp(6), 0, 0);
            text.setLineSpacing(0, 1.15f);
            Linkify.addLinks(text, Linkify.WEB_URLS);   // link of an online meeting
            line(list, "Admin, " + f.format(new Date(n.optLong("at"))), 13, MUTE, false).setPadding(0, dp(6), 0, 0);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        boolean siren = NoticeWatch.hasSiren(all);
        if (siren) button(card, "Upload patrol backup", 0xFFFFFFFF, GREEN, v -> upload());
        button(card, "OK", siren ? GREEN : 0xFFFFFFFF, siren ? 0xFFE3E8DC : GREEN, v -> close());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x99000000);
        root.setFitsSystemWindows(true);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.min(m.widthPixels - dp(48), dp(360)),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        lp.topMargin = lp.bottomMargin = m.heightPixels / 10;   // a long message scrolls inside the card
        root.addView(card, lp);
        setContentView(root);
    }
}
