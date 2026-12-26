package com.bxdownload.compose;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.bxdownload.cloud.CloudAccounts;
import com.bxdownload.cloud.CloudDrive;

import org.json.JSONArray;

/**
 * 网盘登录页（独立 Activity，不再嵌在 Compose 里）：
 * 与原生 Java 版 LoginActivity 同款实现——原生 Activity + XML 布局里的 WebView，
 * 避免 Compose AndroidView 里 WebView 未 attach 就 loadUrl、带 Referer 头、轮询抢跑等问题。
 *  - 夸克 / 百度 / UC：登录成功后读取 CookieManager 里的登录 cookie 并保存到本机；
 *  - 迅雷网盘：登录态在网页 localStorage 的 credentials_* 里，用 JS 读出并保存。
 */
public class WebLoginActivity extends Activity {

    /** 电脑版 Chrome 的 UA：让网盘网页按电脑版渲染/走电脑版登录流程。 */
    static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    public static final String EXTRA_DRIVE = "drive_id";
    private static final long POLL_MS = 1000;

    /** 允许双指缩放：去掉页面 viewport 里的 user-scalable=no / 小 maximum-scale。 */
    private static final String ZOOM_JS = "(function(){try{"
            + "var ms=document.querySelectorAll('meta[name=viewport]');"
            + "if(!ms.length&&document.head){var m=document.createElement('meta');m.name='viewport';m.content='width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes';document.head.appendChild(m);ms=[m];}"
            + "for(var i=0;i<ms.length;i++){var c=ms[i].getAttribute('content')||'';"
            + "c=c.replace(/user-scalable\\s*=\\s*no/ig,'user-scalable=yes').replace(/maximum-scale\\s*=\\s*[0-9.]+/ig,'maximum-scale=5.0');"
            + "if(c.indexOf('user-scalable')<0){c+=(c?', ':'')+'user-scalable=yes';}"
            + "if(c.indexOf('maximum-scale')<0){c+=(c?', ':'')+'maximum-scale=5.0';}"
            + "ms[i].setAttribute('content',c);}"
            + "document.documentElement.style.touchAction='pan-x pan-y pinch-zoom';"
            + "document.documentElement.style.webkitTextSizeAdjust='100%';"
            + "}catch(e){}})();";

    private static final String CLEAR_LS_JS =
            "(function(){var n=0;try{for(var i=localStorage.length-1;i>=0;i--){var k=localStorage.key(i);"
                    + "if(k&&k.indexOf('credentials')===0){localStorage.removeItem(k);n++;}}}catch(e){}return n;})()";

