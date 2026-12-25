package com.dnevnikplus.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Клиент api.dnevnik.ru. Главные меры против "не читает токен / не грузит":
 *  - токен чистится от мусора (URL, Bearer, кавычки, JSON, пробелы);
 *  - токен отправляется заголовком Access-Token, а при 401 повторно через ?access_token=;
 *  - таймауты, 4 попытки с нарастающей паузой для сетевых ошибок, 429 и 5xx.
 */
public class Api {
    public static final String BASE = "https://api.dnevnik.ru/v2/";
    private static final String OAUTH = "https://login.dnevnik.ru/oauth2?response_type=token&client_id=";
    private static final String CID_NEW = "b8006d75-70a9-4291-885c-13d8511bb2ae";
    private static final String CID_OLD = "bb97b3e445a340b9b9cab4b9ea0dbd6f";

    /**
     * Дневник.ру урезает права сторонних client_id и на лишнее право отвечает
     * «приложение запросило не разрешенные для него права доступа».
     * Поэтому при входе перебираем известные рабочие пары client_id + scope
     * (из открытых клиентов Дневник.ру), а сработавший вариант запоминаем.
     */
    public static final String[] LOGIN_URLS = {
            OAUTH + CID_NEW + "&scope=CommonInfo,EducationalInfo",
            // «дробные» права, которые используют новые клиенты Дневник.ру
            OAUTH + CID_NEW + "&scope=Avatar,FullName,Schools,EduGroups,Lessons,Marks,Relatives,Roles",
            // без списка прав — сервер выдаёт те, что разрешены этому client_id
            OAUTH + CID_NEW,
            OAUTH + CID_OLD + "&scope=CommonInfo,ContactInfo,FriendsAndRelatives,EducationalInfo",
            OAUTH + CID_OLD + "&scope=CommonInfo,EducationalInfo",
            OAUTH + CID_NEW + "&scope=EducationalInfo",
            OAUTH + CID_NEW + "&scope=CommonInfo",
    };
    public static final String LOGIN_URL = LOGIN_URLS[0];

    /** Ключи настроек собственного (зарегистрированного у Дневник.ру) приложения. */
    public static final String OWN_CID = "ownClientId";
    public static final String OWN_SCOPE = "ownScope";
    public static final String OWN_REDIRECT = "ownRedirectUri";

    /**
     * Варианты входа с учётом собственного client_id: если он задан в приложении,
     * он идёт первым (и единственным — чужие client_id тогда не нужны).
     */
    public static String[] loginUrls(android.content.Context c) {
        String cid = Store.get(c, OWN_CID).trim();
        if (cid.isEmpty()) return LOGIN_URLS;
        String scope = Store.get(c, OWN_SCOPE).trim();
        if (scope.isEmpty()) scope = "CommonInfo,EducationalInfo";
        String url = OAUTH + enc(cid) + "&scope=" + enc(scope).replace("%2C", ",");
        String redirect = Store.get(c, OWN_REDIRECT).trim();
        if (!redirect.isEmpty()) url += "&redirect_uri=" + enc(redirect);
        return new String[]{url};
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public static class AuthException extends Exception {
        public AuthException(String m) {
            super(m);
        }
    }

    public static class HttpException extends Exception {
        public final int code;

        public HttpException(int code, String m) {
            super(m);
            this.code = code;
        }
    }

    /** Достаёт токен из чего угодно: ссылки с #access_token=..., JSON, "Bearer xxx", просто текста. */
    public static String extractToken(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        Matcher m = Pattern.compile("(?:access_token|accessToken|token)[\"']?\\s*[=:]\\s*[\"']?([A-Za-z0-9._~+/%\\-]+)")
                .matcher(s);
        if (m.find()) s = m.group(1);
        s = s.replaceAll("(?i)^bearer\\s+", "");
        s = s.replaceAll("[\"'\\s]", "");
        try {
            if (s.contains("%")) s = URLDecoder.decode(s, "UTF-8");
        } catch (Exception ignored) {
        }
        return s;
    }

    public static String get(String path, String token) throws Exception {
        Exception last = null;
        boolean useQuery = false;
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                return once(path, token, useQuery);
            } catch (AuthException e) {
                if (!useQuery) {
                    useQuery = true; // второй способ передачи токена
                    last = e;
                    continue;
                }
                throw e;
            } catch (HttpException e) {
                last = e;
                if (e.code == 429 || e.code >= 500) {
                    sleep(900L * (attempt + 1));
                    continue;
                }
                throw e;
            } catch (IOException e) {
                last = e;
                sleep(800L * (attempt + 1));
            }
        }
        throw last != null ? last : new IOException("Нет ответа от сервера");
    }

    private static String once(String path, String token, boolean useQuery) throws Exception {
        String url = BASE + path;
        if (useQuery) {
            url += (url.contains("?") ? "&" : "?") + "access_token=" + URLEncoder.encode(token, "UTF-8");
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(25000);
            c.setRequestMethod("GET");
            c.setRequestProperty("Access-Token", token);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "DnevnikPlus/1.0 (Android)");
            int code = c.getResponseCode();
            String body = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 200 && code < 300) return body;
            String low = body.toLowerCase();
            if (code == 401 || low.contains("invalidtoken") || low.contains("tokenrequired")) {
                throw new AuthException("HTTP " + code + " " + cut(body));
            }
            throw new HttpException(code, "HTTP " + code + " " + cut(body));
        } finally {
            c.disconnect();
        }
    }

    private static String cut(String s) {
        if (s == null) return "";
        return s.length() > 160 ? s.substring(0, 160) : s;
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

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
