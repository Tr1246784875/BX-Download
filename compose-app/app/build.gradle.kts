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
        versionCode = 60
        versionName = "6.12.2-compose"
    }

    sourceSets["main"].apply {
        kotlin.srcDirs("src/main/kotlin")
        java.srcDirs("src/main/java")
    }

    buildFeatures {
        compose = true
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Miuix：只引入液态玻璃底栏需要的模块（miuix-blur 仅 Android 13+ 调用，Manifest 已 overrideLibrary 降级兼容）
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-squircle-android:0.9.5-rc06")
}
