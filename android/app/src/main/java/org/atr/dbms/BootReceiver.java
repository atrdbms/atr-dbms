package org.atr.dbms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts hourly location sharing (and an unfinished patrol track) after the phone restarts or the app updates. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        LiveService.start(c);
        try { if (TrackStore.get(c).isOn()) TrackingService.start(c); } catch (Exception ignored) { }
    }
}
