package com.bxdownload.cloud;

import com.bxdownload.engine.Util;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 百度网盘适配器（网页版接口 pan.baidu.com）：
 *   列表   GET https://pan.baidu.com/api/list?dir=/xxx&page=1&num=100...
 *   容量   GET https://pan.baidu.com/api/quota?checkfree=1&checkexpire=1...
 *   bdstoken GET https://pan.baidu.com/api/gettemplatevariable?fields=["bdstoken"]
 * 登录方式：在 App 的登录页打开 pan.baidu.com 用百度账号登录，保存 BDUSS 等 cookie。
 *
 * 说明：百度对网页端“下载”有额外的签名校验（sign/timestamp），不是简单接口能拿到的。
 * 这里按公开资料尝试用 /api/filemetas?dlink=1 取直链；如果百度拒绝，会把明确原因告诉用户，
 * 不会去破解签名或绕过会员限制。
 */
public class BaiduDrive implements CloudDrive {
    private static final String UA = Util.UA;
    private static final String REFERER = "https://pan.baidu.com/disk/main";
    private static final String QS = "channel=chunlei&web=1&app_id=250528&clienttype=0";

    private volatile String cachedToken = "";
    private volatile String cachedTokenFor = "";

    @Override
    public String id() {
        return "baidu";
    }

    @Override
    public String title() {
        return "百度网盘";
    }

    @Override
    public int accent() {
        return 0xFF3B82F6;
    }

    @Override
    public String loginUrl() {
        return "https://pan.baidu.com/";
    }

    @Override
    public String cookieUrl() {
        return "https://pan.baidu.com";
    }

    @Override
    public String[] loginMarkers() {
        return new String[]{"BDUSS=", "BDUSS_BFESS="};
    }

    /** 百度登录后会跳到 pan.baidu.com/disk/main，从主页面读到的 cookie（带 STOKEN / PANWEB 等）才完整。 */
    @Override
    public String cookieFetchUrl() {
        return "https://pan.baidu.com/disk/main";
    }

    @Override
    public boolean readyToSaveCookie(String currentUrl, String cookie) {
        // 还没离开登录/ passport 页时不保存，等真正进到网盘主页面再取
        String u = currentUrl == null ? "" : currentUrl.toLowerCase(Locale.ROOT);
        if (!u.contains("pan.baidu.com")) return false;
        if (u.contains("passport") || u.contains("/login")) return false;
        if (cookie == null || !(cookie.contains("BDUSS=") || cookie.contains("BDUSS_BFESS="))) return false;
        // 进到 /disk 路径下说明已到网盘主页面；若停在 pan.baidu.com 首页，则要求 cookie 里已带 STOKEN/PANWEB
        if (u.contains("/disk")) return true;
        return cookie.contains("STOKEN=") || cookie.contains("PANWEB=");
    }

