package com.filevista.app.engine.markup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [OfflineStreamWebViewClient] companion URL contract.
 * Instance methods (`setHtmlBytes`, `setHtml`, `clear`, `shouldInterceptRequest`,
 * `shouldOverrideUrlLoading`, `onPageFinished`) cannot run in plain JVM unit tests
 * without Robolectric because [OfflineStreamWebViewClient] extends `android.webkit.WebViewClient`.
 */
class OfflineStreamWebViewClientTest {

    @Test
    fun rendersCanonicalHttpsOfflineUrlWithVersionQuery() {
        assertEquals("filevista.offline", OfflineStreamWebViewClient.OFFLINE_RENDER_HOST)
        assertEquals("/render.html", OfflineStreamWebViewClient.OFFLINE_RENDER_PATH)
        assertEquals(
            "https://filevista.offline/render.html",
            OfflineStreamWebViewClient.OFFLINE_RENDER_URL
        )
        assertEquals(
            "https://filevista.offline/render.html?v=0",
            OfflineStreamWebViewClient.renderUrlWithVersion(0L)
        )
        assertEquals(
            "https://filevista.offline/render.html?v=1",
            OfflineStreamWebViewClient.renderUrlWithVersion(1L)
        )
        assertEquals(
            "https://filevista.offline/render.html?v=42",
            OfflineStreamWebViewClient.renderUrlWithVersion(42L)
        )
    }

    @Test
    fun producesDistinctCacheBustingUrlsAcrossSequentialRenders() {
        val url1 = OfflineStreamWebViewClient.renderUrlWithVersion(100L)
        val url2 = OfflineStreamWebViewClient.renderUrlWithVersion(101L)
        val url3 = OfflineStreamWebViewClient.renderUrlWithVersion(102L)

        assertNotEquals(url1, url2)
        assertNotEquals(url2, url3)
        assertNotEquals(url1, url3)

        val prefix = "${OfflineStreamWebViewClient.OFFLINE_RENDER_URL}?v="
        assertTrue(url1.startsWith(prefix))
        assertTrue(url2.startsWith(prefix))
        assertTrue(url3.startsWith(prefix))
    }
}
