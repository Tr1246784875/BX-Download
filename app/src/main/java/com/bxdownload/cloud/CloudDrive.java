package com.bxdownload.cloud;

import java.util.List;

/**
 * 一个网盘平台的适配器。所有方法都是阻塞的网络调用，必须在后台线程里执行。
 * Cookie 由调用方传入（来自 CloudAccounts 里保存的登录态）。
 */
public interface CloudDrive {
    String id();

    String title();

    /** 卡片圆点的主题色（ARGB）。 */
    int accent();

    /** 登录页地址（在 LoginActivity 的 WebView 里打开）。 */
    String loginUrl();

    /** 读取 / 写入 / 清理 cookie 时用的地址（必须是该网盘自己的域名）。 */
    String cookieUrl();

    /** cookie 里出现这些标记之一，就认为已经登录成功。 */
    String[] loginMarkers();

    /** 该网盘推荐的默认连接数（“自动”模式下使用）。 */
    int defaultConnections();

    /** 是否支持在 App 内直接获取该网盘文件的下载直链。 */
    boolean nativeDownload();

    /** 根目录 id（夸克/UC 为 "0"，百度为 "/"）。 */
    String rootId();

    /** 进入某个文件夹后的新目录 id。 */
    String childId(String parentDirId, CloudFile dir);

    /** 查询容量。 */
    Quota quota(String cookie) throws Exception;

    /** 列出某个目录下的文件（文件夹排在前面）。 */
    List<CloudFile> list(String cookie, String dirId) throws Exception;

    /** 获取某个文件的下载直链（附带下载时要带的 Cookie / Referer / UA）。 */
    CloudLink download(String cookie, CloudFile file) throws Exception;

    /**
     * 大部分网盘登录态在 cookie 里；迅雷网盘的登录态是网页 localStorage 里的 token。
     * 需要读 localStorage 的网盘返回一段 JS 表达式（结果是字符串），其他网盘返回 null。
     */
    default String tokenScript() {
        return null;
    }

    /** 把 tokenScript() 的执行结果（已去掉外层 JSON 引号）转成要保存的凭据；无效返回 ""。 */
    default String parseTokenResult(String raw) {
        return "";
    }

    /** 从 WebView 读取登录 cookie 时请求的 URL（默认同 cookieUrl；百度要从登录后的 disk/main 读才完整）。 */
    default String cookieFetchUrl() {
        return cookieUrl();
    }

    /** 轮询到 cookie 后是否已可保存：当前页面 URL + 读到的 cookie 是否满足保存条件。 */
    default boolean readyToSaveCookie(String currentUrl, String cookie) {
        return true;
    }

    /** 发接口请求前整理 cookie（默认原样返回）。 */
    default String prepareCookie(String cookie) {
        return cookie;
    }

    /** 空间信息。 */
    final class Quota {
        public final long total;
        public final long used;

        public Quota(long total, long used) {
            this.total = Math.max(0, total);
            this.used = Math.max(0, used);
        }

        public long free() {
            return Math.max(0, total - used);
        }
    }

    /** 下载直链 + 请求头。 */
    final class CloudLink {
        public final String url;
        public final String cookie;
        public final String referer;
        public final String userAgent;

        public CloudLink(String url, String cookie, String referer, String userAgent) {
            this.url = url;
            this.cookie = cookie;
            this.referer = referer;
            this.userAgent = userAgent;
        }
    }
}