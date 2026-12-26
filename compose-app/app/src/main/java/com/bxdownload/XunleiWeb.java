package com.bxdownload;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.bxdownload.cloud.CloudAccounts;
import com.bxdownload.cloud.CloudHttp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 迅雷网盘「网页组件桥」（v3.2）：
 *
 * 迅雷 drive/v1 接口要求 Authorization: Bearer <access_token> + x-captcha-token（风控令牌）+ x-device-id + x-client-id。
 * 其中 x-captcha-token 要用迅雷网页的签名算法向 xluser-ssl.xunlei.com/v1/shield/captcha/init 申请，算法在网页代码里。
 *
 * 做法：App 里放一个 2×2 像素的隐藏 WebView 打开 pan.xunlei.com（和登录页共用登录态），在页面里：
 *   1) 通过 webpackJsonp 拿到页面自己的 webpack require，按导出名特征找到迅雷的接口模块（导出 preloadCaptchaRuntime /
 *      getCaptchaClient 的模块），调用它的默认导出发请求；
 *   2) 在页面里劫持 window.fetch：当它给 api-pan.xunlei.com/drive/v1 的请求算好请求头（含 Authorization 与
 *      x-captcha-token 等）时，把「URL + 方法 + 请求头」整体截获下来，不让 WebView 自己发（WebView 里跨域 fetch 常被拦），
 *      改由 App 原生 HttpURLConnection（CloudHttp）带同样的请求头去请求——原生请求不受浏览器 CORS 限制；
 *   3) 如果截获失败（页面自己用别的网络方式或提前报错），退回到让页面自己 fetch 的原路径取结果。
 *
 * 所有公开方法都是阻塞的，必须在后台线程调用；内部把 JS 执行 post 到主线程。
 */
public final class XunleiWeb {
    private static final String HOME = "https://pan.xunlei.com/";
    private static final String API_BASE = "https://api-pan.xunlei.com/drive/v1";
    private static final long PAGE_TIMEOUT_MS = 60000L;
    private static final long CALL_TIMEOUT_MS = 35000L;

    private static final Object LOCK = new Object();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private static WeakReference<Activity> actRef;
    private static WeakReference<Context> appRef;
    private static WeakReference<Activity> webOwner;
    private static WebView web;
    private static boolean loading = false;
    private static boolean everLoaded = false;

    private XunleiWeb() {}

    /** 电脑版 Chrome UA（原 LoginActivity.DESKTOP_UA，此处解耦以去掉对旧 Activity 的依赖）。 */
    static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    /** 在 Activity.onCreate 里调用。 */
    public static void bind(Activity a) {
        if (a != null) {
            actRef = new WeakReference<>(a);
            try {
                appRef = new WeakReference<>(a.getApplicationContext());
            } catch (Throwable ignore) {
            }
        }
    }

