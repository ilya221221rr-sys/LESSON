package com.dnevnikplus.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/** Виджет рабочего стола: расписание на сегодня (или на ближайший учебный день), кабинеты и домашка. */
public class ScheduleWidget extends AppWidgetProvider {
    public static final String ACTION_REFRESH = "com.dnevnikplus.app.REFRESH";
    private static final int[] ROW = {R.id.r0, R.id.r1, R.id.r2, R.id.r3, R.id.r4, R.id.r5, R.id.r6, R.id.r7};
    private static final int[] NUM = {R.id.n0, R.id.n1, R.id.n2, R.id.n3, R.id.n4, R.id.n5, R.id.n6, R.id.n7};
    private static final int[] SUB = {R.id.s0, R.id.s1, R.id.s2, R.id.s3, R.id.s4, R.id.s5, R.id.s6, R.id.s7};
    private static final int[] TIM = {R.id.t0, R.id.t1, R.id.t2, R.id.t3, R.id.t4, R.id.t5, R.id.t6, R.id.t7};
    private static final int[] HW = {R.id.h0, R.id.h1, R.id.h2, R.id.h3, R.id.h4, R.id.h5, R.id.h6, R.id.h7};

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        render(c, m, ids);
        SyncJob.schedule(c);
    }

    @Override
    public void onEnabled(Context c) {
        SyncJob.schedule(c);
        // сразу подтянем свежие данные
        refreshAsync(c, null);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (ACTION_REFRESH.equals(intent.getAction())) {
            refreshAsync(c, goAsync());
            return;
        }
        super.onReceive(c, intent);
    }

    static void refreshAsync(Context c, BroadcastReceiver.PendingResult pr) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                Sync.run(app, 0, 1, false);
            } catch (Throwable ignored) {
            }
            updateAll(app);
            if (pr != null) pr.finish();
        }).start();
    }

    public static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, ScheduleWidget.class));
        if (ids.length > 0) render(c, m, ids);
    }

    static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static String dayName(LocalDate d) {
        return d.getDayOfWeek().getDisplayName(TextStyle.SHORT, new Locale("ru")) + ", " + d.getDayOfMonth() + " "
                + d.getMonth().getDisplayName(TextStyle.SHORT, new Locale("ru")).replace(".", "");
    }

    static void render(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_schedule);
        v.setOnClickPendingIntent(R.id.w_header, openApp(c));
        v.setOnClickPendingIntent(R.id.w_root, openApp(c));
        Intent ri = new Intent(c, ScheduleWidget.class).setAction(ACTION_REFRESH);
        v.setOnClickPendingIntent(R.id.w_refresh,
                PendingIntent.getBroadcast(c, 1, ri, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        for (int r : ROW) v.setViewVisibility(r, View.GONE);
        v.setViewVisibility(R.id.w_empty, View.GONE);

        if (Store.token(c).isEmpty()) {
            v.setTextViewText(R.id.w_title, "Дневник+");
            v.setTextViewText(R.id.w_sub, "");
            v.setTextViewText(R.id.w_empty, "Откройте приложение и войдите в Дневник.ру");
            v.setViewVisibility(R.id.w_empty, View.VISIBLE);
            v.setTextViewText(R.id.w_footer, "");
            m.updateAppWidget(ids, v);
            return;
        }

        Data d = Data.load(c);
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        int nowMin = now.getHour() * 60 + now.getMinute();

        // Выбираем день: сегодня, если уроки ещё не закончились, иначе ближайший день с уроками
        LocalDate shown = null;
        for (int i = 0; i < 14; i++) {
            LocalDate dd = today.plusDays(i);
            List<Data.Lesson> l = d.day(dd);
            if (l.isEmpty()) continue;
            if (i == 0) {
                int end = -1;
                for (Data.Lesson ls : l) end = Math.max(end, ls.endMin);
                if (end > 0 && nowMin > end + 5) continue;
            }
            shown = dd;
            break;
        }

        String title;
        if (shown == null) title = "Уроков нет";
        else if (shown.equals(today)) title = "Сегодня · " + dayName(shown);
        else if (shown.equals(today.plusDays(1))) title = "Завтра · " + dayName(shown);
        else title = dayName(shown);
        v.setTextViewText(R.id.w_title, title);

        if (shown == null) {
            v.setTextViewText(R.id.w_sub, "");
            v.setTextViewText(R.id.w_empty, d.byDate.isEmpty()
                    ? "Данных пока нет. Нажмите ⟳ или откройте приложение"
                    : "В ближайшие дни уроков нет 🎉");
            v.setViewVisibility(R.id.w_empty, View.VISIBLE);
        } else {
            List<Data.Lesson> l = d.day(shown);
            int min = -1, max = -1;
            for (Data.Lesson ls : l) {
                if (ls.startMin > 0 && (min < 0 || ls.startMin < min)) min = ls.startMin;
                if (ls.endMin > max) max = ls.endMin;
            }
            String sub = l.size() + " " + plural(l.size());
            if (min > 0 && max > 0) sub += " · " + fmt(min) + "–" + fmt(max);
            v.setTextViewText(R.id.w_sub, sub);

            int n = Math.min(l.size(), ROW.length);
            for (int i = 0; i < n; i++) {
                Data.Lesson ls = l.get(i);
                v.setViewVisibility(ROW[i], View.VISIBLE);
                v.setTextViewText(NUM[i], ls.num > 0 ? String.valueOf(ls.num) : String.valueOf(i + 1));
                v.setTextViewText(SUB[i], (ls.cancelled ? "✕ " : "") + ls.subject);
                StringBuilder t = new StringBuilder();
                if (!ls.hours.isEmpty()) t.append(ls.hours);
                if (!ls.room.isEmpty()) t.append(t.length() > 0 ? " · " : "").append("каб. ").append(ls.room);
                for (Data.Mark mk : ls.marks) t.append("  ★").append(mk.value);
                v.setTextViewText(TIM[i], t.toString());
                String hw = "";
                for (Data.Hw h : ls.hw) {
                    if (!h.text.isEmpty() && !h.done) {
                        hw = "ДЗ: " + h.text.replace("\n", " ");
                        break;
                    }
                }
                v.setTextViewText(HW[i], hw);
                v.setViewVisibility(HW[i], hw.isEmpty() ? View.GONE : View.VISIBLE);
            }
        }

        long last = Store.getLong(c, "lastSync");
        String foot;
        if (last == 0) foot = "Ещё не синхронизировано";
        else {
            LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(last),
                    java.time.ZoneId.systemDefault());
            foot = "Обновлено " + String.format(Locale.US, "%02d:%02d", t.getHour(), t.getMinute());
            if (!t.toLocalDate().equals(today)) foot = "Обновлено " + t.getDayOfMonth() + "." + t.getMonthValue() + " "
                    + String.format(Locale.US, "%02d:%02d", t.getHour(), t.getMinute());
        }
        if (Store.authFailed(c)) foot = "⚠ Нужно войти заново · " + foot;
        v.setTextViewText(R.id.w_footer, foot);
        m.updateAppWidget(ids, v);
    }

    static String fmt(int min) {
        return (min / 60) + ":" + String.format(Locale.US, "%02d", min % 60);
    }

    static String plural(int n) {
        int a = n % 10, b = n % 100;
        if (a == 1 && b != 11) return "урок";
        if (a >= 2 && a <= 4 && (b < 10 || b >= 20)) return "урока";
        return "уроков";
    }
}
