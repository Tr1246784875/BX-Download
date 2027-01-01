# BX下载 Compose 版构建说明

## 环境

- JDK 17
- Android SDK：compileSdk 37（minor 2）、minSdk 26、targetSdk 34
- Gradle 9.9.4

## 构建

```bash
cd compose-app
gradle :app:assembleDebug
```

首次构建需要联网下载依赖，主要依赖：

- androidx.activity:activity-compose:1.13.1
- androidx.compose.ui / foundation / animation:1.13.0
- org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0
- top.yukonga.miuix.kmp:miuix-blur-android / miuix-material-android / miuix-squircle-android:0.9.5-rc06
- io.github.suqi8.coui.kmp:coui-ui / coui-blur / coui-squircle:2.1.0
- 单元测试：JUnit 4.13.2 + Robolectric 4.18.1 + androidx.compose.ui:ui-test-junit4:1.13.0

APK 输出：`compose-app/app/build/outputs/apk/debug/app-debug.apk`

## 包名与版本

- applicationId / namespace：`com.bxdownload.compose`
- versionCode：`79`
- versionName：`6.14.8-compose`
- 与旧 Java 版 `com.bxdownload` 包名不同，可并存安装。

## 签名

当前使用项目默认 debug 签名构建，可直接安装；如需上架或长期分发，请使用自己的 release keystore 并妥善备份。
