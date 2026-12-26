package com.bxdownload.cloud;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 网盘接口用的极简 HTTP 工具：只用 HttpURLConnection，不依赖第三方库。
 *  - GET 自动跟随重定向（最多 6 次）；
 *  - 返回状态码、正文、响应头（名字统一小写）。
 */
public final class CloudHttp {
    private CloudHttp() {}

    public static final class Resp {
        public int code;
        public String body = "";
        private final Map<String, List<String>> headers = new HashMap<>();

        public String header(String name) {
            List<String> l = headers.get(name.toLowerCase(Locale.ROOT));
            return (l == null || l.isEmpty()) ? null : l.get(0);
        }

        public List<String> headers(String name) {
            List<String> l = headers.get(name.toLowerCase(Locale.ROOT));
            return l == null ? new ArrayList<>() : l;
        }
    }

    /** 接口明确返回的业务错误（带网盘的 code）。 */
    public static class ApiException extends IOException {
        public final int apiCode;
        public final int httpCode;

        public ApiException(int apiCode, int httpCode, String message) {
            super(message);
            this.apiCode = apiCode;
            this.httpCode = httpCode;
        }
    }

    public static Resp request(String method, String url, String cookie, String referer, String userAgent,
                               String contentType, String body, int timeoutMs) throws IOException {
        Map<String, String> h = new LinkedHashMap<>();
        if (userAgent != null && !userAgent.isEmpty()) h.put("User-Agent", userAgent);
        if (referer != null && !referer.isEmpty()) h.put("Referer", referer);
        if (cookie != null && !cookie.isEmpty()) h.put("Cookie", cookie);
        return request(method, url, h, contentType, body, timeoutMs);
    }

    /** 通用版本：自己传任意请求头（迅雷网盘用 Authorization: Bearer ...）。 */
    public static Resp request(String method, String url, Map<String, String> headers,
                               String contentType, String body, int timeoutMs) throws IOException {
        String cur = url;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                        c.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
            }
            byte[] payload = null;
            if (body != null) {
                payload = body.getBytes("UTF-8");
                if (contentType != null) c.setRequestProperty("Content-Type", contentType);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(payload.length);
            }
            int code;
            try {
                if (payload != null) {
                    OutputStream os = c.getOutputStream();
                    os.write(payload);
                    os.close();
                }
                code = c.getResponseCode();
            } catch (IOException e) {
                c.disconnect();
                throw e;
            }
            if ("GET".equals(method) && (code == 301 || code == 302 || code == 303 || code == 307 || code == 308)) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("HTTP " + code);
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            Resp r = new Resp();
            r.code = code;
            for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                if (e.getKey() == null) continue;
                r.headers.put(e.getKey().toLowerCase(Locale.ROOT), new ArrayList<>(e.getValue()));
            }
            try {
                InputStream is = (code >= 200 && code < 400) ? c.getInputStream() : c.getErrorStream();
                if (is != null) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 8 * 1024 * 1024) break;
                    }
                    is.close();
                    r.body = new String(bos.toByteArray(), "UTF-8");
                }
            } catch (IOException ignore) {
            }
            c.disconnect();
            return r;
        }
        throw new IOException("重定向次数过多");
    }
}