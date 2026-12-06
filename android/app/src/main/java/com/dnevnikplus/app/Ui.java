package com.dnevnikplus.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Небольшие помощники для построения красивого интерфейса кодом. */
public class Ui {
    public static final int BG1 = Color.parseColor("#14152E");
    public static final int BG2 = Color.parseColor("#0A0B18");
    public static final int CARD = Color.parseColor("#1D1F40");
    public static final int CARD2 = Color.parseColor("#262957");
    public static final int ACCENT = Color.parseColor("#7C5CFF");
    public static final int ACCENT2 = Color.parseColor("#3EC6FF");
    public static final int TEXT = Color.parseColor("#FFFFFF");
    public static final int MUTED = Color.parseColor("#A9ADCB");
    public static final int GREEN = Color.parseColor("#2ECC71");
    public static final int LIME = Color.parseColor("#9BDB3C");
    public static final int ORANGE = Color.parseColor("#FFA726");
    public static final int RED = Color.parseColor("#FF5252");

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable gradient(Context c, int from, int to, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable bgGradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{BG1, BG2});
    }

    public static TextView tv(Context c, String text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

    public static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vbox(c);
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        l.setBackground(rounded(c, CARD, 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 10);
        l.setLayoutParams(lp);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    public static void margin(View v, Context c, int l, int t, int r, int b) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (!(p instanceof ViewGroup.MarginLayoutParams)) return;
        ((ViewGroup.MarginLayoutParams) p).setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        v.setLayoutParams(p);
    }

    /** Бейдж/чип с цветным фоном. */
    public static TextView chip(Context c, String text, int bg, int fg) {
        TextView t = tv(c, text, 11, fg, true);
        int h = dp(c, 8), v = dp(c, 4);
        t.setPadding(h, v, h, v);
        t.setBackground(rounded(c, bg, 10));
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    public static int markColor(int num) {
        switch (num) {
            case 5:
                return GREEN;
            case 4:
                return LIME;
            case 3:
                return ORANGE;
            case 2:
            case 1:
                return RED;
            default:
                return ACCENT;
        }
    }

    public static int avgColor(double avg) {
        if (avg >= 4.5) return GREEN;
        if (avg >= 3.5) return LIME;
        if (avg >= 2.5) return ORANGE;
        return RED;
    }

    public static TextView markBadge(Context c, String value, int num, float sizeDp) {
        TextView t = tv(c, value, sizeDp * 0.45f, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(c, markColor(num), sizeDp / 3f));
        int s = dp(c, sizeDp);
        t.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return t;
    }
}
