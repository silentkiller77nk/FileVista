package com.filevista.app.engine.markup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineHtmlSandboxTest {

    @Test
    fun sanitizeHtmlStripsActiveTagsRedirectsAndPageCspMetas() {
        val hostile = """
            <html><head>
              <meta http-equiv="refresh" content="0;url=https://evil.example">
              <meta http-equiv="Content-Security-Policy" content="default-src *">
              <base href="https://evil.example/">
            </head><body>
              <script>alert('xss')</script>
              <script src="https://evil.example/app.js"/>
              <iframe src="https://evil.example/frame">inner</iframe>
              <object data="https://evil.example/obj">obj</object>
              <embed src="https://evil.example/e.swf">
              <applet code="Evil.class">applet</applet>
              <p>Safe Content</p>
            </body></html>
        """.trimIndent()

        val cleaned = OfflineHtmlSandbox.sanitizeHtml(hostile)
        assertFalse(cleaned.contains("<script", ignoreCase = true))
        assertFalse(cleaned.contains("<iframe", ignoreCase = true))
        assertFalse(cleaned.contains("<object", ignoreCase = true))
        assertFalse(cleaned.contains("<embed", ignoreCase = true))
        assertFalse(cleaned.contains("<applet", ignoreCase = true))
        assertFalse(cleaned.contains("<base", ignoreCase = true))
        assertFalse(cleaned.contains("http-equiv=\"refresh\"", ignoreCase = true))
        assertFalse(cleaned.contains("default-src *", ignoreCase = true))
        assertTrue(cleaned.contains("<p>Safe Content</p>"))
    }

    @Test
    fun sanitizeHtmlStripsInlineEventHandlersAndScriptUris() {
        val hostile = """
            <div onclick="steal()" onmouseover='track()'>
              <a href="javascript:alert(1)">Click me</a>
              <a href="vbscript:msgbox(1)">Legacy link</a>
            </div>
        """.trimIndent()

        val cleaned = OfflineHtmlSandbox.sanitizeHtml(hostile)
        assertFalse(cleaned.contains("onclick=", ignoreCase = true))
        assertFalse(cleaned.contains("onmouseover=", ignoreCase = true))
        assertFalse(cleaned.contains("javascript:", ignoreCase = true))
        assertFalse(cleaned.contains("vbscript:", ignoreCase = true))
        assertTrue(cleaned.contains(">Click me</a>"))
        assertTrue(cleaned.contains(">Legacy link</a>"))
    }

    @Test
    fun sanitizeHtmlNeutralizesRemoteResourcesWhilePreservingSafeContent() {
        val html = """
            <style>
              .remote { background: url(https://cdn.example/bg.png); }
              .local { color: #2563EB; background: url("data:image/png;base64,BBBB"); }
            </style>
            <img src="https://tracker.example/p.png" alt="tracking"/>
            <img src="//cdn.example/proto.png"/>
            <img src="data:image/jpeg;base64,AAAA" alt="embedded"/>
            <a href="http://example.com/docs">Docs</a>
            <a href="#section-1">Jump</a>
            <form action="https://evil.example/submit"></form>
            <noscript>Offline fallback visible</noscript>
        """.trimIndent()

        val cleaned = OfflineHtmlSandbox.sanitizeHtml(html)
        assertFalse(cleaned.contains("cdn.example", ignoreCase = true))
        assertFalse(cleaned.contains("tracker.example", ignoreCase = true))
        assertFalse(cleaned.contains("http://example.com", ignoreCase = true))
        assertFalse(cleaned.contains("evil.example", ignoreCase = true))

        assertTrue(cleaned.contains("background: none;"))
        assertTrue(cleaned.contains(".local { color: #2563EB;"))
        assertTrue(cleaned.contains("data:image/png;base64,BBBB"))
        assertTrue(cleaned.contains("data:image/jpeg;base64,AAAA"))
        assertTrue(cleaned.contains(">Docs</a>"))
        assertTrue(cleaned.contains("href=\"#section-1\""))
        assertTrue(cleaned.contains("<noscript>Offline fallback visible</noscript>"))
    }

    @Test
    fun wrapOfflineHtmlInjectsStrictCspAndViewportForFullDocument() {
        val doc = """<html><head><title>Report</title></head><body><h1>Hi</h1></body></html>"""
        val wrapped = OfflineHtmlSandbox.wrapOfflineHtml(doc, isDarkTheme = false)

        assertTrue(wrapped.contains("""<meta charset="UTF-8">"""))
        assertTrue(wrapped.contains("viewport"))
        assertTrue(wrapped.contains("""default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:;"""))
        assertTrue(wrapped.contains("color-scheme: light;"))
        assertTrue(wrapped.contains("<title>Report</title>"))
        assertTrue(wrapped.contains("<h1>Hi</h1>"))
    }

    @Test
    fun wrapOfflineHtmlHandlesFragmentAndDistinguishesLightVsDarkFallback() {
        val fragment = "<h2>Hello</h2><p>World</p>"
        val light = OfflineHtmlSandbox.wrapOfflineHtml(fragment, isDarkTheme = false)
        val dark = OfflineHtmlSandbox.wrapOfflineHtml(fragment, isDarkTheme = true)

        assertTrue(light.startsWith("<!DOCTYPE html>"))
        assertTrue(light.contains("background-color: #FFFFFF;"))
        assertTrue(light.contains("color-scheme: light;"))
        assertTrue(light.contains(fragment))

        assertTrue(dark.startsWith("<!DOCTYPE html>"))
        assertTrue(dark.contains("background-color: #0D1117;"))
        assertTrue(dark.contains("color-scheme: dark;"))
        assertTrue(dark.contains(fragment))
    }

    @Test
    fun wrapOfflineHtmlAddsHeadWhenHtmlTagHasNoHead() {
        val noHead = "<html><body><p>Minimal</p></body></html>"
        val wrapped = OfflineHtmlSandbox.wrapOfflineHtml(noHead, isDarkTheme = true)

        assertTrue(wrapped.contains("<head>"))
        assertTrue(wrapped.contains("""default-src 'none'"""))
        assertTrue(wrapped.contains("<p>Minimal</p>"))
    }
}
