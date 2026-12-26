package com.bxdownload.engine;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 抖音短视频 / 图集解析（纯 Java，无登录、无签名接口）。
 *
 * 流程：
 *  1. 从输入文本（整段分享文案或单个链接）里提取抖音链接；
 *  2. 跟随 v.douyin.com 短链 302 跳转，打开 iesdouyin 分享页（若给的是 PC 链接则先换算出作品 id 再打开分享页）；
 *  3. 从分享页的 window._ROUTER_DATA 里取出作品数据：视频取 play_addr（playwm→play 去水印、1080p），
 *     图集取 images 里每张图片的 url_list；同时取出标题、作者、封面、时长等供界面预览。
 *
 * 纯 Java 实现（依赖 Android 内置的 org.json），不依赖 Android UI。
 */
public final class DouyinParser {
    private DouyinParser() {}

    public static final String UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
    public static final String REFERER = "https://www.douyin.com/";

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final int MAX_REDIRECTS = 8;
    private static final int MAX_HTML_BYTES = 4 * 1024 * 1024;

    private static final Pattern URL_IN_TEXT =
            Pattern.compile("https?://[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern ID_IN_URL =
            Pattern.compile("(?:/(?:video|note|slides|share)(?:/(?:video|note|slides))?/|(?:[?&](?:modal_id|aweme_id|item_id|vid)=))(\\d{8,})");
    private static final Pattern RATIO_PARAM =
            Pattern.compile("([?&])ratio=\\d+p", Pattern.CASE_INSENSITIVE);

    /** 解析结果。gallery=true 用 images，否则用 videoUrl。 */
    public static final class Item {
        public String awemeId = "";
        public String title = "";
        public String author = "";
        public String avatar = "";
        public boolean gallery = false;
        public String videoUrl = "";
        public String coverUrl = "";
        public String musicUrl = "";
        public long durationMs = 0;
        public final List<String> images = new ArrayList<>();
    }

    public static final class ParseException extends Exception {
        public ParseException(String msg) {
            super(msg);
        }
    }

    private static final class Fetched {
        String finalUrl;
        String html;
    }

    // ------------------------------------------------------------------
    // 输入识别
    // ------------------------------------------------------------------

    /** 从整段分享文案里找第一条抖音链接（v.douyin.com / douyin.com / iesdouyin.com），没有返回空串。 */
    public static String findDouyinUrl(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = URL_IN_TEXT.matcher(text);
        while (m.find()) {
            String u = trimTrailingPunctuation(m.group());
            if (isDouyinUrl(u)) return u;
        }
        return "";
    }

    public static boolean containsDouyinLink(String text) {
        return !findDouyinUrl(text).isEmpty();
    }

    public static boolean isDouyinUrl(String url) {
        String host = hostOf(url);
        if (host.isEmpty()) return false;
        return host.equals("douyin.com") || host.endsWith(".douyin.com")
                || host.equals("iesdouyin.com") || host.endsWith(".iesdouyin.com");
    }

    private static String trimTrailingPunctuation(String s) {
        int end = s.length();
        while (end > 0) {
            char c = s.charAt(end - 1);
            if (c == ')' || c == ']' || c == '}' || c == '。' || c == '，' || c == '！'
                    || c == '？' || c == '；' || c == '：' || c == '、' || c == '"' || c == '\''
                    || c == '>' || c == '»' || c == '…') {
                end--;
            } else {
                break;
            }
        }
        return s.substring(0, end);
    }

    private static String hostOf(String url) {
        try {
            String h = new URL(url).getHost();
            return h == null ? "" : h.toLowerCase(Locale.ROOT);
        } catch (Throwable e) {
            return "";
        }
    }

    // ------------------------------------------------------------------
    // 主解析
    // ------------------------------------------------------------------

    public static Item parse(String input) throws Exception {
        String shareUrl = findDouyinUrl(input);
        if (shareUrl.isEmpty()) {
            throw new ParseException("没有找到抖音链接。请粘贴抖音分享链接或整段分享文案（v.douyin.com / douyin.com）。");
        }
        Fetched first = fetchHtml(shareUrl);
        String lastErr = null;
        try {
            return parseHtml(first.html);
        } catch (Exception e) {
            lastErr = e.getMessage();
        }
        // 分享页里没直接带数据：用作品 id 换 iesdouyin 分享页再试
        String id = extractId(first.finalUrl);
        if (id.isEmpty()) id = extractId(shareUrl);
        if (!id.isEmpty()) {
            String finalLower = first.finalUrl == null ? "" : first.finalUrl.toLowerCase(Locale.ROOT);
            List<String> candidates = new ArrayList<>();
            if (finalLower.contains("/note/") || finalLower.contains("/slides/")) {
                candidates.add("https://www.iesdouyin.com/share/note/" + id + "/");
            } else if (finalLower.contains("/video/")) {
                candidates.add("https://www.iesdouyin.com/share/video/" + id + "/");
            }
            candidates.add("https://www.iesdouyin.com/share/video/" + id + "/");
            candidates.add("https://www.iesdouyin.com/share/note/" + id + "/");
            for (String c : candidates) {
                if (first.finalUrl != null && c.equalsIgnoreCase(first.finalUrl)) continue;
                try {
                    Fetched f = fetchHtml(c);
                    return parseHtml(f.html);
                } catch (Exception e) {
                    lastErr = e.getMessage();
                }
            }
        }
        throw new ParseException(lastErr == null || lastErr.isEmpty()
                ? "没有解析到作品内容：作品可能已删除、设为私密，或链接已失效。"
                : lastErr);
    }

    static String extractId(String url) {
        if (url == null) return "";
        Matcher m = ID_IN_URL.matcher(url);
        if (m.find()) return m.group(1);
        // 兜底：路径里 15 位以上的纯数字段
        Matcher nums = Pattern.compile("/(\\d{15,})(?:[/?#]|$)").matcher(url);
        if (nums.find()) return nums.group(1);
        return "";
    }

    private static Fetched fetchHtml(String url) throws IOException {
        URL current = new URL(url.trim().replace(" ", "%20"));
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection c = (HttpURLConnection) current.openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(CONNECT_TIMEOUT_MS);
                c.setReadTimeout(READ_TIMEOUT_MS);
                c.setUseCaches(false);
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json,*/*;q=0.8");
                c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6");
                c.setRequestProperty("Accept-Encoding", "identity");
                c.setRequestProperty("Referer", REFERER);
                int code = c.getResponseCode();
                if (isRedirect(code)) {
                    String loc = c.getHeaderField("Location");
                    if (loc != null && !loc.trim().isEmpty() && hop < MAX_REDIRECTS) {
                        URL next = new URL(current, loc.trim().replace(" ", "%20"));
                        c.disconnect();
                        current = next;
                        continue;
                    }
                }
                if (code != 200) {
                    throw new IOException("打开抖音页面失败（HTTP " + code + "），链接可能已失效");
                }
                InputStream in = c.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream(64 * 1024);
                byte[] buf = new byte[16 * 1024];
                int n;
                int total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_HTML_BYTES) break;
                    bos.write(buf, 0, n);
                }
                try {
                    in.close();
                } catch (Throwable ignore) {
                }
                Fetched f = new Fetched();
                f.finalUrl = current.toString();
                f.html = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                return f;
            } catch (IOException e) {
                throw e;
            } catch (Throwable e) {
                throw new IOException("打开抖音页面失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            } finally {
                try {
                    c.disconnect();
                } catch (Throwable ignore) {
                }
            }
        }
        throw new IOException("抖音链接重定向次数过多");
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    // ------------------------------------------------------------------
    // HTML -> 作品数据
    // ------------------------------------------------------------------

    static Item parseHtml(String html) throws Exception {
        if (html == null || !html.contains("_ROUTER_DATA")) {
            throw new IOException("页面里没有作品数据（可能作品已删除或链接失效）");
        }
        int marker = html.indexOf("_ROUTER_DATA");
        int eq = html.indexOf('=', marker);
        if (eq < 0) throw new IOException("页面作品数据格式变化（缺少等号）");
        int start = html.indexOf('{', eq);
        if (start < 0) throw new IOException("页面作品数据格式变化（缺少 JSON）");
        int end = matchBrace(html, start);
        if (end < 0) throw new IOException("页面作品数据不完整");
        JSONObject root = new JSONObject(html.substring(start, end + 1));
        JSONObject loader = root.optJSONObject("loaderData");
        if (loader == null) throw new IOException("页面里没有 loaderData");
        JSONObject item = null;
        String notice = "";
        Iterator<String> keys = loader.keys();
        while (keys.hasNext()) {
            Object v = loader.opt(keys.next());
            if (!(v instanceof JSONObject)) continue;
            JSONObject page = (JSONObject) v;
            JSONObject res = page.optJSONObject("videoInfoRes");
            if (res == null) res = page.optJSONObject("noteInfoRes");
            if (res == null) continue;
            JSONArray list = res.optJSONArray("item_list");
            if (list != null && list.length() > 0) {
                JSONObject it = list.optJSONObject(0);
                if (it != null) {
                    item = it;
                    break;
                }
            }
            // 作品被删除 / 仅自己可见 / 审核中：取页面给出的原因提示
            JSONArray filters = res.optJSONArray("filter_list");
            if (filters != null && filters.length() > 0) {
                JSONObject f = filters.optJSONObject(0);
                if (f != null) {
                    String dm = f.optString("detail_msg", "").trim();
                    String nt = f.optString("notice", "").trim();
                    if (!dm.isEmpty()) notice = nt.isEmpty() ? dm : nt + "：" + dm;
                    else if (!nt.isEmpty()) notice = nt;
                }
            }
        }
        if (item == null) {
            throw new IOException(notice.isEmpty()
                    ? "没有找到作品内容（作品可能已删除、仅自己可见或链接已失效）"
                    : notice);
        }
        return fromItem(item);
    }

    /** 从 start 的 { 开始做括号配对（跳过字符串里的括号），返回配对的 } 下标；失败 -1。 */
    private static int matchBrace(String s, int start) {
        int depth = 0;
        boolean inStr = false;
        char quote = 0;
        boolean esc = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == quote) {
                    inStr = false;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                inStr = true;
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static Item fromItem(JSONObject item) throws Exception {
        Item out = new Item();
        out.awemeId = item.optString("aweme_id", "");
        out.title = cleanTitle(item.optString("desc", ""));
        JSONObject author = item.optJSONObject("author");
        if (author != null) {
            out.author = author.optString("nickname", "");
            out.avatar = firstUrl(author.optJSONObject("avatar_thumb"));
            if (out.avatar.isEmpty()) out.avatar = firstUrl(author.optJSONObject("avatar_medium"));
        }
        JSONArray images = item.optJSONArray("images");
        if (images != null && images.length() > 0) {
            out.gallery = true;
            for (int i = 0; i < images.length(); i++) {
                JSONObject img = images.optJSONObject(i);
                if (img == null) continue;
                String u = firstUrl(img);
                if (u.isEmpty()) u = firstArray(img.optJSONArray("download_url_list"));
                if (!u.isEmpty()) out.images.add(u);
            }
            if (out.images.isEmpty()) throw new IOException("图集里没有可用的图片地址");
            out.coverUrl = out.images.get(0);
        } else {
            JSONObject video = item.optJSONObject("video");
            if (video == null) throw new IOException("这个作品里没有视频或图片");
            String play = pickVideoUrl(video);
            if (play.isEmpty()) throw new IOException("没有找到视频地址（作品可能受限或需要登录）");
            out.videoUrl = makeNoWatermark(play);
            out.coverUrl = firstUrl(video.optJSONObject("cover"));
            if (out.coverUrl.isEmpty()) out.coverUrl = firstUrl(video.optJSONObject("origin_cover"));
            if (out.coverUrl.isEmpty()) out.coverUrl = firstUrl(video.optJSONObject("dynamic_cover"));
            out.durationMs = video.optLong("duration", 0L);
        }
        JSONObject music = item.optJSONObject("music");
        if (music != null) out.musicUrl = firstUrl(music.optJSONObject("play_url"));
        if (out.title.isEmpty()) out.title = out.gallery ? "抖音图集" : "抖音视频";
        if (out.author.isEmpty()) out.author = "抖音用户";
        return out;
    }

    /** 优先从 bit_rate 列表里挑码率最高的一档，没有再退回 video.play_addr。 */
    private static String pickVideoUrl(JSONObject video) {
        JSONArray rates = video.optJSONArray("bit_rate");
        if (rates != null) {
            String best = "";
            long bestScore = -1;
            for (int i = 0; i < rates.length(); i++) {
                JSONObject b = rates.optJSONObject(i);
                if (b == null) continue;
                String u = firstUrl(b.optJSONObject("play_addr"));
                if (u.isEmpty()) continue;
                long score = b.optLong("bit_rate", 0L);
                String gear = b.optString("gear_name", "");
                if (score <= 0 && gear.contains("1080")) score = 1;
                if (score > bestScore) {
                    bestScore = score;
                    best = u;
                }
            }
            if (!best.isEmpty()) return best;
        }
        return firstUrl(video.optJSONObject("play_addr"));
    }

    /** playwm → play 去掉下载水印，并把 ratio 提升到 1080p（没有 1080p 时抖音会自动回退）。 */
    static String makeNoWatermark(String url) {
        if (url == null) return "";
        String u = url.replace("/playwm/", "/play/");
        if (u.contains("playwm")) u = u.replace("playwm", "play");
        u = RATIO_PARAM.matcher(u).replaceAll("$1ratio=1080p");
        return u;
    }

    private static String cleanTitle(String desc) {
        if (desc == null) return "";
        String s = desc.replace("\r", " ").replace("\n", " ").trim();
        if (s.length() > 120) s = s.substring(0, 120).trim();
        return s;
    }

    private static String firstUrl(JSONObject obj) {
        if (obj == null) return "";
        return firstArray(obj.optJSONArray("url_list"));
    }

    private static String firstArray(JSONArray arr) {
        if (arr == null) return "";
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) return s;
        }
        return "";
    }

    // ------------------------------------------------------------------
    // 文件名 / 扩展名工具
    // ------------------------------------------------------------------

    /** 把作品文案清洗成可用文件名（去掉路径/非法字符，最长 36 字）。 */
    public static String safeName(String title, String fallback) {
        String s = title == null ? "" : title;
        s = s.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t#]", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > 36) s = s.substring(0, 36).trim();
        if (s.isEmpty()) s = (fallback == null || fallback.trim().isEmpty()) ? "douyin" : fallback.trim();
        return s;
    }

    /** 根据图片 URL 猜扩展名（抖音图片实际多为 webp）。 */
    public static String imageExt(String url) {
        if (url == null) return "webp";
        String u = url.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        if (u.endsWith(".png")) return "png";
        if (u.endsWith(".gif")) return "gif";
        if (u.endsWith(".jpeg") || u.endsWith(".jpg")) return "jpg";
        if (u.endsWith(".webp")) return "webp";
        return "webp";
    }
}