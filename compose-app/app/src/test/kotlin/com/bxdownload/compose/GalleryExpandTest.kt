package com.bxdownload.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.bxdownload.engine.DouyinParser
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 6.14.7：抖音图集解析结果的卷帘门展开动画。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GalleryExpandTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun galleryItem(n: Int): DouyinParser.Item = DouyinParser.Item().apply {
        gallery = true
        awemeId = "1"
        title = "测试图集"
        author = "作者"
        repeat(n) { images.add("") }
    }

    /** 图集卡片在展开动画期间即可正常组合，动画播完后内容完整、不崩溃（重解析得到新 Item 会再播一次）。 */
    @Test
    fun galleryRevealAnimationCompletes() {
        val item = galleryItem(3)
        rule.setContent {
            DouyinResultCard(
                loading = false,
                item = item,
                error = "",
                url = "https://v.douyin.com/test/",
                onRetry = {},
                onPreviewVideo = {},
                onPreviewImage = {},
                onDownloadVideo = {},
                onDownloadImages = {},
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText("抖音 · 图集").assertExists()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onNodeWithText("共 3 张原图").assertExists()
        rule.onNodeWithText("全部下载 3 张").assertExists()
    }
}
