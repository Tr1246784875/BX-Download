# BX下载

> 一个纯原生、无第三方依赖的安卓网盘直链解析 + 多线程分段下载工具（原名「网盘加速器」）。

<p>
  <img alt="version" src="https://img.shields.io/badge/version-v5.8-4D8DFF" />
  <img alt="versionCode" src="https://img.shields.io/badge/versionCode-24-4D8DFF" />
  <img alt="android" src="https://img.shields.io/badge/Android-8.0%2B-34D399" />
  <img alt="package" src="https://img.shields.io/badge/package-com.bxdownload-7D8798" />
  <img alt="license" src="https://img.shields.io/badge/仅限学习交流-不可传播-FBBF24" />
</p>

**BX下载** 把「直链多线程下载」和「四大网盘文件浏览」放进了一个约 180 KB 的纯原生安卓 App 里：
粘贴任意直链即可 64 线程分段加速下载；在 App 内登录 迅雷 / 夸克 / 百度 / UC 网盘后可以直接点文件下载；
全程暗色平面 UI，悬浮磨砂胶囊底栏，所有弹窗都是统一的圆角面板。

---

## ✨ 功能特性

### ⬇ 直链下载（下载页）
- 粘贴任意云盘的直链（每行一个，支持批量），或粘贴分享页链接并填写提取码，自动识别。
- **多线程分段下载**：默认 64 个连接，可按任务在「下载设置」弹窗里选择「自动 / 手动」线程数。
- 实时进度、速度、剩余时间，前台服务保活，下载完成自动保存到系统「下载」文件夹并弹通知。
- 自动记录**下载历史**（最近 120 条，可点回填重下、可一键清空）。
- 首页大时钟 + 按时段变化的问候语，顶栏「历史」入口。

### ☁ 我的网盘（网盘页）
- 支持 **迅雷网盘 / 夸克网盘 / 百度网盘 / UC 网盘**，在 App 内置电脑版网页登录页中登录账号，自动保存 cookie（只存在本机）。
- 每张网盘卡片显示剩余容量条；点卡片才**展开/收起**该网盘的文件列表（带高度展开动画，并自动平滑滚动到被点的卡片）。
- 支持「上一级」目录浏览，点文件选线程数即可下载，网盘文件直链由 App 自动解析。
- 各网盘账号可单独「重新登录 / 退出 / 刷新」。
- 迅雷网盘：内置隐藏 WebView 打开 pan.xunlei.com 的网页版，由网页 runtime 计算含 `x-captcha-token` 的请求头，再交给原生 HTTP 发送——不依赖已废弃的接口。
- 百度网盘：自动在 `BDUSS` 与 `BDUSS_BFESS` 间互相补全；遇到 `errno=-6`（登录已失效）会自动取最新 cookie 重试一次。
- 登录页网页**可双指缩放**（自动改写 viewport，去掉 `user-scalable=no`，最大 5 倍缩放）。

### 👤 关于页
- 居中应用图标 + 应用名 + 版本号 + 一句话简介。
- 开发者卡片：QQ 头像（每次进入自动带时间戳禁缓存重新拉取，实时更新）、名称、抖音号；点击跳转开发者抖音主页（装了抖音直接用抖音打开）。
- 两张信息卡：支持环境 / 离线与隐私。
- 「打赏作者」卡片，点开是收款二维码弹窗。
- 底部居中灰色暗文说明。

