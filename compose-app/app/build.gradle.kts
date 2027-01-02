plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bxdownload.compose"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.bxdownload.compose"
        minSdk = 26
        targetSdk = 34
        versionCode = 115
        versionName = "6.20.18-compose"
    }

    sourceSets["main"].apply {
        kotlin.srcDirs("src/main/kotlin")
        java.srcDirs("src/main/java")
    }
    sourceSets["test"].apply {
        kotlin.srcDirs("src/test/kotlin")
        java.srcDirs("src/test/java")
    }

    buildTypes {
        release {
            // 发布版沿用 debug 签名证书（SHA-256 88398f27…），可直接覆盖安装旧版、账号与设置都保留。
            // 不混淆（isMinifyEnabled = false）；非 debuggable 的 release 包让 Compose 运行时与 ART 走正常优化路径，
            // 冷启动和滑动流畅度明显好于 assembleDebug 出的 debug 包。
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/AL2.0",
                "/META-INF/LGPL2.1",
                "/META-INF/{AL2.0,LGPL2.1}",
            )
        }
    }
}

kotlin {
    jvmToolchain(17)
}

// Robolectric 离线依赖（android-all-instrumented 从阿里云镜像预先下载到本机目录，避免大文件 429 限流）
// miuix-blur 的 class 是 Java 21 编译的（class file 65），所以测试 JVM 用 JDK 21 启动
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(21)
    }
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", "/home/user/.robolectric-deps")
}

configurations.all {
    resolutionStrategy {
        // 离线缓存里只有 navigationevent 1.2.0 / 1.0.0，activity 1.13.1 默认要 1.1.0，这里统一用 1.2.0
        force(
            "androidx.navigationevent:navigationevent:1.2.0",
            "androidx.navigationevent:navigationevent-android:1.2.0",
            "androidx.navigationevent:navigationevent-compose:1.2.0",
            "androidx.navigationevent:navigationevent-compose-android:1.2.0",
        )
        eachDependency {
            if (requested.group == "androidx.lifecycle") useVersion("2.11.0")
            if (requested.group == "androidx.graphics" && requested.name.startsWith("graphics-shapes")) useVersion("1.1.0")
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.animation:animation:1.13.0")
    // Material 3（原生安卓 / Material You 风格：动态取色、标准控件与系统动效）
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Miuix：弹窗渐进磨砂与 squircleSurface 仍在使用（miuix-blur 仅 Android 13+ 调用，Manifest 已 overrideLibrary）
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-squircle-android:0.9.5-rc06")
    // 液态玻璃底栏：COUI 2.1.0（和「液态导航栏」同款：模糊、vibrancy、透镜、BloomStroke 高光、重力传感器）
    implementation("io.github.suqi8.coui.kmp:coui-ui:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-blur:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-squircle:2.1.0")
    // 官方液态玻璃库（Kyant0/AndroidLiquidGlass 发布的 io.github.kyant0:backdrop）
    // 按钮玻璃直接调用它的 drawBackdrop / blur / lens / vibrancy / Highlight，不再用 COUI 自写近似。
    implementation("io.github.kyant0:backdrop:2.0.2") {
        exclude(group = "org.jetbrains.compose.foundation")
        exclude(group = "org.jetbrains.compose.ui")
    }

    // Robolectric + Compose UI 测试（仅本地 JVM 单元测试用，不进 APK）
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.13.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.13.0")
}
