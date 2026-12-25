package com.dnevnikplus.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * Синхронизация с Дневник.ру. Каждая неделя расписания кэшируется отдельно:
 * если одна неделя/запрос не загрузились — остаются старые данные, приложение и виджет не пустеют.
 */
public class Sync {
    public static class Result {
        public boolean ok;
        public boolean auth;
        public String msg = "";
    }

    public static LocalDate monday(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    public static synchronized Result run(Context c, int weeksBefore, int weeksAfter, boolean forceCtx) {
        // Временный режим: вход через сайт dnevnik.ru (cookie), пока нет своего client_id для API
        if (WebSync.isWeb(c)) return WebSync.run(c, weeksBefore, weeksAfter, forceCtx);
        Result res = new Result();
        String token = Store.token(c);
        if (token.isEmpty()) {
            res.auth = true;
            res.msg = "Нет токена. Войдите в Дневник.ру";
            return res;
        }
        StringBuilder errs = new StringBuilder();
        int success = 0;
        try {
            // 1. Контекст: кто я, какие дети, какие классы
            if (forceCtx || Store.get(c, "personId").isEmpty() || Store.get(c, "gids").isEmpty()) {
                try {
                    loadContext(c, token);
                } catch (Api.AuthException e) {
                    throw e;
                } catch (Exception e) {
                    if (Store.get(c, "personId").isEmpty()) throw e;
                    errs.append("Контекст: ").append(e.getMessage()).append("\n");
                }
            }
            String person = Store.get(c, "personId");
            String[] gids = Store.get(c, "gids").split(",");
            if (person.isEmpty() || gids.length == 0 || gids[0].isEmpty()) {
                res.msg = "Не найден ученик/класс в аккаунте";
                Store.put(c, "lastError", res.msg);
                return res;
            }

            // 2. Расписание + домашка + оценки по неделям
            LocalDate m0 = monday(LocalDate.now());
            for (int w = 0; w <= weeksAfter + weeksBefore; w++) {
                // сначала текущая неделя, потом следующие, потом прошлые
                int offset = w <= weeksAfter ? w : -(w - weeksAfter);
                LocalDate from = m0.plusWeeks(offset);
                LocalDate to = from.plusDays(6);
                String key = "w_" + from;
                String body = null;
                Exception lastErr = null;
                for (String g : gids) {
                    if (g.isEmpty()) continue;
                    try {
                        body = Api.get("persons/" + person + "/groups/" + g + "/schedules?startDate=" + from
                                + "&endDate=" + to, token);
                        if (!g.equals(gids[0])) promoteGroup(c, g);
                        break;
                    } catch (Api.AuthException e) {
                        throw e;
                    } catch (Exception e) {
                        lastErr = e;
                    }
                }
                if (body != null && body.trim().startsWith("{")) {
                    Store.put(c, key, body);
                    success++;
                } else if (lastErr != null) {
                    errs.append("Неделя ").append(from).append(": ").append(lastErr.getMessage()).append("\n");
                }
            }

            // 3. Оценки с начала учебного года
            LocalDate now = LocalDate.now();
            LocalDate yearStart = LocalDate.of(now.getMonthValue() >= 8 ? now.getYear() : now.getYear() - 1, 9, 1);
            String g0 = gids[0];
            String[] marksUrls = new String[]{
                    "persons/" + person + "/group/" + g0 + "/recentmarks?fromDate=" + yearStart + "&limit=2000",
                    "persons/" + person + "/group/" + g0 + "/recentmarks?fromDate=" + yearStart,
                    "persons/" + person + "/edu-groups/" + g0 + "/marks/" + yearStart + "/" + now.plusDays(1),
                    "persons/" + person + "/schools/" + Store.get(c, "schoolId") + "/marks/" + yearStart + "/"
                            + now.plusDays(1)
            };
            boolean marksOk = false;
            Exception marksErr = null;
            for (String u : marksUrls) {
                if (u.contains("/schools//")) continue;
                try {
                    String body = Api.get(u, token);
                    String t = body.trim();
                    if (t.startsWith("{") || t.startsWith("[")) {
                        Store.put(c, "marks", body);
                        marksOk = true;
                        success++;
                        break;
                    }
                } catch (Api.AuthException e) {
                    throw e;
                } catch (Exception e) {
                    marksErr = e;
                }
            }
            if (!marksOk && marksErr != null) errs.append("Оценки: ").append(marksErr.getMessage()).append("\n");

            if (success > 0) {
                Store.putLong(c, "lastSync", System.currentTimeMillis());
                Store.setAuthFailed(c, false);
                res.ok = true;
            }
            res.msg = errs.toString().trim();
            Store.put(c, "lastError", res.msg);
            if (!res.ok && res.msg.isEmpty()) res.msg = "Сервер вернул пустой ответ";
        } catch (Api.AuthException e) {
            res.auth = true;
            res.msg = "Сессия истекла или токен не принят (" + e.getMessage() + ")";
            Store.setAuthFailed(c, true);
            Store.put(c, "lastError", res.msg);
        } catch (Exception e) {
            res.msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            Store.put(c, "lastError", res.msg);
        }
        return res;
    }

    private static void promoteGroup(Context c, String g) {
        List<String> l = new ArrayList<>();
        l.add(g);
        for (String x : Store.get(c, "gids").split(",")) if (!x.isEmpty() && !x.equals(g)) l.add(x);
        Store.put(c, "gids", String.join(",", l));
    }

    static String idOf(JSONObject o, String key) {
        String s = o.optString(key + "_str", "");
        if (!s.isEmpty() && !"null".equals(s)) return s;
        Object v = o.opt(key);
        return v == null || JSONObject.NULL.equals(v) ? "" : String.valueOf(v);
    }

    static String personName(JSONObject p) {
        String last = p.optString("lastName", "");
        String first = p.optString("firstName", "");
        String mid = p.optString("middleName", "");
        String sh = p.optString("shortName", "");
        if (!last.isEmpty() && !first.isEmpty()) {
            return (last + " " + first.charAt(0) + "." + (mid.isEmpty() ? "" : mid.charAt(0) + ".")).trim();
        }
        if (!sh.isEmpty()) return sh;
        return (first + " " + last).trim();
    }

    /** Загружает /users/me/context и определяет ученика и его группы. */
    static void loadContext(Context c, String token) throws Exception {
        JSONObject ctx = new JSONObject(Api.get("users/me/context", token));
        Store.put(c, "ctx", ctx.toString());
        selectPerson(c, ctx, token);
    }

    public static void selectPerson(Context c, JSONObject ctx, String token) throws Exception {
        JSONArray people = new JSONArray();
        JSONArray children = ctx.optJSONArray("children");
        if (children != null && children.length() > 0) {
            for (int i = 0; i < children.length(); i++) {
                JSONObject ch = children.getJSONObject(i);
                JSONObject o = new JSONObject();
                o.put("id", idOf(ch, "personId"));
                o.put("name", personName(ch));
                o.put("groups", ch.optJSONArray("groupIds") != null ? ch.optJSONArray("groupIds") : new JSONArray());
                o.put("schools", ch.optJSONArray("schoolIds") != null ? ch.optJSONArray("schoolIds") : new JSONArray());
                people.put(o);
            }
        } else {
            JSONObject o = new JSONObject();
            o.put("id", idOf(ctx, "personId"));
            o.put("name", personName(ctx));
            o.put("groups", ctx.optJSONArray("groupIds") != null ? ctx.optJSONArray("groupIds") : new JSONArray());
            o.put("schools", ctx.optJSONArray("schoolIds") != null ? ctx.optJSONArray("schoolIds") : new JSONArray());
            people.put(o);
        }
        Store.put(c, "people", people.toString());
        int idx = (int) Store.getLong(c, "pidx");
        if (idx < 0 || idx >= people.length()) idx = 0;
        applyPerson(c, ctx, people.getJSONObject(idx), token);
    }

    public static void applyPerson(Context c, JSONObject ctx, JSONObject person, String token) throws Exception {
        if (WebSync.isWeb(c)) {
            WebSync.applyPerson(c, person);
            return;
        }
        String pid = person.optString("id");
        JSONArray gArr = person.optJSONArray("groups");
        List<String> groups = new ArrayList<>();
        for (int i = 0; gArr != null && i < gArr.length(); i++) groups.add(String.valueOf(gArr.get(i)));

        // Список классов с типами, чтобы поставить на первое место именно "Class"
        JSONArray eg = ctx.optJSONArray("eduGroups");
        String className = "";
        List<String> classFirst = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        for (int i = 0; eg != null && i < eg.length(); i++) {
            JSONObject g = eg.getJSONObject(i);
            String id = idOf(g, "id");
            if (!groups.isEmpty() && !groups.contains(id)) continue;
            if (groups.isEmpty() && !pid.equals(idOf(ctx, "personId"))) continue;
            boolean cls = g.optString("type", "").toLowerCase().contains("class");
            if (cls) {
                classFirst.add(id);
                if (className.isEmpty()) className = g.optString("name", g.optString("fullName", ""));
            } else rest.add(id);
        }
        List<String> all = new ArrayList<>(classFirst);
        for (String g : groups) if (!all.contains(g)) all.add(g);
        for (String g : rest) if (!all.contains(g)) all.add(g);

        if (all.isEmpty() && !pid.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(Api.get("persons/" + pid + "/edu-groups", token));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject g = arr.getJSONObject(i);
                    String id = idOf(g, "id");
                    if (g.optString("type", "").toLowerCase().contains("class")) {
                        all.add(0, id);
                        className = g.optString("name", "");
                    } else all.add(id);
                }
            } catch (Api.AuthException e) {
                throw e;
            } catch (Exception ignored) {
            }
        }
        String school = "";
        JSONArray sArr = person.optJSONArray("schools");
        if (sArr != null && sArr.length() > 0) school = String.valueOf(sArr.get(0));
        else {
            JSONArray cs = ctx.optJSONArray("schools");
            if (cs != null && cs.length() > 0) school = idOf(cs.getJSONObject(0), "id");
        }
        String schoolName = "";
        JSONArray cs = ctx.optJSONArray("schools");
        for (int i = 0; cs != null && i < cs.length(); i++) {
            JSONObject s = cs.getJSONObject(i);
            if (school.equals(idOf(s, "id")) || schoolName.isEmpty()) schoolName = s.optString("name", "");
        }
        Store.put(c, "personId", pid);
        Store.put(c, "gids", String.join(",", all));
        Store.put(c, "schoolId", school);
        Store.put(c, "userName", person.optString("name", ""));
        Store.put(c, "className", className);
        Store.put(c, "schoolName", schoolName);
    }
}
