package org.atr.dbms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts hourly location sharing and the checks for fire alerts and Admin messages after the phone restarts or the app updates. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        LiveService.start(c);
        FireWatch.schedule(c);
        NoticeWatch.schedule(c);
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            Updater.installed(c);
            if (Outbox.pending(c) > 0) Outbox.schedule(c);   // records saved before the update still upload
        }
    }
}
