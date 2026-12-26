package com.bxdownload.engine;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Locale;

/** 解析用户粘贴的链接：普通 http(s) 直链 + 迅雷专用链 thunder://。 */
public final class LinkParser {
    private LinkParser() {}

    public static final class Result {
        public final ArrayList<String> links = new ArrayList<>();
        public final ArrayList<String> problems = new ArrayList<>();
    }

    /** thunder:// 专用链的格式：thunder:// + Base64("AA" + 真实地址 + "ZZ") */
    public static String decodeThunder(String link) throws Exception {
        String s = link.trim();
        int p = s.indexOf("://");
        String raw = p >= 0 ? s.substring(p + 3) : s.substring(s.indexOf(':') + 1);
        raw = Util.urlDecode(raw.trim());
        raw = raw.replace('-', '+').replace('_', '/');
        while (raw.length() % 4 != 0) raw += "=";
        byte[] data = Base64.getDecoder().decode(raw);
        String text = Util.strictDecode(data, StandardCharsets.UTF_8);
        if (text == null) text = new String(data, Charset.forName("GB18030"));
        if (text.startsWith("AA")) text = text.substring(2);
        if (text.endsWith("ZZ")) text = text.substring(0, text.length() - 2);
        return text.trim();
    }

    /** 把链接里的中文、空格等转成 %XX 编码，否则网络库会报错。 */
    public static String normalizeUrl(String url) {
        url = url.trim();
        boolean ascii = true;
        for (int i = 0; i < url.length(); i++) {
            if (url.charAt(i) > 127) {
                ascii = false;
                break;
            }
        }
        if (ascii) return url.replace(" ", "%20");
        String safe = ":/?#[]@!$&'()*+,;=%~-._";
        StringBuilder sb = new StringBuilder();
        for (byte b : url.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || safe.indexOf(c) >= 0) {
                sb.append((char) c);
            } else {
                sb.append('%').append(String.format(Locale.US, "%02X", c));
            }
        }
        return sb.toString();
    }

    private static String stripQuotes(String s) {
        while (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            s = s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    public static Result parseLinks(String text) {
        Result res = new Result();
        if (text == null) return res;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String rawLine : text.split("\\r?\\n")) {
            String line = stripQuotes(rawLine.trim());
            if (line.isEmpty()) continue;
            String low = line.toLowerCase(Locale.ROOT);
            if (low.startsWith("thunder://") || low.startsWith("thunder:")) {
                try {
                    line = decodeThunder(line);
                } catch (Exception e) {
                    res.problems.add("thunder 链接解码失败，已跳过：" + shorten(rawLine, 60));
                    continue;
                }
                low = line.toLowerCase(Locale.ROOT);
            }
            if (low.startsWith("magnet:")) {
                res.problems.add("不支持磁力链接（magnet）：磁力链接需要 BT 下载引擎，请用迅雷客户端打开。");
                continue;
            }
            if (!low.startsWith("http://") && !low.startsWith("https://")) {
                res.problems.add("无法识别的链接，已跳过：" + shorten(rawLine, 60));
                continue;
            }
            line = normalizeUrl(line);
            if (seen.add(line)) res.links.add(line);
        }
        return res;
    }

    /**
     * 从用户粘贴的文字 / 链接里识别提取码（4 位字母数字）：
     *  - “提取码: abcd”“提取码：abcd”“密码 abcd”“pwd=abcd”“passcode=abcd”
     *  - 链接参数 ?pwd=abcd / &pwd=abcd / ?passcode=abcd
     */
    public static String extractCode(String text) {
        if (text == null || text.isEmpty()) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(?:提取码|提取碼|访问码|訪問碼|密码|密碼|pwd|passcode|password|code)\\s*[:：=]?\\s*([A-Za-z0-9]{4})(?![A-Za-z0-9])")
                .matcher(text);
        if (m.find()) return m.group(1);
        return "";
    }

    /** 链接本身是否已经带了 pwd / passcode 参数。 */
    public static boolean hasPwdParam(String url) {
        if (url == null) return false;
        String low = url.toLowerCase(Locale.ROOT);
        return low.contains("pwd=") || low.contains("passcode=");
    }

    /** 给需要提取码的网盘分享链接自动附上提取码（已带 pwd 的不重复加）。 */
    public static String attachCode(String url, String code) {
        if (url == null || code == null || code.trim().isEmpty()) return url;
        if (hasPwdParam(url)) return url;
        String low = url.toLowerCase(Locale.ROOT);
        boolean share = low.contains("pan.baidu.com") || low.contains("pan.quark.cn")
                || low.contains("drive.uc.cn") || low.contains("pan.xunlei.com")
                || low.contains("aliyundrive.com") || low.contains("alipan.com")
                || low.contains("cloud.189.cn") || low.contains("123pan.com") || low.contains("123684.com");
        if (!share) return url;
        int hash = url.indexOf('#');
        String base = hash >= 0 ? url.substring(0, hash) : url;
        String tail = hash >= 0 ? url.substring(hash) : "";
        return base + (base.contains("?") ? "&" : "?") + "pwd=" + code.trim() + tail;
    }

    /** 链接是否像“需要提取码的网盘分享页”。 */
    public static boolean isSharePage(String url) {
        if (url == null) return false;
        String low = url.toLowerCase(Locale.ROOT);
        return low.contains("pan.baidu.com/s/") || low.contains("pan.quark.cn/s/")
                || low.contains("drive.uc.cn/s/") || low.contains("pan.xunlei.com/s/")
                || low.contains("alipan.com/s/") || low.contains("aliyundrive.com/s/");
    }

    private static String shorten(String s, int n) {
        s = s.trim();
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }
}