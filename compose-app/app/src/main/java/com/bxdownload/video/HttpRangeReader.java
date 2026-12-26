package com.bxdownload.video;

import com.bxdownload.engine.LinkParser;
import com.bxdownload.engine.Util;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 带网盘鉴权头的随机读取 HTTP 视频源（纯 Java，可直接用 MediaDataSource 包给系统 MediaPlayer）。
 *
 * 为什么不直接把 http://127.0.0.1 的本机代理地址交给系统 MediaPlayer：
 * 在部分安卓机型上系统 MediaPlayer 的原生 HTTP 栈（MediaHTTPConnection）连接本机代理时会一直停在
 * prepareAsync 不回调（一直「加载中」）。这里改成由 App 自己用 HttpURLConnection 请求上游，
 * MediaPlayer 只通过 {@code readAt(position, ...)} 拉数据，彻底绕开系统播放器的 HTTP 栈。
 *
 *  - 首次 getSize() 用 Range: bytes=0-0 探测总长度，并处理 302/307 等重定向；
 *  - readAt 按位置顺序读：连续读复用同一条连接，跳转时重新发 Range 请求；
 *  - 上游忽略 Range 返回 200 时，自己跳过前 position 字节继续读；
 *  - 附带 Cookie / Referer / User-Agent，自动把 text/html、JSON 识别成「返回网页」错误。
 */
public final class HttpRangeReader implements Closeable {
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final int MAX_REDIRECTS = 8;

    private final String url;
    private final String cookie;
    private final String referer;
    private final String ua;

    private long total = -2; // -2 未探测；-1 未知；>=0 文件总长度
    private HttpURLConnection conn;
    private InputStream stream;
    private long streamPos = -1;

    private final AtomicLong bytesRead = new AtomicLong(0);
    private final AtomicLong requests = new AtomicLong(0);
    private volatile String lastError = "";
    private volatile long lastPosition = 0;

    public HttpRangeReader(String url, String cookie, String referer, String userAgent) {
        this.url = LinkParser.normalizeUrl(url == null ? "" : url.trim());
        this.cookie = cookie == null ? "" : cookie.trim();
        this.referer = referer == null ? "" : referer.trim();
        String u = userAgent == null ? "" : userAgent.trim();
        this.ua = u.isEmpty() ? Util.UA : u;
    }

    /** 视频总长度；无法确定时返回 -1。网络/权限错误记录到 lastError 并抛 IOException。 */
    public synchronized long size() throws IOException {
        if (total == -2) probe();
        return total;
    }

    private void probe() throws IOException {
        String err = null;
        try {
            HttpURLConnection c = open("bytes=0-0");
            try {
                int code = c.getResponseCode();
                long cl = parseLength(c.getHeaderField("Content-Length"));
                if (code == 206) {
                    long sz = contentRangeTotal(c.getHeaderField("Content-Range"));
                    if (sz > 0) total = sz;
                    else if (cl > 0) total = cl;
                    else total = -1;
                } else if (code == 200) {
                    total = cl >= 0 ? cl : -1;
                } else {
                    total = -1;
                }
                if (total < 0) {
                    // 有 Content-Range 但 total 是 * 时，再尝试解析本段
                    long seg = contentRangeLength(c.getHeaderField("Content-Range"));
                    if (seg > 0) total = seg;
                }
            } finally {
                try {
                    c.disconnect();
                } catch (Throwable ignore) {
                }
            }
        } catch (IOException e) {
            err = e.getMessage();
        }
        if (total < 0) {
            // 兜底：HEAD 一次看看有没有 Content-Length
            try {
                HttpURLConnection c = openHead();
                try {
                    long cl = parseLength(c.getHeaderField("Content-Length"));
                    if (cl > 0) {
                        total = cl;
                        err = null;
                    }
                } finally {
                    try {
                        c.disconnect();
                    } catch (Throwable ignore) {
                    }
                }
            } catch (IOException ignore) {
                if (err == null) err = ignore.getMessage();
            }
        }
        if (total < 0) {
            total = -1;
            if (err != null && !err.isEmpty()) {
                lastError = err;
                throw new IOException(err);
            }
        }
    }