### 🎨 界面与动效
- 全程**暗色平面风格**，无任何第三方 UI 库 / androidx。
- 顶部无底色标题栏，随滚动缩放联动。
- 底部**悬浮磨砂胶囊导航**（`BlurBackdropView` 截取下方内容实时模糊 + 半透明着色）：下载 / 网盘 / 关于三栏，线条图标在上、文字在下，高亮块用阻尼弹簧在格子间滑动。
- 所有确认 / 设置 / 提示都走统一的 `RoundDialog` 圆角弹窗。
- 部分组件与动效参考 [uiverse-io/galaxy](https://github.com/uiverse-io/galaxy)（MIT）并改写为原生实现：「开始解析」按钮的渐变流动描边、线程数方框、聚焦高亮输入框、四圆点旋转加载器、渐变描边卡片、圆角胶囊提示条等。
- 关闭页面回弹（overScroll），滚动到顶/底不再抖动。

---

## 📦 下载与安装

1. 到本仓库的 [Releases](../../releases) 页面下载最新的 `BX下载-v5.8.apk`（约 183 KB）。
2. 说明：把 APK 传到手机（数据线 / 聊天软件 / 临时网盘都可以），点击安装。首次安装需允许「安装未知来源应用」。
3. 系统要求：**Android 8.0（API 26）及以上**，targetSdk 34。
4. 自 v5.8 起包名为 `com.bxdownload`（v5.7 及以前是 `com.doujiao.xldl`）：两者是不同应用，**无法直接覆盖升级**。装 v5.8 前请先卸载手机上的旧版「BX下载 / 网盘加速器」，卸载后重新登录网盘账号即可；此后 v5.8+ 版本可直接覆盖安装。

---

## 📱 使用速览

| 步骤 | 操作 |
| --- | --- |
| 下直链 | 复制直链 → 打开 App 会自动填入（也可点输入框右侧的 📋 剪切板按钮）→ 点「▶ 开始解析」→ 选线程数 → 开始下载 |
| 下网盘文件 | 底栏点「☁ 网盘」→ 登录对应网盘 → 点卡片展开文件列表 → 点文件 → 选线程数 → 开始下载 |
| 换线路 | 任务行上有「暂停 / 继续 / 取消」，下载设置弹窗可改本次连接数 |
| 看记录 | 顶栏「历史」 |

> 提示：网盘文件列表与直链来自各网盘网页版接口，若官方调整接口或限制下载，App 会直接在卡片里提示原因。

---

## 🧱 技术实现

- **语言 / 工具链**：Java 8 语法（d8 脱糖 lambda），纯 Android Framework API，无 Gradle、无 androidx、无 OkHttp / Glide 等任何三方库。
- **构建**：一条命令的 `build_apk.sh`（`aapt2 compile/link` → `javac` → `d8` → `zipalign` → `apksigner`），见下文。
- **下载引擎**：`engine/DownloadTask` 按 `Range` 分段并发拉取，`RandomAccessFile` 写入，可暂停 / 继续 / 取消；`DownloadService` 前台服务保活；`TaskManager` 统一调度与通知。
- **直链解析**：`engine/LinkParser` 提取链接、识别常见分享页并提取提取码 / `pwd` 参数。
- **网盘模块**：`cloud/CloudDrive` 抽象出 `loginMarkers / quota / list / download` 等，`QuarkDrive / BaiduDrive / UcDrive / XunleiDrive` 分别实现；`cloud/CloudHttp` 是自带 cookie 的轻量 HTTP 客户端（支持 Range、重定向、超时、自定义头）。
- **登录**：`LoginActivity` 独立 WebView（电脑版 UA + 宽视口），登录成功进到网盘主页面后读取 cookie 交给 `CloudAccounts` 持久化。
- **自定义 View**：`BlurBackdropView`（模糊背景）、`FlowingBorderButton`（流动渐变描边）、`QuadDotLoaderView`（四圆点加载器）、`RoundDialog`（圆角弹窗）。
- **本地存储**：`SharedPreferences` 保存网盘账号、线程数偏好、下载历史；除此之外不向任何服务器上传数据。

### 工程结构

```
app/src/main/
├── AndroidManifest.xml
├── java/com/bxdownload/
│   ├── MainActivity.java          # 主界面：下载 / 网盘 / 关于三页 + 胶囊底栏
│   ├── LoginActivity.java         # 网盘登录 WebView（可缩放）
│   ├── DownloadService.java       # 前台下载服务
│   ├── TaskManager.java           # 任务调度、通知、进度回调
│   ├── HistoryStore.java          # 下载历史
│   ├── DownloadPrefs.java         # 线程数偏好
│   ├── RoundDialog.java           # 统一圆角弹窗
│   ├── Ui.java                    # 弹簧动画 / 页面切换动画等
│   ├── BlurBackdropView.java      # 磨砂胶囊背景
│   ├── FlowingBorderButton.java   # 渐变流动描边按钮
│   ├── QuadDotLoaderView.java     # 四圆点加载器
│   ├── XunleiWeb.java             # 迅雷隐藏 WebView 桥
│   ├── cloud/                     # CloudDrive + 夸克 / 百度 / UC / 迅雷 实现 + CloudHttp
│   └── engine/                    # DownloadTask / LinkParser / Util
└── res/
    ├── layout/                    # activity_main、activity_login、dialog_*、item_* …
    └── drawable/                  # 图标（矢量）、圆角卡片、胶囊、按钮等背景
```

### 自己构建

```bash
# 需要 JDK 17 与 Android SDK（platforms/android-34、build-tools/34.0.0）
JAVA_HOME=/path/to/jdk17 ANDROID_SDK=/path/to/android-sdk ./build_apk.sh
# 产物：apk/BX下载-v5.8.apk（已签名，可直接安装）
```

---

## 🕘 版本记录（摘要）

| 版本 | 主要变化 |
| --- | --- |
| v1.0 ~ v2.0 | 初版：直链多线程下载 → 暗色双 Tab、网盘账号与下载设置弹窗 |
| v3.0 ~ v3.2 | 加入迅雷网盘；改为「隐藏 WebView 算风控头 + 原生 HTTP 发送」 |
| v4.0 ~ v4.4 | 电脑版登录页、圆角弹窗、悬浮磨砂胶囊、顶栏联动、历史/时钟/剪切板、galaxy 组件改写 |
| v4.7 ~ v4.8 | 登录页网页可缩放；修复百度 `errno=-6` |
| v4.9 ~ v5.0 | 网盘卡片展开/收起动画 + 平滑滚动；改为「只有点击卡片才展开」 |
| v5.1 | 新增「关于」页（三栏底栏）、QQ 头像实时拉取、跳转抖音主页 |
| v5.2 ~ v5.4 | 底栏线条图标 + 加粗文字 + 上图标下文字，图文间距收紧 |
| v5.5 | 关于页新增「打赏作者」二维码弹窗 |
| v5.6 | 改名「BX下载」，全新黑底白标图标 |
| v5.7 | 说明移至关于页最下方，改为居中暗文 |
| v5.8 | 包名改为 `com.bxdownload`（全新应用身份，需卸载旧版或与旧版并存） |

---

## ⚠️ 免责声明 / 说明

1. **本软件仅供学习交流使用，不可传播**。
2. 本软件**仅可加速下载，不能破解网盘会员**，仅能下载你有权下载的资源；不提供任何会员限速破解或登录校验绕过。
3. 部分界面组件与动效参考 [uiverse-io/galaxy](https://github.com/uiverse-io/galaxy)（MIT 协议）并改写为原生实现。
4. 网盘文件列表与直链来自各网盘**网页版接口**，账号 cookie 仅保存在本机、不上传任何服务器；若官方调整接口或限制下载，App 会直接提示原因。
5. 请勿将本软件用于任何违反法律法规或侵犯他人权益的用途，使用产生的一切后果由使用者自行承担。

---

## 👤 开发者

- **半夏** · 抖音号：`BanXia.FuLing`（[抖音主页](https://www.douyin.com/user/MS4wLjABAAAAhgrqdSAazf19YnyRBaHR8E7ftZsD--oYEWrphrRc5NA)）
- 如果感觉软件做的还不错，可以请作者喝杯奶茶 🧋 —— 详见 App 内「关于 → 打赏作者」。