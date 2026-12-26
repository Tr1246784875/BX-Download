package com.bxdownload.engine;

import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 纯 Java 的小工具：格式化、文件名处理、错误提示。不依赖任何 Android 类，方便在电脑上跑测试。 */
public final class Util {
    private Util() {}

    public static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

    public static String humanSize(long n) {
        if (n < 0) return "--";
        if (n < 1024) return n + " B";
        double v = n;
        int i = 0;
        while (v >= 1024 && i < UNITS.length - 1) {
            v /= 1024.0;
            i++;
        }
        return v < 100 ? String.format(Locale.US, "%.2f %s", v, UNITS[i])
                : String.format(Locale.US, "%.1f %s", v, UNITS[i]);
    }

    public static String fmtSpeed(double bps) {
        if (bps <= 0) return "--";
        return humanSize((long) bps) + "/s";
    }

    public static String humanTime(double seconds) {
        if (Double.isNaN(seconds) || seconds < 0 || Double.isInfinite(seconds)) return "--";
        long s = (long) seconds;
        if (s < 60) return s + " 秒";
        long m = s / 60, sec = s % 60;
        if (m < 60) return m + " 分 " + String.format(Locale.US, "%02d 秒", sec);
        long h = m / 60;
        m %= 60;
        if (h < 24) return h + " 时 " + String.format(Locale.US, "%02d 分", m);
        return (h / 24) + " 天 " + (h % 24) + " 时";
    }

    public static String friendlyHttpError(int code) {
        switch (code) {
            case 400:
                return "请求无效（HTTP 400），请检查链接是否完整。";
            case 401:
            case 403:
                return "服务器拒绝访问（HTTP " + code + "）——链接可能已过期，或者该链接需要登录校验/Cookie。"
                        + "请回到迅雷重新复制新的下载链接。";
            case 404:
                return "文件不存在（HTTP 404）——链接可能已失效，请重新复制下载链接。";
            case 410:
                return "链接已失效（HTTP 410）——请重新复制下载链接。";
            case 416:
                return "服务器拒绝续传请求（HTTP 416）——文件可能已变化，请取消后重新下载。";
            case 429:
                return "请求太频繁（HTTP 429）——服务器要求稍后再试。";
            default:
                if (code >= 500 && code < 600) return "服务器暂时出错（HTTP " + code + "）——请稍后重试。";
                return "HTTP 错误 " + code;
        }
    }

    public static boolean isFatalHttp(int code) {
        return code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 416;
    }

    public static String errText(Throwable e) {
        String msg = e.getMessage() == null ? "" : e.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (e instanceof SocketTimeoutException || lower.contains("timed out") || lower.contains("timeout")) {
            return "连接超时";
        }
        if (lower.contains("refused")) return "服务器拒绝连接";
        if (lower.contains("unable to resolve host") || lower.contains("unknownhost")
                || lower.contains("name or service not known") || lower.contains("nodename nor servname")) {
            return "域名解析失败（请检查网络或链接是否写对）";
        }
        if (lower.contains("cleartext")) return "该链接是 http 明文地址，被系统拦截了";
        return msg.isEmpty() ? e.getClass().getSimpleName() : msg;
    }

    // ------------------------------------------------------------------
    // 文件名
    // ------------------------------------------------------------------

    private static final String[] WIN_RESERVED = {
            "CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    };

    public static String sanitizeFilename(String name) {
        if (name == null || name.isEmpty()) return "";
        name = name.replace("\u0000", "");
        name = name.replaceAll("[<>:\"/\\\\|?*\\x00-\\x1f]", "_");
        name = name.trim();
        while (name.endsWith(".") || name.endsWith(" ")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty()) return "";
        String upper = name.toUpperCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot).toUpperCase(Locale.ROOT) : "";
        for (String r : WIN_RESERVED) {
            if (upper.equals(r) || (dot > 0 && stem.equals(r))) {
                name = "_" + name;
                break;
            }
        }
        if (name.length() > 160) {
            int d = name.lastIndexOf('.');
            String ext = d > 0 ? name.substring(d) : "";
            if (!ext.isEmpty() && ext.length() <= 10) {
                name = name.substring(0, 160 - ext.length()) + ext;
            } else {
                name = name.substring(0, 160);
            }
        }
        return name;
    }

