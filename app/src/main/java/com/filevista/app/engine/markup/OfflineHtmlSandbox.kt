package com.filevista.app.engine.markup

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.util.AndroidRuntimeException
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/**
 * Pure-Kotlin HTML sanitizer and hardened offline WebView sandbox for Studio 5.
 * Neutralizes scripts, active embeds, event handlers, redirects, and all remote subresource
 * fetches while preserving local `<style>`, layout, links' text, and `data:` images/fonts.
 */
object OfflineHtmlSandbox {
    private const val STRICT_CSP =
        "default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:;"

    private val SCRIPT_BLOCK_REGEX = Regex(
        """<script\b[^>]*>.*?</script\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val SCRIPT_SELF_CLOSING_REGEX = Regex(
        """<script\b[^>]*/>""",
        RegexOption.IGNORE_CASE
    )
    private val IFRAME_BLOCK_REGEX = Regex(
        """<iframe\b[^>]*>.*?</iframe\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val IFRAME_SELF_CLOSING_REGEX = Regex(
        """<iframe\b[^>]*/>""",
        RegexOption.IGNORE_CASE
    )
    private val OBJECT_BLOCK_REGEX = Regex(
        """<object\b[^>]*>.*?</object\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val OBJECT_SELF_CLOSING_REGEX = Regex(
        """<object\b[^>]*/>""",
        RegexOption.IGNORE_CASE
    )
    private val APPLET_BLOCK_REGEX = Regex(
        """<applet\b[^>]*>.*?</applet\s*>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val EMBED_TAG_REGEX = Regex(
        """<embed\b[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val BASE_TAG_REGEX = Regex(
        """<base\b[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val META_REFRESH_REGEX = Regex(
        """<meta\b[^>]*http-equiv\s*=\s*(?:"refresh"|'refresh'|refresh)[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val META_CSP_REGEX = Regex(
        """<meta\b[^>]*http-equiv\s*=\s*(?:"content-security-policy"|'content-security-policy'|content-security-policy)[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val EVENT_HANDLER_ATTR_REGEX = Regex(
        """\s+on[a-z]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""",
        RegexOption.IGNORE_CASE
    )
    private val URI_ATTR_REGEX = Regex(
        """(\s+(?:xlink:)?(?:href|src|action|formaction|poster)\s*=\s*)(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
        RegexOption.IGNORE_CASE
    )
    private val CSS_URL_REGEX = Regex(
        """url\s*\(\s*(?:"([^"]*)"|'([^']*)'|([^)]*))\s*\)""",
        RegexOption.IGNORE_CASE
    )
    private val HEAD_OPEN_REGEX = Regex("""<head\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val HTML_OPEN_REGEX = Regex("""<html\b[^>]*>""", RegexOption.IGNORE_CASE)

    /**
     * Strips dangerous/active constructs and remote fetches from [rawHtml].
     * Leaves `<noscript>`, visible link text, and local `<style>` intact.
     */
    fun sanitizeHtml(rawHtml: String): String {
        var cleaned = rawHtml.removePrefix("\uFEFF")
        // Fast literal prechecks avoid scanning multi-megabyte clean HTML with every regex.
        if (cleaned.contains("<script", ignoreCase = true)) {
            cleaned = SCRIPT_BLOCK_REGEX.replace(cleaned, "")
            cleaned = SCRIPT_SELF_CLOSING_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<iframe", ignoreCase = true)) {
            cleaned = IFRAME_BLOCK_REGEX.replace(cleaned, "")
            cleaned = IFRAME_SELF_CLOSING_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<object", ignoreCase = true)) {
            cleaned = OBJECT_BLOCK_REGEX.replace(cleaned, "")
            cleaned = OBJECT_SELF_CLOSING_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<applet", ignoreCase = true)) {
            cleaned = APPLET_BLOCK_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<embed", ignoreCase = true)) {
            cleaned = EMBED_TAG_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("<base", ignoreCase = true)) {
            cleaned = BASE_TAG_REGEX.replace(cleaned, "")
        }
        if (cleaned.contains("http-equiv", ignoreCase = true)) {
            cleaned = META_REFRESH_REGEX.replace(cleaned, "")
            cleaned = META_CSP_REGEX.replace(cleaned, "")
        }
        if (containsEventHandlerCandidate(cleaned)) {
            cleaned = EVENT_HANDLER_ATTR_REGEX.replace(cleaned, "")
        }

        if (cleaned.contains("href", ignoreCase = true) ||
            cleaned.contains("src", ignoreCase = true) ||
            cleaned.contains("action", ignoreCase = true) ||
            cleaned.contains("poster", ignoreCase = true)
        ) {
            cleaned = URI_ATTR_REGEX.replace(cleaned) { match ->
                val prefix = match.groupValues[1]
                val value = match.groupValues[2]
                    .ifEmpty { match.groupValues[3] }
                    .ifEmpty { match.groupValues[4] }
                    .trim()
                if (isSafeOfflineUri(value)) {
                    match.value
                } else {
                    """${prefix}""""
                }
            }
        }

        if (cleaned.contains("url(", ignoreCase = true)) {
            cleaned = CSS_URL_REGEX.replace(cleaned) { match ->
                val url = match.groupValues[1]
                    .ifEmpty { match.groupValues[2] }
                    .ifEmpty { match.groupValues[3] }
                    .trim()
                if (isSafeOfflineUri(url)) match.value else "none"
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
     * Produces a self-contained offline HTML document with a strict CSP and neutral
     * light/dark fallback styling that yields to explicit page-defined styles.
     */
    fun wrapOfflineHtml(rawHtml: String, isDarkTheme: Boolean): String {
        val sanitized = sanitizeHtml(rawHtml)
        val bg = if (isDarkTheme) "#0D1117" else "#FFFFFF"
        val fg = if (isDarkTheme) "#E2E8F0" else "#1F2328"
        val linkColor = if (isDarkTheme) "#60A5FA" else "#2563EB"
        val borderColor = if (isDarkTheme) "#242B3D" else "#E2E8F0"
        val codeBg = if (isDarkTheme) "#151922" else "#F1F5F9"

        val injectedHead = """
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=yes, maximum-scale=6.0">
<meta http-equiv="Content-Security-Policy" content="$STRICT_CSP">
<style>
:root { color-scheme: ${if (isDarkTheme) "dark" else "light"}; }
html, body {
  margin: 0;
  padding: 16px;
  background-color: $bg;
  color: $fg;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  font-size: 15px;
  line-height: 1.55;
  overflow-wrap: break-word;
}
a { color: $linkColor; }
img { max-width: 100%; height: auto; }
pre, code {
  background-color: $codeBg;
  border-radius: 6px;
  font-family: monospace;
}
pre { padding: 12px; overflow-x: auto; }
table { border-collapse: collapse; max-width: 100%; }
th, td { border: 1px solid $borderColor; padding: 6px 10px; }
</style>
""".trimIndent()

        val headMatch = HEAD_OPEN_REGEX.find(sanitized)
        if (headMatch != null) {
            return sanitized.substring(0, headMatch.range.last + 1) +
                "\n$injectedHead\n" +
                sanitized.substring(headMatch.range.last + 1)
        }
        val htmlMatch = HTML_OPEN_REGEX.find(sanitized)
        if (htmlMatch != null) {
            return sanitized.substring(0, htmlMatch.range.last + 1) +
                "\n<head>\n$injectedHead\n</head>\n" +
                sanitized.substring(htmlMatch.range.last + 1)
        }
        return """<!DOCTYPE html>
<html>
<head>
$injectedHead
</head>
<body>
$sanitized
</body>
</html>"""
    }

    /**
     * Safely constructs a hardened offline HTML [WebView], returning `null` if the system
     * WebView provider is missing, disabled, or mid-update.
     */
    fun createHardenedHtmlWebView(context: Context): WebView? {
        return try {
            WebView(context).also(::configureHardenedHtmlWebView)
        } catch (_: AndroidRuntimeException) {
            // Covers MissingWebViewPackageException (subclass of AndroidRuntimeException) on API 26+.
            null
        } catch (_: Throwable) {
            // Covers provider initialization / native library load failures during WebView updates.
            null
        }
    }

    /**
     * Configures a fail-closed, strictly offline [WebView] instance for HTML preview.
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun configureHardenedHtmlWebView(webView: WebView) {
        webView.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            blockNetworkImage = true
            domStorageEnabled = false
            @Suppress("DEPRECATION") // Kept disabled as defense-in-depth for offline sandbox.
            databaseEnabled = false
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        webView.webViewClient = object : WebViewClient() {
            // WHY: Unconditionally returning true blocks every link/intent launch
            // (http:, https:, intent:, tel:, mailto:, javascript:) so offline HTML
            // cannot navigate away or leak intents outside the sandbox.
            // minSdk = 26 (>= 24), so only the WebResourceRequest overload is needed.
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = true

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString()?.trim().orEmpty()
                if (url.equals("about:blank", ignoreCase = true)) {
                    return super.shouldInterceptRequest(view, request)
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
        }
    }

    fun loadSandboxedHtml(webView: WebView, html: String) {
        webView.loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null)
    }

    internal fun isSafeOfflineUri(uri: String): Boolean {
        if (uri.isEmpty()) return false
        if (uri.startsWith("#")) return true
        val lower = uri.lowercase()
        return lower.startsWith("data:image/png;base64,") ||
            lower.startsWith("data:image/jpeg;base64,") ||
            lower.startsWith("data:image/webp;base64,") ||
            lower.startsWith("data:image/gif;base64,") ||
            lower.startsWith("data:image/svg+xml;base64,") ||
            lower.startsWith("data:font/")
    }
}
