# BX下载

> 安卓网盘直链解析 + 多线程分段下载 + 抖音短视频 / 图集解析预览工具。当前主线为 **Jetpack Compose 版**，支持迅雷 / 夸克 / 百度 / UC 四大网盘文件浏览，任意直链与抖音分享链接的多线程加速下载。

<p>
  <img alt="version" src="https://img.shields.io/badge/version-v6.12.1--compose-4D8DFF" />
  <img alt="versionCode" src="https://img.shields.io/badge/versionCode-59-4D8DFF" />
  <img alt="android" src="https://img.shields.io/badge/Android-8.0%2B-34D399" />
  <img alt="package" src="https://img.shields.io/badge/package-com.bxdownload.compose-7D8798" />
  <img alt="ui" src="https://img.shields.io/badge/UI-Jetpack%20Compose-22D3EE" />
  <img alt="license" src="https://img.shields.io/badge/仅限学习交流-不可传播-FBBF24" />
</p>

**BX下载 v6.12.1-compose** 在 v6.12.0 基础上优化「链接」页的解析与操作方式：
- 抖音短视频结果移除单独的「预览」按钮，**点击视频封面 / 作品区域即可进入预览**；
- 抖音图集改为**双列图片列表**，每张可点击预览、右下角单独「下载」，左上角勾选多张，底部支持「下载所选」和「全部下载」；
- 点击「📋」粘贴会用剪贴板新链接**直接替换**输入框里的旧链接，不再追加；
- 主按钮由「解析下载」改为「**解析**」：解析结果统一显示在下方，普通直链以列表展示并可勾选，再点单条「下载」或「下载所选」；抖音结果同样显示在下方，点击下载按钮后才开始下载。
底部导航仍为 **链接 / 网盘 / 下载 / 关于** 四栏，原「直链下载」页名为「链接」。

---

## ✨ 功能特性

### 🔗 链接页（第一页，原「直链下载」页）
- 粘贴任意直链 / `thunder://` 链接（每行一个，支持批量）或分享页链接并填写提取码，自动识别。
- **粘贴替换（v6.12.1 优化）**：点输入框右侧「📋」会用剪贴板里的新链接替换输入框里的旧链接（提取码同步替换 / 清空），不再把新旧链接拼在一起。
- **「解析」与结果列表（v6.12.1 优化）**：主按钮改为「解析」；普通直链解析后结果显示在下方卡片里，每条可勾选（默认全选，可全选 / 取消全选）、可单条点「下载」，底部「下载所选」批量下载；提取码自动附加到链接上。输入框链接变化时旧结果自动清空。
- **抖音短视频 / 图集解析（v6.12.0 新增，v6.12.1 优化交互）**：
  - 输入框里出现抖音链接（`v.douyin.com` 短链、`www.douyin.com/video/...`、`iesdouyin` 分享页，或整段分享文案）即自动防抖解析，也可点「解析」重新解析，下方显示抖音卡片：封面、标题、作者、类型（视频时长 / 图集张数）。
  - **视频预览**：卡片不再有「预览」按钮，**点击视频封面 / 作品区域**直接进入应用内预览页用 WebView HTML5 `<video>` 播放无水印地址（带播放 / 暂停 / 进度条 / 全屏）。
  - **视频下载**：点卡片底部「下载视频」→ 选择线程数，保存为 `标题.mp4`（无水印 1080p）。
  - **图集双列列表**：图片以两列网格展示，每张可点击预览（从该张开始左右滑动查看全部，底部显示「当前 / 总数」）；每张右下角有「下载」按钮单独下载；左上角勾选多张，顶部「全选 / 取消全选」，底部支持「下载所选 (n)」与「全部下载 N 张」；图片保存为 `标题_01.webp`、`标题_02.webp`…（`url_list` 原图，按原图序号命名），全部接入多线程下载引擎。
  - 解析失败会显示具体原因（作品已删除 / 仅自己可见等官方提示）并支持「重新解析」，不会把抖音链接当普通直链下载。
