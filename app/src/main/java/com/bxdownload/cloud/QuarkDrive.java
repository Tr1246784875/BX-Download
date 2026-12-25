package com.bxdownload.cloud;

import android.text.Html;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 夸克网盘适配器（网页版接口：drive.quark.cn/1/clouddrive）。
 * UC 网盘用的是同一套接口，只是域名 / pr / UA / 下载参数不同，见 UcDrive。
 *
 * 接口参数参考了开源项目 AList 的 quark_uc 驱动（2026-12 能查到的版本）：
 *   列表   GET  /file/sort?pr=..&fr=pc&pdir_fid=..&_page=..&_size=100&_fetch_total=1...
 *   容量   GET  /member?pr=..&fr=pc&fetch_subscribe=false&_ch=home&fetch_identity=false
 *   直链   POST /file/download?pr=..&fr=pc   body: {"fids":["<fid>"]}
 * 网盘官方随时可能调整接口，失败时会把原因显示在界面里。
 */
public class QuarkDrive implements CloudDrive {
    protected static final String UA_QUARK =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";
    protected static final String UA_UC =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "uc-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";

    protected String apiBase() {
        return "https://drive.quark.cn/1/clouddrive";
    }

    protected String pr() {
        return "ucpro";
    }

    protected String referer() {
        return "https://pan.quark.cn";
    }

    protected String ua() {
        return UA_QUARK;
    }

    /** 下载接口的额外查询参数（不含开头的 &），UC 需要 "ut=..."。 */
    protected String extraDownloadQuery() throws Exception {
        return "";
    }

    @Override
    public String id() {
        return "quark";
    }

    @Override
    public String title() {
        return "夸克网盘";
    }

    @Override
    public int accent() {
        return 0xFF6D5DFB;
    }

    @Override
    public String loginUrl() {
        return "https://pan.quark.cn/";
    }

    @Override
    public String cookieUrl() {
        return "https://pan.quark.cn";
    }

    @Override
    public String[] loginMarkers() {
        return new String[]{"__puus=", "__pus="};
    }

    @Override
    public int defaultConnections() {
        return 32;
    }

    @Override
    public boolean nativeDownload() {
        return true;
    }

    @Override
    public String rootId() {
        return "0";
    }

    @Override
    public String childId(String parentDirId, CloudFile dir) {
        return dir.id;
    }

    // ------------------------------------------------------------------
    // 基础请求
    // ------------------------------------------------------------------

    protected CloudHttp.Resp raw(String method, String path, JSONObject body, String cookie) throws Exception {
        return raw(method, path, body, cookie, "");
    }

    protected CloudHttp.Resp raw(String method, String path, JSONObject body, String cookie, String extraQuery) throws Exception {
        String sep = path.contains("?") ? "&" : "?";
        String url = apiBase() + path + sep + "pr=" + pr() + "&fr=pc"
                + (extraQuery == null || extraQuery.isEmpty() ? "" : "&" + extraQuery);
        String payload = body == null ? null : body.toString();
        return CloudHttp.request(method, url, cookie, referer(), ua(),
                body == null ? null : "application/json;charset=UTF-8", payload, 20000);
    }

    protected JSONObject parse(CloudHttp.Resp r) throws IOException {
        JSONObject j;
        try {
            j = new JSONObject(r.body);
        } catch (Exception e) {
            throw new IOException("网盘接口返回了无法识别的内容（HTTP " + r.code + "）");
        }
        int status = j.optInt("status", r.code);
        int code = j.optInt("code", 0);
        if (r.code >= 400 || status >= 400 || code != 0) {
            String msg = j.optString("message", "");
            if (msg == null || msg.isEmpty()) msg = "HTTP " + r.code + " / code " + code;
            String friendly = friendly(status, code, msg);
            throw new CloudHttp.ApiException(code, r.code, friendly);
        }
        return j;
    }

    protected String friendly(int status, int code, String msg) {
        if (status == 401 || code == 401 || code == 31001) {
            return "登录已失效，请重新登录（" + msg + "）";
        }
        return "接口返回错误：" + msg + "（code " + code + "）";
    }

