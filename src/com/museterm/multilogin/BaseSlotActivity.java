package com.museterm.multilogin;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Isolated Muse AI browser session running inside its own Android process
 * (:slot_N). MuseTermApp.onCreate() binds WebView.setDataDirectorySuffix("slot_N")
 * before this activity starts, guaranteeing 100% separate cookies, DOM storage,
 * IndexedDB, service workers, and login sessions per account.
 */
public abstract class BaseSlotActivity extends Activity {

    public static final String EXTRA_ACCOUNT_NAME = "account_name";
    public static final String EXTRA_ACCOUNT_COLOR = "account_color";

    private static final String START_URL = "https://muse.ai/";
    private static final int FILE_CHOOSER_REQ = 4101;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private int slot;
    private String accountName;
    private int accentColor;
    private WebView webView;
    private FrameLayout webContainer;
    private ProgressBar progressBar;
    private View errorOverlay;
    private TextView errorMsg;
    private TextView statusPill;
    private ValueCallback<Uri[]> fileCallback;
    private boolean checkingToken = false;

    private final Runnable periodicCheck = new Runnable() {
        @Override
        public void run() {
            checkLoginState();
            ui.postDelayed(this, 30000L);
        }
    };

    protected abstract int slotNumber();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        slot = slotNumber();
        Models.Account acc = AppStore.findBySlot(this, slot);
        String intentName = getIntent() != null ? getIntent().getStringExtra(EXTRA_ACCOUNT_NAME) : null;
        String intentColor = getIntent() != null ? getIntent().getStringExtra(EXTRA_ACCOUNT_COLOR) : null;
        accountName = (intentName != null && !intentName.isEmpty())
                ? intentName
                : (acc != null ? acc.name : "Slot " + slot);
        String hex = (intentColor != null && !intentColor.isEmpty())
                ? intentColor
                : (acc != null ? acc.colorHex : Models.defaultColorForSlot(slot));
        accentColor = TermTheme.parseColorSafe(hex, TermTheme.ANSI_GREEN);

        getWindow().setStatusBarColor(TermTheme.BG_TITLEBAR);
        getWindow().setNavigationBarColor(TermTheme.BG_WINDOW);

