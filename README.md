# BX下载

> 安卓网盘直链解析 + 多线程分段下载 + 在线视频观看工具。当前主线为 **Jetpack Compose 版**，支持迅雷 / 夸克 / 百度 / UC 四大网盘文件浏览、视频在线观看，以及任意直链的多线程加速下载。

<p>
  <img alt="version" src="https://img.shields.io/badge/version-v6.11.2--compose-4D8DFF" />
  <img alt="versionCode" src="https://img.shields.io/badge/versionCode-57-4D8DFF" />
  <img alt="android" src="https://img.shields.io/badge/Android-8.0%2B-34D399" />
  <img alt="package" src="https://img.shields.io/badge/package-com.bxdownload.compose-7D8798" />
  <img alt="ui" src="https://img.shields.io/badge/UI-Jetpack%20Compose-22D3EE" />
  <img alt="license" src="https://img.shields.io/badge/仅限学习交流-不可传播-FBBF24" />
</p>

**BX下载 v6.11.2-compose** 在 v6.11.1 的四栏布局（**链接 / 网盘 / 下载 / 关于**）基础上，移除了「链接」页的在线观看入口，只在「网盘」页保留视频在线观看，并修复播放器部分机型黑屏 / 无法播放的问题。纯黑底色、灰色无描边圆角卡片、悬浮无底色大标题顶栏、顶部 128dp 渐进模糊、Miuix 液态玻璃悬浮胶囊底栏，以及带弹簧与全屏均匀磨砂的 Miuix 风格弹窗均保留。

---

## ✨ 功能特性

### 🔗 链接页（第一页，原「直链下载」页）
- 粘贴任意云盘直链 / `thunder://` 链接（每行一个，支持批量）或分享页链接并填写提取码，自动识别。
- 链接页只负责解析下载，在线视频观看统一放在「网盘」页（v6.11.1 起移除了链接页的在线观看按钮与提示）。
- 首页大时钟 + 按时段变化的问候语；点「▶ 解析下载」选择线程数后自动跳到「下载」页。
- **多线程分段下载**：线程数可选「自动 / 4 / 8 / 12 / 16 / 24 / 32 / 48 / 64 / 128 / 256 / 512」，`MAX_CONNECTIONS = 512`。

### ⬇ 下载页（第三页，任务列表）
- 只展示下载任务，不再和直链输入混在一起：顶部总览显示下载中数量与总速度，任务卡实时显示**进度、速度、剩余时间**，轮询版本号 `TaskState.rev` 驱动重组，避免「一直显示解析中」。
- 支持暂停 / 继续 / 取消 / 移除；下载完成自动保存到系统「下载」文件夹并弹通知，点「打开」调用系统应用。
- 顶栏「历史」查看下载历史，点击记录可回填到「链接」页，或一键清空。

### ▶ 在线视频观看（v6.11.2）
- **网盘视频**：文件列表中视频扩展名（mp4 / m4v / mkv / mov / webm / flv / ts / 3gp / avi / rmvb / wmv / m2ts / mpg / mpeg）会显示「观看」+「下载」两个按钮，点「观看」解析直链并在应用内播放。
- **App 自取视频流（v6.11.2 核心修复）**：`HttpRangeReader` 在 IO 线程携带 Cookie / Referer / UA 请求网盘直链，先探测总长度，再按 MediaPlayer 请求的位置用 Range 读取（自动处理 302/307 重定向；上游忽略 Range 返回 200 时自己跳过对应字节），通过 `MediaDataSource.readAt()` 喂给系统 MediaPlayer；不再让系统播放器的原生 HTTP 栈去连 `127.0.0.1`，避免部分机型停在 `prepareAsync` 一直「加载中」。
- **本机流代理** `VideoProxyServer`（仅 m3u8 使用）：只监听 `127.0.0.1` 临时端口，自动补 Cookie / Referer / UA，透传或合成 Range 206、跟随 301/302/303/307/308 重定向、改写 m3u8 子列表 / 分片 / 密钥 URI。
- **应用内播放器** `VideoPlayerActivity`：**TextureView** + 系统 MediaPlayer（v6.11.1 起替换 SurfaceView），按视频宽高比居中缩放；自绘播放 / 暂停、进度条点击与拖动、时间显示、缓冲提示、控制层自动隐藏、横竖屏旋转（保留进度）、切后台暂停、失败原因提示和「重试」按钮；加载时显示读取状态，30 秒未准备好主动报超时并给出诊断信息。