    protected JSONObject call(String method, String path, JSONObject body, String cookie) throws Exception {
        return parse(raw(method, path, body, cookie));
    }

    // ------------------------------------------------------------------
    // 容量 / 列表 / 直链
    // ------------------------------------------------------------------

    @Override
    public Quota quota(String cookie) throws Exception {
        JSONObject j = call("GET", "/member?fetch_subscribe=false&_ch=home&fetch_identity=false", null, cookie);
        JSONObject d = j.optJSONObject("data");
        if (d == null) throw new IOException("容量接口没有返回数据");
        long total = firstLong(d, "total_capacity", "capacity", "totalCapacity");
        long used = firstLong(d, "use_capacity", "used_capacity", "useCapacity");
        return new Quota(total, used);
    }

    @Override
    public List<CloudFile> list(String cookie, String dirId) throws Exception {
        if (dirId == null || dirId.isEmpty()) dirId = rootId();
        List<CloudFile> out = new ArrayList<>();
        int size = 100;
        for (int page = 1; page <= 30; page++) {
            String q = "/file/sort?pdir_fid=" + enc(dirId) + "&_page=" + page + "&_size=" + size
                    + "&_fetch_total=1&fetch_all_file=1&fetch_risk_file_name=1"
                    + "&_sort=file_type:asc,file_name:asc";
            JSONObject j = call("GET", q, null, cookie);
            JSONObject d = j.optJSONObject("data");
            JSONArray arr = d == null ? null : d.optJSONArray("list");
            if (arr == null) break;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                CloudFile f = new CloudFile();
                f.id = o.optString("fid", "");
                f.name = decodeName(o.optString("file_name", "未命名"));
                if (o.has("file")) f.dir = !o.optBoolean("file", true);
                else f.dir = o.optBoolean("dir", false);
                f.size = firstLong(o, "size");
                f.modified = firstLong(o, "updated_at", "l_updated_at");
                if (!f.id.isEmpty()) out.add(f);
            }
            int total = 0;
            JSONObject meta = j.optJSONObject("metadata");
            if (meta != null) total = meta.optInt("_total", 0);
            if (arr.length() < size || (total > 0 && page * size >= total)) break;
        }
        sortFoldersFirst(out);
        return out;
    }

    @Override
    public CloudLink download(String cookie, CloudFile file) throws Exception {
        JSONObject body = new JSONObject();
        body.put("fids", new JSONArray().put(file.id));
        CloudHttp.Resp r = raw("POST", "/file/download", body, cookie, extraDownloadQuery());
        JSONObject j = parse(r);
        JSONArray data = j.optJSONArray("data");
        String url = "";
        if (data != null && data.length() > 0) {
            JSONObject first = data.optJSONObject(0);
            if (first != null) url = first.optString("download_url", "");
        }
        if (url == null || url.isEmpty()) {
            JSONObject d = j.optJSONObject("data");
            if (d != null) url = d.optString("download_url", "");
        }
        if (url == null || url.isEmpty()) {
            throw new IOException("网盘没有返回下载直链（可能该文件被限制下载或接口有变）");
        }
        // 响应里可能刷新了 __puus 等 cookie，合并后返回，下载时带上最新的。
        String mergedCookie = CloudAccounts.mergeSetCookies(cookie, r.headers("set-cookie"));
        return new CloudLink(url, mergedCookie, referer(), ua());
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    protected static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
    }

    protected static String decodeName(String s) {
        if (s == null) return "";
        if (s.indexOf('&') < 0 && s.indexOf("\\u") < 0) return s;
        try {
            if (s.indexOf("\\u") >= 0) {
                // 有些接口会把中文转成 Unicode 转义（反斜杠 + u + 4 位十六进制）的字符串
                s = new JSONArray("[\"" + s.replace("\"", "\\\"") + "\"]").optString(0, s);
            }
        } catch (Exception ignore) {
        }
        if (s.indexOf('&') >= 0) {
            try {
                s = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString();
            } catch (Throwable ignore) {
            }
        }
        return s;
    }

    protected static long firstLong(JSONObject o, String... keys) {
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

    protected static void sortFoldersFirst(List<CloudFile> list) {
        try {
            list.sort(new Comparator<CloudFile>() {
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
    }
}