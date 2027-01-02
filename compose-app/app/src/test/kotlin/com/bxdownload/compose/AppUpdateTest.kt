package com.bxdownload.compose

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
}
