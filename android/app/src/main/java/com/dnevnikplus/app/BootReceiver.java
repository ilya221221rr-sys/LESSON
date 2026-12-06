package com.dnevnikplus.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        SyncJob.schedule(c);
        NotificationHelper.scheduleNextLesson(c);
        ScheduleWidget.updateAll(c);
    }
}
