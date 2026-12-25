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
    private static final int[] CLK = {R.id.k0, R.id.k1, R.id.k2, R.id.k3, R.id.k4, R.id.k5, R.id.k6, R.id.k7};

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
            v.setTextViewText(R.id.w_day, "📚");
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
        LocalDate badgeDay = shown != null ? shown : today;
        v.setTextViewText(R.id.w_day, badgeDay.getDayOfMonth() + "\n"
                + badgeDay.getDayOfWeek().getDisplayName(TextStyle.SHORT, new Locale("ru")).replace(".", ""));

        if (shown == null) {
            v.setTextViewText(R.id.w_sub, "");
            v.setTextViewText(R.id.w_empty, !d.dayNote(today).isEmpty() ? "⚠ " + d.dayNote(today) : d.byDate.isEmpty()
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
            boolean isToday = shown.equals(today);
            String sub = l.size() + " " + plural(l.size());
            if (min > 0 && max > 0) sub += " · " + fmt(min) + "–" + fmt(max);
            if (isToday) {
                for (Data.Lesson ls : l) {
                    if (ls.startMin > 0 && nowMin >= ls.startMin && nowMin <= ls.endMin) {
                        sub = "Сейчас: " + ls.subject + " до " + fmt(ls.endMin);
                        break;
                    }
                    if (ls.startMin > nowMin) {
                        sub = "Далее: " + ls.subject + " в " + fmt(ls.startMin)
                                + (ls.room.isEmpty() ? "" : " · каб. " + ls.room);
                        break;
                    }
                }
            }
            int nc = 0;
            for (Data.Lesson ls : l) if (ls.cancelled) nc++;
            String dn = d.dayNote(shown);
            if (!dn.isEmpty()) sub = "⚠ " + dn + (nc > 0 ? " · отменено " + nc : "");
            else if (nc == l.size()) sub = "⚠ Все уроки отменены";
            else if (nc > 0) sub = "⚠ Отменено " + nc + " " + plural(nc) + " · " + sub;
            v.setTextViewText(R.id.w_sub, sub);

            int n = Math.min(l.size(), ROW.length);
            for (int i = 0; i < n; i++) {
                Data.Lesson ls = l.get(i);
                boolean cur = !ls.cancelled && isToday && ls.startMin > 0 && nowMin >= ls.startMin && nowMin <= ls.endMin;
                boolean past = ls.cancelled || isToday && ls.endMin > 0 && nowMin > ls.endMin;
                v.setViewVisibility(ROW[i], View.VISIBLE);
                v.setInt(ROW[i], "setBackgroundResource",
                        cur ? R.drawable.widget_row_now : past ? R.drawable.widget_row_past : R.drawable.widget_row_bg);
                v.setInt(NUM[i], "setBackgroundResource",
                        cur ? R.drawable.widget_num_now : past ? R.drawable.widget_num_past : R.drawable.widget_num_bg);
                v.setTextViewText(NUM[i], ls.num > 0 ? String.valueOf(ls.num) : String.valueOf(i + 1));
                v.setTextViewText(SUB[i], ls.cancelled ? "✕ " + ls.subject + " — отменён" : ls.subject);
                v.setTextColor(SUB[i], ls.cancelled ? 0xFFFF8A8A : past ? 0xFF9A9EC2 : 0xFFFFFFFF);
                StringBuilder t = new StringBuilder();
                if (!ls.note.isEmpty()) t.append(ls.note);
                if (!ls.room.isEmpty()) t.append(t.length() > 0 ? " · " : "").append("каб. ").append(ls.room);
                if (!ls.teacher.isEmpty()) t.append(t.length() > 0 ? " · " : "").append(ls.teacher);
                for (Data.Mark mk : ls.marks) t.append("  ★").append(mk.value);
                if (t.length() == 0 && !ls.topic.isEmpty()) t.append(ls.topic);
                v.setTextViewText(TIM[i], t.toString());
                v.setViewVisibility(TIM[i], t.length() == 0 ? View.GONE : View.VISIBLE);
                v.setTextColor(TIM[i], cur ? 0xFFE6F4FF : past ? 0xFF7E84B3 : 0xFFB5B9D8);
                String clk = ls.startMin > 0 ? fmt(ls.startMin) + (ls.endMin > 0 ? "\n" + fmt(ls.endMin) : "") : ls.hours;
                v.setTextViewText(CLK[i], clk);
                v.setTextColor(CLK[i], past ? 0xFF7E84B3 : 0xFFD6D9F2);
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