    /** 预加载隐藏网页（用户已登录迅雷时调用，让页面提前加载好）。 */
    public static void warmup() {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureLoaded();
                } catch (Throwable ignore) {
                }
            }
        });
    }

    /** 登录成功 / 账号变更后调用：重新打开迅雷网页首页，让它拿到最新登录状态。 */
    public static void reload() {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (web != null) {
                        everLoaded = false;
                        loading = true;
                        web.loadUrl(HOME);
                    }
                } catch (Throwable ignore) {
                }
            }
        });
    }

    /** 退出迅雷账号后调用：清掉隐藏网页 localStorage 里的登录凭据与风控令牌并重新加载。 */
    public static void clearLoginState() {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (web != null) {
                        web.evaluateJavascript(
                                "(function(){try{for(var i=localStorage.length-1;i>=0;i--){var k=localStorage.key(i);"
                                        + "if(k&&(k.indexOf('credentials')===0||k.indexOf('captcha_')===0)){localStorage.removeItem(k);}}"
                                        + "}catch(e){}}})()", null);
                        everLoaded = false;
                        loading = true;
                        web.loadUrl(HOME);
                    }
                } catch (Throwable ignore) {
                }
            }
        });
    }

    private static void ensureLoaded() {
        Activity a = actRef != null ? actRef.get() : null;
        if (web != null) {
            // 宿主 Activity 已销毁/重建（如旋转、进程恢复后重建界面）：旧 WebView 会随旧窗口暂停，重建一个
            Activity owner = webOwner != null ? webOwner.get() : null;
            boolean ownerDead = owner == null || owner.isFinishing() || owner.isDestroyed();
            if (ownerDead || (a != null && owner != null && owner != a)) {
                try {
                    if (web.getParent() instanceof ViewGroup) {
                        ((ViewGroup) web.getParent()).removeView(web);
                    }
                    web.destroy();
                } catch (Throwable ignore) {
                }
                web = null;
                webOwner = null;
                everLoaded = false;
                loading = false;
            } else {
                if (!loading && !everLoaded) {
                    // 第一次打开（或刚被要求重载）：加载首页
                    try {
                        loading = true;
                        web.loadUrl(HOME);
                    } catch (Throwable ignore) {
                    }
                }
                return;
            }
        }
        if (a == null) return;
        try {
            WebView w = new WebView(a);
            WebSettings ws = w.getSettings();
            ws.setJavaScriptEnabled(true);
            ws.setDomStorageEnabled(true);
            ws.setDatabaseEnabled(true);
            // 与登录页一致：按电脑版网页加载（隐藏组件依赖电脑版前端的接口模块）
            ws.setUserAgentString(DESKTOP_UA);
            ws.setUseWideViewPort(true);
            ws.setLoadWithOverviewMode(true);
            w.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    loading = false;
                    everLoaded = true;
                }
            });
            try {
                ViewGroup root = (ViewGroup) a.findViewById(android.R.id.content);
                if (root != null) root.addView(w, new ViewGroup.LayoutParams(2, 2));
            } catch (Throwable ignore) {
            }
            web = w;
            webOwner = new WeakReference<>(a);
            everLoaded = false;
            loading = true;
            w.loadUrl(HOME);
        } catch (Throwable t) {
            web = null;
            webOwner = null;
            loading = false;
        }
    }

    private static void eval(String js, ValueCallback<String> cb) {
        try {
            if (web != null) web.evaluateJavascript(js, cb);
            else if (cb != null) cb.onReceiveValue(null);
        } catch (Throwable t) {
            if (cb != null) cb.onReceiveValue(null);
        }
    }

    /** evaluateJavascript 的返回值是 JS 结果的 JSON 序列化：字符串带双引号，这里还原成原文。 */
    private static String unquote(String value) {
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

    /** 在主线程执行一段 JS 并等它返回（阻塞后台线程）。超时返回 null。 */
    private static String jsSync(final String js, long timeoutMs) {
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] out = new String[1];
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    eval(js, new ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String value) {
                            out[0] = unquote(value);
                            latch.countDown();
                        }
                    });
                } catch (Throwable t) {
                    latch.countDown();
                }
            }
        });
        try {
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return out[0];
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void forceReload() {
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (web != null) {
                        everLoaded = false;
                        loading = true;
                        web.loadUrl(HOME);
                    }
                } catch (Throwable ignore) {
                }
            }
        });
    }

    /** 等待隐藏网页加载好并完成脚本注入（webpack require 捕获 + fetch 劫持）。 */
    private static void waitReady(long deadline) throws IOException {
        String last = "";
        long t0 = System.currentTimeMillis();
        long lastReload = t0;
        while (System.currentTimeMillis() < deadline) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    ensureLoaded();
                }
            });
            String r = jsSync(SETUP_JS, 8000);
            if (r != null && "ok".equals(r)) return;
            if (r != null && !r.isEmpty()) {
                if ("no_module".equals(r)) last = "网页接口模块还没加载完成";
                else if ("no_req".equals(r)) last = "网页脚本还没初始化完成";
                else last = r;
            }
            // 页面加载完了但脚本/接口模块一直没就绪（例如停在错误页或半加载状态），隔 12 秒重载一次
            long now = System.currentTimeMillis();
            if (now - t0 > 10000 && now - lastReload > 12000) {
                forceReload();
                lastReload = now;
            }
            sleep(250);
        }
        throw new IOException("迅雷网盘网页组件加载超时（可能是网络太慢）" + (last.isEmpty() ? "" : "：" + last) + "，请稍后点「↻ 刷新」重试");
    }

    /**
     * 冷启动自动“重新登录”并刷新迅雷网盘：
     * 隐藏网页重新加载 pan.xunlei.com，用本机保存的 refresh_token 自动恢复登录态，
     * 把网页里刷新后的新凭据读回本机保存，再请求一次 /about 预热风控令牌。
     * 失败时会再重载重试一轮；返回 true 表示迅雷网盘已经处于可用状态。阻塞方法，后台线程调用。
     */
    public static boolean autoReloginAndRefresh() {
        synchronized (LOCK) {
            Context ctx = appRef != null ? appRef.get() : null;
            if (ctx == null) return false;
            String saved = CloudAccounts.getCookie(ctx, "xunlei");
            if (saved == null || !saved.contains("access_token")) return false;
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    if (attempt == 0) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                ensureLoaded();
                            }
                        });
                    } else {
                        forceReload();
                        sleep(350);
                    }
                    waitReady(System.currentTimeMillis() + (attempt == 0 ? 30000L : 25000L));
                    syncTokenToStore();
                    String r = requestOnce("/about");
                    if (isOkResult(r)) {
                        syncTokenToStore();
                        return true;
                    }
                    // 登录态/风控令牌还没刷新好，重载网页再试一轮
                } catch (IOException ignore) {
                    // 超时：下一轮重载网页
                }
            }
            return false;
        }
    }

    /**
     * 在迅雷网页里取数。返回 {"__ok": {...}} 或 {"__err": {...}} 的 JSON 串；传输失败抛 IOException。
     * 遇到组件未就绪或登录态/风控令牌过期时，会自动重载隐藏网页静默重新登录后重试（最多 3 轮）。
     */
    public static String get(String apiPath) throws IOException {
        synchronized (LOCK) {
            String last = null;
            IOException lastErr = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                if (attempt > 0) {
                    // 自动重新登录：重载隐藏网页，用保存的 refresh_token 静默恢复登录态
                    forceReload();
                    sleep(350);
                }
                try {
                    waitReady(System.currentTimeMillis() + PAGE_TIMEOUT_MS);
                    syncTokenToStore();
                    String r = requestOnce(apiPath);
                    if (attempt < 2 && (isComponentNotReady(r) || isAuthErrorResult(r))) {
                        last = r;
                        continue;
                    }
                    return r;
                } catch (IOException e) {
                    lastErr = e;
                    if (attempt >= 2) throw e;
                }
            }
            if (last != null) return last;
            if (lastErr != null) throw lastErr;
            return errJson(0, "auto_relogin_failed", "迅雷网盘自动重新登录失败", "");
        }
    }

    /** 读取隐藏网页 localStorage 里的迅雷登录凭据，刷新本机保存的 token（网页会自动续期）。 */
    private static void syncTokenToStore() {
        try {
            Context ctx = appRef != null ? appRef.get() : null;
            if (ctx == null) return;
            String raw = jsSync("(function(){try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);"
                    + "if(k&&k.indexOf('credentials_')===0){var v=localStorage.getItem(k);"
                    + "if(v&&v.indexOf('access_token')>=0){try{var o=JSON.parse(v);"
                    + "if(o&&o.access_token){return v;}}catch(e){}}}}return '';}catch(e){return '';}})()", 4000);
            if (raw == null) return;
            String s = raw.trim();
            if (s.length() < 20 || !s.contains("access_token") || s.indexOf('{') < 0) return;
            JSONObject o = new JSONObject(s);
            if (o.optString("access_token", "").isEmpty()) return;
            CloudAccounts.save(ctx, "xunlei", s);
        } catch (Throwable ignore) {
        }
    }

    /** 网页组件或登录态是否返回了需要重载网页重试的错误。 */
    private static boolean isAuthErrorResult(String raw) {
        JSONObject o = parse(raw);
        if (o == null) return false;
        JSONObject e = o.optJSONObject("__err");
        if (e == null) return false;
        int ec = e.optInt("error_code", 0);
        String all = (e.optString("error", "") + " " + e.optString("error_description", "") + " "
                + e.optString("raw", "")).toLowerCase(Locale.ROOT);
        if (ec == 9 || ec == 10 || ec == 16 || ec == 4121 || ec == 4122) return true;
        return all.contains("captcha") || all.contains("unauthenticated") || all.contains("invalid_grant")
                || all.contains("登录已过期") || all.contains("invalid_token") || all.contains("token_expired");
    }

    /** 是否拿到成功结果（{"__ok":...}）。 */
    private static boolean isOkResult(String raw) {
        JSONObject o = parse(raw);
        return o != null && o.has("__ok");
    }

    /** 网页组件还没准备好（模块未注入/未加载完）这类瞬时错误，值得重载网页后重试。 */
    private static boolean isComponentNotReady(String raw) {
        JSONObject o = parse(raw);
        if (o == null) return false;
        JSONObject e = o.optJSONObject("__err");
        if (e == null) return false;
        String err = e.optString("error", "");
        return err.contains("no_api_module") || err.contains("no_webpack_require")
                || err.contains("not_promise") || err.startsWith("exception:")
                || err.contains("unserializable") || err.contains("stringify");
    }

    /** 页面已就绪时发一次请求（不重试）。 */
    private static String requestOnce(String apiPath) throws IOException {
        final String url = API_BASE + apiPath;
        // 第一步：截获网页接口模块算好的请求头，改用原生 HTTP 去请求（不受 WebView 跨域限制）
        String r1;
        try {
            r1 = startCall(url, true);
        } catch (IOException e) {
            // 截获阶段超时：再退回让页面自己 fetch 一次
            String r2 = tryModeA(url);
            if (r2 != null) return r2;
            throw e;
        }
        JSONObject o = parse(r1);
        if (o != null && o.has("__cap")) {
            JSONObject cap = o.optJSONObject("__cap");
            try {
                String body = nativeDrive(cap);
                JSONObject j = new JSONObject(body);
                int ec = j.optInt("error_code", 0);
                if (ec == 0) {
                    return "{\"__ok\":" + body + "}";
                }
                // 登录态过期 / 验证码失效：让页面自己 fetch（它内部会用 refresh_token 续期 / 重新申请风控令牌）
                if (isAuthOrCaptcha(ec, body)) {
                    String r2 = tryModeA(url);
                    if (r2 != null) {
                        JSONObject o2 = parse(r2);
                        if (o2 != null && o2.has("__ok")) return r2;
                    }
                }
                return errJson(ec, j.optString("error", ""), j.optString("error_description", ""), j.optString("error_details", ""));
            } catch (Exception e) {
                String r2 = tryModeA(url);
                if (r2 != null) return r2;
                return errJson(0, "native_failed", "原生请求失败：" + e.getMessage(), "");
            }
        }
        // 截获没发生但页面直接给了结果（成功或报错）
        return r1;
    }

    private static JSONObject parse(String s) {
        if (s == null || !s.startsWith("{")) return null;
        try {
            return new JSONObject(s);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isAuthOrCaptcha(int ec, String body) {
        if (ec == 9 || ec == 10 || ec == 16 || ec == 4121 || ec == 4122) return true;
        if (body == null) return false;
        String b = body.toLowerCase(Locale.ROOT);
        return b.contains("captcha_required") || b.contains("captcha_invalid") || b.contains("unauthenticated");
    }

    private static String errJson(int ec, String error, String desc, String detail) {
        try {
            JSONObject e = new JSONObject();
            e.put("error", error == null ? "" : error);
            e.put("error_code", ec);
            e.put("error_description", desc == null ? "" : desc);
            e.put("raw", detail == null ? "" : detail);
            JSONObject w = new JSONObject();
            w.put("__err", e);
            return w.toString();
        } catch (Throwable t) {
            return "{\"__err\":{\"error\":\"build_err\",\"error_code\":" + ec + "}}";
        }
    }

    private static String tryModeA(String url) {
        try {
            String r = startCall(url, false);
            JSONObject o = parse(r);
            if (o != null && (o.has("__ok") || o.has("__err"))) return r;
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 触发一次页面内请求。cap=true：截获 fetch 的请求头（不真正发请求）；cap=false：让页面自己 fetch 并取结果。
     */
    private static String startCall(final String url, boolean cap) throws IOException {
        jsSync(startJs(url, cap), 5000);
        long deadline = System.currentTimeMillis() + CALL_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            String st = jsSync("(window.__xlCap?'C':'')+(window.__xlRes?'R':'')", 4000);
            if (st != null && st.contains("C")) {
                String capJson = jsSync("JSON.stringify(window.__xlCap)", 6000);
                jsSync("window.__xlCapOn=false;'x'", 3000);
                if (capJson != null && capJson.startsWith("{")) return "{\"__cap\":" + capJson + "}";
            }
            if (st != null && st.contains("R")) {
                String res = jsSync("window.__xlRes", 8000);
                if (res != null && res.startsWith("{")) return res;
            }
            sleep(150);
        }
        String log = jsSync("(window.__xlFetchLog||[]).join(' ; ')", 4000);
        throw new IOException("迅雷网盘读取超时：网页组件没有在限定时间内返回结果" + (log != null && !log.isEmpty() ? "（" + log + "）" : ""));
    }

    /** 用截获到的 URL + 请求头，在原生层发 HTTP 请求。 */
    private static String nativeDrive(JSONObject cap) throws Exception {
        if (cap == null) throw new IOException("没有截获到请求");
        String url = cap.optString("url", "");
        String method = cap.optString("method", "GET");
        if (url.isEmpty() || !url.contains("api-pan.xunlei.com")) throw new IOException("截获到的地址不对：" + url);
        Map<String, String> hs = new LinkedHashMap<>();
        String ct = null;
        JSONObject h = cap.optJSONObject("headers");
        boolean hasAuth = false;
        if (h != null) {
            Iterator<String> it = h.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = h.optString(k, "");
                if (v == null || v.isEmpty() || "null".equals(v) || "undefined".equals(v)) continue;
                String lk = k.toLowerCase(Locale.ROOT);
                if (lk.equals("content-type")) {
                    ct = v;
                    continue;
                }
                if (lk.equals("content-length") || lk.equals("host") || lk.equals("origin") || lk.equals("referer")
                        || lk.equals("connection") || lk.equals("accept-encoding") || lk.equals("cookie")
                        || lk.equals("sec-fetch-mode") || lk.equals("sec-fetch-site") || lk.equals("sec-fetch-dest")) {
                    continue;
                }
                if (lk.equals("authorization") && !v.isEmpty()) hasAuth = true;
                hs.put(k, v);
            }
        }
        if (!hasAuth) {
            // 页面没带 Authorization 时，自己从 localStorage 的登录凭据补上
            String auth = jsSync(
                    "(function(){try{var ks=Object.keys(localStorage);for(var i=0;i<ks.length;i++){"
                            + "if(ks[i].indexOf('credentials')===0){var v=JSON.parse(localStorage.getItem(ks[i])||'{}');"
                            + "if(v&&v.access_token){return (v.token_type||'Bearer')+' '+v.access_token;}}}}catch(e){}return ''})()",
                    5000);
            if (auth != null && auth.length() > 10 && !auth.contains(" ")) {
                auth = "Bearer " + auth;
            }
            if (auth != null && !auth.isEmpty()) {
                hs.put("Authorization", auth);
            }
        }
        String ua = cap.optString("ua", "");
        if (!ua.isEmpty()) hs.put("User-Agent", ua);
        String body = cap.isNull("body") ? null : cap.optString("body", null);
        CloudHttp.Resp resp = CloudHttp.request(method, url, hs, ct, body, 25000);
        if (resp.body == null || !resp.body.trim().startsWith("{")) {
            throw new IOException("HTTP " + resp.code + "，返回的不是 JSON");
        }
        return resp.body;
    }

    private static String jsStr(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "").replace("\r", "");
    }

    /** 注入页面：捕获 webpack require + 劫持 fetch。幂等，可反复执行。 */
    private static final String SETUP_JS =
            "(function(){try{"
                    + "if(!window.__xlReq){window.webpackJsonp.push([[987654],{987654:function(m,e,r){window.__xlReq=r;}},[[987654]]]);}"
                    + "if(!window.__xlReq)return 'no_req';"
                    + "if(!window.__xlHooked){window.__xlHooked=1;window.__xlFetchLog=window.__xlFetchLog||[];"
                    + "var of=window.fetch.bind(window);"
                    + "window.fetch=function(input,init){try{"
                    + "var u=(typeof input==='string')?input:((input&&input.url)||'');"
                    + "var m=(init&&init.method)||(input&&input.method)||'GET';"
                    + "if(window.__xlCapOn&&u.indexOf('/drive/v1')>=0){"
                    + "var h={};var hh=(init&&init.headers)||{};"
                    + "if(hh&&typeof hh.forEach==='function'&&typeof hh.get==='function'){hh.forEach(function(v,k){h[k]=v;});}"
                    + "else if(Object.prototype.toString.call(hh)==='[object Array]'){for(var i=0;i<hh.length;i++){h[hh[i][0]]=hh[i][1];}}"
                    + "else if(typeof hh==='object'){for(var k in hh){try{h[k]=hh[k];}catch(e){}}}"
                    + "window.__xlCap={url:u,method:m,headers:h,body:(init&&typeof init.body==='string')?init.body:null,ua:navigator.userAgent,ts:Date.now()};"
                    + "return new Promise(function(){});}"
                    + "return of(input,init).then(function(r){return r;},function(e){try{window.__xlFetchLog.push(m+' '+u.slice(0,140)+' :: '+(e&&e.message));if(window.__xlFetchLog.length>6)window.__xlFetchLog.shift();}catch(_){}throw e;});"
                    + "}catch(e){return of(input,init);}};}"
                    + "var fac=window.__xlReq.m||{},tid=-1;"
                    + "for(var id in fac){try{if(String(fac[id]).indexOf('preloadCaptchaRuntime')>=0&&String(fac[id]).indexOf('getCaptchaClient')>=0){tid=id;}}catch(e){}}"
                    + "if(tid<0)return 'no_module';"
                    + "return 'ok';}catch(e){return 'err:'+String(e&&e.message||e);}})()";

    private static String startJs(String url, boolean cap) {
        return "(function(){try{"
                + "window.__xlRes=null;window.__xlCap=null;"
                + "window.__xlCapOn=" + (cap ? "true" : "false") + ";"
                + "if(window.__xlFetchLog){try{window.__xlFetchLog.length=0;}catch(e){}}"
                + "var rq=window.__xlReq;"
                + "if(!rq){window.__xlRes=JSON.stringify({__err:{error:'no_webpack_require'}});return 'x';}"
                + "var fac=rq.m||{},tid=-1;"
                + "for(var id in fac){try{if(String(fac[id]).indexOf('preloadCaptchaRuntime')>=0&&String(fac[id]).indexOf('getCaptchaClient')>=0){tid=id;}}catch(e){}}"
                + "if(tid<0){window.__xlRes=JSON.stringify({__err:{error:'no_api_module'}});return 'x';}"
                + "var mm=rq(tid);var fn=mm&&(mm.default||mm);"
                + "if(typeof fn!=='function'){window.__xlRes=JSON.stringify({__err:{error:'no_api_module'}});return 'x';}"
                + "function dsc(e){try{if(!e)return 'empty';if(typeof e==='string')return e;var s='';if(e.error)s+=e.error;if(e.error_code)s+=' code='+e.error_code;if(e.error_description)s+=' '+e.error_description;if(e.message)s+=' '+e.message;if(!s)s=JSON.stringify(e);s=String(s).slice(0,300);var lg=(window.__xlFetchLog||[]).join(' ; ');if(lg)s+=' | log: '+lg;return s;}catch(_){return String(e).slice(0,300);}}"
                + "function de(e){try{window.__xlRes=JSON.stringify({__err:{error:String(e&&e.error||''),error_code:e&&e.error_code||0,error_description:String(e&&e.error_description||e&&e.message||''),raw:dsc(e)}});}catch(_){window.__xlRes=JSON.stringify({__err:{error:'unserializable'}});}}"
                + "var p=fn('" + jsStr(url) + "',{method:'GET',headers:{}});"
                + "if(!p||typeof p.then!=='function'){window.__xlRes=JSON.stringify({__err:{error:'not_promise'}});return 'x';}"
                + "p.then(function(r){try{window.__xlRes=JSON.stringify({__ok:(r&&typeof r==='object')?r:{__val:r}});}catch(e){try{window.__xlRes=JSON.stringify({__err:{error:'stringify:'+e}});}catch(_){window.__xlRes=JSON.stringify({__err:{error:'stringify'}});}}}).catch(de);"
                + "}catch(e){try{window.__xlRes=JSON.stringify({__err:{error:'exception:'+String(e&&e.message||e)}});}catch(_){}}"
                + "return 'x';})()";
    }
}