package com.dnevnikplus.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** Фоновая синхронизация каждые ~30 минут: обновляет кэш и виджет, даже если приложение закрыто. */
public class SyncJob extends JobService {
    private static final int ID = 4242;
    private volatile boolean stopped;

    public static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        for (JobInfo ji : js.getAllPendingJobs()) if (ji.getId() == ID) return;
        JobInfo info = new JobInfo.Builder(ID, new ComponentName(c, SyncJob.class))
                .setPeriodic(30 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build();
        js.schedule(info);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        stopped = false;
        new Thread(() -> {
            try {
                if (!Store.token(this).isEmpty() && !stopped) {
                    Sync.Result result = Sync.run(this, 0, 2, false);
                    if (result.ok) NotificationHelper.notifyNewItems(this);
                }
            } catch (Throwable ignored) {
            }
            NotificationHelper.scheduleNextLesson(this);
            ScheduleWidget.updateAll(this);
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stopped = true;
        return true;
    }
}
