package com.dnevnikplus.app;

import android.content.Context;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Временная синхронизация через обычный вход на сайт dnevnik.ru (cookie-сессия),
 * пока Дневник.ру не выдаст приложению собственный client_id для API.
 *
 * Источники (те же, что использует сам сайт):
 *  - https://dnevnik.ru/marks и /userfeed — в HTML лежат personId / schoolId (schoolMemberships,
 *    __USER__START__PAGE__INITIAL__STATE__);
 *  - https://dnevnik.ru/api/v2/marks/diary?personId&schoolId&startDate&finishDate — дневник:
 *    уроки, время, кабинет, тема, домашка и оценки.
 *
 * Ответ дневника переводится в формат недели API (days[].lessons/subjects/homeworks/marks),
 * поэтому экраны, виджет и уведомления работают без изменений.
 */
public final class WebSync {
    /** Значение «токена», означающее вход через сайт (в API не отправляется). */
    public static final String MARKER = "web-session";
    public static final String BASE = "https://dnevnik.ru";
    public static final String LOGIN_URL =
            "https://login.dnevnik.ru/login/?ReturnUrl=https%3A%2F%2Fdnevnik.ru%2Fuserfeed";
    static final String AUTH_COOKIE = "DnevnikAuth_a";
    private static final String COOKIES_KEY = "webCookies";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private WebSync() {
    }

    public static boolean isWeb(Context c) {
        return MARKER.equals(Store.token(c));
    }

    // ───────────────────────── cookie-сессия ─────────────────────────

    static final String LOGIN_BASE = "https://login.dnevnik.ru";
    private static final String COOKIES_LOGIN_KEY = "webCookiesLogin";
    /** Синхронизации (приложение, виджет, фон) не должны идти одновременно — сессия одна. */
    static final Object LOCK = new Object();

    /** Есть ли в WebView cookie авторизованной сессии Дневник.ру. */
    public static boolean hasSession() {
        try {
            String ck = CookieManager.getInstance().getCookie(BASE);
            return ck != null && ck.contains(AUTH_COOKIE + "=") && !ck.contains(AUTH_COOKIE + "=;")
                    && !ck.trim().endsWith(AUTH_COOKIE + "=");
        } catch (Throwable t) {
            return false;
        }
    }

    /** Переключает приложение в режим «вход через сайт» и сохраняет копию cookie. */
    public static void startSession(Context c) {
        snapshotCookies(c);
        Store.setToken(c, MARKER);
        Store.put(c, "personId", "");
        Store.put(c, "gids", "");
        Store.putLong(c, "webLoginAt", System.currentTimeMillis());
    }

    /** User-Agent как у WebView, в котором выполнен вход (сайт может привязывать к нему сессию). */
    static String ua(Context c) {
        String u = Store.get(c, "webUA");
        if (!u.isEmpty()) return u;
        try {
            u = android.webkit.WebSettings.getDefaultUserAgent(c);
        } catch (Throwable t) {
            u = UA;
        }
        if (u == null || u.isEmpty()) u = UA;
        Store.put(c, "webUA", u);
        return u;
    }

