package com.bxdownload.cloud;

import com.bxdownload.engine.Util;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 迅雷网盘适配器（网页版 pan.xunlei.com + api-pan.xunlei.com/drive/v1）。
 *
 * 登录：在 App 的登录页打开 pan.xunlei.com 登录。迅雷网页版把登录凭据（access_token 等）
 * 存在 localStorage 的 "credentials_<clientId>" 里，LoginActivity 会用 JS 读取它并保存到本机
 * （保存的是一段 JSON：{"token_type":"Bearer","access_token":"...","refresh_token":"...",...}）。
 *
 * 接口（参数参考开源项目 AList 的 thunder 驱动 + 迅雷网页版 JS）：
 *   列表   GET  /drive/v1/files?space=&__type=drive&refresh=true&__sync=true&parent_id=<id>&page_token=<tok>&with_audit=true&limit=100&filters={"phase":{"eq":"PHASE_TYPE_COMPLETE"},"trashed":{"eq":false}}
 *   容量   GET  /drive/v1/about                → quota.limit / quota.usage
 *   直链   GET  /drive/v1/files/<fileId>       → web_content_link
 * 请求头：Authorization: <token_type> <access_token>；下载直链时需要迅雷客户端的 UA。
 * access_token 有效期约 2 小时，过期后接口会返回 error_code 4121/4122/10/16，提示重新登录。
 */
public class XunleiDrive implements CloudDrive {
    private static final String API = "https://api-pan.xunlei.com/drive/v1";

    /**
     * 安卓端的「网页组件桥」：由 App 层的 XunleiWeb 注入，在已登录的迅雷网页里用页面自己的接口模块请求，
     * 这样会带上网页风控要求的 x-captcha-token 等请求头（纯 Bearer 直连会被迅雷拒绝）。
     * JVM 测试里没有注入时，退回原生 HTTP 直连（callNative）。
     */
    public interface Bridge {
        /** 返回 {"__ok": {...}} 或 {"__err": {...}} 的 JSON 串；超时/组件不可用抛 IOException。 */
        String get(String apiPath) throws IOException;
    }

    private static volatile Bridge bridge;

    public static void setBridge(Bridge b) {
        bridge = b;
    }
    private static final String UA_API = Util.UA;
    /** 迅雷直链下载要求带迅雷客户端风格的 UA（和 AList 的 DownloadUserAgent 一致）。 */
    private static final String UA_DL = "Dalvik/2.1.0 (Linux; U; Android 12; M2004J7AC Build/SP1A.210812.016)";
    /** pan.xunlei.com 网页版的 OAuth clientId（来自网页 JS 配置），用于拼 localStorage 的键名。 */
    private static final String WEB_CLIENT_ID = "Xqp0kJBXWhwaTpB6";

    @Override
    public String id() {
        return "xunlei";
    }

    @Override
    public String title() {
        return "迅雷网盘";
    }

    @Override
    public int accent() {
        return 0xFF1E90FF;
    }

    @Override
    public String loginUrl() {
        return "https://pan.xunlei.com/";
    }

    @Override
    public String cookieUrl() {
        return "https://pan.xunlei.com";
    }

    @Override
    public String[] loginMarkers() {
        return new String[]{"access_token"};
    }

    @Override
    public int defaultConnections() {
        return 16;
    }

    @Override
    public boolean nativeDownload() {
        return true;
    }

    @Override
    public String rootId() {
        return "";
    }

    @Override
    public String childId(String parentDirId, CloudFile dir) {
        return dir.id;
    }

    // ------------------------------------------------------------------
    // 登录凭据（token）读取
    // ------------------------------------------------------------------

    @Override
    public String tokenScript() {
        // 遍历 localStorage 里所有 credentials_ 开头的键，返回第一个带 access_token 的值（JSON 字符串）
        return "(function(){try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);"
                + "if(k&&k.indexOf('credentials_')===0){var v=localStorage.getItem(k);"
                + "if(v&&v.indexOf('access_token')>=0){try{var o=JSON.parse(v);"
                + "if(o&&o.access_token){return v;}}catch(e){}}}}return '';}catch(e){return '';}})()";
    }

