package com.bxdownload.compose

import android.app.Application

/**
 * 冷启动优化：
 * - 进程一创建就在主线程把首屏会用到的 SharedPreferences 打开（getSharedPreferences 只是发起后台读盘并返回缓存实例，
 *   真正的磁盘解析在后台线程完成），这样界面第一次读开关 / 启动弹窗偏好时不用在 UI 线程同步等磁盘 IO；
 * - 其余启动逻辑仍留在 MainActivity，避免 Application 阶段占用主线程。
 */
class BxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        for (name in STARTUP_PREFS) {
            try {
                getSharedPreferences(name, MODE_PRIVATE)
            } catch (_: Throwable) {
            }
        }
    }

    private companion object {
        /** 首屏会读到的偏好文件：界面效果开关、启动弹窗、下载设置、网盘账号。 */
        val STARTUP_PREFS = listOf("bx_ui", "bx_startup", "xldl", "xldl_cloud")
    }
}
