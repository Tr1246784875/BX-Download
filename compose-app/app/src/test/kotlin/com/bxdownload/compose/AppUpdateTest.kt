package com.bxdownload.compose

import com.bxdownload.DownloadPaths
import com.bxdownload.DownloadPrefs
import com.bxdownload.TaskManager
import com.bxdownload.engine.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** GitHub Releases 自动更新：版本号解析、新旧比较、Release JSON 解析与静默失败。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateTest {

    private fun releaseJson(
        tag: String,
        body: String = "更新说明",
        apkUrl: String? = "https://github.com/Tr1246784875/BX-Download/releases/download/$tag/app.apk",
        apkSize: Long = 14_000_000L,
        prerelease: Boolean = false,
        draft: Boolean = false,
    ): String {
        val assets = JSONArray()
        if (apkUrl != null) {
            assets.put(
                JSONObject()
                    .put("name", "app.apk")
                    .put("browser_download_url", apkUrl)
                    .put("size", apkSize),
            )
        }
        assets.put(
            JSONObject()
                .put("name", "src.zip")
                .put("browser_download_url", "https://github.com/Tr1246784875/BX-Download/releases/download/$tag/src.zip")
                .put("size", 368000),
        )
        return JSONObject()
            .put("tag_name", tag)
            .put("name", "BX下载 v$tag-compose")
            .put("body", body)
            .put("html_url", "https://github.com/Tr1246784875/BX-Download/releases/tag/$tag")
            .put("draft", draft)
            .put("prerelease", prerelease)
            .put("assets", assets)
            .toString()
    }

    @Test
    fun versionNumberParsesReleaseTagsAndLocalSuffix() {
        assertEquals(listOf(6, 14, 8), parseVersionNumber("v6.14.8")?.parts)
        assertEquals(listOf(6, 20, 11), parseVersionNumber("6.20.11-compose")?.parts)
        assertEquals(listOf(6, 21, 0), parseVersionNumber("BX下载 v6.21.0-compose")?.parts)
        assertNull(parseVersionNumber(""))
        assertNull(parseVersionNumber("latest"))
    }

    @Test
    fun versionComparisonHandlesDifferentLengths() {
        assertTrue(parseVersionNumber("6.21.0")!! > parseVersionNumber("6.20.11")!!)
        assertTrue(parseVersionNumber("6.20.11-compose")!! > parseVersionNumber("v6.14.8")!!)
        assertTrue(parseVersionNumber("6.20.11.1")!! > parseVersionNumber("6.20.11")!!)
        assertEquals(parseVersionNumber("6.20.11")!!, parseVersionNumber("v6.20.11-compose")!!)
    }

    @Test
    fun newerReleaseIsDetectedFromGitHubJson() {
        val update = findUpdateFromJson(releaseJson("v6.21.0", body = "修复问题\n优化体验"), "6.20.11-compose")
        assertNotNull(update)
        assertEquals("6.21.0", update!!.versionName)
        assertEquals("修复问题\n优化体验", update.notes)
        assertEquals(
            "https://github.com/Tr1246784875/BX-Download/releases/download/v6.21.0/app.apk",
            update.apkUrl,
        )
        assertEquals(14_000_000L, update.apkSize)
    }

    @Test
    fun olderOrEqualReleaseDoesNotPrompt() {
        // 本地已经比线上新（本地 6.20.11，GitHub 最新 v6.14.8）时不能误弹更新
        assertNull(findUpdateFromJson(releaseJson("v6.14.8"), "6.20.11-compose"))
        assertNull(findUpdateFromJson(releaseJson("v6.20.11"), "6.20.11-compose"))
        assertNull(findUpdateFromJson(releaseJson("v6.20.9"), "6.20.11-compose"))
    }

    @Test
    fun releaseWithoutApkStillOffersReleasePage() {
        val update = findUpdateFromJson(releaseJson("v6.21.0", apkUrl = null), "6.20.11-compose")
        assertNotNull(update)
        assertNull(update!!.apkUrl)
        assertEquals(
            "https://github.com/Tr1246784875/BX-Download/releases/tag/v6.21.0",
            update.releaseUrl,
        )
    }

    @Test
    fun draftPrereleaseAndMalformedJsonAreIgnored() {
        assertNull(findUpdateFromJson(releaseJson("v6.21.0", prerelease = true), "6.20.11-compose"))
        assertNull(findUpdateFromJson(releaseJson("v6.21.0", draft = true), "6.20.11-compose"))
        assertNull(findUpdateFromJson("{not json", "6.20.11-compose"))
        assertNull(findUpdateFromJson("{}", "6.20.11-compose"))
        assertNull(parseLatestRelease("[]"))
    }

    @Test
    fun atomFallbackParsesLatestReleaseAndNotes() {
        val atom = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/1511437753/v6.21.0</id>
                <link rel="alternate" type="text/html" href="https://github.com/Tr1246784875/BX-Download/releases/tag/v6.21.0"/>
                <title>BX下载 v6.21.0-compose</title>
                <content type="html">&lt;p&gt;修复问题 &amp;amp; 优化体验&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val info = parseLatestReleaseFromAtom(atom)
        assertNotNull(info)
        assertEquals("v6.21.0", info!!.tagName)
        assertEquals("6.21.0", info.versionName)
        assertEquals("修复问题 & 优化体验", info.notes)
        assertEquals(
            "https://github.com/Tr1246784875/BX-Download/releases/download/v6.21.0/app.apk",
            info.apkUrl,
        )
        assertEquals(
            "https://github.com/Tr1246784875/BX-Download/releases/tag/v6.21.0",
            info.releaseUrl,
        )

        // 线上较旧时同样不提示
        val olderAtom = atom.replace("v6.21.0", "v6.14.8")
        val older = parseLatestReleaseFromAtom(olderAtom)
        assertNotNull(older)
        assertTrue(parseVersionNumber(older!!.tagName)!! <= parseVersionNumber("6.20.11-compose")!!)
        assertNull(parseLatestReleaseFromAtom("<feed></feed>"))
        assertNull(parseLatestReleaseFromAtom("not xml"))
    }

    @Test
    fun atomFallbackHandlesLatestReleasesAtomShape() {
        // 模拟 GitHub 真实 feed 的换行缩进与转义标题
        val atom = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <id>tag:github.com,2008:Repository/1511437753/v6.20.12</id>
                <updated>2027-01-02T12:00:00Z</updated>
                <link rel="alternate" type="text/html" href="https://github.com/Tr1246784875/BX-Download/releases/tag/v6.20.12"/>
                <title>BX下载 v6.20.12-compose</title>
                <content type="html">&lt;p&gt;GitHub 自动更新&lt;br&gt;优化体验&lt;/p&gt;</content>
                <author><name>github-actions[bot]</name></author>
              </entry>
            </feed>
        """.trimIndent()
        val info = parseLatestReleaseFromAtom(atom)
        assertNotNull(info)
        assertEquals("6.20.12", info!!.versionName)
        assertEquals("GitHub 自动更新\n优化体验", info.notes)
    }

    @Test
    fun updateFileNameAndApkValidationRejectIncompleteFiles() {
        assertEquals("BX下载-update-6.21.0.apk", updateApkFileName("6.21.0"))
        assertEquals("BX下载-update-latest.apk", updateApkFileName("v-rc"))
        val dir = Files.createTempDirectory("bx-update-validate").toFile()
        try {
            val valid = File(dir, "ok.apk").apply {
                writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00, 0x00, 0x00))
            }
            val truncated = File(dir, "truncated.apk").apply { writeBytes(byteArrayOf(0x50, 0x4B)) }
            val bad = File(dir, "bad.apk").apply { writeText("not an apk") }
            assertTrue(isValidUpdateApk(valid))
            assertFalse(isValidUpdateApk(truncated))
            assertFalse(isValidUpdateApk(bad))
            assertFalse(isValidUpdateApk(File(dir, "missing.apk")))
            assertFalse(isValidUpdateApk(null))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cleanupOldUpdateFilesKeepsResumePairAndDeletesStalePackages() {
        val dir = Files.createTempDirectory("bx-update-clean").toFile()
        try {
            val target = File(dir, "BX下载-update-6.21.0.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val ckpt = File(dir, "BX下载-update-6.21.0.apk.xldl").apply { writeText("ckpt") }
            val ckptTmp = File(dir, "BX下载-update-6.21.0.apk.xldl.tmp").apply { writeText("tmp") }
            val old = File(dir, "BX下载-update-6.20.9.apk").apply { writeBytes(byteArrayOf(4, 5, 6)) }
            val oldCkpt = File(dir, "BX下载-update-6.20.9.apk.xldl").apply { writeText("old") }

            cleanupOldUpdateFiles(dir, target)
            assertTrue(target.exists())
            assertTrue(ckpt.exists())
            assertTrue(ckptTmp.exists())
            assertFalse(old.exists())
            assertFalse(oldCkpt.exists())

            // 没有断点时说明不是可续传任务：同名旧安装包也要清掉，避免文件名变成 (1).apk
            ckpt.delete()
            cleanupOldUpdateFiles(dir, target)
            assertFalse(target.exists())
            assertFalse(ckptTmp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun closingUpdateDialogKeepsBackgroundDownloadTaskAlive() {
        val ctx = RuntimeEnvironment.getApplication()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val tm = TaskManager.get(ctx)
            tm.cancelUpdateTask()
            tm.getUpdateTask()?.let { tm.forgetUpdateTask(it) }
            val controller = UpdateController(ctx, scope, "6.20.21-compose")
            val info = UpdateInfo(
                tagName = "v6.20.21",
                versionName = "6.20.21",
                notes = "",
                // 不可路由地址：连接会一直挂起，避免测试线程还没 dismiss 任务就已经失败结束。
                apkUrl = "https://10.255.255.1:4443/app.apk",
                apkSize = 12_000_000L,
                releaseUrl = "https://github.com/Tr1246784875/BX-Download/releases/tag/v6.20.21",
            )
            controller.startDownloadFor(info)
            val task = tm.getUpdateTask()
            assertNotNull(task)
            assertTrue(controller.state is UpdateUiState.Downloading)

            // 直接关闭前台更新弹窗（返回键 / 点空白）：只隐藏弹窗，后台任务和通知不能停。
            controller.dismiss()
            assertTrue(controller.state is UpdateUiState.Idle)
            assertTrue("关闭弹窗后后台更新任务应继续保留", tm.getUpdateTask() === task)
            assertFalse("关闭弹窗不能取消后台更新下载", DownloadTask.CANCELED.equals(task!!.state))

            // 只有显式点「取消」才会真正取消并忘掉更新任务。
            controller.cancelDownload()
            assertTrue(controller.state is UpdateUiState.Idle)
            assertNull(tm.getUpdateTask())
        } finally {
            scope.cancel()
            val tm = TaskManager.get(ctx)
            tm.cancelUpdateTask()
            tm.getUpdateTask()?.let { tm.forgetUpdateTask(it) }
        }
    }

    @Test
    fun updateDownloadEnqueuesMultiThreadBackgroundTask() {
        val ctx = RuntimeEnvironment.getApplication()
        DownloadPrefs.setMode(ctx, 6) // 手动指定 32 个连接
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            TaskManager.get(ctx).cancelUpdateTask()
            TaskManager.get(ctx).getUpdateTask()?.let { TaskManager.get(ctx).forgetUpdateTask(it) }
            val controller = UpdateController(ctx, scope, "6.20.15-compose")
            val info = UpdateInfo(
                tagName = "v6.21.0",
                versionName = "6.21.0",
                notes = "",
                apkUrl = "https://127.0.0.1:9/app.apk",
                apkSize = 12_000_000L,
                releaseUrl = "https://github.com/Tr1246784875/BX-Download/releases/tag/v6.21.0",
            )
            controller.startDownloadFor(info)
            val tm = TaskManager.get(ctx)
            val task = tm.getUpdateTask()
            assertNotNull(task)
            val bgTask = task!!
            assertEquals(32, bgTask.connections)
            assertEquals("update", bgTask.source)
            assertEquals("BX下载-update-6.21.0.apk", bgTask.filename)
            assertEquals(DownloadPaths.dir(ctx), bgTask.saveDir)
            assertTrue(controller.state is UpdateUiState.Downloading)
            controller.cancelDownload()
            assertTrue(controller.state is UpdateUiState.Idle)
        } finally {
            scope.cancel()
            val tm = TaskManager.get(ctx)
            tm.cancelUpdateTask()
            tm.getUpdateTask()?.let { tm.forgetUpdateTask(it) }
            DownloadPrefs.setMode(ctx, 0)
        }
    }
}