    private static Map<String, String> parseCookies(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null) return m;
        for (String part : s.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String v = part.substring(eq + 1).trim();
            if (v.isEmpty()) continue;
            m.put(part.substring(0, eq).trim(), v);
        }
        return m;
    }

    private static String joinCookies(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static boolean isLoginHost(String url) {
        try {
            String h = new URL(url).getHost().toLowerCase();
            return h.startsWith("login.");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Cookie для конкретного адреса. Главное хранилище — CookieManager (он сам учитывает домены,
     * пути и срок действия); копия в настройках нужна, только если WebView недоступен или всё потерял.
     */
    private static String cookiesFor(Context c, String url) {
        String ck = null;
        try {
            ck = CookieManager.getInstance().getCookie(url);
        } catch (Throwable ignored) {
        }
        if (ck == null || ck.trim().isEmpty()) {
            ck = joinCookies(parseCookies(Store.get(c, isLoginHost(url) ? COOKIES_LOGIN_KEY : COOKIES_KEY)));
        }
        return ck;
    }

    /** Есть ли вообще чем авторизоваться. */
    private static boolean haveCookies(Context c) {
        return !cookiesFor(c, BASE).isEmpty() || !cookiesFor(c, LOGIN_BASE).isEmpty();
    }

    /** Сохраняет копию cookie dnevnik.ru и login.dnevnik.ru (только живые значения). */
    static void snapshotCookies(Context c) {
        try {
            CookieManager cm = CookieManager.getInstance();
            String main = cm.getCookie(BASE);
            String login = cm.getCookie(LOGIN_BASE);
            if (main != null && main.contains(AUTH_COOKIE + "=")) Store.put(c, COOKIES_KEY, joinCookies(parseCookies(main)));
            if (login != null && !login.trim().isEmpty()) Store.put(c, COOKIES_LOGIN_KEY, joinCookies(parseCookies(login)));
        } catch (Throwable ignored) {
        }
    }

    /** Если WebView потерял cookie (очистка памяти, обновление WebView), возвращаем их из копии. */
    static void restoreCookiesIfLost(Context c) {
        try {
            CookieManager cm = CookieManager.getInstance();
            String main = cm.getCookie(BASE);
            if (main != null && main.contains(AUTH_COOKIE + "=")) return;
            boolean any = false;
            for (Map.Entry<String, String> e : parseCookies(Store.get(c, COOKIES_KEY)).entrySet()) {
                cm.setCookie(BASE, e.getKey() + "=" + e.getValue() + "; Domain=.dnevnik.ru; Path=/; Max-Age=1209600; Secure");
                any = true;
            }
            for (Map.Entry<String, String> e : parseCookies(Store.get(c, COOKIES_LOGIN_KEY)).entrySet()) {
                cm.setCookie(LOGIN_BASE, e.getKey() + "=" + e.getValue() + "; Path=/; Max-Age=1209600; Secure");
                any = true;
            }
            if (any) cm.flush();
        } catch (Throwable ignored) {
        }
    }

    /** Set-Cookie ответа — в CookieManager для того адреса, который их прислал (с учётом удаления). */
    private static void absorbSetCookies(Context c, String url, HttpURLConnection con) {
        Map<String, List<String>> h = con.getHeaderFields();
        if (h == null) return;
        boolean changed = false;
        for (Map.Entry<String, List<String>> e : h.entrySet()) {
            if (e.getKey() == null || !"set-cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String sc : e.getValue()) {
                try {
                    CookieManager.getInstance().setCookie(url, sc);
                    changed = true;
                } catch (Throwable ignored) {
                }
            }
        }
        if (changed) {
            try {
                CookieManager.getInstance().flush();
            } catch (Throwable ignored) {
            }
        }
    }

    // ───────────────────────── HTTP ─────────────────────────

    static String get(Context c, String url, boolean json) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return once(c, url, json);
            } catch (Api.AuthException e) {
                throw e;
            } catch (Api.HttpException e) {
                last = e;
                if (e.code == 429 || e.code >= 500) {
                    sleep(1000L * (attempt + 1));
                    continue;
                }
                throw e;
            } catch (IOException e) {
                last = e;
                sleep(900L * (attempt + 1));
            }
        }
        throw last != null ? last : new IOException("Нет ответа от dnevnik.ru");
    }

    /**
     * Один запрос с ручным следованием перенаправлениям. Если сайт отправил на login.dnevnik.ru,
     * идём туда с cookie входа: обычно он сам молча продлевает сессию и возвращает на сайт.
     * «Сессия истекла» — только когда в итоге показана форма входа или Госуслуги.
     */
    private static String once(Context c, String startUrl, boolean json) throws Exception {
        if (!haveCookies(c)) throw new Api.AuthException("нет cookie входа на сайт");
        String url = startUrl;
        boolean viaLogin = false, reRequested = false;
        for (int hop = 0; hop < 14; hop++) {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            try {
                con.setInstanceFollowRedirects(false);
                con.setConnectTimeout(12000);
                con.setReadTimeout(30000);
                String ck = cookiesFor(c, url);
                if (!ck.isEmpty()) con.setRequestProperty("Cookie", ck);
                con.setRequestProperty("User-Agent", ua(c));
                con.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9");
                con.setRequestProperty("Referer", BASE + "/userfeed");
                boolean wantJson = json && !viaLogin;
                con.setRequestProperty("Accept", wantJson ? "application/json, text/plain, */*"
                        : "text/html,application/xhtml+xml,*/*;q=0.8");
                if (wantJson) con.setRequestProperty("X-Requested-With", "XMLHttpRequest");
                int code = con.getResponseCode();
                absorbSetCookies(c, url, con);
                if (code >= 300 && code < 400) {
                    String loc = con.getHeaderField("Location");
                    if (loc == null) throw new Api.HttpException(code, "HTTP " + code + " без адреса");
                    URL next = new URL(new URL(url), loc);
                    String host = next.getHost().toLowerCase();
                    if (host.contains("esia") || host.contains("gosuslugi")) {
                        throw new Api.AuthException("сайт просит войти через Госуслуги");
                    }
                    if (host.startsWith("login.") || next.getPath().toLowerCase().contains("/login")) viaLogin = true;
                    url = next.toString();
                    continue;
                }
                String body = read(code >= 400 ? con.getErrorStream() : con.getInputStream());
                if (viaLogin) {
                    // Прошли через login.dnevnik.ru
                    if (isLoginHost(url) || body.toLowerCase().contains("type=\"password\"")) {
                        throw new Api.AuthException("сессия истекла, нужен повторный вход");
                    }
                    if (!reRequested) {
                        // Сессия продлена — повторяем исходный запрос
                        reRequested = true;
                        viaLogin = false;
                        url = startUrl;
                        Store.putLong(c, "webRenewedAt", System.currentTimeMillis());
                        continue;
                    }
                }
                if (code == 401 || code == 403) throw new Api.AuthException("HTTP " + code);
                if (code < 200 || code >= 300) throw new Api.HttpException(code, "HTTP " + code + " " + cut(body));
                if (json) {
                    String t = body.trim();
                    if (!t.startsWith("{") && !t.startsWith("[")) {
                        if (t.toLowerCase().contains("type=\"password\"")) throw new Api.AuthException("сайт просит войти");
                        throw new Api.HttpException(code, "не JSON: " + cut(t));
                    }
                }
                return body;
            } finally {
                con.disconnect();
            }
        }
        throw new IOException("Слишком много перенаправлений");
    }

    /** Тихое продление сессии без WebView: открываем страницу входа с cookie — она вернёт на сайт. */
    static boolean renewQuietly(Context c) {
        try {
            String body = once(c, LOGIN_URL, false);
            boolean ok = body != null && !body.toLowerCase().contains("type=\"password\"");
            if (ok) snapshotCookies(c);
            return ok;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Продление сессии в невидимом WebView (выполняет JS и авто-формы страницы входа, как браузер).
     * done(true) — сессия снова живая.
     */
    public static void renewInWebView(android.app.Activity a, java.util.function.Consumer<Boolean> done) {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final boolean[] fin = {false};
        final android.webkit.WebView w;
        try {
            w = new android.webkit.WebView(a);
        } catch (Throwable t) {
            done.accept(false);
            return;
        }
        final java.util.function.Consumer<Boolean> finish = ok -> {
            if (fin[0]) return;
            fin[0] = true;
            try {
                CookieManager.getInstance().flush();
            } catch (Throwable ignored) {
            }
            if (ok) {
                snapshotCookies(a);
                Store.putLong(a, "webRenewedAt", System.currentTimeMillis());
            }
            try {
                w.stopLoading();
                w.destroy();
            } catch (Throwable ignored) {
            }
            done.accept(ok);
        };
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(w, true);
            android.webkit.WebSettings st = w.getSettings();
            st.setJavaScriptEnabled(true);
            st.setDomStorageEnabled(true);
            String saved = Store.get(a, "webUA");
            if (!saved.isEmpty()) st.setUserAgentString(saved);
            w.setWebViewClient(new android.webkit.WebViewClient() {
                @Override
                public void onPageFinished(android.webkit.WebView view, String url) {
                    if (fin[0] || url == null) return;
                    String host = android.net.Uri.parse(url).getHost();
                    if (host == null) return;
                    host = host.toLowerCase();
                    if (host.contains("esia") || host.contains("gosuslugi")) {
                        finish.accept(false);
                        return;
                    }
                    if (host.endsWith("dnevnik.ru") && !host.startsWith("login.")) {
                        h.postDelayed(() -> finish.accept(hasSession()), 700);
                        return;
                    }
                    // На странице входа: если это обычная форма с паролем — тихо не получится
                    view.evaluateJavascript("(function(){return document.querySelector('input[type=password]')?'form':'';})()",
                            r -> {
                                if (r != null && r.contains("form")) h.postDelayed(() -> finish.accept(false), 2500);
                            });
                }
            });
            w.loadUrl(LOGIN_URL);
        } catch (Throwable t) {
            finish.accept(false);
            return;
        }
        h.postDelayed(() -> finish.accept(false), 25000);
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    private static String cut(String s) {
        if (s == null) return "";
        s = s.replaceAll("\\s+", " ");
        return s.length() > 160 ? s.substring(0, 160) : s;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    // ───────────────────────── синхронизация ─────────────────────────

    public static Sync.Result run(Context c, int weeksBefore, int weeksAfter, boolean forceCtx) {
        synchronized (LOCK) {
            restoreCookiesIfLost(c);
            Sync.Result r = runOnce(c, weeksBefore, weeksAfter, forceCtx);
            if (r.auth && renewQuietly(c)) {
                Store.setAuthFailed(c, false);
                r = runOnce(c, weeksBefore, weeksAfter, forceCtx);
            }
            if (r.ok) snapshotCookies(c);
            return r;
        }
    }

    private static Sync.Result runOnce(Context c, int weeksBefore, int weeksAfter, boolean forceCtx) {
        Sync.Result res = new Sync.Result();
        StringBuilder errs = new StringBuilder();
        int success = 0;
        try {
            if (forceCtx || Store.get(c, "personId").isEmpty() || Store.get(c, "schoolId").isEmpty()) {
                try {
                    loadContext(c);
                } catch (Api.AuthException e) {
                    throw e;
                } catch (Exception e) {
                    if (Store.get(c, "personId").isEmpty()) throw e;
                    errs.append("Профиль: ").append(e.getMessage()).append("\n");
                }
            }
            String person = Store.get(c, "personId");
            String school = Store.get(c, "schoolId");
            if (person.isEmpty() || school.isEmpty()) {
                res.msg = "На сайте не найден ученик/школа";
                Store.put(c, "lastError", res.msg);
                return res;
            }

            // Неделя за неделей: сначала текущая, потом следующие, потом прошлые
            LocalDate m0 = Sync.monday(LocalDate.now());
            for (int w = 0; w <= weeksAfter + weeksBefore; w++) {
                int offset = w <= weeksAfter ? w : -(w - weeksAfter);
                LocalDate from = m0.plusWeeks(offset);
                try {
                    String body = diary(c, person, school, from, from.plusDays(6));
                    JSONObject raw = new JSONObject(body);
                    if (offset == 0) rememberLessonKeys(c, raw);
                    Store.put(c, "w_" + from, convert(raw, true).toString());
                    success++;
                } catch (Api.AuthException e) {
                    throw e;
                } catch (Exception e) {
                    errs.append("Неделя ").append(from).append(": ").append(e.getMessage()).append("\n");
                }
            }

            // Оценки с начала учебного года (одним запросом, при ошибке — за последние 2 месяца)
            LocalDate now = LocalDate.now();
            LocalDate yearStart = LocalDate.of(now.getMonthValue() >= 8 ? now.getYear() : now.getYear() - 1, 9, 1);
            LocalDate[] starts = {yearStart, now.minusWeeks(8)};
            Exception marksErr = null;
            for (LocalDate st : starts) {
                try {
                    String body = diary(c, person, school, st, now.plusDays(1));
                    Store.put(c, "marks", convert(new JSONObject(body), false).toString());
                    success++;
                    marksErr = null;
                    break;
                } catch (Api.AuthException e) {
                    throw e;
                } catch (Exception e) {
                    marksErr = e;
                }
            }
            if (marksErr != null) errs.append("Оценки: ").append(marksErr.getMessage()).append("\n");

            // Итоговые оценки и средний балл по предметам за текущий период
            try {
                loadPeriodMarks(c, person, school);
            } catch (Exception e) {
                Store.put(c, "diagMarksKeys", "ошибка: " + e.getMessage());
            }

            // Учителя: в дневнике сайта их обычно нет — берём из расписания (несколько источников)
            try {
                loadTeachers(c, person, school, m0);
            } catch (Exception e) {
                Store.put(c, "diagTeacherProbe", "ошибка: " + e.getMessage());
            }

            if (success > 0) {
                Store.putLong(c, "lastSync", System.currentTimeMillis());
                Store.setAuthFailed(c, false);
                res.ok = true;
            }
            res.msg = errs.toString().trim();
            Store.put(c, "lastError", res.msg);
            if (!res.ok && res.msg.isEmpty()) res.msg = "Сайт вернул пустой ответ";
        } catch (Api.AuthException e) {
            res.auth = true;
            res.msg = "Сессия на сайте Дневник.ру истекла (" + e.getMessage() + ")";
            Store.setAuthFailed(c, true);
            Store.put(c, "lastError", res.msg);
        } catch (Exception e) {
            res.msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            Store.put(c, "lastError", res.msg);
        }
        return res;
    }

    /** Запоминает названия полей первого урока — видно в «Ещё → Диагностика», если чего-то не хватает. */
    private static void rememberLessonKeys(Context c, JSONObject raw) {
        JSONArray days = raw.optJSONArray("days");
        for (int i = 0; days != null && i < days.length(); i++) {
            JSONObject d = days.optJSONObject(i);
            JSONArray ls = d != null ? d.optJSONArray("lessons") : null;
            for (int j = 0; ls != null && j < ls.length(); j++) {
                JSONObject l = ls.optJSONObject(j);
                if (l == null || l.optBoolean("isEmpty", false)) continue;
                Store.put(c, "diagLessonKeys", keysOf(l));
                Store.put(c, "diagLessonSample", skeleton(l, 0));
                JSONObject dd = new JSONObject();
                java.util.Iterator<String> it = d.keys();
                try {
                    while (it.hasNext()) {
                        String k = it.next();
                        if (!"lessons".equals(k)) dd.put(k, d.opt(k));
                    }
                } catch (Exception ignored) {
                }
                Store.put(c, "diagDaySample", skeleton(dd, 0));
                return;
            }
        }
    }

    private static String diary(Context c, String person, String school, LocalDate from, LocalDate to)
            throws Exception {
        ZoneId z = ZoneId.systemDefault();
        long start = from.atStartOfDay(z).toEpochSecond();
        long finish = to.plusDays(1).atStartOfDay(z).toEpochSecond() - 1;
        return get(c, BASE + "/api/v2/marks/diary?personId=" + person + "&schoolId=" + school
                + "&startDate=" + start + "&finishDate=" + finish + "&timestamp=" + System.currentTimeMillis(), true);
    }

    // ───────────────────────── кто я: ученик / дети ─────────────────────────

    /** Находит JSON-значение, идущее сразу после regex-маркера (аналог raw_decode). */
    static Object jsonAfter(String html, String markerRegex) {
        Matcher m = Pattern.compile(markerRegex).matcher(html);
        while (m.find()) {
            try {
                return new JSONTokener(html.substring(m.end())).nextValue();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    static void loadContext(Context c) throws Exception {
        Map<String, JSONObject> people = new LinkedHashMap<>();
        Exception lastErr = null;

        // 1) /marks — schoolMemberships (как на странице оценок сайта)
        try {
            String html = get(c, BASE + "/marks", false);
            Object mem = jsonAfter(html, "\"schoolMemberships\"\\s*:\\s*");
            if (mem instanceof JSONArray) addMemberships(people, (JSONArray) mem);
        } catch (Api.AuthException e) {
            throw e;
        } catch (Exception e) {
            lastErr = e;
        }

        // 2) /userfeed — __USER__START__PAGE__INITIAL__STATE__ (дети у родителя, сам ученик)
        if (people.isEmpty()) {
            try {
                String html = get(c, BASE + "/userfeed", false);
                Object st = jsonAfter(html, "__USER__START__PAGE__INITIAL__STATE__\\s*=\\s*");
                if (st instanceof JSONObject) {
                    JSONObject s = (JSONObject) st;
                    JSONObject us = s.optJSONObject("userSchedule");
                    JSONArray ch = us != null ? us.optJSONArray("children") : null;
                    if (ch != null) addMemberships(people, ch);
                    if (people.isEmpty()) {
                        JSONObject an = s.optJSONObject("analytics");
                        if (an != null) addMemberships(people, new JSONArray().put(an));
                    }
                    if (people.isEmpty()) {
                        JSONObject uc = s.optJSONObject("userContext");
                        JSONObject info = uc != null ? uc.optJSONObject("userContextInfo") : null;
                        if (info != null) addMemberships(people, new JSONArray().put(info));
                    }
                }
                if (people.isEmpty()) {
                    // последний шанс: первые personId и schoolId на странице
                    Matcher pm = Pattern.compile("\"personId\"\\s*:\\s*\"?(\\d{4,})").matcher(html);
                    Matcher sm = Pattern.compile("\"schoolId\"\\s*:\\s*\"?(\\d{2,})").matcher(html);
                    if (pm.find() && sm.find()) {
                        JSONObject o = new JSONObject();
                        o.put("personId", pm.group(1));
                        o.put("schoolId", sm.group(1));
                        addMemberships(people, new JSONArray().put(o));
                    }
                }
            } catch (Api.AuthException e) {
                throw e;
            } catch (Exception e) {
                lastErr = e;
            }
        }

        if (people.isEmpty()) {
            if (lastErr != null) throw lastErr;
            throw new Exception("на сайте не найден ученик");
        }
        JSONArray arr = new JSONArray();
        for (JSONObject o : people.values()) arr.put(o);
        Store.put(c, "people", arr.toString());
        Store.put(c, "ctx", new JSONObject().put("web", true).toString());
        int idx = (int) Store.getLong(c, "pidx");
        if (idx < 0 || idx >= arr.length()) idx = 0;
        applyPerson(c, arr.getJSONObject(idx));
    }

    private static void addMemberships(Map<String, JSONObject> people, JSONArray arr) throws Exception {
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.optJSONObject(i);
            if (m == null) continue;
            String pid = Sync.idOf(m, "personId");
            String sid = Sync.idOf(m, "schoolId");
            if (pid.isEmpty() || sid.isEmpty() || "0".equals(pid)) continue;
            boolean odo = m.optBoolean("isOdo", false); // доп. образование — школа на втором месте
            JSONObject prev = people.get(pid);
            if (prev != null && (odo || !prev.optBoolean("odo", false))) continue;
            String name = Sync.personName(m);
            if (name.isEmpty()) name = m.optString("name", m.optString("personName", ""));
            JSONObject o = new JSONObject();
            o.put("id", pid);
            o.put("name", name.isEmpty() ? "Ученик" : name);
            o.put("schools", new JSONArray().put(sid));
            o.put("schoolName", m.optString("schoolName", ""));
            o.put("className", m.optString("groupName", m.optString("eduGroupName", m.optString("className", ""))));
            o.put("groups", new JSONArray());
            o.put("odo", odo);
            people.put(pid, o);
        }
    }

    /** Выбор ученика (в т.ч. «Сменить ребёнка» у родителя). */
    public static void applyPerson(Context c, JSONObject person) {
        JSONArray s = person.optJSONArray("schools");
        Store.put(c, "personId", person.optString("id", ""));
        Store.put(c, "schoolId", s != null && s.length() > 0 ? String.valueOf(s.opt(0)) : "");
        Store.put(c, "gids", "web");
        Store.put(c, "userName", person.optString("name", ""));
        Store.put(c, "className", person.optString("className", ""));
        Store.put(c, "schoolName", person.optString("schoolName", ""));
    }

    // ───────────────────────── перевод ответа сайта в формат API ─────────────────────────

    /** Дата дня: unix-секунды / миллисекунды / строка. +12 ч гасит сдвиг часовых поясов. */
    static String dayDate(Object v) {
        if (v == null || JSONObject.NULL.equals(v)) return "";
        String s = String.valueOf(v).trim();
        if (s.matches("\\d{9,}")) {
            long ts = Long.parseLong(s);
            if (ts > 100_000_000_000L) ts /= 1000;
            return Instant.ofEpochSecond(ts + 12 * 3600).atZone(ZoneOffset.UTC).toLocalDate().toString();
        }
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    private static String two(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    private static String hoursOf(JSONObject l) {
        Object h = l.opt("hours");
        if (h instanceof JSONObject) {
            JSONObject o = (JSONObject) h;
            if (o.has("startHour")) {
                return o.optInt("startHour") + ":" + two(o.optInt("startMinute")) + "–"
                        + o.optInt("endHour") + ":" + two(o.optInt("endMinute"));
            }
            String a = o.optString("start", o.optString("startTime", ""));
            String b = o.optString("end", o.optString("endTime", ""));
            if (!a.isEmpty() && !b.isEmpty()) return a + "–" + b;
        } else if (h != null && !JSONObject.NULL.equals(h)) {
            return String.valueOf(h);
        }
        String a = l.optString("startTime", "");
        String b = l.optString("endTime", "");
        return !a.isEmpty() && !b.isEmpty() ? a + "–" + b : "";
    }

    private static String textOf(Object v, String... keys) {
        if (v == null || JSONObject.NULL.equals(v)) return "";
        if (v instanceof JSONObject) {
            for (String k : keys) {
                String s = ((JSONObject) v).optString(k, "");
                if (!s.isEmpty() && !"null".equals(s)) return s;
            }
            return "";
        }
        String s = String.valueOf(v);
        return "null".equals(s) ? "" : s;
    }

    private static String teacherName(Object t) {
        if (t instanceof JSONObject) {
            JSONObject o = (JSONObject) t;
            String n = Sync.personName(o);
            if (n.isEmpty()) n = textOf(o, "name", "fullName", "shortName");
            return n;
        }
        return textOf(t);
    }

    // ───────────────────────── отмены, карантин, дистант ─────────────────────────

    private static boolean truthy(Object v) {
        if (v == null || JSONObject.NULL.equals(v)) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        String s = String.valueOf(v).trim().toLowerCase();
        return !s.isEmpty() && !"false".equals(s) && !"0".equals(s) && !"null".equals(s) && !"none".equals(s);
    }

    /** [0] = "1" если урок отменён, [1] = пометка: «Карантин», «Дистанционно», «Отменён» и т.п. */
    static String[] lessonFlags(JSONObject l) {
        boolean cancelled = false;
        String note = "";
        java.util.Iterator<String> it = l.keys();
        while (it.hasNext()) {
            String k = it.next();
            String lk = k.toLowerCase();
            Object v = l.opt(k);
            if (lk.contains("cancel") || lk.contains("отмен")) {
                if (truthy(v) && !(v instanceof String && String.valueOf(v).toLowerCase().contains("not"))) cancelled = true;
            } else if (lk.contains("quarantin") || lk.contains("карантин")) {
                if (truthy(v)) {
                    cancelled = true;
                    note = "Карантин";
                }
            } else if (lk.contains("remote") || lk.contains("distan") || lk.contains("online")) {
                if (v instanceof Boolean && (Boolean) v && note.isEmpty()) note = "Дистанционно";
            }
        }
        // Статус и любые текстовые поля урока (тема, комментарий, статус)
        StringBuilder text = new StringBuilder();
        for (String k : new String[]{"status", "lessonStatus", "state", "comment", "note", "reason", "description"}) {
            Object v = l.opt(k);
            if (v instanceof String) text.append(' ').append(v);
            else if (v instanceof JSONObject) text.append(' ').append(textOf(v, "name", "title", "text", "value"));
        }
        text.append(' ').append(textOf(l.opt("theme"), "name", "text", "title"));
        String t = text.toString().toLowerCase();
        if (t.contains("cancel") || t.contains("отмен")) cancelled = true;
        if (t.contains("карантин") || t.contains("quarantin")) {
            cancelled = true;
            note = "Карантин";
        } else if (t.contains("дистанц") || t.contains("онлайн") || t.contains("remote")) {
            if (note.isEmpty()) note = "Дистанционно";
        } else if (t.contains("актиров")) {
            cancelled = true;
            note = "Актированный день";
        }
        return new String[]{cancelled ? "1" : "0", note};
    }

    /** Пометка на весь день: карантин, каникулы, актированный/выходной день. */
    static String dayNote(JSONObject d) {
        StringBuilder text = new StringBuilder();
        java.util.Iterator<String> it = d.keys();
        while (it.hasNext()) {
            String k = it.next();
            if ("lessons".equals(k) || "date".equals(k)) continue;
            String lk = k.toLowerCase();
            Object v = d.opt(k);
            if (lk.contains("quarantin")) {
                if (truthy(v)) return "Карантин";
            } else if (lk.contains("holiday") || lk.contains("vacation") || lk.contains("dayoff") || lk.contains("weekend")) {
                if (v instanceof Boolean && (Boolean) v) return lk.contains("vacation") ? "Каникулы" : "Выходной день";
                if (v instanceof String && !((String) v).trim().isEmpty() && !"null".equals(v)) return ((String) v).trim();
            }
            if (v instanceof String) text.append(' ').append(v);
            if (v instanceof JSONObject) text.append(' ').append(textOf(v, "name", "title", "text", "comment"));
        }
        String t = text.toString().toLowerCase();
        if (t.contains("карантин")) return "Карантин";
        if (t.contains("каникул")) return "Каникулы";
        if (t.contains("актиров")) return "Актированный день";
        return "";
    }

    // ───────────────────────── учителя из расписания ─────────────────────────

    /** Ищет id класса (группы) ученика на страницах сайта. */
    static String ensureGroup(Context c, String person, String school) {
        String g = Store.get(c, "webGroupId");
        if (!g.isEmpty()) return g;
        String[] pages = {BASE + "/userfeed", BASE + "/marks"};
        for (String page : pages) {
            try {
                String html = get(c, page, false);
                Object st = jsonAfter(html, "__USER__START__PAGE__INITIAL__STATE__\\s*=\\s*");
                if (st != null) g = findGroupId(st, person, 0);
                if (g.isEmpty()) {
                    Object mem = jsonAfter(html, "\"schoolMemberships\"\\s*:\\s*");
                    if (mem != null) g = findGroupId(mem, person, 0);
                }
                if (g.isEmpty()) {
                    Matcher m = Pattern.compile("\"(?:eduGroupId|groupId|classId)(?:_str)?\"\\s*:\\s*\"?(\\d{3,})")
                            .matcher(html);
                    if (m.find()) g = m.group(1);
                }
                if (g.isEmpty()) {
                    Matcher m = Pattern.compile("[?&](?:group|class)=(\\d{3,})").matcher(html);
                    if (m.find()) g = m.group(1);
                }
            } catch (Exception ignored) {
            }
            if (!g.isEmpty()) break;
        }
        if (!g.isEmpty()) Store.put(c, "webGroupId", g);
        return g;
    }

    private static String findGroupId(Object v, String person, int depth) {
        if (depth > 7 || v == null) return "";
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            String any = "";
            for (int i = 0; i < a.length(); i++) {
                Object x = a.opt(i);
                if (x instanceof JSONObject && person.equals(Sync.idOf((JSONObject) x, "personId"))) {
                    String r = findGroupId(x, person, depth + 1);
                    if (!r.isEmpty()) return r;
                }
            }
            for (int i = 0; i < a.length() && any.isEmpty(); i++) any = findGroupId(a.opt(i), person, depth + 1);
            return any;
        }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            for (String k : new String[]{"eduGroupId", "groupId", "classId", "eduGroup"}) {
                String id = Sync.idOf(o, k);
                if (id.matches("\\d{3,}")) return id;
            }
            for (String k : new String[]{"eduGroup", "group", "class", "eduGroups", "groups", "classes"}) {
                Object x = o.opt(k);
                if (x instanceof JSONObject) {
                    String id = Sync.idOf((JSONObject) x, "id");
                    if (id.matches("\\d{3,}")) return id;
                }
                if (x instanceof JSONArray && ((JSONArray) x).optJSONObject(0) != null) {
                    String id = Sync.idOf(((JSONArray) x).optJSONObject(0), "id");
                    if (id.matches("\\d{3,}")) return id;
                }
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                Object x = o.opt(it.next());
                if (x instanceof JSONObject || x instanceof JSONArray) {
                    String r = findGroupId(x, person, depth + 1);
                    if (!r.isEmpty()) return r;
                }
            }
        }
        return "";
    }

    /** Пробует несколько адресов расписания сайта и вытаскивает «предмет → учитель». */
    static void loadTeachers(Context c, String person, String school, LocalDate monday) {
        long now = System.currentTimeMillis();
        if (!Store.get(c, "subjectTeachers").isEmpty() && now - Store.getLong(c, "teachersAt") < 6 * 3600_000L) return;
        if (Store.get(c, "subjectTeachers").isEmpty() && now - Store.getLong(c, "teachersTriedAt") < 30 * 60_000L) return;
        Store.putLong(c, "teachersTriedAt", now);
        String group = ensureGroup(c, person, school);
        ZoneId z = ZoneId.systemDefault();
        long start = monday.atStartOfDay(z).toEpochSecond();
        String isoS = monday + "T00:00:00", isoE = monday.plusDays(6) + "T23:59:59";
        List<String> urls = new java.util.ArrayList<>();
        if (!group.isEmpty()) {
            urls.add(BASE + "/api/userfeed/persons/" + person + "/schools/" + school + "/groups/" + group
                    + "/schedule?date=" + start + "&takeDays=7");
            urls.add(BASE + "/api/v2/persons/" + person + "/groups/" + group + "/schedules?startDate=" + isoS
                    + "&endDate=" + isoE);
            urls.add(BASE + "/api/v2/edu-groups/" + group + "/lessons/" + monday + "/" + monday.plusDays(6));
        }
        urls.add(BASE + "/api/v2/users/me/school/" + school + "/homeworks?startDate=" + isoS + "&endDate=" + isoE);
        urls.add(BASE + "/api/v2/schools/" + school + "/teachers");

        Map<String, String> found = new LinkedHashMap<>();
        StringBuilder diag = new StringBuilder("группа " + (group.isEmpty() ? "не найдена" : "есть"));
        for (String u : urls) {
            String path = u.replace(BASE, "").replace("https://", "").replaceAll("\\d{4,}", "#").replaceAll("\\?.*", "");
            try {
                String body = once(c, u, true);
                Object root = new JSONTokener(body.trim()).nextValue();
                int before = found.size();
                harvest(root, found);
                diag.append("\n").append(path).append(": ok, учителей ").append(found.size() - before);
                if (found.size() == before) {
                    String sk = skeleton(root, 0);
                    diag.append(" · ").append(sk.length() > 300 ? sk.substring(0, 300) + "…" : sk);
                }
            } catch (Exception e) {
                String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                diag.append("\n").append(path).append(": ").append(m.length() > 60 ? m.substring(0, 60) : m);
            }
        }
        Store.put(c, "diagTeacherProbe", diag.toString());
        if (found.isEmpty()) return;
        try {
            JSONObject prev = Store.get(c, "subjectTeachers").isEmpty() ? new JSONObject()
                    : new JSONObject(Store.get(c, "subjectTeachers"));
            for (Map.Entry<String, String> e : found.entrySet()) prev.put(e.getKey(), e.getValue());
            Store.put(c, "subjectTeachers", prev.toString());
            Store.putLong(c, "teachersAt", now);
        } catch (Exception ignored) {
        }
    }

    /** Из любого JSON со списками уроков/предметов/учителей собирает «предмет → учитель». */
    static void harvest(Object root, Map<String, String> out) {
        Map<String, String> persons = new java.util.HashMap<>(), subjects = new java.util.HashMap<>();
        collectRefs(root, persons, subjects, 0);
        walkLessons(root, persons, subjects, out, 0);
    }

    private static void collectRefs(Object v, Map<String, String> persons, Map<String, String> subjects, int depth) {
        if (depth > 8 || v == null) return;
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) collectRefs(a.opt(i), persons, subjects, depth + 1);
            return;
        }
        if (!(v instanceof JSONObject)) return;
        JSONObject o = (JSONObject) v;
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            String lk = k.toLowerCase();
            Object x = o.opt(k);
            if (x instanceof JSONArray && (lk.contains("teacher") || lk.equals("persons") || lk.equals("people"))) {
                JSONArray a = (JSONArray) x;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject t = a.optJSONObject(i);
                    if (t == null) continue;
                    JSONObject p = t.optJSONObject("person");
                    if (p == null) p = t;
                    String id = Sync.idOf(p, "id");
                    if (id.isEmpty()) id = Sync.idOf(p, "Id");
                    if (id.isEmpty()) id = Sync.idOf(t, "personId");
                    String nm = nameFrom(t);
                    if (!id.isEmpty() && !nm.isEmpty()) persons.put(id, nm);
                }
            }
            if (x instanceof JSONArray && lk.equals("subjects")) {
                JSONArray a = (JSONArray) x;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject sj = a.optJSONObject(i);
                    if (sj == null) continue;
                    String id = Sync.idOf(sj, "id");
                    if (id.isEmpty()) id = Sync.idOf(sj, "Id");
                    String nm = textOf(sj, "name", "Name", "title");
                    if (!id.isEmpty() && !nm.isEmpty()) subjects.put(id, nm);
                }
            }
            collectRefs(x, persons, subjects, depth + 1);
        }
    }

    private static void walkLessons(Object v, Map<String, String> persons, Map<String, String> subjects,
                                    Map<String, String> out, int depth) {
        if (depth > 8 || v == null) return;
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) walkLessons(a.opt(i), persons, subjects, out, depth + 1);
            return;
        }
        if (!(v instanceof JSONObject)) return;
        JSONObject o = (JSONObject) v;
        String subj = textOf(o.opt("subject"), "name", "Name", "title");
        if (subj.isEmpty()) subj = textOf(o, "subjectName", "SubjectName");
        if (subj.isEmpty()) {
            String sid = Sync.idOf(o, "subjectId");
            if (sid.isEmpty()) sid = Sync.idOf(o, "SubjectId");
            if (!sid.isEmpty() && subjects.containsKey(sid)) subj = subjects.get(sid);
        }
        if (!subj.isEmpty() && !subj.matches("\\d+")) {
            List<String> names = findTeachers(o);
            for (String k : new String[]{"teachers", "Teachers", "teacherIds", "teacher", "teacherId"}) {
                Object x = o.opt(k);
                JSONArray ids = x instanceof JSONArray ? (JSONArray) x : null;
                if (ids == null && x != null && !(x instanceof JSONObject)) ids = new JSONArray().put(x);
                for (int i = 0; ids != null && i < ids.length(); i++) {
                    Object id = ids.opt(i);
                    String key = id instanceof JSONObject ? Sync.idOf((JSONObject) id, "id") : String.valueOf(id);
                    String nm = persons.get(key);
                    if (nm != null && !names.contains(nm)) names.add(nm);
                }
            }
            if (!names.isEmpty()) {
                String key = subj.toLowerCase().trim();
                if (!out.containsKey(key)) out.put(key, String.join(", ", names));
            }
        }
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            Object x = o.opt(it.next());
            if (x instanceof JSONObject || x instanceof JSONArray) walkLessons(x, persons, subjects, out, depth + 1);
        }
    }

    /** Структура JSON без личных данных: ключи, типы, числа/булевы; строки заменены длиной. */
    static String skeleton(Object v, int depth) {
        if (v == null || JSONObject.NULL.equals(v)) return "null";
        if (v instanceof Boolean) return String.valueOf(v);
        if (v instanceof Number) {
            String s = String.valueOf(v);
            return s.replace("-", "").length() > 6 ? "#id" : s;
        }
        if (v instanceof String) {
            String s = (String) v;
            if (s.length() <= 12 && !s.matches(".*[А-Яа-яЁё]{4,}.*")) return "\"" + s + "\"";
            if (s.toLowerCase().matches(".*(отмен|карантин|cancel|дистан|замен).*")) return "\"" + s + "\"";
            return "\"…" + s.length() + "\"";
        }
        if (depth > 4) return v instanceof JSONArray ? "[…]" : "{…}";
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            if (a.length() == 0) return "[]";
            return "[" + a.length() + ":" + skeleton(a.opt(0), depth + 1) + "]";
        }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            StringBuilder sb = new StringBuilder("{");
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (sb.length() > 1) sb.append(",");
                sb.append(k).append(":").append(skeleton(o.opt(k), depth + 1));
                if (sb.length() > 2500) {
                    sb.append(",…");
                    break;
                }
            }
            return sb.append("}").toString();
        }
        return "?";
    }

    /** Имя человека из объекта/строки/массива в любом из известных форматов. */
    static String nameFrom(Object v) {
        if (v == null || JSONObject.NULL.equals(v)) return "";
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                String n = nameFrom(a.opt(i));
                if (!n.isEmpty() && sb.indexOf(n) < 0) sb.append(sb.length() > 0 ? ", " : "").append(n);
            }
            return sb.toString();
        }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            JSONObject inner = o.optJSONObject("person");
            if (inner == null) inner = o.optJSONObject("user");
            if (inner != null) {
                String n = nameFrom(inner);
                if (!n.isEmpty()) return n;
            }
            String n = Sync.personName(o);
            if (n.isEmpty()) n = textOf(o, "fio", "fullName", "displayName", "shortName", "name", "personName",
                    "ShortName", "FullName", "Name", "teacherName", "teacherFio");
            if (n.isEmpty() && !o.optString("LastName", "").isEmpty()) {
                String fn = o.optString("FirstName", ""), mn = o.optString("MiddleName", "");
                n = o.optString("LastName") + (fn.isEmpty() ? "" : " " + fn.charAt(0) + ".")
                        + (mn.isEmpty() ? "" : mn.charAt(0) + ".");
            }
            return n.matches("\\d*") ? "" : n.trim();
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() || "null".equals(s) || s.matches("[\\d\\s,.-]*") ? "" : s;
    }

    /** Учитель(я) урока: любые поля, где в названии есть «teacher», включая вложенные group/subject. */
    static java.util.List<String> findTeachers(JSONObject l) {
        java.util.List<String> res = new java.util.ArrayList<>();
        JSONObject[] scopes = {l, l.optJSONObject("group"), l.optJSONObject("subject"), l.optJSONObject("lessonInfo")};
        for (JSONObject sc : scopes) {
            if (sc == null) continue;
            java.util.Iterator<String> it = sc.keys();
            while (it.hasNext()) {
                String k = it.next();
                String lk = k.toLowerCase();
                if (!lk.contains("teacher") && !lk.contains("учител")) continue;
                if (lk.endsWith("id") || lk.endsWith("ids") || lk.contains("avatar") || lk.contains("count")) continue;
                for (String part : nameFrom(sc.opt(k)).split(",\\s*")) {
                    if (!part.isEmpty() && !res.contains(part)) res.add(part);
                }
            }
            if (!res.isEmpty()) break;
        }
        return res;
    }

    /** Названия полей объекта (для диагностики нового формата сайта). */
    static String keysOf(JSONObject o) {
        StringBuilder sb = new StringBuilder();
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) sb.append(sb.length() > 0 ? "," : "").append(it.next());
        return sb.toString();
    }

    /** Итоговая оценка за период: поля вида finalMark/periodMark/totalMark/resultMark. */
    static String findFinal(JSONObject s) {
        String[] prefer = {"finalMark", "periodMark", "periodFinalMark", "finalMarkValue", "totalMark", "resultMark",
                "final", "periodResult", "result"};
        for (String k : prefer) {
            String v = markText(s.opt(k));
            if (looksLikeMark(v)) return v;
        }
        java.util.Iterator<String> it = s.keys();
        while (it.hasNext()) {
            String k = it.next();
            String lk = k.toLowerCase();
            if ((lk.contains("final") || lk.contains("period") || lk.contains("итог"))
                    && !lk.contains("average") && !lk.contains("id") && !lk.contains("date")
                    && !lk.contains("name") && !lk.contains("title") && !lk.contains("type")
                    && !lk.contains("start") && !lk.contains("end") && !lk.contains("weight") && !lk.contains("count")) {
                String v = markText(s.opt(k));
                if (looksLikeMark(v)) return v;
            }
        }
        return "";
    }

    private static boolean looksLikeMark(String v) {
        if (v == null || v.isEmpty()) return false;
        String t = v.trim().toLowerCase();
        return t.matches("[1-5][+-]?") || t.startsWith("зач") || t.startsWith("незач") || t.equals("н/а") || t.startsWith("осв")
                || t.startsWith("неосв");
    }

    private static String markText(Object v) {
        if (v == null || JSONObject.NULL.equals(v)) return "";
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            return a.length() > 0 ? markText(a.opt(a.length() - 1)) : "";
        }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            String t = textOf(o, "value", "textValue", "mark", "markValue");
            if (t.isEmpty() && o.optJSONArray("marks") != null) return markText(o.optJSONArray("marks"));
            return t.length() <= 6 ? t : "";
        }
        if (v instanceof Boolean) return "";
        String t = String.valueOf(v).trim();
        return t.length() <= 6 && !"null".equals(t) ? t : "";
    }

    private static double numOf(Object v) {
        if (v instanceof JSONObject) v = ((JSONObject) v).opt("value");
        if (v == null || JSONObject.NULL.equals(v)) return 0;
        try {
            return Double.parseDouble(String.valueOf(v).replace(',', '.'));
        } catch (Exception e) {
            return 0;
        }
    }

    /** Оценки по предметам за текущий период со страницы оценок сайта: итог, средний, учитель. */
    static void loadPeriodMarks(Context c, String person, String school) throws Exception {
        String body = get(c, BASE + "/api/v2/marks/school/" + school + "/person/" + person, true);
        Object root = new JSONTokener(body.trim()).nextValue();
        JSONArray subs = root instanceof JSONArray ? (JSONArray) root
                : ((JSONObject) root).optJSONArray("subjects");
        if (subs == null && root instanceof JSONObject) subs = ((JSONObject) root).optJSONArray("items");
        if (subs == null) throw new Exception("нет списка предметов");
        JSONObject out = new JSONObject();
        JSONObject teachersBySubject = new JSONObject();
        String sampleKeys = "";
        for (int i = 0; i < subs.length(); i++) {
            JSONObject s = subs.optJSONObject(i);
            if (s == null) continue;
            if (sampleKeys.isEmpty()) sampleKeys = keysOf(s);
            String name = textOf(s, "name", "subjectName", "title");
            if (name.isEmpty()) name = textOf(s.opt("subject"), "name", "title");
            if (name.isEmpty()) continue;
            JSONObject o = new JSONObject();
            o.put("final", findFinal(s));
            double avg = numOf(s.opt("average"));
            if (avg == 0) avg = numOf(s.opt("averageMark"));
            if (avg == 0) avg = numOf(s.opt("avg"));
            o.put("avg", avg);
            java.util.List<String> t = findTeachers(s);
            if (!t.isEmpty()) {
                o.put("teacher", String.join(", ", t));
                teachersBySubject.put(name.toLowerCase().trim(), String.join(", ", t));
            }
            out.put(name.toLowerCase().trim(), o);
        }
        if (root instanceof JSONObject) {
            JSONObject r = (JSONObject) root;
            Object period = r.opt("period");
            if (period == null) period = r.opt("reportingPeriod");
            out.put("_period", textOf(period, "name", "title"));
        }
        Store.put(c, "periodMarks", out.toString());
        if (teachersBySubject.length() > 0) Store.put(c, "subjectTeachers", teachersBySubject.toString());
        Store.put(c, "diagMarksKeys", sampleKeys);
    }

    /** {days:[{date, lessons:[…]}]} сайта → {days:[{date, lessons, subjects, teachers, homeworks, marks, workTypes}]}. */
    static JSONObject convert(JSONObject src, boolean withHomework) throws Exception {
        JSONArray outDays = new JSONArray();
        JSONArray days = src.optJSONArray("days");
        for (int i = 0; days != null && i < days.length(); i++) {
            JSONObject d = days.optJSONObject(i);
            if (d == null) continue;
            String date = dayDate(d.opt("date"));
            if (date.isEmpty()) continue;
            JSONArray lessons = new JSONArray(), subjects = new JSONArray(), teachers = new JSONArray(),
                    hws = new JSONArray(), marks = new JSONArray(), wtypes = new JSONArray();
            Map<String, Boolean> seenSubj = new LinkedHashMap<>(), seenT = new LinkedHashMap<>(),
                    seenWt = new LinkedHashMap<>();
            JSONArray ls = d.optJSONArray("lessons");
            for (int j = 0; ls != null && j < ls.length(); j++) {
                JSONObject l = ls.optJSONObject(j);
                if (l == null) continue;
                Object so = l.opt("subject");
                String subjName = textOf(so, "name", "title", "fullName");
                if (subjName.isEmpty()) subjName = l.optString("subjectName", "");
                if (subjName.isEmpty() && l.optBoolean("isEmpty", false)) continue;
                if (subjName.isEmpty()) subjName = "Урок";
                String sid = so instanceof JSONObject ? Sync.idOf((JSONObject) so, "id") : "";
                if (sid.isEmpty()) sid = "s:" + subjName;
                if (seenSubj.put(sid, true) == null) subjects.put(new JSONObject().put("id", sid).put("name", subjName));

                int num = l.optInt("number", l.optInt("lessonNumber", 0));
                String lid = Sync.idOf(l, "id");
                if (lid.isEmpty()) lid = Sync.idOf(l, "lessonId");
                if (lid.isEmpty()) lid = date + "_" + num + "_" + sid;

                JSONObject out = new JSONObject();
                out.put("id", lid);
                out.put("date", date + "T00:00:00");
                out.put("number", num);
                out.put("subjectId", sid);
                out.put("hours", hoursOf(l));
                String place = textOf(l.opt("place"), "name", "number", "title");
                if (place.isEmpty()) place = textOf(l.opt("room"), "name", "number", "title");
                if (place.isEmpty()) place = textOf(l.opt("classroom"), "name", "number", "title");
                out.put("place", place);
                String theme = textOf(l.opt("theme"), "name", "text", "title");
                if (theme.isEmpty()) theme = textOf(l.opt("topic"), "name", "text", "title");
                out.put("title", theme);
                String[] flags = lessonFlags(l);
                boolean cancelled = "1".equals(flags[0]);
                out.put("status", cancelled ? "Cancelled" : l.optString("status", ""));
                if (!flags[1].isEmpty()) out.put("note", flags[1]);

                JSONArray tIds = new JSONArray();
                for (String nm : findTeachers(l)) {
                    String tid = "t:" + nm;
                    tIds.put(tid);
                    if (seenT.put(tid, true) == null) {
                        teachers.put(new JSONObject().put("person", new JSONObject().put("id", tid).put("shortName", nm)));
                    }
                }
                out.put("teachers", tIds);
                lessons.put(out);

                // Домашка, заданная к этому уроку
                Object hwObj = l.opt("homework");
                JSONArray hwArr = l.optJSONArray("homeworks");
                if (hwArr == null && hwObj instanceof JSONArray) hwArr = (JSONArray) hwObj;
                if (hwArr == null && hwObj != null && !JSONObject.NULL.equals(hwObj)) hwArr = new JSONArray().put(hwObj);
                for (int k = 0; withHomework && hwArr != null && k < hwArr.length(); k++) {
                    Object h = hwArr.opt(k);
                    String text = textOf(h, "text", "description", "name");
                    if (text.trim().isEmpty()) continue;
                    String hid = h instanceof JSONObject ? Sync.idOf((JSONObject) h, "id") : "";
                    if (hid.isEmpty()) hid = lid + "_hw" + k;
                    hws.put(new JSONObject().put("id", hid).put("type", "Homework").put("text", text)
                            .put("lesson", lid).put("subjectId", sid).put("targetDate", date).put("sentDate", ""));
                }

                // Оценки за работы на уроке
                JSONArray wm = l.optJSONArray("workMarks");
                for (int k = 0; wm != null && k < wm.length(); k++) {
                    JSONObject w = wm.optJSONObject(k);
                    if (w == null) continue;
                    String workName = textOf(w, "workName", "name", "workTypeName");
                    String wtId = "wt:" + (workName.isEmpty() ? "Работа" : workName);
                    if (seenWt.put(wtId, true) == null) {
                        wtypes.put(new JSONObject().put("id", wtId).put("name", workName.isEmpty() ? "Работа" : workName));
                    }
                    JSONArray ms = w.optJSONArray("marks");
                    for (int q = 0; ms != null && q < ms.length(); q++) {
                        JSONObject m = ms.optJSONObject(q);
                        if (m == null) continue;
                        String val = textOf(m, "value", "textValue", "mood");
                        if (val.isEmpty()) continue;
                        String mid = Sync.idOf(m, "id");
                        if (mid.isEmpty()) mid = lid + "_m" + k + "_" + q;
                        marks.put(new JSONObject().put("id", mid).put("value", val).put("date", date)
                                .put("lesson", lid).put("workType", wtId));
                    }
                }
            }
            outDays.put(new JSONObject().put("date", date).put("lessons", lessons).put("subjects", subjects)
                    .put("teachers", teachers).put("homeworks", hws).put("marks", marks).put("workTypes", wtypes)
                    .put("dayNote", dayNote(d)));
        }
        return new JSONObject().put("days", outDays).put("source", "web");
    }
}
