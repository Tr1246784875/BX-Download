package com.bxdownload.cloud;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 网盘账号（Cookie / 登录态）的本机保存：
 *  - 登录页（LoginActivity）登录成功后，把 WebView 里的 cookie 存进 SharedPreferences；
 *  - 下次打开 App 时再写回 CookieManager，网页版保持登录；
 *  - 网盘接口请求时直接从存储里取 cookie 字符串。
 * 所有数据只保存在本机应用私有目录，不会上传到任何第三方服务器。
 */
public final class CloudAccounts {
    private static final String PREF = "xldl_cloud";
    private static final CloudDrive[] DRIVES = {new XunleiDrive(), new QuarkDrive(), new BaiduDrive(), new UcDrive()};

    private static Context app;

    private CloudAccounts() {}

    public static void init(Context c) {
        if (app == null && c != null) app = c.getApplicationContext();
    }

    public static CloudDrive[] drives() {
        return DRIVES;
    }

    public static CloudDrive byId(String id) {
        if (id != null) {
            for (CloudDrive d : DRIVES) {
                if (d.id().equals(id)) return d;
            }
        }
        return DRIVES[0];
    }

    private static SharedPreferences sp(Context c) {
        Context ctx = c != null ? c : app;
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------
    // 存取账号
    // ------------------------------------------------------------------

    public static String getCookie(Context c, String driveId) {
        try {
            return sp(c).getString(driveId + "_cookie", "");
        } catch (Throwable e) {
            return "";
        }
    }

    public static long savedAt(Context c, String driveId) {
        try {
            return sp(c).getLong(driveId + "_saved_at", 0L);
        } catch (Throwable e) {
            return 0L;
        }
    }

    public static boolean isLoggedIn(Context c, CloudDrive d) {
        return hasMarker(d, getCookie(c, d.id()));
    }

    public static boolean hasMarker(CloudDrive d, String cookie) {
        if (cookie == null || cookie.isEmpty()) return false;
        for (String m : d.loginMarkers()) {
            if (cookie.contains(m)) return true;
        }
        return false;
    }

    public static void save(Context c, String driveId, String cookie) {
        if (cookie == null) cookie = "";
        SharedPreferences.Editor e = sp(c).edit();
        if (cookie.isEmpty()) {
            e.remove(driveId + "_cookie").remove(driveId + "_saved_at");
        } else {
            e.putString(driveId + "_cookie", cookie).putLong(driveId + "_saved_at", System.currentTimeMillis());
        }
        e.apply();
    }

    /** 从 WebView 的 CookieManager 取某个网盘当前的完整 cookie（失败返回 ""）。 */
    public static String freshCookieFromWebView(CloudDrive d) {
        try {
            String u = d == null ? "" : d.cookieFetchUrl();
            if (u.isEmpty()) return "";
            String c = CookieManager.getInstance().getCookie(u);
            return c == null ? "" : c;
        } catch (Throwable e) {
            return "";
        }
    }

    /** 用最新 cookie 更新本机保存（保留原保存时间）。 */
    public static void updateCookie(String driveId, String newCookie) {
        if (app == null || newCookie == null || newCookie.isEmpty()) return;
        refreshCookie(app, driveId, newCookie);
    }

    /** 接口响应里刷新了 cookie（如 __puus 轮换）时更新存储。 */
    public static void refreshCookie(Context c, String driveId, String newCookie) {
        if (newCookie == null || newCookie.isEmpty()) return;
        String old = getCookie(c, driveId);
        if (!newCookie.equals(old)) {
            // 保留原来的保存时间，只更新 cookie 内容
            long at = savedAt(c, driveId);
            SharedPreferences.Editor e = sp(c).edit();
            e.putString(driveId + "_cookie", newCookie);
            if (at > 0) e.putLong(driveId + "_saved_at", at);
            e.apply();
        }
    }

    /** 退出登录：删掉保存的账号，并把 WebView 里对应域名的 cookie 也清掉。 */
    public static void clear(Context c, CloudDrive d) {
        String cookie = getCookie(c, d.id());
        save(c, d.id(), "");
        if (cookie.isEmpty() || d.tokenScript() != null) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            for (String pair : cookie.split(";")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                if (name.isEmpty()) continue;
                cm.setCookie(d.cookieUrl(), name + "=; Max-Age=0; path=/");
            }
            cm.flush();
        } catch (Throwable ignore) {
        }
    }

    /** 把保存的 cookie 写回 WebView 的 CookieManager，让网页保持登录状态。应在主线程调用。 */
    public static void syncToWebView(Context c) {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            boolean any = false;
            for (CloudDrive d : DRIVES) {
                if (d.tokenScript() != null) continue; // 迅雷网盘的登录态是 localStorage 里的 token，不是 cookie
                String cookie = getCookie(c, d.id());
                if (cookie.isEmpty()) continue;
                for (String pair : cookie.split(";")) {
                    String p = pair.trim();
                    if (p.indexOf('=') <= 0) continue;
                    cm.setCookie(d.cookieUrl(), p);
                    any = true;
                }
            }
            if (any) cm.flush();
        } catch (Throwable ignore) {
            // WebView 不可用时只是网页版不保持登录，不影响接口请求（接口直接用存储的 cookie）
        }
    }

    // ------------------------------------------------------------------
    // Cookie 合并
    // ------------------------------------------------------------------

    /** 把响应头 Set-Cookie 里的键值合并进现有的 cookie 字符串。 */
    public static String mergeSetCookies(String cookie, List<String> setCookies) {
        if (setCookies == null || setCookies.isEmpty()) return cookie == null ? "" : cookie;
        Map<String, String> jar = new LinkedHashMap<>();
        if (cookie != null) {
            for (String pair : cookie.split(";")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                jar.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        boolean changed = false;
        for (String sc : setCookies) {
            if (sc == null) continue;
            int semi = sc.indexOf(';');
            String first = semi >= 0 ? sc.substring(0, semi) : sc;
            int eq = first.indexOf('=');
            if (eq <= 0) continue;
            String name = first.substring(0, eq).trim();
            String value = first.substring(eq + 1).trim();
            if (name.isEmpty() || value.isEmpty()) continue;
            if (!value.equals(jar.get(name))) {
                jar.put(name, value);
                changed = true;
            }
        }
        if (!changed) return cookie == null ? "" : cookie;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** 从 Set-Cookie 头里找出某个键的值（用于快速校验登录态）。 */
    public static boolean cookieHasKey(String cookie, String... keys) {
        if (cookie == null) return false;
        String low = cookie.toLowerCase(Locale.ROOT);
        for (String k : keys) {
            if (low.contains(k.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /** 供界面展示：把 cookie 串转成 "k1, k2, ..." 这样不含值的键名列表（调试用，不泄露值）。 */
    public static List<String> cookieNames(String cookie) {
        List<String> names = new ArrayList<>();
        if (cookie == null) return names;
        for (String pair : cookie.split(";")) {
            int eq = pair.indexOf('=');
            if (eq > 0) names.add(pair.substring(0, eq).trim());
        }
        return names;
    }

    // ------------------------------------------------------------------
    // UC 设备标识（UTDID）
    // ------------------------------------------------------------------

    public static String ucUtdid() {
        try {
            SharedPreferences p = sp(null);
            String id = p.getString("uc_utdid", "");
            if (id != null && id.length() == 24) return id;
            id = UcDrive.newUtdid();
            p.edit().putString("uc_utdid", id).apply();
            return id;
        } catch (Throwable e) {
            return UcDrive.newUtdid();
        }
    }
}