        buildUi();
        loadSession();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TermTheme.BG_WINDOW);

        // Right action: Token scan button + Hub switcher
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.CENTER_VERTICAL);

        TextView tokenBtn = TermWidgets.chip(this, "TOK", TermTheme.ANSI_YELLOW,
                Color.parseColor("#2A2410"), TermTheme.ANSI_YELLOW);
        tokenBtn.setOnClickListener(v -> scanTokenFromCurrentPage());
        right.addView(tokenBtn);
        right.addView(TermWidgets.spacerW(this, 6));

        TextView hubBtn = TermWidgets.chip(this, "HUB", TermTheme.ANSI_CYAN,
                Color.parseColor("#11252C"), TermTheme.ANSI_CYAN);
        hubBtn.setOnClickListener(v -> returnToHub());
        right.addView(hubBtn);

        String title = String.format("slot-%02d — %s — muse.ai", slot, accountName);
        LinearLayout titleBar = TermWidgets.makeTitleBar(
                this,
                title,
                this::closeAndFinish,   // Red: close session
                this::returnToHub,      // Yellow: minimize back to Hub
                () -> {                 // Green: reload
                    errorOverlay.setVisibility(View.GONE);
                    webView.reload();
                },
                right
        );
        root.addView(titleBar);
        root.addView(TermWidgets.divider(this));

        // Slim Terminal status bar
        LinearLayout subBar = new LinearLayout(this);
        subBar.setOrientation(LinearLayout.HORIZONTAL);
        subBar.setGravity(Gravity.CENTER_VERTICAL);
        subBar.setBackgroundColor(TermTheme.BG_CANVAS);
        subBar.setPadding(TermTheme.dp(this, 10), TermTheme.dp(this, 5),
                TermTheme.dp(this, 10), TermTheme.dp(this, 5));

        View dot = new View(this);
        dot.setBackground(TermTheme.circle(accentColor, 0, 0));
        subBar.addView(dot, new LinearLayout.LayoutParams(
                TermTheme.dp(this, 8), TermTheme.dp(this, 8)));
        subBar.addView(TermWidgets.spacerW(this, 6));

        TextView procInfo = TermTheme.mono(this, "pid:" + android.os.Process.myPid()
                + " profile:slot_" + slot, 10f, TermTheme.TEXT_MUTED, false);
        subBar.addView(procInfo, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusPill = TermWidgets.chip(this, "INIT", TermTheme.TEXT_SECONDARY,
                TermTheme.BG_ELEVATED, TermTheme.BORDER);
        subBar.addView(statusPill);
        subBar.addView(TermWidgets.spacerW(this, 6));

        TextView usageBtn = TermTheme.mono(this, "quota", 10.5f, TermTheme.ANSI_BLUE, true);
        usageBtn.setOnClickListener(v -> {
            webView.loadUrl("https://muse.ai/subscriptions");
            Toast.makeText(this, "Membuka halaman penggunaan — tekan TOK setelah termuat.",
                    Toast.LENGTH_SHORT).show();
        });
        subBar.addView(usageBtn);

        root.addView(subBar);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressDrawable(TermTheme.box(this, accentColor, 0, 0));
        progressBar.setBackgroundColor(TermTheme.BG_CANVAS);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, TermTheme.dp(this, 2)));

        webContainer = new FrameLayout(this);
        webView = new WebView(this);
        configureWebView(webView);
        webView.setWebViewClient(new SlotWebViewClient());
        webView.setWebChromeClient(new SlotWebChromeClient());
        webView.setDownloadListener(new SlotDownloadListener());
        webContainer.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        errorOverlay = buildErrorOverlay();
        errorOverlay.setVisibility(View.GONE);
        webContainer.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(webContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private View buildErrorOverlay() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setGravity(Gravity.CENTER);
        ll.setBackgroundColor(TermTheme.BG_WINDOW);
        ll.setPadding(TermTheme.dp(this, 24), TermTheme.dp(this, 24),
                TermTheme.dp(this, 24), TermTheme.dp(this, 24));

        TextView head = TermTheme.mono(this, "[ERR] connection_failed", 15f,
                TermTheme.ANSI_RED, true);
        ll.addView(head);
        ll.addView(TermWidgets.spacerH(this, 10));

        errorMsg = TermTheme.mono(this, "", 12f, TermTheme.TEXT_SECONDARY, false);
        errorMsg.setGravity(Gravity.CENTER);
        ll.addView(errorMsg);
        ll.addView(TermWidgets.spacerH(this, 16));

        TextView retry = TermWidgets.button(this, "$ retry --reload",
                TermTheme.BG_WINDOW, TermTheme.ANSI_GREEN, TermTheme.ANSI_GREEN);
        retry.setOnClickListener(v -> {
            errorOverlay.setVisibility(View.GONE);
            webView.loadUrl(START_URL);
        });
        ll.addView(retry);
        return ll;
    }

    private void configureWebView(WebView view) {
        WebSettings s = view.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        String ua = s.getUserAgentString();
        if (ua != null) {
            s.setUserAgentString(ua.replace("; wv", ""));
        }

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(view, true);
        view.setBackgroundColor(TermTheme.BG_WINDOW);
    }

    private void loadSession() {
        Models.SlotStatus existing = AppStore.loadSlotStatus(this, slot);
        updateStatusBadge(existing.loginState);
        webView.loadUrl(START_URL);
    }

    private void updateStatusBadge(String state) {
        if (statusPill == null) {
            return;
        }
        if ("in".equals(state)) {
            statusPill.setText("ONLINE");
            statusPill.setTextColor(TermTheme.ANSI_GREEN);
            statusPill.setBackground(TermTheme.box(this,
                    Color.parseColor("#112A16"), TermTheme.ANSI_GREEN, 4));
        } else if ("out".equals(state)) {
            statusPill.setText("LOGOUT");
            statusPill.setTextColor(TermTheme.ANSI_RED);
            statusPill.setBackground(TermTheme.box(this,
                    Color.parseColor("#2E1414"), TermTheme.ANSI_RED, 4));
        } else {
            statusPill.setText("CHECK");
            statusPill.setTextColor(TermTheme.ANSI_YELLOW);
            statusPill.setBackground(TermTheme.box(this,
                    Color.parseColor("#2A2410"), TermTheme.ANSI_YELLOW, 4));
        }
    }

    private void checkLoginState() {
        if (webView == null) {
            return;
        }
        String js = "(function(){try{"
                + "var t=(document.body?document.body.innerText:'')||'';"
                + "var path=location.pathname||'';"
                + "var loginUrl=/login|auth|sign-?in/i.test(path);"
                + "var pw=!!document.querySelector('input[type=password]');"
                + "var loginText=/Nomor ponsel atau email|Masuk dengan|Log in|Sign in/.test(t);"
                + "var composer=!!document.querySelector('textarea,[contenteditable=true]');"
                + "var newChat=/Obrolan baru|New chat|Percakapan baru/.test(t);"
                + "var name='';"
                + "var cands=document.querySelectorAll('button[aria-label],img[alt],[data-testid]');"
                + "for(var i=0;i<cands.length;i++){var el=cands[i];"
                + "var label=(el.getAttribute('aria-label')||el.getAttribute('alt')||'').trim();"
                + "if(label&&label.length>=2&&label.length<=40"
                + "&&!/muse|menu|pengaturan|settings|obrolan|chat|kirim|send|baru|new|tutup|close|cari|search|telusuri/i.test(label))"
                + "{name=label;break;}}"
                + "return JSON.stringify({url:location.href,loginUrl:loginUrl,pw:pw,"
                + "loginText:loginText,composer:composer,newChat:newChat,name:name});"
                + "}catch(e){return '{}';}})()";
        webView.evaluateJavascript(js, raw -> {
            try {
                JSONObject json = new JSONObject(unquoteJs(raw));
                boolean loginPage = json.optBoolean("loginUrl")
                        || json.optBoolean("pw")
                        || (json.optBoolean("loginText") && !json.optBoolean("composer"));
                boolean loggedIn = !loginPage
                        && (json.optBoolean("composer") || json.optBoolean("newChat"));
                Models.SlotStatus st = AppStore.loadSlotStatus(this, slot);
                st.slot = slot;
                st.lastUrl = json.optString("url", st.lastUrl);
                if (loggedIn) {
                    st.loginState = "in";
                    if (st.loginStartMs <= 0L) {
                        st.loginStartMs = System.currentTimeMillis();
                    }
                    String n = json.optString("name", "").trim();
                    if (!n.isEmpty()) {
                        st.detectedName = n;
                    }
                } else if (loginPage) {
                    st.loginState = "out";
                    st.loginStartMs = 0L;
                }
                AppStore.saveSlotStatus(this, st);
                updateStatusBadge(st.loginState);
            } catch (Exception ignored) {
            }
        });
    }

    private void scanTokenFromCurrentPage() {
        if (webView == null || checkingToken) {
            return;
        }
        checkingToken = true;
        String js = "(function(){try{"
                + "var dialog=document.querySelector(\"[role='dialog'],[aria-modal='true']\");"
                + "var src=dialog||document.body;"
                + "var text=(src&&(src.innerText||src.textContent))||'';"
                + "var meters=[];"
                + "src.querySelectorAll(\"[role='progressbar'],[role='meter'],progress,meter\").forEach(function(el){"
                + "if(meters.length>=10)return;"
                + "var ctx=[el.getAttribute('aria-label')||''];"
                + "var p=el.parentElement;if(p)ctx.push((p.innerText||p.textContent||'').slice(0,180));"
                + "meters.push((el.getAttribute('aria-valuenow')||el.value||'')+'|'"
                + "+(el.getAttribute('aria-valuemin')||el.min||'0')+'|'"
                + "+(el.getAttribute('aria-valuemax')||el.max||'100')+'|'+ctx.join(' '));});"
                + "return JSON.stringify({text:text.slice(0,12000),meters:meters.join('\\n')});"
                + "}catch(e){return '{}';}})()";
        webView.evaluateJavascript(js, raw -> {
            checkingToken = false;
            try {
                JSONObject o = new JSONObject(unquoteJs(raw));
                TokenTextParser.Result res = TokenTextParser.parse(
                        o.optString("text", ""), o.optString("meters", ""));
                if (res == null) {
                    Toast.makeText(this,
                            "Kuota belum terbaca. Buka Pengaturan -> Penggunaan atau tekan 'quota'.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Models.SlotStatus st = AppStore.loadSlotStatus(this, slot);
                st.slot = slot;
                st.tokenPlan = res.plan;
                st.tokenPct = res.pct;
                st.tokenReset = res.reset;
                st.tokenAddPct = res.addPct;
                st.tokenAddLeft = res.addLeft;
                st.tokenUpdatedAt = System.currentTimeMillis();
                AppStore.saveSlotStatus(this, st);
                String summary = (res.plan.isEmpty() ? "" : res.plan + " ")
                        + (res.pct.isEmpty() ? "" : res.pct + "% terpakai");
                Toast.makeText(this, "Token tersimpan: " + summary.trim(), Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Gagal membaca kuota token.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static String unquoteJs(String value) {
        if (value == null || "null".equals(value)) {
            return "{}";
        }
        try {
            return new JSONObject("{\"v\":" + value + "}").optString("v", "{}");
        } catch (Exception e) {
            return "{}";
        }
    }

    private void returnToHub() {
        CookieManager.getInstance().flush();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
    }

    private void closeAndFinish() {
        CookieManager.getInstance().flush();
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        ui.postDelayed(periodicCheck, 2000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(periodicCheck);
        if (webView != null) {
            webView.onPause();
        }
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (webView != null) {
            webContainer.removeView(webView);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    @Override
    @Deprecated
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            returnToHub();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_CHOOSER_REQ || fileCallback == null) {
            return;
        }
        Uri[] results = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                results = new Uri[count];
                for (int i = 0; i < count; i++) {
                    results[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(results);
        fileCallback = null;
    }

    private class SlotWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            String scheme = url.getScheme();
            if ("http".equals(scheme) || "https".equals(scheme)) {
                return false;
            }
            try {
                Intent intent = "intent".equals(scheme)
                        ? Intent.parseUri(url.toString(), Intent.URI_INTENT_SCHEME)
                        : new Intent(Intent.ACTION_VIEW, url);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(BaseSlotActivity.this,
                        "Tidak ada aplikasi untuk tautan ini.", Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            ui.postDelayed(() -> checkLoginState(), 1400L);
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            showError("Koneksi tidak aman (sertifikat SSL ditolak).");
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            super.onReceivedError(view, request, error);
            if (request.isForMainFrame()) {
                showError("Tidak dapat memuat muse.ai.\nPeriksa koneksi internet Anda.");
            }
        }

        private void showError(String msg) {
            runOnUiThread(() -> {
                errorMsg.setText(msg);
                errorOverlay.setVisibility(View.VISIBLE);
            });
        }
    }

    private class SlotWebChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progressBar.setProgress(newProgress);
            progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(null);
            }
            fileCallback = cb;
            Intent intent = params.createIntent();
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                startActivityForResult(intent, FILE_CHOOSER_REQ);
            } catch (Exception e) {
                fileCallback = null;
                return false;
            }
            return true;
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            request.deny();
        }

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog,
                                      boolean isUserGesture, android.os.Message resultMsg) {
            final WebView popup = new WebView(BaseSlotActivity.this);
            configureWebView(popup);
            popup.setWebViewClient(new SlotWebViewClient());
            popup.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onCloseWindow(WebView window) {
                    closePopup(popup);
                }
            });

            FrameLayout wrap = new FrameLayout(BaseSlotActivity.this);
            wrap.setBackgroundColor(TermTheme.BG_WINDOW);
            wrap.addView(popup, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView close = TermWidgets.chip(BaseSlotActivity.this, "X CLOSE",
                    TermTheme.ANSI_RED, Color.parseColor("#2E1414"), TermTheme.ANSI_RED);
            FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.gravity = Gravity.TOP | Gravity.END;
            cp.topMargin = TermTheme.dp(BaseSlotActivity.this, 10);
            cp.rightMargin = TermTheme.dp(BaseSlotActivity.this, 10);
            wrap.addView(close, cp);
            close.setOnClickListener(v -> closePopup(popup));

            webContainer.addView(wrap, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(popup);
            resultMsg.sendToTarget();
            return true;
        }

        private void closePopup(WebView popup) {
            ViewGroup wrap = (ViewGroup) popup.getParent();
            if (wrap != null && wrap.getParent() instanceof ViewGroup) {
                ((ViewGroup) wrap.getParent()).removeView(wrap);
            }
            popup.destroy();
            CookieManager.getInstance().flush();
        }
    }

    private class SlotDownloadListener implements DownloadListener {
        @Override
        public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                    String mimeType, long contentLength) {
            try {
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                String cookies = CookieManager.getInstance().getCookie(url);
                if (cookies != null) {
                    req.addRequestHeader("Cookie", cookies);
                }
                if (userAgent != null) {
                    req.addRequestHeader("User-Agent", userAgent);
                }
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                req.setTitle(fileName);
                req.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) {
                    dm.enqueue(req);
                    Toast.makeText(BaseSlotActivity.this,
                            "Mengunduh " + fileName + "…", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(BaseSlotActivity.this,
                        "Unduhan gagal dimulai.", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