### ☁ 我的网盘（网盘页）
- 支持 **迅雷网盘 / 夸克网盘 / 百度网盘 / UC 网盘**，卡片显示已用 / 总共 / 剩余容量。
- 点击卡片以**卷帘门高度展开动画**展开文件列表，自动平滑滚动定位；支持「上一级」目录浏览，点文件选择线程数后下载。
- **迅雷网盘**：内置隐藏 WebView 打开 `pan.xunlei.com`，用网页 webpack runtime 模块计算含 `x-captcha-token` 的请求头，再交给原生 `CloudHttp` 发送；网页组件未就绪时自动重载。
- **冷启动自动恢复**：启动后后台静默重载迅雷登录页，读取 `localStorage` token 写回本机账号并预热 `/about`，随后刷新网盘列表；失败自动重试。
- **百度网盘**：`BDUSS` 与 `BDUSS_BFESS` 自动互相补全；登录失效自动取最新 cookie 重试。
- 登录页使用电脑版 UA + 宽视口，支持双指缩放；账号信息只保存在本机。

### 🎨 界面与动效（v6.9.x–v6.11.x）
- **顶栏**：34sp 悬浮大标题，滚动联动上移 22dp、缩放至 0.78、保持不透明；页面切换高度统一。
- **渐进模糊**：顶部 128dp 模糊层，`14dp → 9dp → 0dp` 随滚动分段衰减，低版本（API ≤ 33）自动回退为 128dp 透明渐变。
- **底部导航**：悬浮胶囊（高 64dp、左右边距 16dp、底边距 12dp），液态玻璃模糊 + 指示圆珠位移 + 阻尼回弹。
- **弹窗**：`BxDialog` 采用 Miuix squircle 卡片（28dp 圆角），居中 `Folme` 弹簧缩放 0.86 → 1、淡入 210ms；背景全屏均匀 `textureBlur` 0 → 18dp 随展开渐强；退场反向动画 + 430ms 防抖。
- **关于页**：居中新图标与「BX下载」名称、开发者半夏信息、打赏作者、支持环境 / 离线与隐私卡片及底部说明。

### 🛠 近期修复
- 修复切页黑底遮挡 / 页面空白（调整 `graphicsLayer` 与 `background` 顺序）。
- 修复网盘列表展开抖动 / 闪屏（卷帘门高度与内容同步）。
- 修复关于页顶栏高度错位（四页统一 34sp 大标题与安全区）。
- 修复迅雷冷启动加载失败：组件未就绪自动重载，登录态失效自动静默重登并刷新网盘页。
- 修复下载任务进度卡在「解析中」：`TaskState.rev` 驱动重组，实时刷新速度与进度。
- 网盘下载任务创建后自动跳回下载页；冷启动时钟按分钟刷新、状态隔离减少重组。
- 应用名称改为「BX下载」，并加入自适应启动图标（黑白云朵下载箭头）。
- v6.11.0：导航改为 链接 / 网盘 / 下载 / 关于 四栏，输入页与任务页拆分，新增网盘 / 直链在线视频观看。
- v6.11.1：链接页移除在线观看按钮与提示；播放器改用 TextureView，代理补充 Range 自动切片与重试。
- v6.11.2：普通视频改由 App 的 HttpRangeReader + MediaDataSource 直接喂流给 MediaPlayer，绕过系统播放器本机 HTTP 栈，修复一直停在「加载中」；加载界面显示读取诊断信息，30 秒超时提示。

---

## 📱 安装

