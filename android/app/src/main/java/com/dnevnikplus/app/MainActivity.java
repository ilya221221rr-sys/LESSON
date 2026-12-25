package com.dnevnikplus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Build;
import android.provider.Settings;
import android.net.Uri;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int REQ_LOGIN = 11;
    private static final String[] DAYS_FULL = {"Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота",
            "Воскресенье"};
    private static final String[] DAYS_SHORT = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
    private static final String[] MONTHS = {"января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа",
            "сентября", "октября", "ноября", "декабря"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Data data = new Data();
    private int tab = 0;
    private LocalDate selected = LocalDate.now();
    private boolean syncing = false;
    private boolean autoLoginTried = false;
    private int selectedQuarter = currentQuarter();

    private LinearLayout content;
    private ScrollView scroll;
    private TextView statusView;
    private TextView refreshBtn;
    private LinearLayout banner;
    private final List<TextView> tabLabels = new ArrayList<>();
    private final List<TextView> tabIcons = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG1);
        getWindow().setNavigationBarColor(Color.parseColor("#12132B"));
        buildShell();
        NotificationHelper.ensureChannels(this);
        SyncJob.schedule(this);
        NotificationHelper.scheduleNextLesson(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Store.token(this).isEmpty()) {
            startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN);
            return;
        }
        requestNotificationPermission();
        data = Data.load(this);
        NotificationHelper.scheduleNextLesson(this);
        render();
        long last = Store.getLong(this, "lastSync");
        if (!syncing && System.currentTimeMillis() - last > 2 * 60 * 1000L) sync(false);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req == REQ_LOGIN && res == RESULT_OK) {
            autoLoginTried = false;
            selected = LocalDate.now();
            sync(true);
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
        }
    }

    // ───────────────────────── каркас экрана ─────────────────────────

    private void buildShell() {
        LinearLayout root = Ui.vbox(this);
        root.setBackground(Ui.bgGradient());

        LinearLayout head = Ui.hbox(this);
        int p = Ui.dp(this, 16);
        head.setPadding(p, Ui.dp(this, 12), p, Ui.dp(this, 8));
        LinearLayout titles = Ui.vbox(this);
        titles.addView(Ui.tv(this, "Дневник+", 24, Ui.TEXT, true));
        statusView = Ui.tv(this, "", 12, Ui.MUTED, false);
        statusView.setPadding(0, Ui.dp(this, 3), 0, 0);
        titles.addView(statusView);
        head.addView(titles, Ui.weight(1));
        refreshBtn = Ui.tv(this, "⟳", 22, Ui.TEXT, true);
        refreshBtn.setGravity(Gravity.CENTER);
        refreshBtn.setBackground(Ui.gradient(this, Ui.ACCENT, Color.parseColor("#4F8BFF"), 14));
        refreshBtn.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        refreshBtn.setOnClickListener(v -> sync(true));
        head.addView(refreshBtn);
        root.addView(head);

        banner = Ui.vbox(this);
        banner.setPadding(p, 0, p, 0);
        root.addView(banner);

        scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.vbox(this);
        content.setPadding(p, Ui.dp(this, 4), p, Ui.dp(this, 20));
        scroll.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = Ui.hbox(this);
        bar.setBackgroundColor(Color.parseColor("#12132B"));
        String[] icons = {"📅", "📝", "⭐", "⚙"};
        String[] names = {"Уроки", "ДЗ", "Оценки", "Ещё"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = Ui.vbox(this);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            TextView ic = Ui.tv(this, icons[i], 20, Ui.TEXT, false);
            ic.setGravity(Gravity.CENTER);
            TextView lb = Ui.tv(this, names[i], 11, Ui.MUTED, true);
            lb.setGravity(Gravity.CENTER);
            lb.setPadding(0, Ui.dp(this, 3), 0, 0);
            item.addView(ic);
            item.addView(lb);
            item.setOnClickListener(v -> {
                tab = idx;
                render();
                scroll.scrollTo(0, 0);
            });
            tabIcons.add(ic);
            tabLabels.add(lb);
            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(bar);
        setContentView(root);
    }

    // ───────────────────────── синхронизация ─────────────────────────

    private void sync(boolean force) {
        if (syncing) return;
        if (Store.token(this).isEmpty()) return;
        syncing = true;
        refreshBtn.setAlpha(0.5f);
        statusView.setText("Синхронизация…");
        new Thread(() -> {
            final Sync.Result r = Sync.run(getApplicationContext(), 1, 2, force);
            if (r.ok) NotificationHelper.notifyNewItems(getApplicationContext());
            NotificationHelper.scheduleNextLesson(getApplicationContext());
            ui.post(() -> {
                syncing = false;
                refreshBtn.setAlpha(1f);
                data = Data.load(this);
                ScheduleWidget.updateAll(this);
                render();
                if (r.auth && !autoLoginTried) {
                    autoLoginTried = true;
                    Toast.makeText(this, "Сессия истекла — войдите заново", Toast.LENGTH_LONG).show();
                    startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN);
                } else if (!r.ok && !r.auth) {
                    Toast.makeText(this, "Не удалось обновить, показаны сохранённые данные", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private String statusText() {
        long last = Store.getLong(this, "lastSync");
        if (syncing) return "Синхронизация…";
        if (last == 0) return "Ещё не синхронизировано";
        long min = (System.currentTimeMillis() - last) / 60000;
        String ago = min < 1 ? "только что" : min < 60 ? min + " мин назад" : min < 1440 ? (min / 60) + " ч назад"
                : (min / 1440) + " дн назад";
        String s = "Обновлено " + ago;
        String err = Store.get(this, "lastError");
        if (Store.authFailed(this)) s += " · нужен вход";
        else if (!err.isEmpty()) s += " · часть данных из кэша";
        return s;
    }

    // ───────────────────────── рендер вкладок ─────────────────────────

    private void render() {
        statusView.setText(statusText());
        for (int i = 0; i < 4; i++) {
            boolean on = i == tab;
            tabLabels.get(i).setTextColor(on ? Ui.ACCENT2 : Ui.MUTED);
            tabIcons.get(i).setAlpha(on ? 1f : 0.55f);
        }
        banner.removeAllViews();
        if (Store.authFailed(this)) {
            LinearLayout b = Ui.card(this);
            b.setBackground(Ui.rounded(this, Color.parseColor("#4A1F2B"), 14));
            b.addView(Ui.tv(this, "⚠ Сессия Дневник.ру истекла", 14, Ui.TEXT, true));
            TextView t = Ui.tv(this, "Нажмите, чтобы войти заново. Сохранённые данные пока доступны.", 12,
                    Color.parseColor("#FFB4C0"), false);
            t.setPadding(0, Ui.dp(this, 3), 0, 0);
            b.addView(t);
            b.setOnClickListener(v -> startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN));
            banner.addView(b);
        }
        content.removeAllViews();
        switch (tab) {
            case 0:
                renderSchedule();
                break;
            case 1:
                renderHomework();
                break;
            case 2:
                renderMarks();
                break;
            default:
                renderMore();
        }
    }

    private String ruDate(LocalDate d) {
        return d.getDayOfMonth() + " " + MONTHS[d.getMonthValue() - 1];
    }

    private TextView sectionTitle(String s) {
        TextView t = Ui.tv(this, s, 13, Ui.MUTED, true);
        t.setPadding(Ui.dp(this, 2), Ui.dp(this, 10), 0, Ui.dp(this, 8));
        return t;
    }

    private TextView emptyView(String emoji, String text) {
        TextView t = Ui.tv(this, emoji + "\n" + text, 15, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(0, Ui.dp(this, 40), 0, Ui.dp(this, 20));
        return t;
    }

    // ───── Расписание ─────

    private void renderSchedule() {
        LocalDate today = LocalDate.now();
        LocalDate monday = Sync.monday(selected);

        LinearLayout nav = Ui.hbox(this);
        TextView prev = navBtn("‹");
        prev.setOnClickListener(v -> {
            selected = selected.minusWeeks(1);
            render();
        });
        TextView next = navBtn("›");
        next.setOnClickListener(v -> {
            selected = selected.plusWeeks(1);
            render();
        });
        String label = monday.getDayOfMonth() + (monday.getMonth() == monday.plusDays(6).getMonth() ? ""
                : " " + MONTHS[monday.getMonthValue() - 1].substring(0, 3)) + " – " + ruDate(monday.plusDays(6));
        TextView lb = Ui.tv(this, label, 15, Ui.TEXT, true);
        lb.setGravity(Gravity.CENTER);
        lb.setOnClickListener(v -> {
            selected = today;
            render();
        });
        nav.addView(prev);
        nav.addView(lb, Ui.weight(1));
        nav.addView(next);
        content.addView(nav);
        Ui.margin(nav, this, 0, 0, 0, 10);

        LinearLayout strip = Ui.hbox(this);
        for (int i = 0; i < 7; i++) {
            final LocalDate d = monday.plusDays(i);
            boolean sel = d.equals(selected);
            LinearLayout cell = Ui.vbox(this);
            cell.setGravity(Gravity.CENTER);
            int pv = Ui.dp(this, 8);
            cell.setPadding(0, pv, 0, pv);
            cell.setBackground(sel ? Ui.gradient(this, Ui.ACCENT, Ui.ACCENT2, 14) : Ui.rounded(this, Ui.CARD, 14));
            TextView a = Ui.tv(this, DAYS_SHORT[i], 11, sel ? Ui.TEXT : Ui.MUTED, true);
            a.setGravity(Gravity.CENTER);
            TextView n = Ui.tv(this, String.valueOf(d.getDayOfMonth()), 17, Ui.TEXT, true);
            n.setGravity(Gravity.CENTER);
            n.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            boolean has = !data.day(d).isEmpty();
            TextView dot = Ui.tv(this, has ? "●" : " ", 7, d.equals(today) ? Ui.ORANGE : (sel ? Ui.TEXT : Ui.ACCENT2),
                    false);
            dot.setGravity(Gravity.CENTER);
            cell.addView(a);
            cell.addView(n);
            cell.addView(dot);
            cell.setOnClickListener(v -> {
                selected = d;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            strip.addView(cell, lp);
        }
        content.addView(strip);

        List<Data.Lesson> lessons = data.day(selected);
        int min = -1, max = -1;
        for (Data.Lesson l : lessons) {
            if (l.startMin > 0 && (min < 0 || l.startMin < min)) min = l.startMin;
            max = Math.max(max, l.endMin);
        }
        String sub = DAYS_FULL[selected.getDayOfWeek().getValue() - 1] + ", " + ruDate(selected);
        if (!lessons.isEmpty()) {
            sub += " · " + lessons.size() + " " + ScheduleWidget.plural(lessons.size());
            if (min > 0 && max > 0) sub += " · " + ScheduleWidget.fmt(min) + "–" + ScheduleWidget.fmt(max);
        }
        content.addView(sectionTitle(sub));

        if (lessons.isEmpty()) {
            content.addView(emptyView(data.byDate.isEmpty() ? "☁" : "🎉",
                    data.byDate.isEmpty() ? "Данных пока нет.\nНажмите ⟳ для синхронизации" : "В этот день уроков нет"));
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        int nowMin = now.getHour() * 60 + now.getMinute();
        for (Data.Lesson l : lessons) {
            boolean current = selected.equals(today) && l.startMin > 0 && nowMin >= l.startMin && nowMin <= l.endMin;
            content.addView(lessonCard(l, current));
        }
    }

    private TextView navBtn(String s) {
        TextView t = Ui.tv(this, s, 22, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.rounded(this, Ui.CARD, 12));
        t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 36)));
        return t;
    }

    private View lessonCard(final Data.Lesson l, boolean current) {
        LinearLayout card = Ui.card(this);
        if (current) card.setBackground(Ui.gradient(this, Color.parseColor("#3B2F8F"), Color.parseColor("#1F5A8F"), 18));
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);

        TextView num = Ui.tv(this, l.num > 0 ? String.valueOf(l.num) : "•", 15, Ui.TEXT, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(Ui.gradient(this, Ui.ACCENT, Ui.ACCENT2, 12));
        num.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        row.addView(num);

        LinearLayout mid = Ui.vbox(this);
        mid.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        TextView name = Ui.tv(this, l.subject, 16, Ui.TEXT, true);
        if (l.cancelled) {
            name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            name.setAlpha(0.6f);
        }
        mid.addView(name);
        StringBuilder info = new StringBuilder();
        if (!l.hours.isEmpty()) info.append("🕒 ").append(l.hours);
        if (!l.room.isEmpty()) info.append(info.length() > 0 ? "   " : "").append("📍 каб. ").append(l.room);
        if (info.length() > 0) {
            TextView t = Ui.tv(this, info.toString(), 13, Color.parseColor("#C9CCE6"), false);
            t.setPadding(0, Ui.dp(this, 4), 0, 0);
            mid.addView(t);
        }
        if (!l.teacher.isEmpty()) {
            TextView t = Ui.tv(this, "👤 " + l.teacher, 12, Ui.MUTED, false);
            t.setPadding(0, Ui.dp(this, 3), 0, 0);
            mid.addView(t);
        }
        row.addView(mid, Ui.weight(1));

        LinearLayout marks = Ui.vbox(this);
        for (Data.Mark m : l.marks) {
            TextView mb = Ui.markBadge(this, m.value, m.num, 32);
            ((LinearLayout.LayoutParams) mb.getLayoutParams()).bottomMargin = Ui.dp(this, 4);
            marks.addView(mb);
        }
        row.addView(marks);
        card.addView(row);

        if (current || l.cancelled || !l.works.isEmpty()) {
            LinearLayout chips = Ui.hbox(this);
            chips.setPadding(0, Ui.dp(this, 8), 0, 0);
            if (current) addChip(chips, "Идёт сейчас", Ui.GREEN, Color.parseColor("#06260F"));
            if (l.cancelled) addChip(chips, "Отменён", Ui.RED, Color.WHITE);
            for (String w : l.works) addChip(chips, w, Ui.ORANGE, Color.parseColor("#2B1A00"));
            card.addView(chips);
        }
        for (Data.Hw h : l.hw) {
            if (h.text.isEmpty()) continue;
            TextView t = Ui.tv(this, (h.done ? "✓ " : "📝 ") + h.text, 13, h.done ? Ui.MUTED : Ui.TEXT, false);
            t.setMaxLines(3);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setLineSpacing(0, 1.15f);
            int pad = Ui.dp(this, 10);
            t.setPadding(pad, pad, pad, pad);
            t.setBackground(Ui.rounded(this, Ui.CARD2, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 10);
            card.addView(t, lp);
        }
        card.setOnClickListener(v -> showLesson(l));
        return card;
    }

    private void addChip(LinearLayout row, String text, int bg, int fg) {
        TextView c = Ui.chip(this, text, bg, fg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 6);
        row.addView(c, lp);
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    private void showLesson(Data.Lesson l) {
        StringBuilder sb = new StringBuilder();
        if (!l.hours.isEmpty()) sb.append("Время: ").append(l.hours).append("\n");
        if (!l.room.isEmpty()) sb.append("Кабинет: ").append(l.room).append("\n");
        if (!l.teacher.isEmpty()) sb.append("Учитель: ").append(l.teacher).append("\n");
        if (!l.topic.isEmpty()) sb.append("Тема: ").append(l.topic).append("\n");
        for (Data.Hw h : l.hw) sb.append("\nДомашнее задание:\n").append(h.text).append("\n");
        for (Data.Mark m : l.marks) sb.append("\nОценка: ").append(m.value).append(" (").append(m.type).append(")");
        dialog().setTitle(l.subject).setMessage(sb.toString().trim()).setPositiveButton("Закрыть", null).show();
    }

    // ───── Домашние задания ─────

    private void renderHomework() {
        LocalDate today = LocalDate.now();
        List<Data.Hw> upcoming = new ArrayList<>();
        List<Data.Hw> past = new ArrayList<>();
        for (Data.Hw h : data.homework) {
            if (h.due.compareTo(today.toString()) >= 0) upcoming.add(h);
            else if (h.due.compareTo(today.minusDays(10).toString()) >= 0) past.add(h);
        }
        Collections.reverse(past);
        int open = 0;
        for (Data.Hw h : upcoming) if (!h.done) open++;

        LinearLayout hero = Ui.card(this);
        hero.setBackground(Ui.gradient(this, Ui.ACCENT, Color.parseColor("#2E6BFF"), 20));
        hero.addView(Ui.tv(this, "Домашние задания", 14, Color.parseColor("#E3DCFF"), true));
        TextView big = Ui.tv(this, open == 0 ? "Всё сделано 🎉" : "Осталось: " + open, 26, Ui.TEXT, true);
        big.setPadding(0, Ui.dp(this, 6), 0, 0);
        hero.addView(big);
        content.addView(hero);

        if (upcoming.isEmpty() && past.isEmpty()) {
            content.addView(emptyView("📝", "Домашних заданий пока нет"));
            return;
        }
        String lastDue = "";
        for (Data.Hw h : upcoming) {
            if (!h.due.equals(lastDue)) {
                lastDue = h.due;
                content.addView(sectionTitle(dueLabel(h.due, today)));
            }
            content.addView(hwCard(h));
        }
        if (!past.isEmpty()) {
            content.addView(sectionTitle("ПРОШЕДШИЕ"));
            for (Data.Hw h : past) content.addView(hwCard(h));
        }
    }

    private String dueLabel(String iso, LocalDate today) {
        try {
            LocalDate d = LocalDate.parse(iso);
            String s = DAYS_FULL[d.getDayOfWeek().getValue() - 1] + ", " + ruDate(d);
            if (d.equals(today)) s = "Сегодня · " + s;
            else if (d.equals(today.plusDays(1))) s = "Завтра · " + s;
            return s.toUpperCase(new Locale("ru"));
        } catch (Exception e) {
            return iso.toUpperCase(Locale.ROOT);
        }
    }

    private View hwCard(final Data.Hw h) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);
        TextView check = Ui.tv(this, h.done ? "✓" : "", 15, Ui.TEXT, true);
        check.setGravity(Gravity.CENTER);
        check.setBackground(h.done ? Ui.rounded(this, Ui.GREEN, 11) : Ui.rounded(this, Ui.CARD2, 11));
        check.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
        check.setOnClickListener(v -> {
            Store.toggleDone(this, h.id);
            data = Data.load(this);
            ScheduleWidget.updateAll(this);
            int y = scroll.getScrollY();
            render();
            scroll.post(() -> scroll.scrollTo(0, y));
        });
        row.addView(check);
        LinearLayout col = Ui.vbox(this);
        col.setPadding(Ui.dp(this, 12), 0, 0, 0);
        col.addView(Ui.tv(this, h.subject, 15, h.done ? Ui.MUTED : Ui.ACCENT2, true));
        TextView t = Ui.tv(this, h.text, 14, h.done ? Ui.MUTED : Ui.TEXT, false);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, Ui.dp(this, 5), 0, 0);
        if (h.done) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        col.addView(t);
        row.addView(col, Ui.weight(1));
        card.addView(row);
        return card;
    }

    // ───── Оценки ─────

    private static int currentQuarter() {
        int month = LocalDate.now().getMonthValue();
        if (month >= 9) return month <= 10 ? 1 : 2;
        if (month <= 3) return 3;
        return 4;
    }

    private LocalDate[] quarterRange(int quarter) {
        int month = LocalDate.now().getMonthValue();
        int schoolStartYear = month >= 9 ? LocalDate.now().getYear() : LocalDate.now().getYear() - 1;
        switch (quarter) {
            case 1: return new LocalDate[]{LocalDate.of(schoolStartYear, 9, 1), LocalDate.of(schoolStartYear, 10, 31)};
            case 2: return new LocalDate[]{LocalDate.of(schoolStartYear, 11, 1), LocalDate.of(schoolStartYear, 12, 31)};
            case 3: return new LocalDate[]{LocalDate.of(schoolStartYear + 1, 1, 1), LocalDate.of(schoolStartYear + 1, 3, 31)};
            default: return new LocalDate[]{LocalDate.of(schoolStartYear + 1, 4, 1), LocalDate.of(schoolStartYear + 1, 5, 31)};
        }
    }

    private void renderMarks() {
        LinearLayout quarterBar = Ui.hbox(this);
        quarterBar.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 12));
        String[] quarterNames = {"I четверть", "II четверть", "III четверть", "IV четверть"};
        for (int q = 1; q <= 4; q++) {
            final int value = q;
            TextView choice = Ui.chip(this, quarterNames[q - 1], selectedQuarter == q ? Ui.ACCENT : Ui.CARD2, Ui.TEXT);
            choice.setOnClickListener(v -> {
                selectedQuarter = value;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
            quarterBar.addView(choice, lp);
        }
        content.addView(quarterBar);

        LocalDate[] range = quarterRange(selectedQuarter);
        List<Data.Mark> quarterMarks = new ArrayList<>();
        for (Data.Mark mark : data.marks) {
            try {
                LocalDate date = LocalDate.parse(mark.date);
                if (!date.isBefore(range[0]) && !date.isAfter(range[1])) quarterMarks.add(mark);
            } catch (Exception ignored) { }
        }
        content.addView(sectionTitle(quarterNames[selectedQuarter - 1] + " · " + ruDate(range[0]) + " – " + ruDate(range[1])));
        if (quarterMarks.isEmpty()) {
            content.addView(emptyView("⭐", "За эту четверть оценок пока нет"));
            return;
        }

        Map<String, List<Data.Mark>> by = new LinkedHashMap<>();
        double sum = 0;
        int cnt = 0;
        int[] hist = new int[6];
        for (Data.Mark m : quarterMarks) {
            List<Data.Mark> l = by.get(m.subject);
            if (l == null) {
                l = new ArrayList<>();
                by.put(m.subject, l);
            }
            l.add(m);
            if (m.num > 0 && m.avg) { sum += m.num; cnt++; }
            if (m.num > 0) hist[m.num]++;
        }
        LinearLayout hero = Ui.card(this);
        hero.setBackground(Ui.gradient(this, Color.parseColor("#6A4DFF"), Color.parseColor("#1E8FD6"), 20));
        hero.addView(Ui.tv(this, "Средний балл за четверть", 14, Color.parseColor("#E3DCFF"), true));
        TextView big = Ui.tv(this, cnt == 0 ? "—" : String.format(Locale.US, "%.2f", sum / cnt), 40, Ui.TEXT, true);
        big.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 10));
        hero.addView(big);
        LinearLayout hrow = Ui.hbox(this);
        for (int g = 5; g >= 2; g--) addChip(hrow, g + " × " + hist[g], Color.parseColor("#33000000"), Ui.TEXT);
        hero.addView(hrow);
        content.addView(hero);

        content.addView(sectionTitle("ПО ПРЕДМЕТАМ"));
        List<String> subjects = new ArrayList<>(by.keySet());
        Collections.sort(subjects);
        for (final String subject : subjects) {
            final List<Data.Mark> marks = by.get(subject);
            double averageSum = 0;
            int count = 0;
            for (Data.Mark mark : marks) if (mark.num > 0 && mark.avg) { averageSum += mark.num; count++; }
            LinearLayout card = Ui.card(this);
            ((LinearLayout.LayoutParams) card.getLayoutParams()).bottomMargin = Ui.dp(this, 8);
            LinearLayout top = Ui.hbox(this);
            TextView nm = Ui.tv(this, subject, 15, Ui.TEXT, true);
            top.addView(nm, Ui.weight(1));
            if (count > 0) {
                double average = averageSum / count;
                top.addView(Ui.tv(this, String.format(Locale.US, "%.2f", average), 18, Ui.avgColor(average), true));
            }
            card.addView(top);
            LinearLayout chips = Ui.hbox(this);
            chips.setPadding(0, Ui.dp(this, 8), 0, 0);
            List<Data.Mark> chronological = new ArrayList<>(marks);
            Collections.reverse(chronological);
            int from = Math.max(0, chronological.size() - 10);
            for (int i = from; i < chronological.size(); i++) {
                TextView badge = Ui.markBadge(this, chronological.get(i).value, chronological.get(i).num, 28);
                ((LinearLayout.LayoutParams) badge.getLayoutParams()).rightMargin = Ui.dp(this, 5);
                chips.addView(badge);
            }
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(chips);
            card.addView(hs);
            card.setOnClickListener(v -> showSubjectMarks(subject, marks));
            hs.setOnClickListener(v -> showSubjectMarks(subject, marks));
            content.addView(card);
        }

        content.addView(sectionTitle("ПОСЛЕДНИЕ ОЦЕНКИ ЗА ЧЕТВЕРТЬ"));
        int shown = 0;
        for (Data.Mark mark : quarterMarks) {
            if (shown++ >= 25) break;
            LinearLayout card = Ui.card(this);
            ((LinearLayout.LayoutParams) card.getLayoutParams()).bottomMargin = Ui.dp(this, 8);
            LinearLayout row = Ui.hbox(this);
            row.addView(Ui.markBadge(this, mark.value, mark.num, 40));
            LinearLayout col = Ui.vbox(this);
            col.setPadding(Ui.dp(this, 12), 0, 0, 0);
            col.addView(Ui.tv(this, mark.subject, 15, Ui.TEXT, true));
            String sub = (mark.type.isEmpty() ? "" : mark.type + " · ") + shortDate(mark.date);
            TextView st = Ui.tv(this, sub, 12, Ui.MUTED, false);
            st.setPadding(0, Ui.dp(this, 3), 0, 0);
            col.addView(st);
            row.addView(col, Ui.weight(1));
            card.addView(row);
            content.addView(card);
        }
    }

    private String shortDate(String iso) {
        try {
            LocalDate d = LocalDate.parse(iso);
            return DAYS_SHORT[d.getDayOfWeek().getValue() - 1] + ", " + ruDate(d);
        } catch (Exception e) {
            return iso;
        }
    }

    private void showSubjectMarks(String subject, List<Data.Mark> ms) {
        StringBuilder sb = new StringBuilder();
        for (Data.Mark m : ms) {
            sb.append(shortDate(m.date)).append("   ").append(m.value);
            if (!m.type.isEmpty()) sb.append("   ").append(m.type);
            sb.append("\n");
        }
        dialog().setTitle(subject).setMessage(sb.toString().trim()).setPositiveButton("Закрыть", null).show();
    }

    // ───── Ещё (настройки) ─────

    private TextView bigButton(String text, boolean primary) {
        TextView t = Ui.tv(this, text, 15, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 14);
        t.setPadding(p, p, p, p);
        t.setBackground(primary ? Ui.gradient(this, Ui.ACCENT, Color.parseColor("#4F8BFF"), 16)
                : Ui.rounded(this, Ui.CARD, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private void renderMore() {
        LinearLayout acc = Ui.card(this);
        String name = Store.get(this, "userName");
        acc.addView(Ui.tv(this, name.isEmpty() ? "Аккаунт Дневник.ру" : name, 20, Ui.TEXT, true));
        String cls = Store.get(this, "className");
        String school = Store.get(this, "schoolName");
        StringBuilder info = new StringBuilder();
        if (!cls.isEmpty()) info.append("Класс ").append(cls).append("\n");
        if (!school.isEmpty()) info.append(school).append("\n");
        info.append(WebSync.isWeb(this) ? "Вход: через сайт dnevnik.ru (временно, без API)\n" : "Вход: через API Дневник.ру\n");
        info.append(statusText());
        TextView t = Ui.tv(this, info.toString(), 13, Ui.MUTED, false);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(0, Ui.dp(this, 6), 0, 0);
        acc.addView(t);
        String err = Store.get(this, "lastError");
        if (!err.isEmpty()) {
            TextView e = Ui.tv(this, "Диагностика: " + err, 11, Color.parseColor("#FFB4C0"), false);
            e.setPadding(0, Ui.dp(this, 8), 0, 0);
            acc.addView(e);
        }
        content.addView(acc);

        try {
            JSONArray people = new JSONArray(Store.get(this, "people").isEmpty() ? "[]" : Store.get(this, "people"));
            if (people.length() > 1) {
                TextView b = bigButton("👨‍👩‍👧 Сменить ребёнка", false);
                b.setOnClickListener(v -> pickChild(people));
                content.addView(b);
            }
        } catch (Exception ignored) {
        }

        TextView sync = bigButton("⟳ Синхронизировать сейчас", true);
        sync.setOnClickListener(v -> sync(true));
        content.addView(sync);

        if (Build.VERSION.SDK_INT >= 31) {
            android.app.AlarmManager alarms = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            if (alarms != null && !alarms.canScheduleExactAlarms()) {
                TextView alarmAccess = bigButton("⏰ Разрешить точные напоминания об уроках", false);
                alarmAccess.setOnClickListener(v -> {
                    try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + getPackageName()))); }
                    catch (Exception e) { Toast.makeText(this, "Откройте настройки специальных разрешений приложения", Toast.LENGTH_LONG).show(); }
                });
                content.addView(alarmAccess);
            }
        }

        TextView widget = bigButton("🧩 Добавить виджет на экран", false);
        widget.setOnClickListener(v -> addWidget());
        content.addView(widget);

        TextView relogin = bigButton("🔑 Войти заново через Дневник.ру", false);
        relogin.setOnClickListener(v -> startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN));
        content.addView(relogin);

        TextView tok = bigButton("📋 Вставить токен вручную", false);
        tok.setOnClickListener(v -> askToken());
        content.addView(tok);

        TextView out = bigButton("Выйти из аккаунта", false);
        out.setTextColor(Ui.RED);
        out.setOnClickListener(v -> dialog().setTitle("Выйти?").setMessage("Сохранённые данные будут удалены.")
                .setPositiveButton("Выйти", (d, w) -> {
                    Store.logout(this);
                    NotificationHelper.resetBaseline(this);
                    NotificationHelper.scheduleNextLesson(this);
                    android.webkit.CookieManager.getInstance().removeAllCookies(null);
                    data = new Data();
                    ScheduleWidget.updateAll(this);
                    startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN);
                }).setNegativeButton("Отмена", null).show());
        content.addView(out);

        TextView hint = Ui.tv(this, "Данные с Дневник.ру и виджет обновляются сами каждые 10 минут, а также по кнопке ⟳ на нём. "
                + "Пока у приложения нет своего client_id, данные берутся с сайта dnevnik.ru по обычному входу. "
                + "Если сервер Дневник.ру недоступен — показываются последние сохранённые данные.", 12, Ui.MUTED, false);
        hint.setLineSpacing(0, 1.25f);
        hint.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), 0);
        content.addView(hint);
    }

    private void pickChild(final JSONArray people) {
        try {
            final String[] names = new String[people.length()];
            for (int i = 0; i < names.length; i++) names[i] = people.getJSONObject(i).optString("name", "Ребёнок");
            dialog().setTitle("Чей дневник показывать?").setItems(names, (d, which) -> {
                try {
                    Store.putLong(this, "pidx", which);
                    NotificationHelper.resetBaseline(this);
                    JSONObject ctx = new JSONObject(Store.get(this, "ctx"));
                    Sync.applyPerson(this, ctx, people.getJSONObject(which), Store.token(this));
                    for (String k : Store.weekKeys(this)) Store.put(this, k, "");
                    Store.put(this, "marks", "");
                    data = Data.load(this);
                    render();
                    sync(true);
                } catch (Exception e) {
                    Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }).show();
        } catch (Exception ignored) {
        }
    }

    private void askToken() {
        final EditText et = new EditText(this);
        et.setHint("Токен или ссылка с access_token=…");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setMinLines(3);
        dialog().setTitle("Вставьте токен").setView(et).setPositiveButton("Сохранить", (d, w) -> {
            String tk = Api.extractToken(et.getText().toString());
            if (tk.length() < 8) {
                Toast.makeText(this, "Токен не распознан", Toast.LENGTH_LONG).show();
                return;
            }
            Store.setToken(this, tk);
            NotificationHelper.resetBaseline(this);
            Store.put(this, "personId", "");
            Store.put(this, "gids", "");
            autoLoginTried = false;
            sync(true);
        }).setNegativeButton("Отмена", null).show();
    }

    private void addWidget() {
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        if (m.isRequestPinAppWidgetSupported()) {
            m.requestPinAppWidget(new ComponentName(this, ScheduleWidget.class), null, null);
        } else {
            Toast.makeText(this, "Долгое нажатие на рабочем столе → Виджеты → Дневник+", Toast.LENGTH_LONG).show();
        }
    }
}
