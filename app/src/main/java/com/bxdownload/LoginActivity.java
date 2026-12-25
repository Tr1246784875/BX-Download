package com.bxdownload;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.bxdownload.cloud.CloudAccounts;
import com.bxdownload.cloud.CloudDrive;

import org.json.JSONArray;

/**
 * 网盘登录页（独立页面，和下载页分开）：
 * 用 WebView 打开网盘的网页版，让用户在网页里正常登录自己的账号。
 *  - 夸克 / 百度 / UC：登录成功后自动读取 CookieManager 里的登录 cookie 并保存到本机；
 *  - 迅雷网盘：登录态在网页 localStorage 的 credentials_* 里（access_token），用 JS 读出并保存。
 * 保存后返回「网盘」页展示文件列表和剩余空间。所有凭据只保存在本机。
 */
public class LoginActivity extends Activity {

    /** 电脑版 Chrome 的 UA：让网盘网页按电脑版渲染/走电脑版登录流程。 */
    static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    public static final String EXTRA_DRIVE = "drive_id";
    private static final long POLL_MS = 1000;
    /** 清掉迅雷网页 localStorage 里旧的 credentials*（方便换账号），返回清掉的个数。 */
    /** v4.7：强制开启网页缩放——去掉页面 viewport 里的 user-scalable=no / 小 maximum-scale，允许双指放大到 5 倍。 */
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
                    // v4.8：百度等网盘要等页面真正进到「网盘主页面」后读到的 cookie 才完整（带 STOKEN 等）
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
        tvTitle = findViewById(R.id.tv_login_title);
        tvTip = findViewById(R.id.tv_login_tip);
        web = findViewById(R.id.web_login);

        tvTitle.setText("登录" + drive.title());
        tvTip.setText("在下面网页里登录你的" + drive.title() + "账号。登录成功后会自动保存账号（只保存在本机），并返回上一页显示你的文件和剩余空间。");

        // 清掉这个网盘之前在 WebView 里的登录状态，保证看到的是“登录页”（方便换账号）。
        // 注意：只是清 WebView 的，本机已保存的账号在真正登录成功前不会被覆盖。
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
            // v4.0：登录页统一用「电脑版网页」打开（电脑版 UA + 宽视口 + 整页缩放），
            // 手机版网页常出现验证码/接口不兼容问题；允许双指缩放方便点按钮。
            ws.setUserAgentString(DESKTOP_UA);
            ws.setUseWideViewPort(true);
            ws.setLoadWithOverviewMode(true);
            ws.setSupportZoom(true);
            ws.setBuiltInZoomControls(true);
            ws.setDisplayZoomControls(false);
            ws.setTextZoom(100);
            ws.setJavaScriptCanOpenWindowsAutomatically(true);
        } catch (Throwable ignore) {
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (finished) return;
                // v4.7：每次页面加载完都强制允许缩放（去掉网页自带的 user-scalable=no 限制）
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
                                    // 说明浏览器里还留着旧账号的登录凭据：清掉后重新加载一次登录页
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
        Toast.makeText(LoginActivity.this, "还没检测到登录成功，请先在下面网页里完成登录", Toast.LENGTH_LONG).show();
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

    /** evaluateJavascript 的返回值是 JS 结果的 JSON 序列化：字符串会带双引号和转义，这里还原成原文。 */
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