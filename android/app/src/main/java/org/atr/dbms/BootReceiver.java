package org.atr.dbms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts hourly location sharing after the phone restarts or the app updates. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        LiveService.start(c);
    }
}
