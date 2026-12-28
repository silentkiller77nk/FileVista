package com.filevista.app.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameResolverTest {

    @Test
    fun sanitizePreservesNormalFilenameAndExtension() {
        assertEquals(
            "Quarterly_Report_2026.pdf",
            FilenameResolver.sanitize("Quarterly_Report_2026.pdf")
        )
    }

    @Test
    fun sanitizeStripsPathTraversalAndDirectorySeparators() {
        assertEquals("invoice.pdf", FilenameResolver.sanitize("../../secret/invoice.pdf"))
        assertEquals("doc.txt", FilenameResolver.sanitize("""C:\Users\me\doc.txt"""))
        assertEquals("report.xlsx", FilenameResolver.sanitize("/storage/emulated/0/Download/report.xlsx"))
    }

    @Test
    fun sanitizeReplacesControlAndIllegalFilesystemCharacters() {
        assertEquals(
            "bad_name_line_here.txt",
            FilenameResolver.sanitize("bad\u0000name\nline\rhere.txt")
        )
        assertEquals(
            "a_b_c_d_e_f_g_h.pdf",
            FilenameResolver.sanitize("""a:b*c?d"e<f>g|h.pdf""")
        )
        assertEquals(
            "del_char.log",
            FilenameResolver.sanitize("del\u007Fchar.log")
        )
    }

    @Test
    fun sanitizeFallsBackSafelyForBlankAndDotOnlyNames() {
        assertEquals("document", FilenameResolver.sanitize(""))
        assertEquals("document", FilenameResolver.sanitize("   \t  "))
        assertEquals("document", FilenameResolver.sanitize("."))
        assertEquals("fallback.bin", FilenameResolver.sanitize("   ", fallbackName = "fallback.bin"))

        val dotDot = FilenameResolver.sanitize("..")
        assertTrue(dotDot.isNotBlank())
        assertFalse(dotDot.contains(".."))
        assertFalse(dotDot.contains('/'))
        assertFalse(dotDot.contains('\\'))
    }

    @Test
    fun sanitizeClampsOverlyLongFilenamesWhilePreservingExtension() {
        val longName = "a".repeat(220) + ".pdf"
        val sanitized = FilenameResolver.sanitize(longName)
        assertEquals(180, sanitized.length)
        assertTrue(sanitized.endsWith(".pdf"))

        val longExtensionless = "b".repeat(220)
        val sanitizedNoExt = FilenameResolver.sanitize(longExtensionless)
        assertEquals(180, sanitizedNoExt.length)
    }

    @Test
    fun splitStemAndExtensionHandlesStandardMultiDotDotfilesAndExtensionless() {
        assertEquals("report" to ".pdf", FilenameResolver.splitStemAndExtension("report.pdf"))
        assertEquals("archive.tar" to ".gz", FilenameResolver.splitStemAndExtension("archive.tar.gz"))
        assertEquals(".gitignore" to "", FilenameResolver.splitStemAndExtension(".gitignore"))
        assertEquals("README" to "", FilenameResolver.splitStemAndExtension("README"))
    }

    @Test
    fun resolveUniqueNameReturnsOriginalSanitizedNameWhenNoCollision() {
        assertEquals("report.pdf", FilenameResolver.resolveUniqueName("report.pdf", emptySet()))
        assertEquals(
            "report.pdf",
            FilenameResolver.resolveUniqueName("report.pdf", setOf("notes.txt", "summary.pdf"))
        )
        assertEquals(
            "report.pdf",
            FilenameResolver.resolveUniqueName("../../secret/report.pdf", setOf("other.pdf"))
        )
    }

    @Test
    fun resolveUniqueNameIncrementsDuplicatesCaseInsensitively() {
        assertEquals(
            "report (1).pdf",
            FilenameResolver.resolveUniqueName("report.pdf", setOf("report.pdf"))
        )
        assertEquals(
            "report (2).pdf",
            FilenameResolver.resolveUniqueName("report.pdf", setOf("REPORT.PDF", "report (1).pdf"))
        )
        assertEquals(
            "report (1).pdf",
            FilenameResolver.resolveUniqueName("../../secret/report.pdf", setOf("report.pdf"))
        )
    }

    @Test
    fun resolveUniqueNameHandlesExtensionlessDotfilesAndTamilUnicode() {
        assertEquals(
            "README (2)",
            FilenameResolver.resolveUniqueName("README", setOf("README", "readme (1)"))
        )
        assertEquals(
            ".gitignore (1)",
            FilenameResolver.resolveUniqueName(".gitignore", setOf(".gitignore"))
        )
        assertEquals(
            "வணக்கம்_ரசீது (1).pdf",
            FilenameResolver.resolveUniqueName(
                "வணக்கம்_ரசீது.pdf",
                setOf("வணக்கம்_ரசீது.pdf")
            )
        )
    }
}
