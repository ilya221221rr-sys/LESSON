package com.dnevnikplus.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Фоновая автосинхронизация с Дневник.ру каждые 10 минут.
 *
 * JobScheduler.setPeriodic() имеет жёсткий минимум 15 минут, поэтому используем
 * точный AlarmManager-будильник (разрешение SCHEDULE_EXACT_ALARM уже объявлено в
 * манифесте). Будильник сам перепланирует себя после каждого срабатывания, поэтому
 * интервал действительно получается ~10 минут, даже когда приложение закрыто.
 */
public final class SyncJob {
    private static final int ID = 4242;
    /** Интервал автосинхронизации: 10 минут. */
    public static final long INTERVAL_MS = 10 * 60 * 1000L;
    private static final String NEXT_KEY = "syncNextAt";

    private SyncJob() {
    }

    /** Обеспечивает запланированную синхронизацию (не сбрасывает уже стоящий таймер). */
    public static void schedule(Context c) {
        cancelLegacyJob(c);
        PendingIntent existing = PendingIntent.getBroadcast(c, ID, new Intent(c, SyncAlarmReceiver.class),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        // После перезагрузки / принудительной остановки будильник стирается системой —
        // тогда PendingIntent не существует, и мы ставим его заново.
        if (existing != null && Store.getLong(c, NEXT_KEY) > System.currentTimeMillis() + 1000L) return;
        arm(c);
    }

    /** Старые версии ставили периодическую задачу JobScheduler (30 мин) — убираем её. */
    private static void cancelLegacyJob(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(ID);
        } catch (Throwable ignored) {
        }
    }

    /** Ставит следующий прогон ровно через INTERVAL_MS и запоминает время (используется и самим будильником). */
    static void arm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, ID, new Intent(c, SyncAlarmReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        long at = System.currentTimeMillis() + INTERVAL_MS;
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            // Нет разрешения на точные будильники — ставим неточный, но всё равно ~10 минут.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else if (Build.VERSION.SDK_INT >= 23) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pi);
        }
        Store.putLong(c, NEXT_KEY, at);
    }

    /** Выполняет синхронизацию в фоне (тот же код, что раньше был в onStartJob). */
    static void performSync(Context c, BroadcastReceiver.PendingResult pending) {
        if (Store.token(c).isEmpty()) {
            if (pending != null) pending.finish();
            return;
        }
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                if (!Store.token(app).isEmpty()) {
                    Sync.Result result = Sync.run(app, 0, 2, false);
                    if (result.ok) NotificationHelper.notifyNewItems(app);
                }
            } catch (Throwable ignored) {
            }
            try {
                NotificationHelper.scheduleNextLesson(app);
                ScheduleWidget.updateAll(app);
            } catch (Throwable ignored) {
            }
            if (pending != null) pending.finish();
        }).start();
    }
}