    private WebView web;
    private CloudDrive drive;
    private TextView tvTitle, tvTip;
    private ProgressBar pb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean finished = false;
    private boolean pendingFinish = false;
    private boolean pollerStarted = false;
    private boolean lsChecked = false;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            if (finished) return;
            final String script = drive.tokenScript();
            if (script == null) {
                String cookie = "";
                try {
                    cookie = CookieManager.getInstance().getCookie(drive.cookieFetchUrl());
                } catch (Throwable ignore) {
                }
                String curUrl = "";
                try {
                    curUrl = web.getUrl();
                } catch (Throwable ignore) {
                }
                if (cookie == null) cookie = "";
                if (!CloudAccounts.hasMarker(drive, cookie) || !drive.readyToSaveCookie(curUrl == null ? "" : curUrl, cookie)) {
                    handleCredential("");
                } else {
                    handleCredential(cookie);
                }
                if (!finished) ui.postDelayed(this, POLL_MS);
            } else {
                try {
                    web.evaluateJavascript(script, new ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                            if (finished) return;
                            handleCredential(drive.parseTokenResult(unquoteJsString(value)));
                            if (!finished) ui.postDelayed(poller, POLL_MS);
                        }
                    });
                } catch (Throwable e) {
                    ui.postDelayed(this, POLL_MS);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CloudAccounts.init(this);
        setContentView(R.layout.activity_login);

        drive = CloudAccounts.byId(getIntent().getStringExtra(EXTRA_DRIVE));
        if (drive == null) {
            finish();
            return;
        }
        tvTitle = findViewById(R.id.tv_login_title);
        tvTip = findViewById(R.id.tv_login_tip);
        pb = findViewById(R.id.pb_login);
        web = findViewById(R.id.web_login);
        web.setBackgroundColor(Color.BLACK);

        tvTitle.setText("登录" + drive.title());
        tvTip.setText("在下面网页里登录你的" + drive.title() + "账号。登录成功后会自动保存账号（只保存在本机），并返回上一页显示你的文件和剩余空间。");

        // 清掉这个网盘之前在 WebView 里的登录 cookie（方便换账号）；只清 WebView 的，已保存账号不会被覆盖。
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(web, true);
            if (drive.tokenScript() == null) {
                String old = CloudAccounts.getCookie(this, drive.id());
                if (!old.isEmpty()) {
                    for (String pair : old.split(";")) {
                        int eq = pair.indexOf('=');
                        if (eq <= 0) continue;
                        String name = pair.substring(0, eq).trim();
                        if (!name.isEmpty()) cm.setCookie(drive.cookieUrl(), name + "=; Max-Age=0; path=/");
                    }
                    cm.flush();
                }
            }
        } catch (Throwable ignore) {
        }

        try {
            WebSettings ws = web.getSettings();
            ws.setJavaScriptEnabled(true);
            ws.setDomStorageEnabled(true);
            ws.setDatabaseEnabled(true);
            ws.setUserAgentString(DESKTOP_UA);
            ws.setUseWideViewPort(true);
            ws.setLoadWithOverviewMode(true);
            ws.setSupportZoom(true);
            ws.setBuiltInZoomControls(true);
            ws.setDisplayZoomControls(false);
            ws.setTextZoom(100);
            ws.setJavaScriptCanOpenWindowsAutomatically(true);
            ws.setLoadsImagesAutomatically(true);
            ws.setBlockNetworkImage(false);
            // 登录页里可能有跨域 iframe（迅雷登录表单在 i.xunlei.com 的 iframe 里），
            // 兼容模式下不拦截子资源的 http 请求；同时 manifest 已开 usesCleartextTraffic。
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        } catch (Throwable ignore) {
        }

        // 及时刷出进度条/隐藏进度条
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (pb != null) pb.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (pb != null) pb.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (pb != null) pb.setVisibility(View.GONE);
                if (finished) return;
                try {
                    web.evaluateJavascript(ZOOM_JS, null);
                } catch (Throwable ignore) {
                }
                if (drive.tokenScript() != null && !lsChecked) {
                    lsChecked = true;
                    try {
                        web.evaluateJavascript(CLEAR_LS_JS, new ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                int n = 0;
                                try {
                                    n = Integer.parseInt(value == null ? "0" : value.trim());
                                } catch (Throwable ignore) {
                                }
                                if (n > 0) {
                                    // 浏览器里还留着旧账号凭据：清掉后重新加载一次登录页
                                    try {
                                        web.reload();
                                    } catch (Throwable ignore) {
                                        startPolling();
                                    }
                                } else {
                                    startPolling();
                                }
                            }
                        });
                    } catch (Throwable e) {
                        startPolling();
                    }
                } else {
                    startPolling();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                try {
                    if (request != null && request.isForMainFrame() && tvTip != null) {
                        tvTip.setText("网页加载失败：" + error.getDescription() + "（错误码 " + error.getErrorCode() + "），请检查网络后重进本页重试。");
                    }
                } catch (Throwable ignore) {
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                try {
                    if (request != null && request.isForMainFrame() && tvTip != null && errorResponse != null) {
                        tvTip.setText("网页返回异常状态码 " + errorResponse.getStatusCode() + "，请稍后重试。");
                    }
                } catch (Throwable ignore) {
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                try {
                    String u = request.getUrl().toString();
                    String low = u.toLowerCase();
                    // 只留在网页里；遇到唤起 App 的自定义协议（如 baiduboxapp://、thunder://）直接拦掉
                    return !(low.startsWith("http://") || low.startsWith("https://"));
                } catch (Throwable e) {
                    return false;
                }
            }
        });

        Button btnClose = findViewById(R.id.btn_login_close);
        Button btnDone = findViewById(R.id.btn_login_done);
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnDone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String script = drive.tokenScript();
                if (script == null) {
                    String cookie = "";
                    try {
                        cookie = CookieManager.getInstance().getCookie(drive.cookieFetchUrl());
                    } catch (Throwable ignore) {
                    }
                    String curUrl = "";
                    try {
                        curUrl = web.getUrl();
                    } catch (Throwable ignore) {
                    }
                    if (cookie != null && CloudAccounts.hasMarker(drive, cookie)
                            && drive.readyToSaveCookie(curUrl == null ? "" : curUrl, cookie)) {
                        finishWithCredential(cookie);
                    } else {
                        toastNotYet();
                    }
                } else {
                    try {
                        web.evaluateJavascript(script, new ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String value) {
                                String cred = drive.parseTokenResult(unquoteJsString(value));
                                if (CloudAccounts.hasMarker(drive, cred)) {
                                    finishWithCredential(cred);
                                } else {
                                    toastNotYet();
                                }
                            }
                        });
                    } catch (Throwable e) {
                        toastNotYet();
                    }
                }
            }
        });

        // 与 Java 版一致：纯 loadUrl，不带额外 Referer 等请求头（带自定义头会让重定向/子资源异常）
        String start = drive.loginUrl();
        try {
            web.loadUrl(start);
        } catch (Throwable e) {
            Toast.makeText(this, "打不开登录网页：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void startPolling() {
        if (finished || pollerStarted) return;
        pollerStarted = true;
        ui.post(poller);
    }

    private void toastNotYet() {
        Toast.makeText(WebLoginActivity.this, "还没检测到登录成功，请先在下面网页里完成登录", Toast.LENGTH_LONG).show();
    }

    /** 连续两次（间隔 1 秒）都检测到有效登录凭据，才认为登录完成。 */
    private void handleCredential(String cred) {
        boolean ok = CloudAccounts.hasMarker(drive, cred);
        if (ok && pendingFinish) {
            finishWithCredential(cred);
            return;
        }
        pendingFinish = ok;
    }

    private static String unquoteJsString(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.isEmpty() || "null".equals(v) || "undefined".equals(v)) return "";
        if (v.startsWith("\"")) {
            try {
                return new JSONArray("[" + v + "]").optString(0, "");
            } catch (Throwable ignore) {
                return v;
            }
        }
        return v;
    }

    private void finishWithCredential(String cred) {
        if (finished) return;
        finished = true;
        ui.removeCallbacks(poller);
        try {
            CloudAccounts.save(this, drive.id(), cred);
            CookieManager.getInstance().flush();
        } catch (Throwable ignore) {
        }
        Toast.makeText(this, drive.title() + " 登录成功，账号已保存到本机", Toast.LENGTH_SHORT).show();
        Intent data = new Intent();
        data.putExtra(EXTRA_DRIVE, drive.id());
        setResult(RESULT_OK, data);
        finish();
    }

    @Override
    protected void onDestroy() {
        finished = true;
        ui.removeCallbacks(poller);
        try {
            if (web != null) {
                web.stopLoading();
                web.destroy();
            }
        } catch (Throwable ignore) {
        }
        super.onDestroy();
    }
}