    private HttpURLConnection openHead() throws IOException {
        URL current = new URL(url);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection c = (HttpURLConnection) current.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (!referer.isEmpty()) c.setRequestProperty("Referer", referer);
            if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
            c.setRequestMethod("HEAD");
            requests.incrementAndGet();
            int code = c.getResponseCode();
            if (isRedirect(code)) {
                String loc = c.getHeaderField("Location");
                if (loc != null && !loc.trim().isEmpty() && hop < MAX_REDIRECTS) {
                    URL next = new URL(current, LinkParser.normalizeUrl(loc.trim()));
                    c.disconnect();
                    current = next;
                    continue;
                }
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("视频源返回 HTTP " + code);
            }
            String lower = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
            if (lower.contains("text/html") || lower.contains("application/json")) {
                c.disconnect();
                throw new IOException("播放地址返回了网页或提示信息，而不是视频（直链可能已过期、需要会员，或登录已失效）");
            }
            return c;
        }
        throw new IOException("重定向次数过多");
    }

    /** 从 position 开始读最多 len 字节；返回实际读到的字节数，读到结尾返回 -1。 */
    public synchronized int read(long position, byte[] buffer, int offset, int len) throws IOException {
        if (len <= 0) return 0;
        try {
            if (total == -2) probe();
            if (total >= 0 && position >= total) return -1;
            int want = len;
            if (total > 0 && position + want > total) {
                want = (int) Math.max(0L, total - position);
            }
            if (want <= 0) return -1;
            if (stream == null || streamPos != position) {
                openAt(position);
            }
            // 最多凑够 64KB 就先返回，避免网盘限速时一次 readAt 长时间阻塞触发加载超时；
            // MediaDataSource 允许返回少于请求的字节数。
            int target = Math.min(want, 64 * 1024);
            int got = 0;
            while (got < target) {
                int r;
                try {
                    r = stream.read(buffer, offset + got, target - got);
                } catch (IOException e) {
                    if (got > 0) break;
                    // 连接可能被上游断开，重新按当前位置建立连接再试一次
                    openAt(position);
                    r = stream.read(buffer, offset, target);
                }
                if (r < 0) {
                    closeStreamLocked();
                    break;
                }
                if (r == 0) break;
                got += r;
                streamPos += r;
            }
            if (got <= 0) return -1;
            bytesRead.addAndGet(got);
            lastPosition = position + got;
            return got;
        } catch (IOException e) {
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            throw e;
        }
    }

    private void openAt(long position) throws IOException {
        closeStreamLocked();
        HttpURLConnection c = open("bytes=" + position + "-");
        int code = c.getResponseCode();
        InputStream in = c.getInputStream();
        if (code == 206) {
            long start = contentRangeStart(c.getHeaderField("Content-Range"));
            if (start >= 0 && start < position) {
                skipFully(in, position - start);
            } else if (start > position) {
                in.close();
                c.disconnect();
                throw new IOException("视频源返回的分段位置不正确");
            }
        } else {
            // 上游忽略 Range，返回了完整 200 流；自己跳过前面 position 字节
            if (position > 0) skipFully(in, position);
        }
        conn = c;
        stream = in;
        streamPos = position;
    }

    private void skipFully(InputStream in, long count) throws IOException {
        long left = count;
        byte[] scratch = null;
        while (left > 0) {
            long s = in.skip(left);
            if (s > 0) {
                left -= s;
                continue;
            }
            if (scratch == null) scratch = new byte[16 * 1024];
            int r = in.read(scratch, 0, (int) Math.min(scratch.length, left));
            if (r < 0) throw new IOException("视频流提前结束");
            left -= r;
        }
    }

    private HttpURLConnection open(String range) throws IOException {
        URL current = new URL(url);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection c = (HttpURLConnection) current.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (!referer.isEmpty()) c.setRequestProperty("Referer", referer);
            if (!cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
            if (range != null && !range.isEmpty()) c.setRequestProperty("Range", range);
            c.setRequestMethod("GET");
            requests.incrementAndGet();
            int code;
            try {
                code = c.getResponseCode();
            } catch (IOException e) {
                c.disconnect();
                throw e;
            }
            if (isRedirect(code)) {
                String loc = c.getHeaderField("Location");
                if (loc != null && !loc.trim().isEmpty() && hop < MAX_REDIRECTS) {
                    URL next = new URL(current, LinkParser.normalizeUrl(loc.trim()));
                    c.disconnect();
                    current = next;
                    continue;
                }
            }
            String lower = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
            if (code == 200 || code == 206) {
                if (lower.contains("text/html") || lower.contains("application/json")) {
                    c.disconnect();
                    throw new IOException("播放地址返回了网页或提示信息，而不是视频（直链可能已过期、需要会员，或登录已失效）");
                }
                return c;
            }
            if (lower.contains("text/html") || lower.contains("application/json")) {
                c.disconnect();
                throw new IOException("播放地址返回了网页或提示信息，而不是视频（直链可能已过期、需要会员，或登录已失效）");
            }
            String msg = httpHint(code);
            c.disconnect();
            throw new IOException(msg);
        }
        throw new IOException("重定向次数过多");
    }

    private void closeStreamLocked() {
        if (stream != null) {
            try {
                stream.close();
            } catch (Throwable ignore) {
            }
        }
        stream = null;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Throwable ignore) {
            }
        }
        conn = null;
        streamPos = -1;
    }

    @Override
    public synchronized void close() {
        closeStreamLocked();
    }

    public String statusText() {
        StringBuilder sb = new StringBuilder();
        sb.append("源读取 ").append(Util.humanSize(bytesRead.get())).append(" · 请求 ").append(requests.get()).append(" 次");
        if (total >= 0) sb.append(" · ").append(Util.humanSize(total));
        if (lastError != null && !lastError.isEmpty()) sb.append(" · ").append(lastError);
        return sb.toString();
    }

    public String lastError() {
        return lastError == null ? "" : lastError;
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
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

    /** Content-Range: bytes 0-0/12345 → 12345；解析不了返回 -1。 */
    private static long contentRangeTotal(String cr) {
        if (cr == null) return -1;
        int slash = cr.lastIndexOf('/');
        if (slash < 0) return -1;
        String tail = cr.substring(slash + 1).trim();
        if (tail.isEmpty() || "*".equals(tail)) return -1;
        try {
            return Long.parseLong(tail);
        } catch (Throwable e) {
            return -1;
        }
    }

    private static long contentRangeStart(String cr) {
        if (cr == null) return -1;
        String s = cr.trim();
        if (!s.toLowerCase(Locale.ROOT).startsWith("bytes ")) return -1;
        int dash = s.indexOf('-', 6);
        if (dash < 0) return -1;
        try {
            return Long.parseLong(s.substring(6, dash).trim());
        } catch (Throwable e) {
            return -1;
        }
    }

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
}