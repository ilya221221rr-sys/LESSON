package com.dnevnikplus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Калькулятор четвертной оценки: сколько пятёрок/четвёрок нужно, чтобы вышла нужная оценка,
 * и сколько «плохих» оценок можно получить, не потеряв её. Можно добавлять оценки «что если».
 */
public class GradeCalc {
    private static final double EPS = 1e-9;

    // ───────────────────────── математика ─────────────────────────

    /** С какой дробной части округляем вверх (0.5 — обычно, 0.6 — в некоторых школах). */
    public static double roundFrom(android.content.Context c) {
        String s = Store.get(c, "calcRound");
        try {
            return s.isEmpty() ? 0.5 : Double.parseDouble(s);
        } catch (Exception e) {
            return 0.5;
        }
    }

    /** Порог среднего балла для оценки target (например 5 → 4.5 при округлении с .5). */
    public static double threshold(int target, double roundFrom) {
        return target - 1 + roundFrom;
    }

    /** Какая оценка выйдет при таком среднем. 0 — оценок нет. */
    public static int predict(double avg, double roundFrom) {
        if (avg <= 0) return 0;
        int base = (int) Math.floor(avg + EPS);
        int r = avg - base >= roundFrom - EPS ? base + 1 : base;
        return Math.max(1, Math.min(5, r));
    }

    /** Сколько оценок grade нужно добавить, чтобы средний стал ≥ thr. 0 — уже, -1 — невозможно. */
    public static int need(int sum, int cnt, double thr, int grade) {
        if (cnt > 0 && (double) sum / cnt >= thr - EPS) return 0;
        if (grade <= thr + EPS) return -1;
        return (int) Math.ceil((thr * cnt - sum) / (grade - thr) - EPS);
    }

    /** Сколько оценок grade можно получить, сохранив средний ≥ thr. */
    public static int spare(int sum, int cnt, double thr, int grade) {
        if (cnt == 0 || (double) sum / cnt < thr - EPS) return 0;
        if (grade >= thr - EPS) return Integer.MAX_VALUE;
        return (int) Math.floor((sum - thr * cnt) / (thr - grade) + EPS);
    }

    public static String word(int grade, int n) {
        String[][] f = {
                {"единица", "единицы", "единиц"},
                {"двойка", "двойки", "двоек"},
                {"тройка", "тройки", "троек"},
                {"четвёрка", "четвёрки", "четвёрок"},
                {"пятёрка", "пятёрки", "пятёрок"}};
        String[] w = f[Math.max(1, Math.min(5, grade)) - 1];
        int a = n % 10, b = n % 100;
        if (a == 1 && b != 11) return n + " " + w[0];
        if (a >= 2 && a <= 4 && (b < 10 || b >= 20)) return n + " " + w[1];
        return n + " " + w[2];
    }

    // ───────────────────────── интерфейс ─────────────────────────

    private final Activity a;
    private final String subject;
    private final List<Integer> real = new ArrayList<>();
    private final List<Integer> extra = new ArrayList<>();
    private final String official;
    private int target;
    private LinearLayout body;

    private GradeCalc(Activity a, String subject, List<Data.Mark> marks, String official) {
        this.a = a;
        this.subject = subject;
        this.official = official == null ? "" : official;
        List<Data.Mark> chrono = new ArrayList<>(marks);
        java.util.Collections.sort(chrono, (x, y) -> x.date.compareTo(y.date));
        for (Data.Mark m : chrono) if (m.num > 0 && m.avg) real.add(m.num);
        int now = predict(avg(), roundFrom(a));
        target = now >= 5 ? 5 : Math.max(3, now + 1);
    }

    public static void show(Activity a, String subject, List<Data.Mark> marks, String official) {
        new GradeCalc(a, subject, marks, official).open();
    }

    private int sum() {
        int s = 0;
        for (int v : real) s += v;
        for (int v : extra) s += v;
        return s;
    }

    private int cnt() {
        return real.size() + extra.size();
    }

    private double avg() {
        return cnt() == 0 ? 0 : (double) sum() / cnt();
    }

    private void open() {
        ScrollView sv = new ScrollView(a);
        body = Ui.vbox(a);
        int p = Ui.dp(a, 18);
        body.setPadding(p, p, p, Ui.dp(a, 8));
        sv.addView(body);
        sv.setBackground(Ui.bgGradient());
        draw();
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setView(sv)
                .setPositiveButton("Готово", null)
                .show();
    }