- 首页大时钟 + 按时段变化的问候语；下载任务开始后自动跳到「下载」页。
- **多线程分段下载**：线程数可选「自动 / 4 / 8 / 12 / 16 / 24 / 32 / 48 / 64 / 128 / 256 / 512」，`MAX_CONNECTIONS = 512`。

### ⬇ 下载页（第三页，任务列表）
- 只展示下载任务，不再和直链输入混在一起：顶部总览显示下载中数量与总速度，任务卡实时显示**进度、速度、剩余时间**，轮询版本号 `TaskState.rev` 驱动重组。
- 支持暂停 / 继续 / 取消 / 移除；下载完成自动保存到系统「下载」文件夹并弹通知，点「打开」调用系统应用。
- 顶栏「历史」查看下载历史，点击记录可回填到「链接」页，或一键清空。

### ☁ 我的网盘（网盘页）
- 支持 **迅雷网盘 / 夸克网盘 / 百度网盘 / UC 网盘**，卡片显示已用 / 总共 / 剩余容量。
- 点击卡片以**卷帘门高度展开动画**展开文件列表，自动平滑滚动定位；支持「上一级」目录浏览，点文件选择线程数后下载。
- **迅雷网盘**：内置隐藏 WebView 打开 `pan.xunlei.com`，用网页 webpack runtime 模块计算含 `x-captcha-token` 的请求头，再交给原生 `CloudHttp` 发送；网页组件未就绪时自动重载。
- **冷启动自动恢复**：启动后后台静默重载迅雷登录页，读取 `localStorage` token 写回本机账号并预热 `/about`，随后刷新网盘列表；失败自动重试。
- **百度网盘**：`BDUSS` 与 `BDUSS_BFESS` 自动互相补全；登录失效自动取最新 cookie 重试。
- 登录页使用电脑版 UA + 宽视口，支持双指缩放；账号信息只保存在本机。
- v6.12.0 起网盘文件列表只保留「下载」，不再提供在线「观看」。

### 🎨 界面与动效
- **顶栏**：34sp 悬浮大标题，滚动联动上移 22dp、缩放至 0.78、保持不透明；页面切换高度统一。
- **渐进模糊**：顶部 128dp 模糊层，`14dp → 9dp → 0dp` 随滚动分段衰减，低版本（API ≤ 33）自动回退为 128dp 透明渐变。
- **底部导航**：悬浮胶囊（高 64dp、左右边距 16dp、底边距 12dp），液态玻璃模糊 + 指示圆珠位移 + 阻尼回弹。
- **弹窗**：`BxDialog` 采用 Miuix squircle 卡片（28dp 圆角），居中 `Folme` 弹簧缩放 0.86 → 1、淡入 210ms；背景全屏均匀 `textureBlur` 0 → 18dp 随展开渐强；退场反向动画 + 430ms 防抖。
- **关于页**：居中新图标与「BX下载」名称、开发者半夏信息、打赏作者、支持环境 / 离线与隐私卡片及底部说明。

### 🛠 近期变更
- **v6.12.0**：删除 v6.11.x 在线视频观看功能（`VideoPlayerActivity`、`VideoProxyServer`、`HttpRangeReader`、网盘「观看」按钮、链接页相关提示）；「链接」页新增抖音短视频 / 图集自动解析、应用内预览与无水印视频 / 图集原图下载；删除后文件名、搜索与说明文档同步更新。
- v6.11.2：普通视频改由 HttpRangeReader + MediaDataSource 喂流给 MediaPlayer（该功能已在 v6.12.0 整体移除）。
- v6.11.1：链接页移除在线观看按钮；播放器改 TextureView（已移除）。
- v6.11.0：底栏改为 链接 / 网盘 / 下载 / 关于 四栏，输入页与任务页拆分；原「直链下载」更名为「链接」。
- v6.10.2：新增自适应应用图标，应用名改为「BX下载」。
- v6.10.1 / v6.10.0：迅雷冷启动自动续期 token 并刷新网盘列表。
- v6.9.x：顶栏滚动联动、Miuix 弹簧弹窗与渐进磨砂、线程选项扩展到 512。

---

## 📱 安装