    @Override
    public String parseTokenResult(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.length() < 20 || !s.contains("access_token") || s.indexOf('{') < 0) return "";
        try {
            JSONObject o = new JSONObject(s);
            String at = o.optString("access_token", "");
            if (at == null || at.isEmpty()) return "";
            return s;
        } catch (Exception e) {
            return "";
        }
    }

    private static String[] auth(String cred) throws IOException {
        if (cred == null || cred.trim().isEmpty()) throw new IOException("迅雷网盘还没登录，请重新登录");
        try {
            JSONObject o = new JSONObject(cred);
            String type = o.optString("token_type", "Bearer");
            if (type == null || type.trim().isEmpty()) type = "Bearer";
            String token = o.optString("access_token", "");
            if (token == null || token.isEmpty()) throw new IOException("迅雷网盘登录凭据里没有 access_token，请重新登录");
            return new String[]{type.trim(), token};
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("迅雷网盘登录凭据无法识别，请重新登录");
        }
    }

    // ------------------------------------------------------------------
    // 请求
    // ------------------------------------------------------------------

    private JSONObject call(String method, String path, String cred) throws Exception {
        Bridge b = bridge;
        if (b != null && "GET".equals(method)) {
            String raw = b.get(path);
            JSONObject wrap;
            try {
                wrap = new JSONObject(raw);
            } catch (Exception e) {
                throw new IOException("迅雷网盘返回了无法识别的内容");
            }
            if (wrap.has("__ok")) {
                Object okv = wrap.opt("__ok");
                JSONObject j;
                if (okv instanceof JSONObject) j = (JSONObject) okv;
                else {
                    try {
                        j = new JSONObject(String.valueOf(okv));
                    } catch (Exception e) {
                        throw new IOException("迅雷网盘返回了无法识别的内容");
                    }
                }
                int ec = j.optInt("error_code", 0);
                if (ec != 0) throw new IOException(friendly(ec, 200, pickMsg(j)));
                return j;
            }
            JSONObject e = wrap.optJSONObject("__err");
            int ec = e != null ? e.optInt("error_code", 0) : 0;
            String err = e != null ? e.optString("error", "") : "";
            String desc = e != null ? e.optString("error_description", "") : "";
            String rawd = e != null ? e.optString("raw", "") : "";
            throw new IOException(friendlyBridge(ec, err, desc, rawd));
        }
        return callNative(method, path, cred);
    }

    private static String pickMsg(JSONObject j) {
        String d = j.optString("error_description", "");
        if (d == null || d.isEmpty()) d = j.optString("message", "");
        if (d == null || d.isEmpty()) d = j.optString("error", "");
        return d == null ? "" : d;
    }

    /** 把网页组件返回的错误对象翻成中文提示。 */
    private static String friendlyBridge(int ec, String err, String desc, String rawd) {
        String all = (err + " " + desc + " " + rawd).toLowerCase();
        if (ec == 4121 || ec == 4122 || ec == 10 || ec == 16 || all.contains("unauthenticated") || all.contains("invalid_grant")) {
            return "登录已过期，请重新登录迅雷网盘" + (ec != 0 ? "（error_code=" + ec + "）" : "");
        }
        if (all.contains("captcha") || ec == 9) {
            return "迅雷网盘要求人机验证（" + (rawd.isEmpty() ? ("error_code=" + ec) : rawd) + "），请到网盘页点「重新登录」在网页里过一下验证，或稍后点「↻ 刷新」重试";
        }
        if (all.contains("no_webpack_require") || all.contains("no_api_module") || all.contains("not_promise")
                || all.contains("exception:") || all.contains("unserializable") || all.contains("stringify")) {
            return "迅雷网盘网页组件还没准备好（" + rawd + "），请稍后点「↻ 刷新」重试";
        }
        String m = desc != null && !desc.isEmpty() ? desc : (rawd != null && !rawd.isEmpty() ? rawd : err);
        if (m == null || m.isEmpty()) m = "未知错误";
        if (rawd != null && !rawd.isEmpty() && desc != null && !desc.isEmpty() && !rawd.equals(desc) && !rawd.contains(desc)) {
            m = m + "（" + rawd + "）";
        }
        if (m.length() > 240) m = m.substring(0, 240) + "…";
        return "迅雷网盘返回错误" + (ec != 0 ? "（error_code=" + ec + "）" : "") + "：" + m;
    }

    private JSONObject callNative(String method, String path, String cred) throws Exception {
        String[] a = auth(cred);
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", a[0] + " " + a[1]);
        h.put("Accept", "application/json;charset=UTF-8");
        h.put("User-Agent", UA_API);
        h.put("x-client-id", WEB_CLIENT_ID);
        CloudHttp.Resp r = CloudHttp.request(method, API + path, h, null, null, 20000);
        JSONObject j;
        try {
            j = new JSONObject(r.body);
        } catch (Exception e) {
            if (r.code == 401 || r.code == 403) throw new IOException("登录已过期，请重新登录迅雷网盘（HTTP " + r.code + "）");
            throw new IOException("迅雷网盘接口返回了无法识别的内容（HTTP " + r.code + "）");
        }
        int ec = j.optInt("error_code", 0);
        if (ec != 0 || r.code >= 400) {
            String err = j.optString("error", "");
            String msg = j.optString("error_description", "");
            if (msg == null || msg.isEmpty()) msg = j.optString("message", err);
            throw new CloudHttp.ApiException(ec, r.code, friendly(ec, r.code, msg));
        }
        return j;
    }

    private static String friendly(int ec, int http, String msg) {
        switch (ec) {
            case 4121:
            case 4122:
            case 10:
            case 16:
                return "登录已过期，请重新登录迅雷网盘（error_code=" + ec + "）";
            case 9:
                return "迅雷网盘要求验证（error_code=9），请稍后重试或重新登录";
            case 0:
                break;
            default:
                break;
        }
        if (http == 401 || http == 403) return "登录已过期，请重新登录迅雷网盘（HTTP " + http + "）";
        String extra = (msg == null || msg.isEmpty()) ? "" : ("：" + msg);
        return "迅雷网盘返回错误（error_code=" + ec + "，HTTP " + http + "）" + extra;
    }

    // ------------------------------------------------------------------
    // 容量 / 列表 / 直链
    // ------------------------------------------------------------------

    @Override
    public Quota quota(String cookie) throws Exception {
        JSONObject j = call("GET", "/about", cookie);
        JSONObject q = j.optJSONObject("quota");
        if (q == null) throw new IOException("容量接口没有返回数据");
        long limit = parseLong(q.opt("limit"));
        long usage = parseLong(q.opt("usage"));
        return new Quota(limit, usage);
    }

    @Override
    public List<CloudFile> list(String cookie, String dirId) throws Exception {
        List<CloudFile> out = new ArrayList<>();
        String pageToken = "";
        for (int page = 0; page < 30; page++) {
            String q = "/files?space=&__type=drive&refresh=true&__sync=true&parent_id="
                    + enc(dirId == null ? "" : dirId)
                    + "&page_token=" + enc(pageToken)
                    + "&with_audit=true&limit=100&filters="
                    + enc("{\"phase\":{\"eq\":\"PHASE_TYPE_COMPLETE\"},\"trashed\":{\"eq\":false}}");
            JSONObject j = call("GET", q, cookie);
            JSONArray arr = j.optJSONArray("files");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    CloudFile f = new CloudFile();
                    f.id = o.optString("id", "");
                    f.name = o.optString("name", "未命名");
                    String kind = o.optString("kind", "");
                    f.dir = kind != null && kind.toLowerCase().contains("folder");
                    f.size = parseLong(o.opt("size"));
                    if (!f.id.isEmpty()) out.add(f);
                }
            }
            pageToken = j.optString("next_page_token", "");
            if (pageToken == null || pageToken.isEmpty()) break;
        }
        try {
            out.sort(new Comparator<CloudFile>() {
                @Override
                public int compare(CloudFile a, CloudFile b) {
                    if (a.dir != b.dir) return a.dir ? -1 : 1;
                    String an = a.name == null ? "" : a.name;
                    String bn = b.name == null ? "" : b.name;
                    return an.compareToIgnoreCase(bn);
                }
            });
        } catch (Throwable ignore) {
        }
        return out;
    }

    @Override
    public CloudLink download(String cookie, CloudFile file) throws Exception {
        JSONObject j = call("GET", "/files/" + enc(file.id), cookie);
        String url = j.optString("web_content_link", "");
        if (url == null || url.isEmpty()) {
            JSONArray medias = j.optJSONArray("medias");
            if (medias != null) {
                for (int i = 0; i < medias.length() && (url == null || url.isEmpty()); i++) {
                    JSONObject m = medias.optJSONObject(i);
                    if (m == null) continue;
                    JSONObject link = m.optJSONObject("link");
                    if (link != null) {
                        String u = link.optString("url", "");
                        if (u != null && !u.isEmpty()) url = u;
                    }
                }
            }
        }
        if (url == null || url.isEmpty()) {
            throw new IOException("迅雷网盘没有返回下载直链（可能文件还在审核中，或该文件被限制下载）");
        }
        return new CloudLink(url, null, null, UA_DL);
    }

    // ------------------------------------------------------------------

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
    }

    private static long parseLong(Object v) {
        if (v == null || v == JSONObject.NULL) return 0;
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (Exception e) {
            return 0;
        }
    }
}