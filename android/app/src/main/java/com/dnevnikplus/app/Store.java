package com.dnevnikplus.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Простое хранилище: токен, выбранный ученик, кэш ответов API (работает офлайн). */
public class Store {
    static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("dn", Context.MODE_PRIVATE);
    }

    public static String get(Context c, String k) {
        return p(c).getString(k, "");
    }

    public static void put(Context c, String k, String v) {
        p(c).edit().putString(k, v).apply();
    }

    public static long getLong(Context c, String k) {
        return p(c).getLong(k, 0);
    }

    public static void putLong(Context c, String k, long v) {
        p(c).edit().putLong(k, v).apply();
    }

    public static String token(Context c) {
        return get(c, "token");
    }

    public static void setToken(Context c, String token) {
        p(c).edit().putString("token", token).putLong("tokenTime", System.currentTimeMillis())
                .putBoolean("authFailed", false).apply();
    }

    public static boolean authFailed(Context c) {
        return p(c).getBoolean("authFailed", false);
    }

    public static void setAuthFailed(Context c, boolean v) {
        p(c).edit().putBoolean("authFailed", v).apply();
    }

    public static void logout(Context c) {
        p(c).edit().clear().apply();
    }

    public static Set<String> weekKeys(Context c) {
        Set<String> r = new HashSet<>();
        for (Map.Entry<String, ?> e : p(c).getAll().entrySet()) {
            if (e.getKey().startsWith("w_")) r.add(e.getKey());
        }
        return r;
    }

    public static Set<String> doneSet(Context c) {
        return new HashSet<>(p(c).getStringSet("done", new HashSet<>()));
    }

    public static void toggleDone(Context c, String id) {
        Set<String> s = doneSet(c);
        if (!s.remove(id)) s.add(id);
        p(c).edit().putStringSet("done", s).apply();
    }
}