- 最新安装包见 [Releases](https://github.com/Tr1246784875/BX-Download/releases) 或仓库根目录 `BX下载.apk`。
- 当前版本：`6.12.1-compose`（versionCode `59`），包名 `com.bxdownload.compose`，最低 Android 8.0（API 26）。
- 与旧 Java 版 `com.bxdownload` **包名不同，可同时安装**；同一 Compose 包名的新旧版本可直接覆盖安装并保留本机账号。
- 当前为 debug 签名构建；首次安装需允许「安装未知来源应用」。

---

## 🧱 源码与目录

```text
compose-app/                最新 Jetpack Compose 主线源码
  app/src/main/kotlin/com/bxdownload/compose/
    MainActivity.kt         主框架 / 四页切换 / 顶栏 / 冷启动恢复
    LinkScreen.kt           链接页（粘贴替换 / 解析 / 直链结果选择下载 / 抖音解析预览）
    DirectResultUi.kt       普通直链解析结果卡片（勾选 / 单条下载 / 下载所选）
    DouyinUi.kt             抖音解析结果卡片（视频点击预览 / 图集双列多选下载）+ 远程图片加载
    DouyinPreviewActivity.kt 抖音作品预览页（WebView：视频播放 / 图集滑动）
    DownloadScreen.kt       下载页（任务列表 / 任务卡片 / 线程设置弹窗）
    CloudScreen.kt          网盘页 / 卷帘门展开 / 文件列表
    AboutScreen.kt          关于页
    LiquidGlassNavBar.kt    液态玻璃悬浮胶囊底栏
    EdgeBlurScroll.kt       顶部渐进模糊滚动容器
    Theme.kt / BxBridge.kt  主题、弹窗、MiuiX 卡片与原生桥接
  app/src/main/java/com/bxdownload/
    engine/DouyinParser.java 抖音分享页解析（短链跳转 / _ROUTER_DATA / 无水印 1080p / 图集）
    cloud/                  迅雷 / 夸克 / 百度 / UC 网盘接口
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
2. 仅提供多线程下载加速与抖音公开作品解析，不破解网盘会员限速，仅能下载你有权下载的资源。
3. 账号 Cookie / token 只保存在本机，不上传任何服务器；抖音解析直接请求抖音公开分享页，不经过第三方服务器。
4. 部分界面组件与动效参考 [uiverse-io/galaxy](https://github.com/uiverse-io/galaxy)（MIT 协议）并改写为原生实现；液态玻璃底栏使用 `top.yukonga.miuix.kmp` 0.9.5-rc06。

---

## 📝 更新日志（节选）

- **v6.12.1-compose**：抖音视频移除预览按钮改为点击封面预览；图集改为双列列表，支持单张下载、多选、全选与全部下载；粘贴按钮改为替换旧链接；「解析下载」改为「解析」，结果展示在下方，勾选后再点击下载。
- **v6.12.0-compose**：删除在线视频观看功能（播放器 / 代理 / 网盘「观看」入口）；「链接」页新增抖音短视频 / 图集解析，自动展示封面标题作者，支持应用内预览与下载（无水印 1080p 视频、图集全部原图）。
- **v6.11.2-compose**：在线播放改用 HttpRangeReader + MediaDataSource（已移除）。
- **v6.11.1-compose**：播放器由 SurfaceView 改为 TextureView（已移除）。
- **v6.11.0-compose**：新增网盘与直链视频在线观看（已移除）；底栏改为 链接 / 网盘 / 下载 / 关于 四栏；原「直链下载」更名为「链接」，下载任务独立成「下载」页。
- **v6.10.2-compose**：新增自适应应用图标，应用名改为「BX下载」。
- **v6.10.1-compose**：迅雷冷启动自动重新登录、续期 token 并刷新网盘页。
- **v6.9.6-compose**：顶栏文字上移与缩放比例微调（上移 22dp、缩放 0.78、不透明）。
- **v6.9.3-compose**：线程选项扩展到 512。
- **v6.9.0-compose**：弹窗 Miuix 弹簧动效与渐进磨砂。
- **v6.8.0-compose**：任务实时网速 / 进度，网盘下载自动跳转下载页。