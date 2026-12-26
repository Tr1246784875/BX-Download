package com.bxdownload.video;

import com.bxdownload.engine.LinkParser;
import com.bxdownload.engine.Util;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本机在线视频流代理（只监听 127.0.0.1 临时端口）。
 *
 * 系统播放器直接播放网盘直链时无法稳定携带 Cookie / Referer / 指定 UA，这里做一层纯转发：
 *  - 播放器请求 http://127.0.0.1:port/v/&lt;token&gt;，代理补上 Cookie / Referer / UA 去请求上游；
 *  - 透传 Range，把上游的 206 / Content-Range / Content-Length 原样回给播放器，支持拖动进度；
 *  - 手动跟随 301/302/303/307/308 重定向；
 *  - 遇到 m3u8 播放列表时，把里面的子列表 / 分片 / 密钥 URI 改写成同样走本机代理的地址。
 *
 * 纯 Java 实现，不依赖 Android 类，方便在电脑 JVM 上单独验证。
 */
public final class VideoProxyServer {
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final int MAX_REDIRECTS = 8;
    private static final int COPY_BUF = 32 * 1024;
    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]+)\"");

    private static VideoProxyServer instance;

    private final ServerSocket server;
    private final ExecutorService pool;
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicInteger seq = new AtomicInteger();

    private static final class Session {
        final String url;
        final String cookie;
        final String referer;
        final String ua;
        final String title;
        volatile String lastError = "";
        volatile String stage = "等待播放器连接";
        volatile int reqCount = 0;
        volatile long sentBytes = 0;

        Session(String url, String cookie, String referer, String ua, String title) {
            this.url = url;
            this.cookie = cookie == null ? "" : cookie.trim();
            this.referer = referer == null ? "" : referer.trim();
            this.ua = (ua == null || ua.trim().isEmpty()) ? Util.UA : ua.trim();
            this.title = title == null ? "" : title.trim();
        }
    }

    private static final class Request {
        String method = "GET";
        String path = "/";
        final Map<String, String> headers = new HashMap<>();
    }

    private VideoProxyServer() throws IOException {
        server = new ServerSocket();
        server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 16);
        pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "bx-video-proxy");
            t.setDaemon(true);
            return t;
        });
        Thread accept = new Thread(this::acceptLoop, "bx-video-accept");
        accept.setDaemon(true);
        accept.start();
    }

    private static synchronized VideoProxyServer get() throws IOException {
        if (instance == null) instance = new VideoProxyServer();
        return instance;
    }

    /**
     * 登记一个视频源，返回给系统播放器使用的本机地址。
     * 调用方在退出播放页时用 {@link #unregister(String)} 释放。
     */
    public static String register(String url, String cookie, String referer, String userAgent, String title) throws IOException {
        if (url == null || url.trim().isEmpty()) throw new IOException("缺少视频地址");
        VideoProxyServer srv = get();
        Session s = new Session(LinkParser.normalizeUrl(url), cookie, referer, userAgent, title);
        return srv.addSession(s);
    }

    private String addSession(Session s) {
        String token = Integer.toString(seq.incrementAndGet(), 36) + Long.toString(System.nanoTime() & 0xFFFFFFFL, 36);
        sessions.put(token, s);
        return "http://127.0.0.1:" + server.getLocalPort() + "/v/" + token;
    }

    private static String tokenOf(String localUrl) {
        if (localUrl == null) return "";
        int q = localUrl.indexOf('?');
        String u = q >= 0 ? localUrl.substring(0, q) : localUrl;
        int p = u.lastIndexOf('/');
        return p >= 0 ? u.substring(p + 1) : "";
    }

    /** 释放一个本机播放地址（只移除登记信息，不关停代理线程）。 */
    public static void unregister(String localUrl) {
        if (instance == null || localUrl == null) return;
        String token = tokenOf(localUrl);
        if (!token.isEmpty()) instance.sessions.remove(token);
    }

    /** 最近一次代理失败的原因（例如上游返回 403/404、返回了网页），没有则为空串。 */
    public static String lastError(String localUrl) {
        if (instance == null) return "";
        Session s = instance.sessions.get(tokenOf(localUrl));
        return s == null ? "" : s.lastError;
    }

    /** 当前代理进度（给播放页加载提示用）：请求次数、上游阶段、已发送字节、最近错误。 */
    public static String stats(String localUrl) {
        if (instance == null) return "";
        Session s = instance.sessions.get(tokenOf(localUrl));
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(s.stage).append(" · 请求 ").append(s.reqCount).append(" 次 · 已发送 ").append(Util.humanSize(s.sentBytes));
        if (s.lastError != null && !s.lastError.isEmpty()) sb.append(" · ").append(s.lastError);
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 接入与请求读取
    // ------------------------------------------------------------------

    private void acceptLoop() {
        while (!server.isClosed()) {
            try {
                final Socket sock = server.accept();
                pool.execute(() -> handle(sock));
            } catch (IOException e) {
                if (server.isClosed()) break;
            } catch (Throwable ignore) {
            }
        }
    }

    private void handle(Socket sock) {
        try (Socket s = sock) {
            try {
                s.setTcpNoDelay(true);
            } catch (Throwable ignore) {
            }
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            Request req = readRequest(in);
            if (req == null) return;
            Session session = sessions.get(tokenOf(req.path));
            if (session == null) {
                sendText(out, 404, "Not Found", "播放地址已失效，请返回重新打开");
                return;
            }
            if (!"GET".equalsIgnoreCase(req.method) && !"HEAD".equalsIgnoreCase(req.method)) {
                sendText(out, 405, "Method Not Allowed", "Method Not Allowed");
                return;
            }
            session.reqCount++;
            session.stage = "已收到播放器请求，连接视频源…";
            proxy(session, req, out);
        } catch (Throwable ignore) {
        }
    }

    private static Request readRequest(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(1024);
        int b;
        int state = 0;
        while ((b = in.read()) != -1) {
            buf.write(b);
            if (state == 0 && b == '\r') state = 1;
            else if (state == 1 && b == '\n') state = 2;
            else if (state == 2 && b == '\r') state = 3;
            else if (state == 3 && b == '\n') break;
            else state = (b == '\r') ? 1 : 0;
            if (buf.size() > 32768) return null;
        }
        if (buf.size() == 0) return null;
        String head = new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
        String[] lines = head.split("\r\n");
        if (lines.length == 0 || lines[0].trim().isEmpty()) return null;
        String[] parts = lines[0].split(" ");
        Request r = new Request();
        r.method = parts.length > 0 ? parts[0] : "GET";
        r.path = parts.length > 1 ? parts[1] : "/";
        for (int i = 1; i < lines.length; i++) {
            int idx = lines[i].indexOf(':');
            if (idx <= 0) continue;
            String k = lines[i].substring(0, idx).trim().toLowerCase(Locale.ROOT);
            String v = lines[i].substring(idx + 1).trim();
            if (!k.isEmpty()) r.headers.put(k, v);
        }
        return r;
    }

    // ------------------------------------------------------------------
    // 转发
    // ------------------------------------------------------------------

    private void proxy(Session session, Request req, OutputStream out) {
        boolean headerSent = false;
        try {
            URL current = new URL(session.url);
            HttpURLConnection conn = null;
            int code = 0;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                conn = (HttpURLConnection) current.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setUseCaches(false);
                conn.setRequestProperty("User-Agent", session.ua);
                conn.setRequestProperty("Accept", "*/*");
                conn.setRequestProperty("Accept-Encoding", "identity");
                if (!session.referer.isEmpty()) conn.setRequestProperty("Referer", session.referer);
                if (!session.cookie.isEmpty()) conn.setRequestProperty("Cookie", session.cookie);
                String range = req.headers.get("range");
                if (range != null && !range.isEmpty()) conn.setRequestProperty("Range", range);
                conn.setRequestMethod("HEAD".equalsIgnoreCase(req.method) ? "HEAD" : "GET");
                code = conn.getResponseCode();
                if (isRedirect(code)) {
                    String loc = conn.getHeaderField("Location");
                    if (loc != null && !loc.trim().isEmpty() && hop < MAX_REDIRECTS) {
                        URL next = new URL(current, LinkParser.normalizeUrl(loc.trim()));
                        conn.disconnect();
                        current = next;
                        continue;
                    }
                }
                break;
            }
            if (conn == null) throw new IOException("无法建立连接");
            session.stage = "视频源返回 HTTP " + code + "，读取视频流…";

            if (code != 200 && code != 206) {
                String detail = httpHint(code);
                session.lastError = detail;
                conn.disconnect();
                sendText(out, 502, "Bad Gateway", detail);
                return;
            }

            String ctype = conn.getContentType();
            String lowerType = ctype == null ? "" : ctype.toLowerCase(Locale.ROOT);
            if (lowerType.contains("text/html") || lowerType.contains("application/json")) {
                session.lastError = (code == 200 ? "播放地址返回了网页或提示信息，而不是视频" : httpHint(code))
                        + "（直链可能已过期、需要会员，或登录已失效）";
                conn.disconnect();
                sendText(out, 502, "Bad Gateway", session.lastError);
                return;
            }

            if (isPlaylist(current.toString(), lowerType)) {
                if ("HEAD".equalsIgnoreCase(req.method)) {
                    byte[] empty = new byte[0];
                    writeCommonHeaders(out, 200, "application/vnd.apple.mpegurl", empty.length, null, "bytes");
                    headerSent = true;
                    out.flush();
                    conn.disconnect();
                    return;
                }
                InputStream pin = conn.getInputStream();
                ByteArrayOutputStream raw = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = pin.read(b)) != -1) raw.write(b, 0, n);
                pin.close();
                conn.disconnect();
                String text = new String(raw.toByteArray(), StandardCharsets.UTF_8);
                if (!text.contains("#EXTM3U")) {
                    session.lastError = "播放地址返回的内容不是有效的视频播放列表";
                    sendText(out, 502, "Bad Gateway", session.lastError);
                    return;
                }
                byte[] rewritten = rewritePlaylist(text, current, session).getBytes(StandardCharsets.UTF_8);
                writeCommonHeaders(out, 200, "application/vnd.apple.mpegurl", rewritten.length, null, "bytes");
                headerSent = true;
                out.write(rewritten);
                out.flush();
                return;
            }

            String mime = resolveMime(ctype, session.title, session.url);
            String contentRange = conn.getHeaderField("Content-Range");
            long contentLength = parseLength(conn.getHeaderField("Content-Length"));
            if (contentLength < 0) {
                long crLen = contentRangeLength(contentRange);
                if (crLen > 0) contentLength = crLen;
            }
            String acceptRanges = conn.getHeaderField("Accept-Ranges");
            if (acceptRanges == null || acceptRanges.isEmpty()) acceptRanges = "bytes";
            int status = (code == 206) ? 206 : 200;
            long skipBytes = 0;
            long sendLength = contentLength;
            // 有些 CDN 忽略 Range 请求、直接回 200 全量。这里按客户端请求的 Range 自己切片回 206，
            // 否则系统播放器拖动进度时会失败或从头重播。
            String reqRange = req.headers.get("range");
            if (code == 200 && reqRange != null && !reqRange.isEmpty() && contentLength > 0) {
                long[] rr = parseRequestRange(reqRange, contentLength);
                if (rr != null) {
                    status = 206;
                    contentRange = "bytes " + rr[0] + "-" + rr[1] + "/" + contentLength;
                    skipBytes = rr[0];
                    sendLength = rr[1] - rr[0] + 1;
                }
            }
            writeCommonHeaders(out, status, mime, sendLength, status == 206 ? contentRange : null, acceptRanges);
            headerSent = true;
            if ("HEAD".equalsIgnoreCase(req.method)) {
                out.flush();
                conn.disconnect();
                return;
            }

            InputStream body = conn.getInputStream();
            byte[] buf = new byte[COPY_BUF];
            if (skipBytes > 0) {
                long toSkip = skipBytes;
                while (toSkip > 0) {
                    long skipped = body.skip(toSkip);
                    if (skipped <= 0) {
                        if (body.read() == -1) break;
                        skipped = 1;
                    }
                    toSkip -= skipped;
                }
            }
            long remaining = sendLength;
            int n;
            while ((n = body.read(buf)) != -1) {
                if (remaining >= 0) {
                    if (remaining <= 0) break;
                    int writeLen = (int) Math.min(n, remaining);
                    out.write(buf, 0, writeLen);
                    session.sentBytes += writeLen;
                    remaining -= writeLen;
                    if (remaining <= 0) break;
                } else {
                    out.write(buf, 0, n);
                    session.sentBytes += n;
                }
            }
            out.flush();
            body.close();
            conn.disconnect();
        } catch (Throwable e) {
            if (!headerSent) {
                String msg = "读取视频流失败：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
                        + "（链接可能已过期或网络不可用）";
                session.lastError = msg;
                try {
                    sendText(out, 502, "Bad Gateway", msg);
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static boolean isPlaylist(String url, String lowerType) {
        if (lowerType.contains("mpegurl") || lowerType.contains("m3u")) return true;
        String u = url.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        return u.endsWith(".m3u8") || u.endsWith(".m3u");
    }

    private static String resolveMime(String contentType, String title, String url) {
        String base = contentType == null ? "" : contentType.trim();
        String lower = base.toLowerCase(Locale.ROOT);
        if (lower.startsWith("video/") || lower.startsWith("audio/")) return base;
        String guess = Util.guessMime(title);
        if (!"application/octet-stream".equals(guess)) return guess;
        try {
            String path = new URL(url).getPath();
            guess = Util.guessMime(path);
            if (!"application/octet-stream".equals(guess)) return guess;
        } catch (Throwable ignore) {
        }
        if (!base.isEmpty() && !lower.contains("octet-stream")) return base;
        return "video/mp4";
    }


    /** 解析客户端单段 Range（bytes=a-b / bytes=a- / bytes=-n），返回 [start, end]（闭区间）。 */
    private static long[] parseRequestRange(String header, long total) {
        if (header == null || total <= 0) return null;
        String h = header.trim();
        if (!h.toLowerCase(Locale.ROOT).startsWith("bytes=")) return null;
        h = h.substring(6).trim();
        if (h.isEmpty() || h.indexOf(',') >= 0) return null;
        int dash = h.indexOf('-');
        if (dash < 0) return null;
        String a = h.substring(0, dash).trim();
        String b = h.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (a.isEmpty()) {
                if (b.isEmpty()) return null;
                long suffix = Long.parseLong(b);
                if (suffix <= 0) return null;
                start = Math.max(0L, total - suffix);
                end = total - 1;
            } else {
                start = Long.parseLong(a);
                if (start < 0 || start >= total) return null;
                if (b.isEmpty()) {
                    end = total - 1;
                } else {
                    end = Long.parseLong(b);
                    if (end < start) return null;
                    if (end >= total) end = total - 1;
                }
            }
            return new long[]{start, end};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 从 Content-Range: bytes a-b/total 里算出本段长度；解析不了返回 -1。 */
    private static long contentRangeLength(String cr) {
        if (cr == null) return -1;
        String s = cr.trim();
        if (!s.toLowerCase(Locale.ROOT).startsWith("bytes ")) return -1;
        int dash = s.indexOf('-', 6);
        int slash = s.indexOf('/');
        if (dash < 0 || slash < 0 || slash < dash) return -1;
        try {
            long a = Long.parseLong(s.substring(6, dash).trim());
            long b = Long.parseLong(s.substring(dash + 1, slash).trim());
            if (b < a) return -1;
            return b - a + 1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static long parseLength(String s) {
        if (s == null) return -1;
        try {
            long v = Long.parseLong(s.trim());
            return v < 0 ? -1 : v;
        } catch (Throwable e) {
            return -1;
        }
    }

    private static String httpHint(int code) {
        if (code == 401 || code == 403) return "服务器返回 HTTP " + code + "：没有权限访问（可能需要会员、登录已失效，或下载链接已过期）";
        if (code == 404) return "服务器返回 HTTP 404：视频文件不存在或链接已失效";
        if (code == 416) return "服务器返回 HTTP 416：请求的视频范围超出文件大小";
        if (code >= 500) return "服务器暂时不可用（HTTP " + code + "），请稍后再试";
        return "服务器返回 HTTP " + code + "：无法获取视频流";
    }

    private static void writeCommonHeaders(OutputStream out, int status, String mime, long length,
                                           String contentRange, String acceptRanges) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(status == 206 ? " Partial Content" : " OK").append("\r\n");
        sb.append("Content-Type: ").append(mime).append("\r\n");
        if (length >= 0) sb.append("Content-Length: ").append(length).append("\r\n");
        if (contentRange != null && !contentRange.isEmpty()) sb.append("Content-Range: ").append(contentRange).append("\r\n");
        if (acceptRanges != null && !acceptRanges.isEmpty()) sb.append("Accept-Ranges: ").append(acceptRanges).append("\r\n");
        sb.append("Cache-Control: no-store\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
    }

    private static void sendText(OutputStream out, int status, String reason, String body) throws IOException {
        byte[] bytes = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n");
        sb.append("Content-Type: text/plain; charset=utf-8\r\n");
        sb.append("Content-Length: ").append(bytes.length).append("\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.write(bytes);
        out.flush();
    }

    // ------------------------------------------------------------------
    // m3u8 播放列表改写
    // ------------------------------------------------------------------

    private String rewritePlaylist(String text, URL baseUrl, Session parent) {
        StringBuilder out = new StringBuilder();
        String[] lines = text.split("\r?\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                out.append('\n');
                continue;
            }
            if (trimmed.startsWith("#")) {
                out.append(rewriteUriAttributes(line, baseUrl, parent));
            } else {
                out.append(childUrl(trimmed, baseUrl, parent));
            }
            if (i < lines.length - 1) out.append('\n');
        }
        return out.toString();
    }

    private String rewriteUriAttributes(String line, URL baseUrl, Session parent) {
        if (!line.contains("URI=")) return line;
        Matcher m = URI_ATTR.matcher(line);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String uri = m.group(1);
            String repl;
            if (uri.startsWith("data:") || uri.startsWith("skd:")) {
                repl = m.group(0);
            } else {
                repl = "URI=\"" + childUrl(uri, baseUrl, parent) + "\"";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String childUrl(String rawUri, URL baseUrl, Session parent) {
        try {
            URL abs = new URL(baseUrl, rawUri);
            Session child = new Session(abs.toString(), parent.cookie, parent.referer, parent.ua, parent.title);
            return addSession(child);
        } catch (Throwable e) {
            return rawUri;
        }
    }
}