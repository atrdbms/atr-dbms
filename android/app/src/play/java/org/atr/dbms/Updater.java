package org.atr.dbms;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** Google Play version: Google Play updates the app, and Play does not allow an app to install its own updates. */
final class Updater {
    static final String BROWSER_URL = MainActivity.HOME + "get-app.html";

    private final Activity act;

    Updater(Activity a) { act = a; }

    boolean continueAfterPermission() { return false; }

    /** {@code asked} = the person tapped the Android app button: open the app's page in Google Play. */
    void check(boolean asked) {
        if (!asked) return;
        try { act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + act.getPackageName()))); }
        catch (Exception e) { Toast.makeText(act, "Open Google Play to update ATR-DBMS.", Toast.LENGTH_LONG).show(); }
    }

    static void installed(Context c) { }

    void onResume() { }
    void onPause() { }
    void onDestroy() { }
}