- 最新安装包见 [Releases](https://github.com/Tr1246784875/BX-Download/releases) 或仓库根目录 `BX下载.apk`。
- 当前版本：`6.11.2-compose`（versionCode `57`），包名 `com.bxdownload.compose`，最低 Android 8.0（API 26）。
- 与旧 Java 版 `com.bxdownload` **包名不同，可同时安装**；同一 Compose 包名的新旧版本可直接覆盖安装并保留本机账号。
- 当前为 debug 签名构建；首次安装需允许「安装未知来源应用」。

---

## 🧱 源码与目录

```text
compose-app/                最新 Jetpack Compose 主线源码
  app/src/main/kotlin/com/bxdownload/compose/
    MainActivity.kt         主框架 / 四页切换 / 顶栏 / 冷启动恢复
    LinkScreen.kt           链接页（直链输入 / 解析下载）
    DownloadScreen.kt       下载页（任务列表 / 任务卡片 / 线程设置弹窗）
    VideoPlayerActivity.kt  在线视频播放页（TextureView + MediaDataSource + 控制条）
    CloudScreen.kt          网盘页 / 卷帘门展开 / 文件列表
    AboutScreen.kt          关于页
    LiquidGlassNavBar.kt    液态玻璃悬浮胶囊底栏
    EdgeBlurScroll.kt       顶部渐进模糊滚动容器
    Theme.kt / BxBridge.kt  主题、弹窗、MiuiX 卡片与原生桥接
  app/src/main/java/com/bxdownload/
    cloud/                  迅雷 / 夸克 / 百度 / UC 网盘接口
    video/                  HttpRangeReader（直连 Range 读取）+ VideoProxyServer（仅 m3u8 本机代理）
    engine/                 多线程下载引擎
    XunleiWeb.java          迅雷隐藏 WebView runtime
    TaskManager.java / DownloadService.java / ...
app/                        旧版 Java（v5.8）源码，保留作历史参考
apk/                        各版本 APK 存档
BUILD_COMPOSE.md            Compose 版构建说明
```

### 构建 Compose 版

环境：JDK 17、Android SDK（compileSdk 37 / minor 2，minSdk 26，targetSdk 34）、Gradle 9.9.4。

```bash
cd compose-app
gradle :app:assembleDebug
# 产物：compose-app/app/build/outputs/apk/debug/app-debug.apk
```

> 首次构建需联网下载 Maven 依赖（Activity Compose 1.13.1、Compose 1.13.0、Miuix 0.9.5-rc06 等）。不包含 `local.properties`，请在 Android Studio 打开或自行配置 `sdk.dir`。

---

## ⚠️ 说明

1. 本软件仅供学习交流使用，不可传播。
2. 仅提供多线程下载加速，不破解网盘会员限速，仅能下载你有权下载的资源。
3. 账号 Cookie / token 只保存在本机，不上传任何服务器。
4. 部分界面组件与动效参考 [uiverse-io/galaxy](https://github.com/uiverse-io/galaxy)（MIT 协议）并改写为原生实现；液态玻璃底栏使用 `top.yukonga.miuix.kmp` 0.9.5-rc06。

---

## 📝 更新日志（节选）

- **v6.11.2-compose**：普通视频改为 HttpRangeReader + MediaDataSource 直接喂流给 MediaPlayer，修复系统播放器连接本机代理后一直「加载中」；加载页显示读取诊断，30 秒超时提示。
- **v6.11.1-compose**：移除链接页在线观看按钮与提示；播放器由 SurfaceView 改为 TextureView，修复部分机型视频播放黑屏 / 无法播放；视频代理支持上游忽略 Range 时自动切片回 206，并新增重试。
- **v6.11.0-compose**：新增网盘与直链视频在线观看；底栏改为 链接 / 网盘 / 下载 / 关于 四栏；原「直链下载」更名为「链接」，下载任务独立成「下载」页。
- **v6.10.2-compose**：新增自适应应用图标，应用名改为「BX下载」。
- **v6.10.1-compose**：迅雷冷启动自动重新登录、续期 token 并刷新网盘页。
- **v6.10.0-compose**：修复迅雷冷启动偶发加载失败，增强 webpack 模块检测与自动重试。
- **v6.9.6-compose**：顶栏文字上移与缩放比例微调（上移 22dp、缩放 0.78、不透明）。
- **v6.9.5-compose**：顶栏滚动联动效果加强。
- **v6.9.4-compose**：大标题下移并同步顶部模糊。
- **v6.9.3-compose**：弹窗柔化缩小，线程选项扩展到 512。
- **v6.9.2-compose**：弹窗居中弹出 + 全屏均匀模糊。
- **v6.9.1-compose**：全屏模糊与顶栏 / 底栏修复。
- **v6.9.0-compose**：弹窗 Miuix 弹簧动效与渐进磨砂。
- **v6.8.0-compose**：任务实时网速 / 进度，网盘下载自动跳转下载页。
- **v6.7.x-compose**：顶部渐进模糊、液体玻璃底栏、卷帘门展开、页面空白修复。
- **v6.6.x 及更早**：Jetpack Compose 全量重写、Miuix 无描边风格、登录页修复。