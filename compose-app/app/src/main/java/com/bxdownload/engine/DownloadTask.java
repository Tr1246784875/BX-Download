package com.bxdownload.engine;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一个下载任务：多连接分段下载 + 断点续传 + 暂停/继续/取消。
 * 纯 Java 实现（只用 java.*），不依赖 Android，方便在电脑 JVM 上跑单元测试。
 */
public class DownloadTask {
    public static final String WAITING = "等待";
    public static final String PROBING = "解析中";
    public static final String DOWNLOADING = "下载中";
    public static final String PAUSING = "暂停中";
    public static final String PAUSED = "已暂停";
    public static final String DONE = "已完成";
    public static final String ERROR = "出错";
    public static final String CANCELING = "正在取消";
    public static final String CANCELED = "已取消";

    public static final int BLOCK_SIZE = 64 * 1024;
    public static final int MAX_CONNECTIONS = 512;
    public static final int DEFAULT_CONNECTIONS = 16;
    private static final int MAX_RETRIES = 8;
    private static final int PROBE_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final long MIN_PIECE = 256 * 1024;
    private static final int CKPT_MAGIC = 0x584C444C; // "XLDL"

    public static class Segment {
        public volatile long start;
        public volatile long end; // end < 0 表示总大小未知（顺序流式下载）
        public volatile long pos;

        public Segment(long start, long end, long pos) {
            this.start = start;
            this.end = end;
            this.pos = pos;
        }
    }

    public static class ProbeException extends Exception {
        public ProbeException(String msg) {
            super(msg);
        }
    }

    static class ProbeInfo {
        boolean ranged;
        long total;
        String filename;
        String finalUrl;
    }

    // ---- 基础信息 ----
    public final String url;
    public final File saveDir;
    public final int connections;

    // ---- 可选的自定义请求头（网盘直链通常要带 Cookie / Referer / 指定 UA；为空时用默认值） ----
    private volatile String reqCookie = null;
    private volatile String reqReferer = null;
    private volatile String reqUserAgent = null;
    /** 任务来源网盘标识：quark / uc / baidu / direct，仅用于界面显示。 */
    public volatile String source = "";
    /** 界面已知的文件名（网盘文件列表里的名字）。设置后在探测阶段优先用它，而不是服务器返回的名字。 */
    private volatile String preferredName = "";

    // ---- 供界面读取的公开状态 ----
    public volatile String state = WAITING;
    public volatile String error = "";
    public volatile String filename = "";
    public volatile long total = 0;
    public volatile boolean ranged = false;
    public volatile File path;
    public volatile double speed = 0; // 字节/秒
    public volatile Segment[] segments = new Segment[0];

    // ---- Android 层“保存到系统下载文件夹”用的附加状态（电脑测试时用不到） ----
    public volatile boolean exporting = false;
    public volatile boolean exported = false;
    public volatile boolean exportTried = false;
    public volatile String exportNote = "";
    public volatile String savedUri = null; // content:// 地址（Android 10+）
    public volatile String savedPath = null; // 文件绝对路径（Android 8/9 导出后）

    // ---- 内部控制 ----
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean pauseRequested = false;
    private volatile boolean cancelFlag = false;
    private volatile String fatalError = "";
    private Thread runner;
    private final Object ckptLock = new Object();
    private final ArrayDeque<long[]> samples = new ArrayDeque<>(); // [nanoTime, bytesDone]

    public DownloadTask(String url, File saveDir, int connections) {
        this.url = LinkParser.normalizeUrl(url);
        this.saveDir = saveDir;
        this.connections = Math.max(1, Math.min(connections, MAX_CONNECTIONS));
    }

    /** 设置下载请求要携带的额外请求头（传 null 或空串表示用默认值）。需在 start() 之前调用。 */
    public void setRequestHeaders(String cookie, String referer, String userAgent) {
        this.reqCookie = emptyToNull(cookie);
        this.reqReferer = emptyToNull(referer);
        this.reqUserAgent = emptyToNull(userAgent);
    }

