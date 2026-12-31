package com.filevista.app.engine.image

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.AndroidRuntimeException
import android.view.ViewGroup
import android.webkit.WebView
import com.filevista.app.engine.markup.OfflineStreamWebViewClient

/**
 * Hardened offline sanitizer and WebView wrapper for vector SVGs (up to 10 MB).
 * Strips active scripts, event handlers, DOCTYPE/ENTITY declarations, and external URIs
 * while preserving pure vector geometry, gradients, `#id` refs, and `<style>`.
 */
object VectorSvgSandbox {
    const val STRICT_SVG_CSP = "default-src 'none'; style-src 'unsafe-inline'; img-src data:;"
    const val MAX_SVG_SANDBOX_BYTES = 10 * 1024 * 1024
    const val MAX_SVG_SIMPLE_RASTER_BYTES = 256 * 1024
    const val MAX_SVG_SIMPLE_PRIMITIVE_TAGS = 1_500

    private val DOCTYPE_OR_ENTITY_REGEX = Regex(
        """<!(?:DOCTYPE|ENTITY)\b[^>\[]*(?:\[[^\]]*\])?[^>]*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val SCRIPT_BLOCK_REGEX = Regex(
        """<script\b[^>]*>.*?</script\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val SCRIPT_SELF_CLOSING_REGEX = Regex(
        """<script\b[^>]*/>""",
        RegexOption.IGNORE_CASE
    )
    private val FOREIGN_OBJECT_BLOCK_REGEX = Regex(
        """<foreignObject\b[^>]*>.*?</foreignObject\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val EVENT_HANDLER_ATTR_REGEX = Regex(
        """\s+on[a-z]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""",
        RegexOption.IGNORE_CASE
    )
    private val HREF_ATTR_REGEX = Regex(
        """(\s+(?:xlink:)?(?:href|src)\s*=\s*)(?:"([^"]*)"|'([^']*)')""",
        RegexOption.IGNORE_CASE
    )
    private val CSS_URL_REGEX = Regex(
        """url\s*\(\s*(?:"([^"]*)"|'([^']*)'|([^)]*))\s*\)""",
        RegexOption.IGNORE_CASE
    )
    private val VIEWBOX_REGEX = Regex(
        """viewBox\s*=\s*["']\s*[-\d.]+\s+[-\d.]+\s+([\d.]+)\s+([\d.]+)\s*["']""",
        RegexOption.IGNORE_CASE
    )
    private val WIDTH_ATTR_REGEX = Regex("""\bwidth\s*=\s*["']\s*([\d.]+)""", RegexOption.IGNORE_CASE)
    private val HEIGHT_ATTR_REGEX = Regex("""\bheight\s*=\s*["']\s*([\d.]+)""", RegexOption.IGNORE_CASE)

    /**
     * Pure-Kotlin SVG sanitizer safe to run in JVM unit tests and off the main thread.
     */
    fun sanitizeSvg(rawSvg: String): String {
        var cleaned = rawSvg.removePrefix("\uFEFF")
        // Fast literal prechecks skip regex scans on clean multi-megabyte vector artwork.
        if (cleaned.contains("<!doctype", ignoreCase = true) ||
            cleaned.contains("<!entity", ignoreCase = true)
        ) {
            cleaned = DOCTYPE_OR_ENTITY_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<script", ignoreCase = true)) {
            cleaned = SCRIPT_BLOCK_REGEX.replace(cleaned, "")
            cleaned = SCRIPT_SELF_CLOSING_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<foreignobject", ignoreCase = true)) {
            cleaned = FOREIGN_OBJECT_BLOCK_REGEX.replace(cleaned, "")
        }
        if (containsEventHandlerCandidate(cleaned)) {
            cleaned = EVENT_HANDLER_ATTR_REGEX.replace(cleaned, "")
        }

        if (cleaned.contains("href", ignoreCase = true) ||
            cleaned.contains("src", ignoreCase = true)
        ) {
            cleaned = HREF_ATTR_REGEX.replace(cleaned) { match ->
                val prefix = match.groupValues[1]
                val value = match.groupValues[2].ifEmpty { match.groupValues[3] }.trim()
                if (isSafeSvgUri(value)) {
                    match.value
                } else {
                    """${prefix}""""
                }
            }
        }

        if (cleaned.contains("url(", ignoreCase = true)) {
            cleaned = CSS_URL_REGEX.replace(cleaned) { match ->
                val rawUrl = (match.groupValues[1].ifEmpty {
                    match.groupValues[2].ifEmpty { match.groupValues[3] }
                }).trim()
                if (isSafeSvgUri(rawUrl)) match.value else "none"
            }
        }

        return cleaned
    }

