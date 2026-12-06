package com.dnevnikplus.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class LessonAlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        NotificationHelper.onLessonAlarm(context);
    }
}
