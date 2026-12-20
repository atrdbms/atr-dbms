package org.atr.dbms;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Android runs this when the phone has a network: sends the records saved while offline. */
public class OutboxJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            boolean again = Outbox.flush(getApplicationContext());
            // still waiting (network dropped): Android retries with back-off
            jobFinished(params, again && Outbox.pending(getApplicationContext()) > 0);
        }, "atr-outbox-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return Outbox.pending(getApplicationContext()) > 0;
    }
}