    public static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** 把 HTTP 头里按 ISO-8859-1 读出来的文件名，尽量还原成 UTF-8 或 GBK 中文。 */
    public static String fixHeaderCharset(String name) {
        boolean hasHigh = false;
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) > 127) {
                hasHigh = true;
                break;
            }
        }
        if (!hasHigh) return name;
        byte[] bytes = name.getBytes(StandardCharsets.ISO_8859_1);
        String utf8 = strictDecode(bytes, StandardCharsets.UTF_8);
        if (utf8 != null) return utf8;
        String gbk = strictDecode(bytes, Charset.forName("GB18030"));
        return gbk != null ? gbk : name;
    }

    public static String strictDecode(byte[] bytes, Charset cs) {
        CharsetDecoder dec = cs.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return dec.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    public static String filenameFromHeaders(String contentDisposition, String url) {
        String name = "";
        String cd = contentDisposition == null ? "" : contentDisposition;
        if (!cd.isEmpty()) {
            Matcher m = Pattern.compile("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", Pattern.CASE_INSENSITIVE).matcher(cd);
            if (m.find()) {
                name = urlDecode(m.group(1).trim().replace("\"", ""));
            }
            if (name.isEmpty()) {
                Matcher m2 = Pattern.compile("filename\\s*=\\s*\"([^\"]*)\"", Pattern.CASE_INSENSITIVE).matcher(cd);
                boolean found = m2.find();
                if (!found) {
                    m2 = Pattern.compile("filename\\s*=\\s*([^;]+)", Pattern.CASE_INSENSITIVE).matcher(cd);
                    found = m2.find();
                }
                if (found) {
                    name = fixHeaderCharset(m2.group(1).trim().replaceAll("^\"|\"$", ""));
                }
            }
        }
        if (name.isEmpty()) {
            try {
                String p = new URL(url).getPath();
                int i = p.lastIndexOf('/');
                name = urlDecode(i >= 0 ? p.substring(i + 1) : p);
            } catch (Exception ignore) {
                name = "";
            }
        }
        String clean = sanitizeFilename(name);
        return clean.isEmpty() ? "download.bin" : clean;
    }

    // ------------------------------------------------------------------
    // MIME 猜测（点“打开”时给系统用）
    // ------------------------------------------------------------------

    private static final Map<String, String> MIME = new HashMap<>();

    static {
        MIME.put("mp4", "video/mp4");
        MIME.put("m4v", "video/mp4");
        MIME.put("mkv", "video/x-matroska");
        MIME.put("avi", "video/x-msvideo");
        MIME.put("mov", "video/quicktime");
        MIME.put("webm", "video/webm");
        MIME.put("flv", "video/x-flv");
        MIME.put("ts", "video/mp2t");
        MIME.put("rmvb", "video/vnd.rn-realvideo");
        MIME.put("3gp", "video/3gpp");
        MIME.put("wmv", "video/x-ms-wmv");
        MIME.put("m2ts", "video/mp2t");
        MIME.put("mpg", "video/mpeg");
        MIME.put("mpeg", "video/mpeg");
        MIME.put("mp3", "audio/mpeg");
        MIME.put("m4a", "audio/mp4");
        MIME.put("flac", "audio/flac");
        MIME.put("wav", "audio/x-wav");
        MIME.put("aac", "audio/aac");
        MIME.put("ogg", "audio/ogg");
        MIME.put("jpg", "image/jpeg");
        MIME.put("jpeg", "image/jpeg");
        MIME.put("png", "image/png");
        MIME.put("gif", "image/gif");
        MIME.put("webp", "image/webp");
        MIME.put("bmp", "image/bmp");
        MIME.put("pdf", "application/pdf");
        MIME.put("txt", "text/plain");
        MIME.put("epub", "application/epub+zip");
        MIME.put("zip", "application/zip");
        MIME.put("rar", "application/x-rar-compressed");
        MIME.put("7z", "application/x-7z-compressed");
        MIME.put("apk", "application/vnd.android.package-archive");
        MIME.put("doc", "application/msword");
        MIME.put("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        MIME.put("xls", "application/vnd.ms-excel");
        MIME.put("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        MIME.put("ppt", "application/vnd.ms-powerpoint");
        MIME.put("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
        MIME.put("torrent", "application/x-bittorrent");
        MIME.put("iso", "application/octet-stream");
    }

    /** 是否是可以在线播放的视频文件扩展名（实际能否解码由系统播放器决定）。 */
    public static boolean isVideoName(String name) {
        if (name == null) return false;
        int i = name.lastIndexOf('.');
        if (i <= 0) return false;
        String ext = name.substring(i + 1).toLowerCase(Locale.ROOT);
        switch (ext) {
            case "mp4":
            case "m4v":
            case "mkv":
            case "mov":
            case "webm":
            case "flv":
            case "ts":
            case "3gp":
            case "avi":
            case "rmvb":
            case "wmv":
            case "m2ts":
            case "mpg":
            case "mpeg":
                return true;
            default:
                return false;
        }
    }

    public static String guessMime(String name) {
        if (name != null) {
            int i = name.lastIndexOf('.');
            if (i > 0) {
                String m = MIME.get(name.substring(i + 1).toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        return "application/octet-stream";
    }
}