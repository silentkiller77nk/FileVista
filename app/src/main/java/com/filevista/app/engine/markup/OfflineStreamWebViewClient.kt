package com.filevista.app.engine.markup

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared fail-closed [WebViewClient] that serves sanitized offline HTML/SVG documents directly
 * from memory via [WebResourceResponse], bypassing Chromium's ~2 MB `loadDataWithBaseURL` cap.
 */
class OfflineStreamWebViewClient(
    private val contentSecurityPolicy: String,
    @Volatile private var onRenderFinished: (() -> Unit)? = null
) : WebViewClient() {
    private val htmlBytesRef = AtomicReference<ByteArray?>(null)

    fun setHtmlBytes(bytes: ByteArray) {
        htmlBytesRef.set(bytes)
    }

    fun setHtml(html: String) {
        htmlBytesRef.set(html.toByteArray(Charsets.UTF_8))
    }

    fun setOnRenderFinished(callback: (() -> Unit)?) {
        onRenderFinished = callback
    }

    fun clear() {
        onRenderFinished = null
        htmlBytesRef.set(null)
    }

    // WHY: Unconditionally returning true blocks every link/intent launch
    // (http:, https:, intent:, tel:, mailto:, javascript:) so offline content
    // cannot navigate away or leak intents outside the sandbox.
    // minSdk = 26 (>= 24), so only the WebResourceRequest overload is needed.
    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?
    ): Boolean = true

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse {
        val uri = request?.url
        val isGet = request?.method == null || request.method.equals("GET", ignoreCase = true)
        val isExactVirtualDoc = isGet &&
            uri != null &&
            uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(OFFLINE_RENDER_HOST, ignoreCase = true) &&
            uri.port == -1 &&
            uri.userInfo == null &&
            uri.path == OFFLINE_RENDER_PATH
        if (isExactVirtualDoc) {
            val bytes = htmlBytesRef.get()
            if (bytes != null) {
                val headers = mapOf(
                    "Content-Security-Policy" to contentSecurityPolicy,
                    "Cache-Control" to "no-store"
                )
                return WebResourceResponse(
                    "text/html",
                    "UTF-8",
                    200,
                    "OK",
                    headers,
                    ByteArrayInputStream(bytes)
                )
            }
        }
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            403,
            "Forbidden",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (url != null && url.startsWith(OFFLINE_RENDER_URL)) {
            onRenderFinished?.invoke()
        }
    }

    companion object {
        const val OFFLINE_RENDER_HOST = "filevista.offline"
        const val OFFLINE_RENDER_PATH = "/render.html"
        const val OFFLINE_RENDER_URL = "https://$OFFLINE_RENDER_HOST$OFFLINE_RENDER_PATH"

        fun renderUrlWithVersion(version: Long): String = "$OFFLINE_RENDER_URL?v=$version"
    }
}