    private fun containsEventHandlerCandidate(source: String): Boolean {
        val limit = source.length - 4
        var i = 0
        while (i < limit) {
            if (source[i].isWhitespace() &&
                (source[i + 1] == 'o' || source[i + 1] == 'O') &&
                (source[i + 2] == 'n' || source[i + 2] == 'N') &&
                (source[i + 3] in 'a'..'z' || source[i + 3] in 'A'..'Z')
            ) {
                return true
            }
            i++
        }
        return false
    }

    /**
     * Extracts best-effort intrinsic SVG dimensions from `viewBox` or `width`/`height` attributes.
     */
    fun parseDimensions(svgSource: String): Pair<Int, Int> {
        val viewBoxMatch = VIEWBOX_REGEX.find(svgSource)
        if (viewBoxMatch != null) {
            val w = viewBoxMatch.groupValues[1].toFloatOrNull()?.toInt() ?: 0
            val h = viewBoxMatch.groupValues[2].toFloatOrNull()?.toInt() ?: 0
            if (w > 0 && h > 0) return w to h
        }
        val width = WIDTH_ATTR_REGEX.find(svgSource)?.groupValues?.get(1)?.toFloatOrNull()?.toInt() ?: 0
        val height = HEIGHT_ATTR_REGEX.find(svgSource)?.groupValues?.get(1)?.toFloatOrNull()?.toInt() ?: 0
        return width.coerceAtLeast(0) to height.coerceAtLeast(0)
    }

    /**
     * Wraps a sanitized SVG in a minimal self-contained offline HTML document with a strict CSP.
     */
    fun wrapInOfflineHtml(sanitizedSvg: String): String {
        return """<!DOCTYPE html>
<html>
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=yes, maximum-scale=10.0">
<meta http-equiv="Content-Security-Policy" content="$STRICT_SVG_CSP">
<style>
html, body {
  margin: 0;
  padding: 0;
  width: 100%;
  height: 100%;
  background: transparent;
  overflow: hidden;
}
svg {
  width: 100%;
  height: 100%;
  display: block;
}
</style>
</head>
<body>
$sanitizedSvg
</body>
</html>"""
    }

    /**
     * Safely constructs a hardened offline SVG [WebView] paired with its in-memory streaming
     * [OfflineStreamWebViewClient], returning `null` if the system WebView provider is
     * missing, disabled, or mid-update.
     */
    fun createStreamingWebView(context: Context): Pair<WebView, OfflineStreamWebViewClient>? {
        return try {
            val client = OfflineStreamWebViewClient(STRICT_SVG_CSP)
            val webView = WebView(context).also { view ->
                configureWebViewSettings(view)
                view.webViewClient = client
            }
            webView to client
        } catch (_: AndroidRuntimeException) {
            // Covers MissingWebViewPackageException (subclass of AndroidRuntimeException) on API 26+.
            null
        } catch (_: Throwable) {
            // Covers provider initialization / native library load failures during WebView updates.
            null
        }
    }

    /**
     * Safely constructs a hardened offline SVG [WebView], returning `null` if the system
     * WebView provider is missing, disabled, or mid-update.
     */
    fun createHardenedWebView(context: Context): WebView? = createStreamingWebView(context)?.first

    /**
     * Configures a fail-closed, strictly offline [WebView] instance for rendering sanitized SVGs.
     */
    fun configureHardenedWebView(webView: WebView) {
        configureWebViewSettings(webView)
        webView.webViewClient = OfflineStreamWebViewClient(STRICT_SVG_CSP)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebViewSettings(webView: WebView) {
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            // WHY: Keep blockNetworkLoads = false so Chromium routes the virtual
            // https://filevista.offline/render.html request into shouldInterceptRequest
            // instead of aborting early with ERR_HTTP_RESPONSE_CODE_FAILURE on some
            // WebView builds. OfflineStreamWebViewClient still fails closed with HTTP 403
            // for every non-exact URL, enforces CSP default-src 'none', disables JS,
            // file/content/DOM storage, and returns true in shouldOverrideUrlLoading.
            blockNetworkLoads = false
            blockNetworkImage = true
            domStorageEnabled = false
            @Suppress("DEPRECATION") // Kept disabled as defense-in-depth for offline sandbox.
            databaseEnabled = false
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            loadWithOverviewMode = false
            useWideViewPort = false
        }
    }

    fun loadSandboxedHtml(webView: WebView, html: String) {
        webView.loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null)
    }

    internal fun isSafeSvgUri(uri: String): Boolean {
        if (uri.isEmpty()) return false
        if (uri.startsWith("#")) return true
        val lower = uri.lowercase()
        return lower.startsWith("data:image/png;base64,") ||
            lower.startsWith("data:image/jpeg;base64,") ||
            lower.startsWith("data:image/webp;base64,") ||
            lower.startsWith("data:image/gif;base64,")
    }
}
