package com.filevista.app.engine.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorSvgSandboxTest {

    @Test
    fun sanitizeSvgStripsScriptsForeignObjectDoctypeAndEntity() {
        val hostile = """
            <!DOCTYPE svg [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <!ENTITY extra "boom">
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
              <script>alert('xss')</script>
              <script type="text/javascript" src="https://evil.example/a.js"/>
              <foreignObject width="50" height="50"><div>html</div></foreignObject>
              <rect width="100" height="100" fill="blue"/>
            </svg>
        """.trimIndent()

        val cleaned = VectorSvgSandbox.sanitizeSvg(hostile)
        assertFalse(cleaned.contains("<!DOCTYPE", ignoreCase = true))
        assertFalse(cleaned.contains("<!ENTITY", ignoreCase = true))
        assertFalse(cleaned.contains("<script", ignoreCase = true))
        assertFalse(cleaned.contains("alert(", ignoreCase = true))
        assertFalse(cleaned.contains("<foreignObject", ignoreCase = true))
        assertTrue(cleaned.contains("<rect"))
    }

    @Test
    fun sanitizeSvgStripsEventHandlersJavascriptAndExternalUris() {
        val hostile = """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" onload="evil()">
              <a href="javascript:alert(1)" onclick="steal()"><circle cx="10" cy="10" r="5"/></a>
              <image href="https://tracker.example/pixel.png" xlink:href="http://evil.example/x.svg"/>
              <rect fill="url(https://evil.example/grad.svg#g)" width="10" height="10"/>
            </svg>
        """.trimIndent()

        val cleaned = VectorSvgSandbox.sanitizeSvg(hostile)
        assertFalse(cleaned.contains("onload=", ignoreCase = true))
        assertFalse(cleaned.contains("onclick=", ignoreCase = true))
        assertFalse(cleaned.contains("javascript:", ignoreCase = true))
        assertFalse(cleaned.contains("tracker.example", ignoreCase = true))
        assertFalse(cleaned.contains("evil.example", ignoreCase = true))
        assertTrue(cleaned.contains("fill=\"none\""))
    }

    @Test
    fun sanitizeSvgPreservesShapesGradientsInternalRefsStyleAndDataImages() {
        val valid = """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 120 60">
              <style>.accent { stroke: #2563EB; }</style>
              <defs>
                <linearGradient id="grad1"><stop offset="0%" stop-color="#fff"/></linearGradient>
              </defs>
              <path d="M0 0 L10 10" class="accent"/>
              <circle cx="30" cy="30" r="20" fill="url(#grad1)"/>
              <image xlink:href="data:image/png;base64,AAAA" width="10" height="10"/>
            </svg>
        """.trimIndent()

        val cleaned = VectorSvgSandbox.sanitizeSvg(valid)
        assertTrue(cleaned.contains("<style>.accent"))
        assertTrue(cleaned.contains("<linearGradient id=\"grad1\">"))
        assertTrue(cleaned.contains("<path d=\"M0 0 L10 10\""))
        assertTrue(cleaned.contains("url(#grad1)"))
        assertTrue(cleaned.contains("data:image/png;base64,AAAA"))
    }

    @Test
    fun parseDimensionsHandlesViewBoxWidthHeightUnitsAndMissing() {
        assertEquals(120 to 60, VectorSvgSandbox.parseDimensions("""<svg viewBox="0 0 120 60"></svg>"""))
        assertEquals(200 to 150, VectorSvgSandbox.parseDimensions("""<svg width="200px" height="150px"></svg>"""))
        assertEquals(300 to 100, VectorSvgSandbox.parseDimensions("""<svg width="50%" height="50%" viewBox="0 0 300 100"></svg>"""))
        assertEquals(0 to 0, VectorSvgSandbox.parseDimensions("""<svg><path d="M0 0"/></svg>"""))
    }

    @Test
    fun wrapInOfflineHtmlInjectsStrictCspUtf8AndTransparentBackground() {
        val html = VectorSvgSandbox.wrapInOfflineHtml("""<svg viewBox="0 0 10 10"></svg>""")
        assertTrue(html.contains("""<meta charset="UTF-8">"""))
        assertTrue(html.contains("""default-src 'none'"""))
        assertTrue(html.contains("background: transparent;"))
        assertTrue(html.contains("""<svg viewBox="0 0 10 10"></svg>"""))
    }

    @Test
    fun isSafeSvgUriAllowsOnlyFragmentAndSafeRasterBase64DataUris() {
        assertTrue(VectorSvgSandbox.isSafeSvgUri("#gradient-1"))
        assertTrue(VectorSvgSandbox.isSafeSvgUri("data:image/png;base64,abc"))
        assertTrue(VectorSvgSandbox.isSafeSvgUri("data:image/webp;base64,abc"))
        assertFalse(VectorSvgSandbox.isSafeSvgUri("https://example.com/a.png"))
        assertFalse(VectorSvgSandbox.isSafeSvgUri("file:///sdcard/a.png"))
        assertFalse(VectorSvgSandbox.isSafeSvgUri("javascript:alert(1)"))
        assertFalse(VectorSvgSandbox.isSafeSvgUri(""))
    }
}