    private static String emptyToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }

    /** 预先指定文件名（网盘里显示的原始文件名）。需在 start() 之前调用。 */
    public void setPreferredName(String name) {
        if (name == null || name.trim().isEmpty()) {
            this.preferredName = "";
        } else {
            this.preferredName = Util.sanitizeFilename(name.trim());
        }
    }

    // ------------------------------------------------------------------
    // 对外操作
    // ------------------------------------------------------------------

    public synchronized void start() {
        if (state.equals(DOWNLOADING) || state.equals(PROBING) || state.equals(PAUSING) || state.equals(CANCELING)) {
            return;
        }
        if (state.equals(DONE) || state.equals(CANCELED)) return;
        pauseRequested = false;
        cancelFlag = false;
        fatalError = "";
        error = "";
        speed = 0;
        exporting = false;
        exported = false;
        exportTried = false;
        exportNote = "";
        savedUri = null;
        savedPath = null;
        state = PROBING;
        running.set(true);
        Thread t = new Thread(this::run, "xldl-runner");
        t.setDaemon(true);
        runner = t;
        t.start();
    }

    /** 暂停下载（进度会保存）。block=true 时等进度写完再返回。 */
    public void pause(boolean block, long timeoutMs) {
        synchronized (this) {
            if (!state.equals(DOWNLOADING) && !state.equals(PROBING)) return;
            pauseRequested = true;
            running.set(false);
            state = PAUSING;
        }
        Thread r = runner;
        if (block && r != null && r.isAlive()) {
            try {
                r.join(timeoutMs);
            } catch (InterruptedException ignore) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public void pause() {
        pause(false, 0);
    }

    /** 取消下载并删除未完成的文件。 */
    public void cancel() {
        boolean alive;
        synchronized (this) {
            if (state.equals(DONE) || state.equals(CANCELED)) return;
            cancelFlag = true;
            running.set(false);
            Thread r = runner;
            alive = r != null && r.isAlive();
            if (alive) {
                state = CANCELING;
            } else {
                removeFiles();
                speed = 0;
                state = CANCELED;
            }
        }
    }

    public long bytesDone() {
        long sum = 0;
        for (Segment s : segments) {
            long d = s.pos - s.start;
            if (d > 0) sum += d;
        }
        return sum;
    }

    public boolean isActive() {
        return state.equals(DOWNLOADING) || state.equals(PROBING) || state.equals(PAUSING);
    }

    public boolean isComplete() {
        if (state.equals(DONE)) return true;
        if (segments.length == 0) return false;
        for (Segment s : segments) {
            if (segPending(s)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 探测地址
    // ------------------------------------------------------------------

    HttpURLConnection openFollowing(String url, String rangeHeader, int timeoutMs) throws IOException {
        String cur = url;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("User-Agent", reqUserAgent != null ? reqUserAgent : Util.UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (reqReferer != null) c.setRequestProperty("Referer", reqReferer);
            if (reqCookie != null) c.setRequestProperty("Cookie", reqCookie);
            if (rangeHeader != null) c.setRequestProperty("Range", rangeHeader);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("HTTP " + code);
                URL base = new URL(cur);
                cur = new URL(base, loc).toString();
                continue;
            }
            return c;
        }
        throw new IOException("重定向次数过多");
    }

    ProbeInfo probe(String url) throws ProbeException {
        HttpURLConnection c = null;
        try {
            c = openFollowing(url, "bytes=0-0", PROBE_TIMEOUT_MS);
            int code = c.getResponseCode();
            ProbeInfo info = new ProbeInfo();
            if (code == 206) {
                String cr = c.getHeaderField("Content-Range");
                if (cr != null) {
                    Matcher m = Pattern.compile("/\\s*(\\d+)\\s*$").matcher(cr.trim());
                    if (m.find()) {
                        info.total = Long.parseLong(m.group(1));
                        info.ranged = info.total > 0;
                    }
                }
            } else if (code == 200) {
                String cl = c.getHeaderField("Content-Length");
                if (cl != null && cl.trim().matches("\\d+")) info.total = Long.parseLong(cl.trim());
            } else {
                throw new ProbeException(Util.friendlyHttpError(code));
            }
            info.finalUrl = c.getURL().toString();
            info.filename = Util.filenameFromHeaders(c.getHeaderField("Content-Disposition"), info.finalUrl);
            return info;
        } catch (ProbeException e) {
            throw e;
        } catch (Exception e) {
            throw new ProbeException("无法连接下载地址：" + Util.errText(e));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------------
    // 任务主流程
    // ------------------------------------------------------------------

    private void run() {
        try {
            if (segments.length == 0) {
                ProbeInfo info = probe(url);
                filename = (preferredName != null && !preferredName.isEmpty()) ? preferredName : info.filename;
                total = info.total;
                ranged = info.ranged && total > 0;
                if (!saveDir.exists()) saveDir.mkdirs();
                if (total > 0) {
                    long free = saveDir.getUsableSpace();
                    if (free > 0 && free < total + 8L * 1024 * 1024) {
                        throw new ProbeException("磁盘空间不足：需要 " + Util.humanSize(total)
                                + "，当前可用 " + Util.humanSize(free) + "。");
                    }
                }
                boolean resumed = prepareFile();
                if (!resumed) buildSegments();
                saveCheckpoint();
            }
            if (!running.get()) {
                if (cancelFlag) {
                    finishCancel();
                } else if (pauseRequested) {
                    saveCheckpoint();
                    state = PAUSED;
                }
                return;
            }
            state = DOWNLOADING;
            spawnAndMonitor();
        } catch (ProbeException e) {
            setFatal(e.getMessage());
        } catch (Throwable e) {
            setFatal("发生错误：" + e);
        }
    }

    private boolean prepareFile() throws ProbeException {
        String name = filename;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        File cand = new File(saveDir, name);
        int k = 1;
        while (true) {
            File cp = new File(cand.getPath() + ".xldl");
            if (cp.exists()) {
                try {
                    Object[] ck = loadCheckpoint(cp);
                    if (ck != null) {
                        String u = (String) ck[0];
                        long t = (Long) ck[1];
                        boolean r = (Boolean) ck[2];
                        Segment[] segs = (Segment[]) ck[3];
                        if (u.equals(url) && cand.exists() && cand.length() == t && t == total && segs.length > 0) {
                            ranged = r;
                            segments = segs;
                            path = cand;
                            return true;
                        }
                    }
                } catch (Exception ignore) {
                    // 进度文件损坏：当作没有，重新下
                }
            }
            if (!cand.exists()) break;
            cand = new File(saveDir, base + " (" + k + ")" + ext);
            k++;
        }
        path = cand;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(cand, "rw")) {
            raf.setLength(total > 0 ? total : 0);
        } catch (IOException e) {
            throw new ProbeException("无法创建文件：" + e.getMessage());
        }
        return false;
    }

    private void buildSegments() {
        if (ranged && total > 0) {
            int pieces = connections * 2;
            long limit = total / MIN_PIECE;
            pieces = (int) Math.max(1, Math.min(pieces, limit > 0 ? limit : 1));
            long segLen = (total + pieces - 1) / pieces;
            ArrayList<Segment> list = new ArrayList<>();
            long s = 0;
            while (s < total) {
                long e = Math.min(s + segLen, total) - 1;
                list.add(new Segment(s, e, s));
                s = e + 1;
            }
            segments = list.toArray(new Segment[0]);
        } else {
            segments = new Segment[]{new Segment(0, total > 0 ? total - 1 : -1, 0)};
        }
    }

    private static boolean segPending(Segment s) {
        return s.end < 0 || s.pos <= s.end;
    }

    private void setFatal(String msg) {
        if (fatalError.isEmpty()) fatalError = msg;
        error = fatalError;
        speed = 0;
        running.set(false);
        state = ERROR;
        saveCheckpoint();
    }

    private boolean retryWait(int attempt, Exception err) {
        if (attempt >= MAX_RETRIES) {
            setFatal("网络不稳定，重试 " + MAX_RETRIES + " 次仍失败：" + Util.errText(err));
            return false;
        }
        long delay = Math.min(500L * (1L << Math.min(attempt - 1, 4)), 6000L);
        long deadline = System.nanoTime() + delay * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (!running.get() || cancelFlag) return false;
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                return false;
            }
        }
        return running.get() && !cancelFlag;
    }

    // ------------------------------------------------------------------
    // 进度文件（断点续传用，二进制格式）
    // ------------------------------------------------------------------

    private File ckptFile() {
        File p = path;
        return p == null ? null : new File(p.getPath() + ".xldl");
    }

    private static void writeStr(DataOutputStream out, String s) throws IOException {
        byte[] b = s == null ? new byte[0] : s.getBytes("UTF-8");
        out.writeInt(b.length);
        out.write(b);
    }

    private static String readStr(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > 4 * 1024 * 1024) throw new IOException("bad string length");
        byte[] b = new byte[len];
        in.readFully(b);
        return new String(b, "UTF-8");
    }

    private void saveCheckpoint() {
        File cp = ckptFile();
        Segment[] segs = segments;
        if (cp == null || segs.length == 0) return;
        synchronized (ckptLock) {
            File tmp = new File(cp.getPath() + ".tmp");
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                out.writeInt(CKPT_MAGIC);
                out.writeInt(1);
                writeStr(out, url);
                writeStr(out, filename);
                out.writeLong(total);
                out.writeBoolean(ranged);
                out.writeInt(segs.length);
                for (Segment s : segs) {
                    out.writeLong(s.start);
                    out.writeLong(s.end);
                    out.writeLong(s.pos);
                }
            } catch (IOException e) {
                return;
            }
            try {
                Files.move(tmp.toPath(), cp.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                if (!tmp.renameTo(cp)) {
                    // 最后再试一次普通移动
                    try {
                        Files.move(tmp.toPath(), cp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException ignore) {
                    }
                }
            }
        }
    }

    private static Object[] loadCheckpoint(File cp) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(cp)))) {
            if (in.readInt() != CKPT_MAGIC) return null;
            if (in.readInt() != 1) return null;
            String u = readStr(in);
            readStr(in); // filename
            long total = in.readLong();
            boolean ranged = in.readBoolean();
            int n = in.readInt();
            if (n <= 0 || n > 100000) return null;
            Segment[] segs = new Segment[n];
            for (int i = 0; i < n; i++) {
                long st = in.readLong(), en = in.readLong(), pos = in.readLong();
                if (st < 0 || pos < st || (en >= 0 && pos > en + 1)) return null;
                segs[i] = new Segment(st, en, pos);
            }
            return new Object[]{u, total, ranged, segs};
        }
    }

    private void removeFiles() {
        File p = path;
        if (p == null) return;
        for (String name : new String[]{p.getPath(), p.getPath() + ".xldl", p.getPath() + ".xldl.tmp"}) {
            try {
                new File(name).delete();
            } catch (Exception ignore) {
            }
        }
    }

    private void finishComplete() {
        File cp = ckptFile();
        if (cp != null) {
            new File(cp.getPath()).delete();
            new File(cp.getPath() + ".tmp").delete();
        }
        speed = 0;
        state = DONE;
    }

    private void finishCancel() {
        removeFiles();
        speed = 0;
        state = CANCELED;
    }

    private void spawnAndMonitor() throws InterruptedException {
        BlockingQueue<Integer> pending = new LinkedBlockingQueue<>();
        for (int i = 0; i < segments.length; i++) {
            if (segPending(segments[i])) pending.add(i);
        }
        if (pending.isEmpty()) {
            finishComplete();
            return;
        }
        int nWorkers = ranged ? Math.min(connections, pending.size()) : 1;
        ArrayList<Thread> workers = new ArrayList<>();
        for (int i = 0; i < Math.max(1, nWorkers); i++) {
            Thread t = new Thread(() -> worker(pending), "xldl-w" + i);
            t.setDaemon(true);
            t.start();
            workers.add(t);
        }

        samples.clear();
        samples.add(new long[]{System.nanoTime(), bytesDone()});
        long lastCkpt = System.nanoTime();
        while (true) {
            boolean anyAlive = false;
            for (Thread t : workers) {
                if (t.isAlive()) {
                    anyAlive = true;
                    break;
                }
            }
            if (!anyAlive) break;
            Thread.sleep(200);
            long now = System.nanoTime();
            long done = bytesDone();
            samples.add(new long[]{now, done});
            while (samples.size() > 2 && now - samples.peekFirst()[0] > 2_500_000_000L) samples.pollFirst();
            long[] first = samples.peekFirst();
            double dt = (now - first[0]) / 1e9;
            long dd = done - first[1];
            speed = dt > 0.05 ? dd / dt : 0;
            if (!cancelFlag && now - lastCkpt >= 1_500_000_000L) {
                saveCheckpoint();
                lastCkpt = now;
            }
        }
        for (Thread t : workers) t.join(1000);

        speed = 0;
        if (cancelFlag) {
            finishCancel();
        } else if (!fatalError.isEmpty()) {
            state = ERROR;
            error = fatalError;
            saveCheckpoint();
        } else if (pauseRequested) {
            saveCheckpoint();
            state = PAUSED;
        } else {
            boolean allDone = true;
            for (Segment s : segments) {
                if (segPending(s)) {
                    allDone = false;
                    break;
                }
            }
            if (allDone) {
                finishComplete();
            } else {
                saveCheckpoint();
                state = PAUSED;
            }
        }
    }

    private void worker(BlockingQueue<Integer> pending) {
        java.io.RandomAccessFile raf;
        try {
            raf = new java.io.RandomAccessFile(path, "rw");
        } catch (IOException e) {
            setFatal("无法打开文件进行写入：" + e.getMessage());
            return;
        }
        try {
            while (running.get() && !cancelFlag) {
                Integer idx = pending.poll();
                if (idx == null) return;
                Segment seg = segments[idx];
                if (ranged) {
                    if (!segPending(seg)) continue;
                    fetchRange(raf, seg);
                } else {
                    streamSingle(raf, seg);
                }
                if (!fatalError.isEmpty() || cancelFlag || pauseRequested) return;
            }
        } catch (Throwable e) {
            setFatal("下载线程出错：" + e);
        } finally {
            try {
                raf.close();
            } catch (IOException ignore) {
            }
        }
    }

    private void fetchRange(java.io.RandomAccessFile raf, Segment seg) {
        long end = seg.end;
        long pos = seg.pos;
        int attempt = 0;
        byte[] buf = new byte[BLOCK_SIZE];
        while (running.get() && !cancelFlag && pos <= end) {
            HttpURLConnection c = null;
            try {
                c = openFollowing(url, "bytes=" + pos + "-" + end, READ_TIMEOUT_MS);
                int code = c.getResponseCode();
                if (code == 200 && pos > 0) {
                    throw new IOException("服务器忽略了分段请求（返回 200），无法断点续传");
                }
                if (code != 200 && code != 206) {
                    if (Util.isFatalHttp(code)) {
                        setFatal(Util.friendlyHttpError(code));
                        return;
                    }
                    throw new IOException("HTTP " + code);
                }
                InputStream in = c.getInputStream();
                try {
                    raf.seek(pos);
                    while (pos <= end && running.get() && !cancelFlag) {
                        int want = (int) Math.min(BLOCK_SIZE, end - pos + 1);
                        int n = in.read(buf, 0, want);
                        if (n < 0) throw new IOException("连接提前断开");
                        raf.write(buf, 0, n);
                        pos += n;
                        seg.pos = pos;
                    }
                } finally {
                    try {
                        in.close();
                    } catch (IOException ignore) {
                    }
                }
                attempt = 0;
                if (pos > end) return;
                return;
            } catch (IOException e) {
                attempt++;
                if (!retryWait(attempt, e)) return;
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    private void streamSingle(java.io.RandomAccessFile raf, Segment seg) {
        long end = seg.end;
        int attempt = 0;
        byte[] buf = new byte[BLOCK_SIZE];
        while (running.get() && !cancelFlag) {
            HttpURLConnection c = null;
            try {
                c = openFollowing(url, null, READ_TIMEOUT_MS);
                int code = c.getResponseCode();
                if (code != 200 && code != 206) {
                    if (Util.isFatalHttp(code)) {
                        setFatal(Util.friendlyHttpError(code));
                        return;
                    }
                    throw new IOException("HTTP " + code);
                }
                long pos = 0;
                InputStream in = c.getInputStream();
                try {
                    raf.seek(0);
                    seg.pos = 0;
                    while (true) {
                        if (!running.get() || cancelFlag) return;
                        int n = in.read(buf);
                        if (n < 0) break;
                        raf.write(buf, 0, n);
                        pos += n;
                        seg.pos = pos;
                    }
                } finally {
                    try {
                        in.close();
                    } catch (IOException ignore) {
                    }
                }
                if (end < 0 || pos >= end + 1) {
                    seg.end = pos - 1;
                    if (total <= 0) total = pos;
                    attempt = 0;
                    return;
                }
                throw new IOException("下载中断（已收到 " + pos + " / " + (end + 1) + " 字节）");
            } catch (IOException e) {
                attempt++;
                if (!retryWait(attempt, e)) return;
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }
}