    /**
     * v4.8：百度网页接口统一认加密 cookie「BDUSS_BFESS」——只带旧版 BDUSS 会返回 errno=-6（登录已失效）。
     * 这里把两者互相补全：有 BDUSS_BFESS 就保证也带上 BDUSS，只有 BDUSS 时补一个同值的 BDUSS_BFESS。
     */
    @Override
    public String prepareCookie(String cookie) {
        if (cookie == null || cookie.isEmpty()) return "";
        Map<String, String> map = new LinkedHashMap<>();
        for (String p : cookie.split(";")) {
            String q = p.trim();
            int eq = q.indexOf('=');
            if (eq <= 0) continue;
            map.put(q.substring(0, eq).trim(), q.substring(eq + 1).trim());
        }
        String b = map.get("BDUSS");
        String bf = map.get("BDUSS_BFESS");
        if ((bf == null || bf.isEmpty()) && b != null && !b.isEmpty()) {
            map.put("BDUSS_BFESS", b);
        } else if ((b == null || b.isEmpty()) && bf != null && !bf.isEmpty()) {
            map.put("BDUSS", bf);
        } else if (b == null && bf == null) {
            return cookie;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** errno=-6 等登录失效时，尝试从 WebView 里取最新 cookie（网页已登录的话），取到返回整理后的 cookie。 */
    private String freshCookieFromWeb(String oldCookie) {
        try {
            String fresh = CloudAccounts.freshCookieFromWebView(this);
            if (fresh.isEmpty() || !CloudAccounts.hasMarker(this, fresh)) return null;
            if (!fresh.equals(oldCookie)) CloudAccounts.updateCookie("baidu", fresh);
            return prepareCookie(fresh);
        } catch (Throwable e) {
            return null;
        }
    }

    private static boolean isLoginError(Throwable e) {
        return e instanceof CloudHttp.ApiException && ((CloudHttp.ApiException) e).apiCode == -6;
    }

    @Override
    public int defaultConnections() {
        return 8;
    }

    @Override
    public boolean nativeDownload() {
        return true;
    }

    @Override
    public String rootId() {
        return "/";
    }

    @Override
    public String childId(String parentDirId, CloudFile dir) {
        return dir.id;
    }

    // ------------------------------------------------------------------

    private String bdstoken(String cookie) {
        if (cookie != null && cookie.equals(cachedTokenFor) && !cachedToken.isEmpty()) return cachedToken;
        try {
            String url = "https://pan.baidu.com/api/gettemplatevariable?fields="
                    + enc("[\"bdstoken\"]") + "&" + QS + "&t=" + System.currentTimeMillis();
            CloudHttp.Resp r = CloudHttp.request("GET", url, cookie, REFERER, UA, null, null, 15000);
            JSONObject j = new JSONObject(r.body);
            JSONObject res = j.optJSONObject("result");
            String token = res == null ? "" : res.optString("bdstoken", "");
            if (!token.isEmpty()) {
                cachedToken = token;
                cachedTokenFor = cookie;
            }
            return token;
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public Quota quota(String cookie) throws Exception {
        String ck = prepareCookie(cookie);
        for (int attempt = 0; ; attempt++) {
            try {
                String url = "https://pan.baidu.com/api/quota?checkfree=1&checkexpire=1&" + QS
                        + "&t=" + System.currentTimeMillis();
                CloudHttp.Resp r = CloudHttp.request("GET", url, ck, REFERER, UA, null, null, 15000);
                JSONObject j = parse(r);
                long total = firstLong(j, "total", "quota", "capacity");
                long used = firstLong(j, "used", "used_quota");
                JSONObject d = j.optJSONObject("data");
                if (total <= 0 && d != null) {
                    total = firstLong(d, "total", "quota", "capacity");
                    used = firstLong(d, "used", "used_quota");
                }
                if (total <= 0) throw new IOException("容量接口没有返回数据");
                return new Quota(total, used);
            } catch (Exception e) {
                if (attempt == 0 && isLoginError(e)) {
                    String f = freshCookieFromWeb(cookie);
                    if (f != null) { ck = f; attempt++; continue; }
                    throw new IOException("登录已失效：网页里也读不到有效的百度登录凭据，请点「重新登录」在网页里登录到网盘首页后再试");
                }
                throw e;
            }
        }
    }

    @Override
    public List<CloudFile> list(String cookie, String dirId) throws Exception {
        String ck = prepareCookie(cookie);
        for (int attempt = 0; ; attempt++) {
            try {
                return listOnce(ck, dirId);
            } catch (Exception e) {
                if (attempt == 0 && isLoginError(e)) {
                    String f = freshCookieFromWeb(cookie);
                    if (f != null) { ck = f; attempt++; continue; }
                    throw new IOException("登录已失效：网页里也读不到有效的百度登录凭据，请点「重新登录」在网页里登录到网盘首页后再试");
                }
                throw e;
            }
        }
    }

    private List<CloudFile> listOnce(String cookie, String dirId) throws Exception {
        if (dirId == null || dirId.isEmpty()) dirId = "/";
        String token = bdstoken(cookie);
        List<CloudFile> out = new ArrayList<>();
        int num = 100;
        for (int page = 1; page <= 30; page++) {
            String url = "https://pan.baidu.com/api/list?order=name&desc=0&showempty=0&web=1"
                    + "&page=" + page + "&num=" + num
                    + "&dir=" + enc(dirId)
                    + "&t=" + System.currentTimeMillis()
                    + "&channel=chunlei&app_id=250528&clienttype=0"
                    + (token.isEmpty() ? "" : "&bdstoken=" + enc(token));
            CloudHttp.Resp r = CloudHttp.request("GET", url, cookie, REFERER, UA, null, null, 20000);
            JSONObject j = parse(r);
            JSONArray arr = j.optJSONArray("list");
            if (arr == null) break;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                CloudFile f = new CloudFile();
                f.id = o.optString("path", "");
                f.name = o.optString("server_filename", "未命名");
                f.dir = o.optInt("isdir", 0) == 1;
                f.size = o.optLong("size", 0);
                f.modified = o.optLong("server_mtime", 0) * 1000L;
                f.fsid = o.optLong("fs_id", 0);
                if (!f.id.isEmpty()) out.add(f);
            }
            if (arr.length() < num) break;
        }
        return out;
    }

    @Override
    public CloudLink download(String cookie, CloudFile file) throws Exception {
        String ck = prepareCookie(cookie);
        for (int attempt = 0; ; attempt++) {
            try {
                return downloadOnce(ck, file);
            } catch (Exception e) {
                if (attempt == 0 && isLoginError(e)) {
                    String f = freshCookieFromWeb(cookie);
                    if (f != null) { ck = f; attempt++; continue; }
                }
                throw e;
            }
        }
    }

    private CloudLink downloadOnce(String cookie, CloudFile file) throws Exception {
        if (file.fsid <= 0) throw new IOException("这个条目缺少文件编号，无法获取直链");
        String token = bdstoken(cookie);
        String url = "https://pan.baidu.com/api/filemetas?dlink=1&fsids=" + enc("[" + file.fsid + "]")
                + "&origin=dlna&" + QS
                + (token.isEmpty() ? "" : "&bdstoken=" + enc(token));
        CloudHttp.Resp r = CloudHttp.request("GET", url, cookie, REFERER, UA, null, null, 20000);
        JSONObject j;
        try {
            j = new JSONObject(r.body);
        } catch (Exception e) {
            throw new IOException("百度网盘返回了无法识别的内容（HTTP " + r.code + "）");
        }
        int errno = j.optInt("errno", -1);
        if (errno != 0) {
            throw new CloudHttp.ApiException(errno, r.code, friendlyErrno(errno, j.optString("show_msg", ""), "获取直链"));
        }
        String dlink = "";
        JSONArray info = j.optJSONArray("info");
        if (info != null && info.length() > 0) {
            JSONObject first = info.optJSONObject(0);
            if (first != null) dlink = first.optString("dlink", "");
        }
        if (dlink.isEmpty()) dlink = j.optString("dlink", "");
        if (dlink.isEmpty()) {
            throw new IOException("百度网盘没有返回直链（errno=0 但没有 dlink）。\n百度对网页端下载有额外签名校验，App 不会去破解它——可以改在百度网盘官方 App 里下载这个文件。");
        }
        String merged = CloudAccounts.mergeSetCookies(cookie, r.headers("set-cookie"));
        return new CloudLink(dlink, merged, "https://pan.baidu.com/", UA);
    }

    // ------------------------------------------------------------------

    private JSONObject parse(CloudHttp.Resp r) throws IOException {
        JSONObject j;
        try {
            j = new JSONObject(r.body);
        } catch (Exception e) {
            if (r.code == 401 || r.code == 403) throw new IOException("登录已失效，请重新登录（HTTP " + r.code + "）");
            throw new IOException("百度网盘接口返回了无法识别的内容（HTTP " + r.code + "）");
        }
        int errno = j.optInt("errno", -1);
        if (r.code >= 400 || errno != 0) {
            throw new CloudHttp.ApiException(errno, r.code, friendlyErrno(errno, j.optString("show_msg", ""), "读取数据"));
        }
        return j;
    }

    private static String friendlyErrno(int errno, String showMsg, String action) {
        String extra = (showMsg == null || showMsg.isEmpty()) ? "" : ("，" + showMsg);
        switch (errno) {
            case -6:
                return "登录已失效，请重新登录百度网盘（errno=-6）";
            case -7:
                return "账号或文件状态异常，无法" + action + "（errno=-7" + extra + "）";
            case -9:
                return "文件或目录不存在（errno=-9）";
            case 31066:
                return "文件不存在或已被删除（errno=31066）";
            case 31023:
                return "请求参数不正确（errno=31023）";
            case 2:
                return "参数错误（errno=2）";
            case 105:
                return "外链/签名校验未通过（errno=105）";
            case 112:
                return "页面已过期或签名校验失败（errno=112）";
            case 113:
                return "请求被拒绝，可能需要验证（errno=113）";
            default:
                return "百度网盘返回错误 errno=" + errno + extra;
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
    }

    private static long firstLong(JSONObject o, String... keys) {
        if (o == null) return 0;
        for (String k : keys) {
            if (!o.has(k)) continue;
            Object v = o.opt(k);
            if (v == null || v == JSONObject.NULL) continue;
            if (v instanceof Number) return ((Number) v).longValue();
            try {
                return Long.parseLong(String.valueOf(v).trim());
            } catch (Exception ignore) {
            }
        }
        return 0;
    }
}