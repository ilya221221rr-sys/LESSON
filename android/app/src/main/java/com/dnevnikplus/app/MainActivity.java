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
    private boolean silentRenewTried = false;
    private int selectedQuarter = currentQuarter();

    private LinearLayout content;
    private ScrollView scroll;
    private TextView statusView;
    private TextView refreshBtn;
    private LinearLayout banner;
    private final List<TextView> tabLabels = new ArrayList<>();
    private final List<TextView> tabIcons = new ArrayList<>();
    private final List<LinearLayout> tabItems = new ArrayList<>();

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
            silentRenewTried = false;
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
        head.setPadding(p, Ui.dp(this, 14), p, Ui.dp(this, 10));
        LinearLayout titles = Ui.vbox(this);
        LocalDate today = LocalDate.now();
        TextView date = Ui.tv(this, (DAYS_FULL[today.getDayOfWeek().getValue() - 1] + ", " + ruDate(today)).toUpperCase(),
                11, Ui.MUTED, true);
        date.setLetterSpacing(0.08f);
        titles.addView(date);
        TextView title = Ui.tv(this, "Дневник+", 26, Ui.TEXT, true);
        title.setPadding(0, Ui.dp(this, 4), 0, 0);
        title.measure(0, 0);
        title.getPaint().setShader(new android.graphics.LinearGradient(0, 0, Math.max(1, title.getMeasuredWidth()), 0,
                new int[]{Color.WHITE, Color.parseColor("#C9B8FF"), Ui.ACCENT2}, null,
                android.graphics.Shader.TileMode.CLAMP));
        titles.addView(title);
        statusView = Ui.tv(this, "", 12, Ui.MUTED, false);
        statusView.setPadding(0, Ui.dp(this, 4), 0, 0);
        titles.addView(statusView);
        head.addView(titles, Ui.weight(1));
        refreshBtn = Ui.tv(this, "⟳", 22, Ui.TEXT, true);
        refreshBtn.setGravity(Gravity.CENTER);
        refreshBtn.setBackground(Ui.gradient(this, Ui.ACCENT, Color.parseColor("#4F8BFF"), 23));
        refreshBtn.setElevation(Ui.dp(this, 6));
        refreshBtn.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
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

        // Плавающая нижняя панель
        LinearLayout bar = Ui.hbox(this);
        int bp = Ui.dp(this, 6);
        bar.setPadding(bp, bp, bp, bp);
        bar.setBackground(Ui.stroked(this, Color.parseColor("#F01A1C3A"), Ui.STROKE, 26));
        bar.setElevation(Ui.dp(this, 10));
        String[] icons = {"📅", "📝", "⭐", "⚙"};
        String[] names = {"Уроки", "ДЗ", "Оценки", "Ещё"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = Ui.vbox(this);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 7));
            TextView ic = Ui.tv(this, icons[i], 19, Ui.TEXT, false);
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
            tabItems.add(item);
            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 12));
        root.addView(bar, blp);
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
                if (r.ok) silentRenewTried = false;
                data = Data.load(this);
                ScheduleWidget.updateAll(this);
                render();
                if (r.auth && WebSync.isWeb(this) && !silentRenewTried) {
                    // Сначала пробуем продлить сессию незаметно (как это делает браузер)
                    silentRenewTried = true;
                    statusView.setText("Продлеваю вход на сайт…");
                    WebSync.renewInWebView(this, ok -> {
                        if (ok) {
                            Store.setAuthFailed(this, false);
                            sync(true);
                        } else if (!autoLoginTried) {
                            autoLoginTried = true;
                            render();
                            Toast.makeText(this, "Сессия Дневник.ру истекла — войдите заново", Toast.LENGTH_LONG).show();
                            startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN);
                        } else {
                            render();
                        }
                    });
                } else if (r.auth && !autoLoginTried) {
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
            tabLabels.get(i).setTextColor(on ? Ui.TEXT : Ui.MUTED);
            tabIcons.get(i).setAlpha(on ? 1f : 0.5f);
            tabItems.get(i).setBackground(on ? Ui.gradient(this, Ui.alpha(Ui.ACCENT, 200), Ui.alpha(Ui.ACCENT2, 150), 20)
                    : null);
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
        TextView t = Ui.tv(this, s, 12, Ui.MUTED, true);
        t.setLetterSpacing(0.04f);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), 0, Ui.dp(this, 10));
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
            cell.setBackground(sel ? Ui.gradient(this, Ui.ACCENT, Ui.ACCENT2, 16)
                    : d.equals(today) ? Ui.stroked(this, Ui.CARD, Ui.ORANGE, 16) : Ui.stroked(this, Ui.CARD, Ui.STROKE, 16));
            TextView a = Ui.tv(this, DAYS_SHORT[i], 11, sel ? Ui.TEXT : Ui.MUTED, true);
            a.setGravity(Gravity.CENTER);
            TextView n = Ui.tv(this, String.valueOf(d.getDayOfMonth()), 17, Ui.TEXT, true);
            n.setGravity(Gravity.CENTER);
            n.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            boolean has = !data.day(d).isEmpty();
            boolean alert = !data.dayNote(d).isEmpty();
            for (Data.Lesson dl : data.day(d)) if (dl.cancelled) alert = true;
            TextView dot = Ui.tv(this, has || alert ? (alert ? "✕" : "●") : " ", alert ? 9 : 7,
                    alert ? Ui.RED : d.equals(today) ? Ui.ORANGE : (sel ? Ui.TEXT : Ui.ACCENT2), true);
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

        // Карантин / каникулы / отменённые уроки — заметная плашка
        String dayNote = data.dayNote(selected);
        List<String> cancelledNames = new ArrayList<>();
        String lessonNote = "";
        for (Data.Lesson l : lessons) {
            if (l.cancelled) cancelledNames.add(l.subject);
            if (l.cancelled && !l.note.isEmpty() && lessonNote.isEmpty()) lessonNote = l.note;
        }
        if (!dayNote.isEmpty() || !cancelledNames.isEmpty()) {
            LinearLayout alert = Ui.card(this);
            alert.setBackground(Ui.gradient(this, Color.parseColor("#5A1E33"), Color.parseColor("#3A1A40"), 18));
            String head;
            String note = !dayNote.isEmpty() ? dayNote : lessonNote;
            String nl = note.toLowerCase();
            String icon = nl.contains("карантин") ? "🦠 " : nl.contains("каникул") ? "🏖 " : "⚠ ";
            if (!cancelledNames.isEmpty() && cancelledNames.size() == lessons.size()) {
                head = icon + (note.isEmpty() ? "Все уроки отменены" : note + " — все уроки отменены");
            } else if (!cancelledNames.isEmpty()) {
                head = icon + "Отменено: " + cancelledNames.size() + " " + ScheduleWidget.plural(cancelledNames.size())
                        + (note.isEmpty() ? "" : " · " + note);
            } else {
                head = icon + note;
            }
            alert.addView(Ui.tv(this, head, 15, Ui.TEXT, true));
            if (!cancelledNames.isEmpty() && cancelledNames.size() < lessons.size()) {
                TextView t = Ui.tv(this, String.join(", ", cancelledNames), 12, Color.parseColor("#FFB4C0"), false);
                t.setPadding(0, Ui.dp(this, 4), 0, 0);
                alert.addView(t);
            }
            content.addView(alert);
        }

        if (lessons.isEmpty() && !dayNote.isEmpty()) return;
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
        t.setBackground(Ui.stroked(this, Ui.CARD, Ui.STROKE, 18));
        t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 36)));
        return t;
    }

    private View lessonCard(final Data.Lesson l, boolean current) {
        int col = Ui.subjectColor(l.subject);
        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        if (current && !l.cancelled) {
            card.setBackground(Ui.gradient(this, Color.parseColor("#3D2F96"), Color.parseColor("#1C5C93"), 20));
            card.setElevation(Ui.dp(this, 6));
        } else if (l.cancelled) {
            card.setBackground(Ui.stroked(this, Color.parseColor("#2A1A2E"), Ui.alpha(Ui.RED, 150), 20));
        }
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);

        // Колонка времени
        LinearLayout timeCol = Ui.vbox(this);
        timeCol.setGravity(Gravity.CENTER_HORIZONTAL);
        String start = l.startMin > 0 ? ScheduleWidget.fmt(l.startMin) : "";
        String end = l.endMin > 0 ? ScheduleWidget.fmt(l.endMin) : "";
        TextView st = Ui.tv(this, start.isEmpty() ? (l.num > 0 ? l.num + "" : "•") : start, 15, Ui.TEXT, true);
        st.setGravity(Gravity.CENTER);
        timeCol.addView(st);
        TextView en = Ui.tv(this, end, 12, Ui.MUTED, false);
        en.setGravity(Gravity.CENTER);
        en.setPadding(0, Ui.dp(this, 3), 0, 0);
        if (!end.isEmpty()) timeCol.addView(en);
        if (l.num > 0) {
            TextView nm = Ui.tv(this, l.num + " урок", 10, col, true);
            nm.setGravity(Gravity.CENTER);
            nm.setPadding(Ui.dp(this, 5), Ui.dp(this, 2), Ui.dp(this, 5), Ui.dp(this, 2));
            nm.setBackground(Ui.rounded(this, Ui.alpha(col, 45), 8));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = Ui.dp(this, 6);
            timeCol.addView(nm, nlp);
        }
        row.addView(timeCol, new LinearLayout.LayoutParams(Ui.dp(this, 52), ViewGroup.LayoutParams.WRAP_CONTENT));

        // Цветная полоска предмета
        View accent = new View(this);
        accent.setBackground(Ui.gradient(this, col, Ui.alpha(col, 90), 3));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(this, 4), ViewGroup.LayoutParams.MATCH_PARENT);
        alp.setMargins(Ui.dp(this, 6), Ui.dp(this, 1), Ui.dp(this, 12), Ui.dp(this, 1));
        row.addView(accent, alp);

        LinearLayout mid = Ui.vbox(this);
        mid.setPadding(0, 0, Ui.dp(this, 8), 0);
        TextView name = Ui.tv(this, l.subject, 16, Ui.TEXT, true);
        name.setMaxLines(2);
        if (l.cancelled) {
            name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            name.setAlpha(0.6f);
        }
        mid.addView(name);
        if (!l.room.isEmpty()) {
            TextView t = Ui.tv(this, "📍 Кабинет " + l.room, 13, Ui.SOFT, false);
            t.setPadding(0, Ui.dp(this, 5), 0, 0);
            mid.addView(t);
        }
        TextView tch = Ui.tv(this, "👤 " + (l.teacher.isEmpty() ? "Учитель не указан" : l.teacher), 13,
                l.teacher.isEmpty() ? Ui.alpha(Ui.MUTED, 150) : Ui.SOFT, false);
        tch.setPadding(0, Ui.dp(this, 4), 0, 0);
        tch.setMaxLines(2);
        mid.addView(tch);
        if (!l.topic.isEmpty()) {
            TextView t = Ui.tv(this, l.topic, 12, Ui.MUTED, false);
            t.setMaxLines(1);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(0, Ui.dp(this, 4), 0, 0);
            mid.addView(t);
        }
        row.addView(mid, Ui.weight(1));

        LinearLayout marks = Ui.vbox(this);
        for (Data.Mark m : l.marks) {
            TextView mb = Ui.markBadge(this, m.value, m.num, 34);
            ((LinearLayout.LayoutParams) mb.getLayoutParams()).bottomMargin = Ui.dp(this, 4);
            marks.addView(mb);
        }
        row.addView(marks);
        card.addView(row);

        if (current && !l.cancelled && l.endMin > l.startMin) {
            LocalDateTime now = LocalDateTime.now();
            int nowMin = now.getHour() * 60 + now.getMinute();
            float prog = Math.max(0.03f, Math.min(1f, (nowMin - l.startMin) / (float) (l.endMin - l.startMin)));
            LinearLayout track = Ui.hbox(this);
            track.setBackground(Ui.rounded(this, Color.parseColor("#33FFFFFF"), 3));
            View fill = new View(this);
            fill.setBackground(Ui.gradient(this, Ui.GREEN, Ui.ACCENT2, 3));
            track.addView(fill, new LinearLayout.LayoutParams(0, Ui.dp(this, 5), prog));
            View rest = new View(this);
            track.addView(rest, new LinearLayout.LayoutParams(0, Ui.dp(this, 5), 1f - prog));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    Ui.dp(this, 5));
            tlp.topMargin = Ui.dp(this, 12);
            card.addView(track, tlp);
            TextView left = Ui.tv(this, "До конца урока " + Math.max(0, l.endMin - nowMin) + " мин", 11,
                    Color.parseColor("#CFE9FF"), true);
            left.setPadding(0, Ui.dp(this, 5), 0, 0);
            card.addView(left);
        }

        if (current || l.cancelled || !l.works.isEmpty() || !l.note.isEmpty()) {
            LinearLayout chips = Ui.hbox(this);
            chips.setPadding(0, Ui.dp(this, 10), 0, 0);
            if (current && !l.cancelled) addChip(chips, "● Идёт сейчас", Ui.GREEN, Color.parseColor("#06260F"));
            if (l.cancelled) addChip(chips, "✕ Урок отменён", Ui.RED, Color.WHITE);
            if (!l.note.isEmpty()) {
                boolean bad = l.note.toLowerCase().contains("карантин") || l.cancelled;
                addChip(chips, (l.note.toLowerCase().contains("карантин") ? "🦠 " : "") + l.note,
                        bad ? Ui.ORANGE : Ui.ACCENT2, Color.parseColor("#1A1000"));
            }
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
            t.setBackground(Ui.rounded(this, current ? Color.parseColor("#33000000") : Ui.alpha(col, 30), 12));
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
        if (l.cancelled) sb.append("Урок отменён").append(l.note.isEmpty() ? "" : " (" + l.note + ")").append("\n");
        else if (!l.note.isEmpty()) sb.append("Пометка: ").append(l.note).append("\n");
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
        final boolean isCurrentQuarter = selectedQuarter == currentQuarter();
        final double rf = GradeCalc.roundFrom(this);
        List<String> subjects = new ArrayList<>(by.keySet());
        Collections.sort(subjects);
        // Четвертные: официальные (если сайт их отдаёт) или прогноз по среднему
        int[] qHist = new int[6];
        int official = 0;
        Map<String, String> qMark = new LinkedHashMap<>();
        Map<String, Boolean> qOfficial = new LinkedHashMap<>();
        Map<String, Double> qAvg = new LinkedHashMap<>();
        for (String subject : subjects) {
            double as = 0;
            int ac = 0;
            for (Data.Mark mark : by.get(subject)) if (mark.num > 0 && mark.avg) { as += mark.num; ac++; }
            double av = ac == 0 ? 0 : as / ac;
            qAvg.put(subject, av);
            String fin = isCurrentQuarter ? data.finalMark(subject) : "";
            if (!fin.isEmpty()) {
                qMark.put(subject, fin);
                qOfficial.put(subject, true);
                official++;
            } else {
                int pr = GradeCalc.predict(av, rf);
                qMark.put(subject, pr == 0 ? "—" : String.valueOf(pr));
                qOfficial.put(subject, false);
            }
            int num = 0;
            try { num = Integer.parseInt(qMark.get(subject)); } catch (Exception ignored) { }
            if (num >= 1 && num <= 5) qHist[num]++;
        }

        LinearLayout hero = Ui.card(this);
        hero.setBackground(Ui.gradient(this, Color.parseColor("#6A4DFF"), Color.parseColor("#1E8FD6"), 22));
        hero.setElevation(Ui.dp(this, 6));
        LinearLayout heroTop = Ui.hbox(this);
        LinearLayout heroLeft = Ui.vbox(this);
        heroLeft.addView(Ui.tv(this, "Средний балл за четверть", 13, Color.parseColor("#E3DCFF"), true));
        TextView big = Ui.tv(this, cnt == 0 ? "—" : String.format(Locale.US, "%.2f", sum / cnt), 42, Ui.TEXT, true);
        big.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        heroLeft.addView(big);
        heroLeft.addView(Ui.tv(this, quarterMarks.size() + " оценок · " + subjects.size() + " предметов", 12,
                Color.parseColor("#DCD6FF"), false));
        heroTop.addView(heroLeft, Ui.weight(1));
        TextView calcBtn = Ui.tv(this, "🧮\nКальку-\nлятор", 11, Ui.TEXT, true);
        calcBtn.setGravity(Gravity.CENTER);
        calcBtn.setLineSpacing(0, 1.1f);
        int cp = Ui.dp(this, 10);
        calcBtn.setPadding(cp, cp, cp, cp);
        calcBtn.setBackground(Ui.rounded(this, Color.parseColor("#33FFFFFF"), 16));
        calcBtn.setOnClickListener(v -> pickCalcSubject(subjects, by, qOfficial, qMark));
        heroTop.addView(calcBtn);
        hero.addView(heroTop);
        TextView hl = Ui.tv(this, "Оценки:", 11, Color.parseColor("#E3DCFF"), true);
        hl.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 6));
        hero.addView(hl);
        LinearLayout hrow = Ui.hbox(this);
        for (int g = 5; g >= 2; g--) addChip(hrow, g + " × " + hist[g], Color.parseColor("#33000000"), Ui.TEXT);
        hero.addView(hrow);
        TextView ql = Ui.tv(this, official > 0 ? "Четвертные:" : "Четвертные (прогноз по среднему):", 11,
                Color.parseColor("#E3DCFF"), true);
        ql.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        hero.addView(ql);
        LinearLayout qrow = Ui.hbox(this);
        for (int g = 5; g >= 2; g--) {
            if (qHist[g] == 0) continue;
            addChip(qrow, "«" + g + "» — " + qHist[g], Ui.alpha(Ui.markColor(g), 200), Color.parseColor("#10122A"));
        }
        hero.addView(qrow);
        content.addView(hero);

        content.addView(sectionTitle("ПО ПРЕДМЕТАМ"
                + (official > 0 && !data.periodName.isEmpty() ? " · ИТОГ: " + data.periodName.toUpperCase() : "")));
        for (final String subject : subjects) {
            final List<Data.Mark> marks = by.get(subject);
            final double average = qAvg.get(subject);
            final boolean off = qOfficial.get(subject);
            final String qm = qMark.get(subject);
            int col = Ui.subjectColor(subject);
            LinearLayout card = Ui.card(this);
            ((LinearLayout.LayoutParams) card.getLayoutParams()).bottomMargin = Ui.dp(this, 8);
            LinearLayout top = Ui.hbox(this);
            top.setGravity(Gravity.TOP);
            View accent = new View(this);
            accent.setBackground(Ui.rounded(this, col, 3));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(this, 4), Ui.dp(this, 40));
            alp.rightMargin = Ui.dp(this, 10);
            top.addView(accent, alp);
            LinearLayout info = Ui.vbox(this);
            TextView nm = Ui.tv(this, subject, 15, Ui.TEXT, true);
            nm.setMaxLines(2);
            info.addView(nm);
            int count = 0;
            for (Data.Mark mark : marks) if (mark.num > 0 && mark.avg) count++;
            String line = count == 0 ? "Без числовых оценок"
                    : "Средний " + String.format(Locale.US, "%.2f", average) + " · " + count + " оц.";
            TextView avgT = Ui.tv(this, line, 12, count == 0 ? Ui.MUTED : Ui.avgColor(average), true);
            avgT.setPadding(0, Ui.dp(this, 5), 0, 0);
            info.addView(avgT);
            String hint = calcHint(marks, average, count, rf);
            if (!hint.isEmpty()) {
                TextView ht = Ui.tv(this, hint, 11, Ui.MUTED, false);
                ht.setPadding(0, Ui.dp(this, 3), 0, 0);
                info.addView(ht);
            }
            top.addView(info, Ui.weight(1));

            LinearLayout qBox = Ui.vbox(this);
            qBox.setGravity(Gravity.CENTER_HORIZONTAL);
            int qn = 0;
            try { qn = Integer.parseInt(qm); } catch (Exception ignored) { }
            TextView qb = Ui.markBadge(this, qm, qn, 44);
            if (!off) qb.setBackground(Ui.stroked(this, Ui.alpha(Ui.markColor(qn), 55), Ui.markColor(qn), 14));
            qBox.addView(qb);
            TextView ql2 = Ui.tv(this, off ? "четверть" : "прогноз", 10, off ? Ui.TEXT : Ui.MUTED, true);
            ql2.setGravity(Gravity.CENTER);
            ql2.setPadding(0, Ui.dp(this, 4), 0, 0);
            qBox.addView(ql2);
            top.addView(qBox);
            card.addView(top);

            LinearLayout chips = Ui.hbox(this);
            chips.setPadding(0, Ui.dp(this, 10), 0, 0);
            List<Data.Mark> chronological = new ArrayList<>(marks);
            Collections.reverse(chronological);
            int from = Math.max(0, chronological.size() - 12);
            for (int i = from; i < chronological.size(); i++) {
                TextView badge = Ui.markBadge(this, chronological.get(i).value, chronological.get(i).num, 28);
                ((LinearLayout.LayoutParams) badge.getLayoutParams()).rightMargin = Ui.dp(this, 5);
                chips.addView(badge);
            }
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(chips);
            card.addView(hs);

            LinearLayout actions = Ui.hbox(this);
            actions.setPadding(0, Ui.dp(this, 10), 0, 0);
            TextView calc = Ui.chip(this, "🧮 Сколько нужно?", Ui.alpha(Ui.ACCENT, 70), Ui.TEXT);
            calc.setOnClickListener(v -> GradeCalc.show(this, subject, marks, off ? qm : ""));
            actions.addView(calc);
            TextView all = Ui.chip(this, "Все оценки", Ui.CARD2, Ui.SOFT);
            all.setOnClickListener(v -> showSubjectMarks(subject, marks));
            LinearLayout.LayoutParams alp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            alp2.leftMargin = Ui.dp(this, 6);
            actions.addView(all, alp2);
            card.addView(actions);

            card.setOnClickListener(v -> GradeCalc.show(this, subject, marks, off ? qm : ""));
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

    /** Короткая подсказка под предметом: сколько пятёрок до следующей оценки. */
    private String calcHint(List<Data.Mark> marks, double average, int count, double rf) {
        if (count == 0) return "";
        int sum = 0;
        for (Data.Mark m : marks) if (m.num > 0 && m.avg) sum += m.num;
        int pr = GradeCalc.predict(average, rf);
        if (pr >= 5) {
            int sp = GradeCalc.spare(sum, count, GradeCalc.threshold(5, rf), 4);
            return sp == 0 ? "«5» на грани — следующая четвёрка опустит" : "«5» держится · запас: " + GradeCalc.word(4, sp);
        }
        int k = GradeCalc.need(sum, count, GradeCalc.threshold(pr + 1, rf), 5);
        return k > 0 ? "До «" + (pr + 1) + "»: ещё " + GradeCalc.word(5, k) : "";
    }

    private void pickCalcSubject(final List<String> subjects, final Map<String, List<Data.Mark>> by,
                                 final Map<String, Boolean> off, final Map<String, String> qm) {
        if (subjects.isEmpty()) return;
        String[] items = subjects.toArray(new String[0]);
        dialog().setTitle("🧮 Калькулятор: выберите предмет").setItems(items, (d, w) -> {
            String s = items[w];
            GradeCalc.show(this, s, by.get(s), Boolean.TRUE.equals(off.get(s)) ? qm.get(s) : "");
        }).setNegativeButton("Отмена", null).show();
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
        dialog().setTitle(subject).setMessage(sb.toString().trim()).setPositiveButton("Закрыть", null)
                .setNeutralButton("🧮 Калькулятор", (d, w) -> GradeCalc.show(this, subject, ms, data.finalMark(subject)))
                .show();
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
        if (WebSync.isWeb(this)) {
            String lk = Store.get(this, "diagLessonKeys");
            String mk = Store.get(this, "diagMarksKeys");
            if (!lk.isEmpty() || !mk.isEmpty()) {
                TextView d = Ui.tv(this, "Поля сайта — урок: " + (lk.isEmpty() ? "—" : lk) + "\nпредмет: "
                        + (mk.isEmpty() ? "—" : mk), 10, Ui.alpha(Ui.MUTED, 170), false);
                d.setPadding(0, Ui.dp(this, 8), 0, 0);
                d.setTextIsSelectable(true);
                acc.addView(d);
            }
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

        TextView report = bigButton("📋 Скопировать отчёт для разработчика", false);
        report.setOnClickListener(v -> copyReport());
        content.addView(report);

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

    /** Отчёт о структуре данных сайта (без имён и текстов) — чтобы разработчик мог поправить разбор. */
    private void copyReport() {
        StringBuilder sb = new StringBuilder("Дневник+ отчёт\n");
        sb.append("Режим: ").append(WebSync.isWeb(this) ? "сайт" : "API").append("\n");
        sb.append("Синхр.: ").append(statusText()).append("\n");
        String err = Store.get(this, "lastError");
        if (!err.isEmpty()) sb.append("Ошибки: ").append(err).append("\n");
        long now = System.currentTimeMillis();
        long li = Store.getLong(this, "webLoginAt"), rn = Store.getLong(this, "webRenewedAt");
        sb.append("Вход: ").append(li == 0 ? "—" : ((now - li) / 60000) + " мин назад")
                .append(", продление: ").append(rn == 0 ? "не было" : ((now - rn) / 60000) + " мин назад").append("\n");
        String ck = "";
        try {
            ck = android.webkit.CookieManager.getInstance().getCookie(WebSync.BASE);
        } catch (Throwable ignored) {
        }
        StringBuilder names = new StringBuilder();
        if (ck != null) for (String part : ck.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) names.append(part.substring(0, eq).trim()).append(eq == part.length() - 1 ? "(пусто)" : "").append(' ');
        }
        sb.append("Cookie: ").append(names.toString().trim()).append("\n");
        int withTeacher = 0, total = 0, cancelled = 0;
        for (List<Data.Lesson> l : data.byDate.values()) {
            for (Data.Lesson ls : l) {
                total++;
                if (!ls.teacher.isEmpty()) withTeacher++;
                if (ls.cancelled) cancelled++;
            }
        }
        sb.append("Уроков: ").append(total).append(", с учителем: ").append(withTeacher).append(", отменено: ")
                .append(cancelled).append(", пометок дня: ").append(data.dayNotes.size()).append("\n");
        sb.append("\n[Урок] ").append(Store.get(this, "diagLessonSample")).append("\n");
        sb.append("\n[День] ").append(Store.get(this, "diagDaySample")).append("\n");
        sb.append("\n[Учителя] ").append(Store.get(this, "diagTeacherProbe")).append("\n");
        sb.append("\n[Предмет] ").append(Store.get(this, "diagMarksKeys")).append("\n");
        String text = sb.toString();
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Дневник+ отчёт", text));
        dialog().setTitle("Отчёт скопирован")
                .setMessage("Вставьте его в чат разработчику. Имён, оценок и текстов в нём нет — только названия полей.\n\n"
                        + (text.length() > 1500 ? text.substring(0, 1500) + "…" : text))
                .setPositiveButton("Поделиться", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, "Отправить отчёт"));
                })
                .setNegativeButton("Закрыть", null).show();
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
