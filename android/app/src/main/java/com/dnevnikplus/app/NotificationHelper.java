package com.dnevnikplus.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Notifications for new homework/marks and a reminder five minutes before each lesson. */
public final class NotificationHelper {
    static final String CHANNEL_UPDATES = "diary_updates";
    static final String CHANNEL_LESSONS = "lesson_reminders";
    private static final int LESSON_ALARM_ID = 51005;
    private static final int LESSON_NOTIFICATION_ID = 51006;

    private NotificationHelper() {}

    public static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel updates = new NotificationChannel(CHANNEL_UPDATES, "Новые оценки и домашние задания",
                NotificationManager.IMPORTANCE_DEFAULT);
        updates.setDescription("Уведомления о новых данных из Дневник.ру");
        NotificationChannel lessons = new NotificationChannel(CHANNEL_LESSONS, "Напоминания об уроках",
                NotificationManager.IMPORTANCE_HIGH);
        lessons.setDescription("Напоминания за пять минут до начала урока");
        nm.createNotificationChannel(updates);
        nm.createNotificationChannel(lessons);
    }

    public static void resetBaseline(Context c) {
        c.getSharedPreferences("dn_notifications", Context.MODE_PRIVATE).edit().clear().apply();
    }

    /** Call only after a successful sync. The first run silently establishes a baseline. */
    public static void notifyNewItems(Context c) {
        ensureChannels(c);
        Data data = Data.load(c);
        SharedPreferences prefs = c.getSharedPreferences("dn_notifications", Context.MODE_PRIVATE);
        Set<String> oldMarks = new HashSet<>(prefs.getStringSet("known_marks", new HashSet<>()));
        Set<String> oldHomework = new HashSet<>(prefs.getStringSet("known_homework", new HashSet<>()));
        Set<String> currentMarks = new HashSet<>();
        Set<String> currentHomework = new HashSet<>();
        List<Data.Mark> addedMarks = new ArrayList<>();
        List<Data.Hw> addedHomework = new ArrayList<>();

        for (Data.Mark mark : data.marks) {
            String key = mark.id;
            if (key == null || key.isEmpty()) key = mark.subject + "|" + mark.date + "|" + mark.value;
            currentMarks.add(key);
            if (oldMarks.contains(key) == false && prefs.getBoolean("notifications_initialized", false)) addedMarks.add(mark);
        }
        for (Data.Hw hw : data.homework) {
            String key = hw.id;
            if (key == null || key.isEmpty()) key = hw.subject + "|" + hw.due + "|" + hw.text;
            currentHomework.add(key);
            if (oldHomework.contains(key) == false && prefs.getBoolean("notifications_initialized", false)) addedHomework.add(hw);
        }

        // Отменённые уроки (карантин, болезнь учителя…) на сегодня и вперёд
        Set<String> oldCancelled = new HashSet<>(prefs.getStringSet("known_cancelled", new HashSet<>()));
        Set<String> currentCancelled = new HashSet<>();
        List<Data.Lesson> addedCancelled = new ArrayList<>();
        String todayIso = java.time.LocalDate.now().toString();
        for (Map.Entry<String, List<Data.Lesson>> e : data.byDate.entrySet()) {
            if (e.getKey().compareTo(todayIso) < 0) continue;
            for (Data.Lesson lesson : e.getValue()) {
                if (!lesson.cancelled) continue;
                String key = lesson.date + "|" + lesson.num + "|" + lesson.subject;
                currentCancelled.add(key);
                if (!oldCancelled.contains(key) && prefs.getBoolean("notifications_initialized", false)) addedCancelled.add(lesson);
            }
        }
        for (Map.Entry<String, String> e : data.dayNotes.entrySet()) {
            if (e.getKey().compareTo(todayIso) < 0) continue;
            String key = "day|" + e.getKey() + "|" + e.getValue();
            currentCancelled.add(key);
            if (!oldCancelled.contains(key) && prefs.getBoolean("notifications_initialized", false)) {
                post(c, CHANNEL_UPDATES, 262000 + (key.hashCode() & 0x7fffffff) % 100000, e.getValue(),
                        "На " + e.getKey() + " в дневнике отмечено: " + e.getValue());
            }
        }
        for (int i = 0; i < Math.min(5, addedCancelled.size()); i++) {
            Data.Lesson lesson = addedCancelled.get(i);
            String key = lesson.date + "|" + lesson.num + "|" + lesson.subject;
            String detail = lesson.subject + " · " + lesson.date + (lesson.num > 0 ? " · " + lesson.num + "-й урок" : "")
                    + (lesson.note.isEmpty() ? "" : " · " + lesson.note);
            post(c, CHANNEL_UPDATES, 362000 + (key.hashCode() & 0x7fffffff) % 100000, "Урок отменён", detail);
        }

        prefs.edit().putStringSet("known_marks", currentMarks)
                .putStringSet("known_homework", currentHomework)
                .putStringSet("known_cancelled", currentCancelled)
                .putBoolean("notifications_initialized", true).apply();

        // Avoid flooding the notification shade after a long offline period.
        for (int i = 0; i < Math.min(5, addedHomework.size()); i++) {
            Data.Hw hw = addedHomework.get(i);
            String detail = hw.subject.isEmpty() ? "Появилось новое задание" : hw.subject;
            if (!hw.due.isEmpty()) detail += " · срок: " + hw.due;
            if (!hw.text.isEmpty()) detail += "\n" + hw.text;
            String key = hw.id == null || hw.id.isEmpty() ? hw.subject + "|" + hw.due + "|" + hw.text : hw.id;
            post(c, CHANNEL_UPDATES, 62000 + (key.hashCode() & 0x7fffffff) % 100000, "Новое домашнее задание", detail);
        }
        for (int i = 0; i < Math.min(5, addedMarks.size()); i++) {
            Data.Mark mark = addedMarks.get(i);
            String detail = mark.subject + " · " + mark.value;
            if (!mark.date.isEmpty()) detail += " · " + mark.date;
            String key = mark.id == null || mark.id.isEmpty() ? mark.subject + "|" + mark.date + "|" + mark.value : mark.id;
            post(c, CHANNEL_UPDATES, 162000 + (key.hashCode() & 0x7fffffff) % 100000, "Новая оценка", detail);
        }
    }

    public static void scheduleNextLesson(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = lessonPendingIntent(c);
        am.cancel(pi);

        Data data = Data.load(c);
        LocalDateTime now = LocalDateTime.now();
        long nextAt = Long.MAX_VALUE;
        for (Map.Entry<String, List<Data.Lesson>> entry : data.byDate.entrySet()) {
            LocalDate date;
            try { date = LocalDate.parse(entry.getKey()); } catch (Exception ignored) { continue; }
            for (Data.Lesson lesson : entry.getValue()) {
                if (lesson.cancelled || lesson.startMin < 0) continue;
                LocalDateTime start = date.atTime(LocalTime.of(lesson.startMin / 60, lesson.startMin % 60));
                LocalDateTime remind = start.minusMinutes(5);
                if (!remind.isAfter(now)) continue;
                long at = remind.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                if (at < nextAt) nextAt = at;
            }
        }
        if (nextAt == Long.MAX_VALUE) return;
        try {
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, nextAt, pi);
            }
        } catch (SecurityException ignored) {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi);
            else am.set(AlarmManager.RTC_WAKEUP, nextAt, pi);
        }
    }

    private static PendingIntent lessonPendingIntent(Context c) {
        Intent i = new Intent(c, LessonAlarmReceiver.class);
        i.setAction("com.dnevnikplus.app.LESSON_REMINDER");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, LESSON_ALARM_ID, i, flags);
    }

    public static void onLessonAlarm(Context c) {
        Data data = Data.load(c);
        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        int nowMin = now.getHour() * 60 + now.getMinute();
        for (Data.Lesson lesson : data.day(today)) {
            if (!lesson.cancelled && lesson.startMin >= nowMin && lesson.startMin - nowMin <= 7) {
                String detail = lesson.subject;
                if (!lesson.hours.isEmpty()) detail += " · " + lesson.hours;
                if (!lesson.room.isEmpty()) detail += " · каб. " + lesson.room;
                post(c, CHANNEL_LESSONS, LESSON_NOTIFICATION_ID, "Через 5 минут урок", detail);
                break;
            }
        }
        scheduleNextLesson(c);
    }

    private static void post(Context c, String channel, int id, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent open = new Intent(c, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent content = PendingIntent.getActivity(c, id, open, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, channel) : new Notification.Builder(c);
        Notification n = b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(content).setAutoCancel(true).build();
        try { nm.notify(id, n); } catch (SecurityException ignored) { }
    }
}
