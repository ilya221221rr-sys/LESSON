package com.dnevnikplus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Вход через официальную страницу login.dnevnik.ru прямо в приложении.
 * Токен перехватывается из редиректа (#access_token=...), поэтому ничего копировать не нужно.
 * Работают логин/пароль, капча и вход через Госуслуги. Есть запасной ручной ввод токена.
 */
public class LoginActivity extends Activity {
    private WebView web;
    private ProgressBar bar;
    private TextView status;
    private boolean done = false;
    private int loginVariant = 0;
    private int triedVariants = 0;
    private static final String VARIANT_KEY = "loginVariant";
    private String[] urls;
    /** true — обычный вход на сайт (cookie), false — OAuth-вход для API. */
    private boolean webMode = true;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG1);
        getWindow().setNavigationBarColor(Ui.BG2);

        LinearLayout root = Ui.vbox(this);
        root.setBackground(Ui.bgGradient());

        LinearLayout top = Ui.hbox(this);
        int p = Ui.dp(this, 14);
        top.setPadding(p, p, p, p);
        TextView title = Ui.tv(this, "Вход в Дневник.ру", 18, Ui.TEXT, true);
        top.addView(title, Ui.weight(1));
        TextView paste = Ui.chip(this, "Вставить токен", Ui.CARD2, Ui.TEXT);
        paste.setOnClickListener(v -> askToken());
        TextView other = Ui.chip(this, "Другой вариант", Ui.CARD2, Ui.TEXT);
        other.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Вариант входа")
                .setItems(new CharSequence[]{"Вход через сайт (можно через Госуслуги)",
                        "Вход через API: следующий вариант", "Свой client_id…"}, (d, w) -> {
                    if (w == 0) loadWeb();
                    else if (w == 1) loadVariant(webMode ? loginVariant : loginVariant + 1, "Вход через API");
                    else askOwnClient();
                }).show());
        top.addView(other);
        top.addView(paste);
        root.addView(top);

        status = Ui.tv(this, "Войдите как обычно — приложение само получит токен", 12, Ui.MUTED, false);
        status.setPadding(p, 0, p, Ui.dp(this, 8));
        root.addView(status);

        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        frame.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 3), Gravity.TOP);
        frame.addView(bar, bl);
        root.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportMultipleWindows(false);

        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                bar.setProgress(newProgress);
                bar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                return check(request.getUrl().toString());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                check(url);
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (webMode) checkWeb(view, url, false);
                else check(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (webMode) {
                    checkWeb(view, url, true);
                    return;
                }
                if (check(url)) return;
                // Ошибка в редиректе (error=invalid_scope / unauthorized_client / access_denied …)
                if (url != null && url.contains("error=") && !url.contains("access_denied")) {
                    tryNextScopes();
                    return;
                }
                // Страница «Приложение запросило не разрешенные для него права доступа» —
                // пишется и слитно, и раздельно, поэтому ищем по регулярке.
                if (url != null && url.contains("dnevnik.ru")) {
                    view.evaluateJavascript("(function(){if(document.querySelector('input[type=password]'))return 'login';"
                            + "var t=(document.body&&document.body.innerText||'').toLowerCase();"
                            + "return /не\\s*разреш[её]нн|запросило.{0,40}прав|не\\s*авторизован|unauthori[sz]ed|invalid_scope|invalid_client/.test(t)"
                            + "?'bad_scope':'ok';})()", r -> {
                        if (r != null && r.contains("bad_scope")) tryNextScopes();
                    });
                }
                // Если сессия уже есть, но нужно подтвердить доступ — нажимаем "Разрешить" сами
                if (url != null && url.contains("login.dnevnik.ru/oauth2")) {
                    view.evaluateJavascript("(function(){if(document.querySelector('input[type=password]'))return 'login';"
                            + "var e=document.querySelectorAll('button,input[type=submit],a');"
                            + "for(var i=0;i<e.length;i++){var t=((e[i].innerText||e[i].value)||'').toLowerCase();"
                            + "if(t.indexOf('разрешить')>=0||t.indexOf('allow')>=0){e[i].click();return 'clicked';}}"
                            + "return 'none';})()", null);
                }
            }
        });
        urls = Api.loginUrls(this);
        int saved = (int) Store.getLong(this, VARIANT_KEY);
        loginVariant = (saved >= 0 && saved < urls.length) ? saved : 0;
        if (urls.length == 1) {
            // Есть свой client_id — входим через API
            webMode = false;
            status.setText("Вход через ваше приложение (свой client_id)");
            web.loadUrl(urls[loginVariant]);
        } else {
            loadWeb();
        }
    }

    /** Обычный вход на сайт dnevnik.ru: данные потом берутся с сайта по cookie-сессии. */
    private void loadWeb() {
        if (done) return;
        webMode = true;
        status.setText("Войдите на сайте Дневник.ру как обычно — можно через Госуслуги. "
                + "Данные будут браться прямо с сайта.");
        web.loadUrl(WebSync.LOGIN_URL);
    }

    /** Пользователь вошёл на сайт: мы на dnevnik.ru (не на странице входа) и есть cookie сессии. */
    private void checkWeb(WebView view, String url, boolean pageLoaded) {
        if (done || url == null) return;
        String host;
        try {
            host = Uri.parse(url).getHost();
        } catch (Exception e) {
            return;
        }
        if (host == null) return;
        host = host.toLowerCase();
        if (pageLoaded && host.startsWith("login.")) {
            // Отмечаем «Запомнить меня», чтобы сайт дольше не просил входить заново
            view.evaluateJavascript("(function(){var n=0;document.querySelectorAll('input[type=checkbox]').forEach(function(c){"
                    + "var t=((c.closest('label')||c.parentElement||{}).textContent||'')+' '+(c.name||'')+' '+(c.id||'');"
                    + "if(/запомн|remember/i.test(t)&&!c.checked){c.click();n++;}});return n;})()", null);
        }
        if (!host.endsWith("dnevnik.ru") || host.startsWith("login.")) return;
        if (WebSync.hasSession()) {
            finishWeb();
            return;
        }
        if (!pageLoaded) return;
        // Запасная проверка, если cookie называется иначе: страница сайта без формы входа
        view.evaluateJavascript("(function(){var h=document.documentElement.innerHTML;"
                + "if(document.querySelector('input[type=password]'))return 'no';"
                + "return (/\"isAuthenticated\"\\s*:\\s*true/.test(h)||document.querySelector('a[href*=logout]'))?'yes':'no';})()",
                r -> {
                    if (r != null && r.contains("yes")) finishWeb();
                });
    }

    private void finishWeb() {
        if (done) return;
        done = true;
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        try {
            Store.put(this, "webUA", web.getSettings().getUserAgentString());
        } catch (Exception ignored) {
        }
        WebSync.startSession(this);
        NotificationHelper.resetBaseline(this);
        setResult(RESULT_OK);
        Toast.makeText(this, "Вход на сайт выполнен ✓", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void loadVariant(int idx, String msg) {
        if (done) return;
        webMode = false;
        loginVariant = ((idx % urls.length) + urls.length) % urls.length;
        status.setText(msg + " (" + (loginVariant + 1) + " из " + urls.length + ")…");
        web.loadUrl(urls[loginVariant]);
    }

    /** Сервер отклонил текущий client_id/набор прав — пробуем следующий вариант. */
    private void tryNextScopes() {
        if (done) return;
        triedVariants++;
        if (triedVariants >= urls.length) {
            status.setText("Дневник.ру отклонил все варианты входа. Войдите на сайте и нажмите «Вставить токен».");
            return;
        }
        loadVariant(loginVariant + 1, "Дневник.ру отклонил права, пробуем другой вариант");
    }

    private boolean check(String url) {
        if (done || url == null) return done;
        if (url.contains("access_token=") || url.contains("accessToken=")) {
            String tok = Api.extractToken(Uri.decode(url.substring(Math.max(url.indexOf("access_token"), 0))));
            if (tok.length() > 8) {
                finishWithToken(tok);
                return true;
            }
        }
        return false;
    }

    private void finishWithToken(String tok) {
        if (done) return;
        done = true;
        Store.putLong(this, VARIANT_KEY, loginVariant); // запоминаем рабочий вариант входа
        Store.setToken(this, tok);
        NotificationHelper.resetBaseline(this);
        Store.put(this, "personId", "");
        Store.put(this, "gids", "");
        setResult(RESULT_OK);
        Toast.makeText(this, "Вход выполнен ✓", Toast.LENGTH_SHORT).show();
        finish();
    }

    /** Ввод client_id, выданного Дневник.ру после регистрации своего приложения. */
    private void askOwnClient() {
        LinearLayout box = Ui.vbox(this);
        int p = Ui.dp(this, 16);
        box.setPadding(p, Ui.dp(this, 8), p, 0);
        EditText cid = new EditText(this);
        cid.setHint("client_id (выдаёт Дневник.ру)");
        cid.setSingleLine(true);
        cid.setText(Store.get(this, Api.OWN_CID));
        EditText scope = new EditText(this);
        scope.setHint("права, по умолчанию CommonInfo,EducationalInfo");
        scope.setSingleLine(true);
        scope.setText(Store.get(this, Api.OWN_SCOPE));
        EditText redirect = new EditText(this);
        redirect.setHint("redirect_uri, если указывали при регистрации");
        redirect.setSingleLine(true);
        redirect.setText(Store.get(this, Api.OWN_REDIRECT));
        box.addView(cid);
        box.addView(scope);
        box.addView(redirect);
        new AlertDialog.Builder(this)
                .setTitle("Свой client_id")
                .setMessage("Оставьте client_id пустым, чтобы вернуться к стандартным вариантам входа.")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    Store.put(this, Api.OWN_CID, cid.getText().toString().trim());
                    Store.put(this, Api.OWN_SCOPE, scope.getText().toString().trim());
                    Store.put(this, Api.OWN_REDIRECT, redirect.getText().toString().trim());
                    Store.putLong(this, VARIANT_KEY, 0);
                    urls = Api.loginUrls(this);
                    triedVariants = 0;
                    if (urls.length == 1) loadVariant(0, "Вход через ваш client_id");
                    else loadWeb();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void askToken() {
        EditText et = new EditText(this);
        et.setHint("Токен или ссылка с access_token=…");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setMinLines(3);
        new AlertDialog.Builder(this)
                .setTitle("Вставьте токен")
                .setMessage("Подойдёт сам токен, ссылка после входа или любой текст, в котором он есть.")
                .setView(et)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String tok = Api.extractToken(et.getText().toString());
                    if (tok.length() < 8) {
                        Toast.makeText(this, "Токен не распознан", Toast.LENGTH_LONG).show();
                    } else finishWithToken(tok);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else {
            setResult(RESULT_CANCELED);
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
