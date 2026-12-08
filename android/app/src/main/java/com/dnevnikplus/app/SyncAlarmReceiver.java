package com.dnevnikplus.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Точный будильник автосинхронизации: срабатывает каждые 10 минут и сам себя перепланирует. */
public class SyncAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SyncJob.arm(context); // следующий прогон ровно через 10 минут
        SyncJob.performSync(context, goAsync()); // не даём системе убить процесс до конца синхронизации
    }
}