    private void draw() {
        body.removeAllViews();
        double rf = roundFrom(a);

        TextView title = Ui.tv(a, "🧮 " + subject, 19, Ui.TEXT, true);
        body.addView(title);
        TextView sub = Ui.tv(a, "Калькулятор четвертной оценки", 12, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 12));
        body.addView(sub);

        // Текущее состояние
        LinearLayout hero = Ui.vbox(a);
        int hp = Ui.dp(a, 14);
        hero.setPadding(hp, hp, hp, hp);
        hero.setBackground(Ui.gradient(a, Color.parseColor("#5B3FE0"), Color.parseColor("#1A7FC4"), 18));
        LinearLayout hr = Ui.hbox(a);
        LinearLayout hl = Ui.vbox(a);
        hl.addView(Ui.tv(a, extra.isEmpty() ? "Средний балл" : "Средний балл с новыми", 12,
                Color.parseColor("#E3DCFF"), true));
        TextView avgT = Ui.tv(a, cnt() == 0 ? "—" : String.format(Locale.US, "%.2f", avg()), 32, Ui.TEXT, true);
        avgT.setPadding(0, Ui.dp(a, 4), 0, 0);
        hl.addView(avgT);
        String info = cnt() + " оц." + (extra.isEmpty() ? "" : " (+" + extra.size() + " новых)");
        if (!official.isEmpty()) info += " · в дневнике: " + official;
        TextView it = Ui.tv(a, info, 11, Color.parseColor("#DCD6FF"), false);
        it.setPadding(0, Ui.dp(a, 4), 0, 0);
        hl.addView(it);
        hr.addView(hl, Ui.weight(1));
        int pr = predict(avg(), rf);
        LinearLayout badgeBox = Ui.vbox(a);
        badgeBox.setGravity(Gravity.CENTER);
        badgeBox.addView(Ui.markBadge(a, pr == 0 ? "—" : String.valueOf(pr), pr, 54));
        TextView bl = Ui.tv(a, "выходит", 11, Color.parseColor("#E3DCFF"), true);
        bl.setGravity(Gravity.CENTER);
        bl.setPadding(0, Ui.dp(a, 4), 0, 0);
        badgeBox.addView(bl);
        hr.addView(badgeBox);
        hero.addView(hr);
        body.addView(hero);

        // Оценки
        LinearLayout marks = Ui.hbox(a);
        marks.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 4));
        int from = Math.max(0, real.size() - 14);
        for (int i = from; i < real.size(); i++) addBadge(marks, real.get(i), false, -1);
        for (int i = 0; i < extra.size(); i++) addBadge(marks, extra.get(i), true, i);
        if (cnt() == 0) marks.addView(Ui.tv(a, "Оценок пока нет — добавьте «что если» ниже", 12, Ui.MUTED, false));
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(marks);
        body.addView(hs);

        // Цель
        body.addView(label("Какую оценку хотите за четверть?"));
        LinearLayout goals = Ui.hbox(a);
        for (int g = 3; g <= 5; g++) {
            final int gg = g;
            TextView t = Ui.tv(a, String.valueOf(g), 20, Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
            t.setBackground(g == target ? Ui.gradient(a, Ui.markColor(g), Ui.alpha(Ui.markColor(g), 170), 14)
                    : Ui.stroked(a, Ui.CARD, Ui.STROKE, 14));
            t.setOnClickListener(v -> {
                target = gg;
                draw();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(a, 3), 0, Ui.dp(a, 3), 0);
            goals.addView(t, lp);
        }
        body.addView(goals);

        // Результат
        double thr = threshold(target, rf);
        LinearLayout res = Ui.vbox(a);
        res.setPadding(hp, hp, hp, hp);
        res.setBackground(Ui.stroked(a, Ui.CARD, Ui.alpha(Ui.markColor(target), 140), 16));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(a, 12);
        int s = sum(), n = cnt();
        if (n > 0 && avg() >= thr - EPS) {
            res.addView(Ui.tv(a, "✓ Уже выходит " + target + (pr > target ? " (и даже " + pr + ")" : ""), 16,
                    Ui.GREEN, true));
            StringBuilder sb = new StringBuilder("Запас: ");
            List<String> parts = new ArrayList<>();
            for (int g = target - 1; g >= 2; g--) {
                int sp = spare(s, n, thr, g);
                parts.add(sp == 0 ? "ни одной " + gen(g) : "не больше " + word(g, sp));
                if (parts.size() == 2) break;
            }
            sb.append(String.join(" или ", parts));
            res.addView(line(sb.toString() + " — и оценка сохранится."));
        } else {
            res.addView(Ui.tv(a, "Чтобы вышло " + target + ", нужен средний ≥ "
                    + String.format(Locale.US, "%.2f", thr), 13, Ui.SOFT, true));
            boolean any = false;
            for (int g = 5; g > thr + EPS && g >= 2; g--) {
                int k = need(s, n, thr, g);
                if (k < 0) continue;
                TextView t = Ui.tv(a, (any ? "или ещё " : "Нужно ещё ") + word(g, k) + (any ? "" : " подряд"),
                        any ? 14 : 18, any ? Ui.SOFT : Ui.TEXT, true);
                t.setPadding(0, Ui.dp(a, any ? 6 : 10), 0, 0);
                res.addView(t);
                any = true;
            }
            if (!any) res.addView(line("Эту оценку уже не получить обычными отметками."));
            else if (target == 5) res.addView(line("Четвёрки до " + String.format(Locale.US, "%.1f", thr)
                    + " не дотянут — нужны только пятёрки."));
        }
        body.addView(res, rlp);

        // Что если
        body.addView(label("Что если получить ещё…"));
        LinearLayout adds = Ui.hbox(a);
        for (int g = 5; g >= 2; g--) {
            final int gg = g;
            TextView t = Ui.tv(a, "+" + g, 16, Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));
            t.setBackground(Ui.stroked(a, Ui.alpha(Ui.markColor(g), 60), Ui.markColor(g), 12));
            t.setOnClickListener(v -> {
                extra.add(gg);
                draw();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(a, 3), 0, Ui.dp(a, 3), 0);
            adds.addView(t, lp);
        }
        body.addView(adds);
        if (!extra.isEmpty()) {
            TextView reset = Ui.tv(a, "↺ Убрать добавленные (нажмите на оценку, чтобы убрать одну)", 12, Ui.ACCENT2,
                    true);
            reset.setPadding(Ui.dp(a, 4), Ui.dp(a, 10), 0, 0);
            reset.setOnClickListener(v -> {
                extra.clear();
                draw();
            });
            body.addView(reset);
        }

        // Правило округления
        body.addView(label("Округление в вашей школе"));
        LinearLayout rr = Ui.hbox(a);
        double[] opts = {0.5, 0.6};
        String[] names = {"с 0.5 (4.50 → 5)", "с 0.6 (4.60 → 5)"};
        for (int i = 0; i < opts.length; i++) {
            final double o = opts[i];
            boolean on = Math.abs(rf - o) < 0.01;
            TextView t = Ui.chip(a, names[i], on ? Ui.ACCENT : Ui.CARD2, Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
            t.setOnClickListener(v -> {
                Store.put(a, "calcRound", String.valueOf(o));
                draw();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(Ui.dp(a, 3), 0, Ui.dp(a, 3), 0);
            rr.addView(t, lp);
        }
        body.addView(rr);
        TextView note = Ui.tv(a, "Считается обычный средний балл. Итог ставит учитель — это прогноз.", 11, Ui.MUTED,
                false);
        note.setPadding(Ui.dp(a, 4), Ui.dp(a, 10), 0, Ui.dp(a, 6));
        body.addView(note);
    }

    private static String gen(int g) {
        String[] w = {"единицы", "двойки", "тройки", "четвёрки", "пятёрки"};
        return w[Math.max(1, Math.min(5, g)) - 1];
    }

    private TextView label(String s) {
        TextView t = Ui.tv(a, s, 12, Ui.MUTED, true);
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 16), 0, Ui.dp(a, 8));
        return t;
    }

    private TextView line(String s) {
        TextView t = Ui.tv(a, s, 13, Ui.SOFT, false);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, Ui.dp(a, 8), 0, 0);
        return t;
    }

    private void addBadge(LinearLayout row, int v, boolean hypothetical, final int idx) {
        TextView b = Ui.markBadge(a, String.valueOf(v), v, 30);
        if (hypothetical) {
            b.setBackground(Ui.stroked(a, Ui.alpha(Ui.markColor(v), 70), Color.WHITE, 10));
            b.setOnClickListener(x -> {
                if (idx >= 0 && idx < extra.size()) extra.remove(idx);
                draw();
            });
        }
        ((LinearLayout.LayoutParams) b.getLayoutParams()).rightMargin = Ui.dp(a, 5);
        row.addView(b);
    }
}
