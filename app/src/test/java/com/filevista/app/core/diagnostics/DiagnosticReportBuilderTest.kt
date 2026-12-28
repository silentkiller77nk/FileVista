package com.filevista.app.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticReportBuilderTest {

    @Test
    fun includesNonSensitiveMetadataCleanly() {
        val report = DiagnosticReportBuilder.build(
            fileName = "quarterly_deck.ppt",
            extension = "ppt",
            fileSizeBytes = 1_200_542L,
            mimeType = "application/vnd.ms-powerpoint; charset=binary",
            errorCategory = "CORRUPTED",
            appVersion = "1.0.0",
            androidApiLevel = 34
        )

        val lines = report.lines()
        assertEquals("FileVista Diagnostic Report", lines[0])
        assertTrue(report.contains("Extension: PPT"))
        assertTrue(report.contains("(1200542 bytes)"))
        assertTrue(report.contains("MIME Type: application/vnd.ms-powerpoint"))
        assertFalse(report.contains("charset=binary"))
        assertTrue(report.contains("Error Category: CORRUPTED"))
        assertTrue(report.contains("Android API: 34"))
        assertTrue(report.contains("App Version: 1.0.0"))
    }

    @Test
    fun neverLeaksFullPathsUrisOrSensitiveFileNames() {
        val uriReport = DiagnosticReportBuilder.build(
            fileName = "content://com.secret.provider/private/SecretPayroll_2026.pdf",
            extension = "",
            fileSizeBytes = 4096L,
            mimeType = "application/pdf",
            errorCategory = "SAF_EXPIRED",
            appVersion = "1.0.0",
            androidApiLevel = 35
        )
        assertTrue(uriReport.contains("Extension: PDF"))
        assertFalse(uriReport.contains("SecretPayroll"))
        assertFalse(uriReport.contains("content://"))
        assertFalse(uriReport.contains("com.secret.provider"))
        assertFalse(uriReport.contains("/private/"))

        val pathReport = DiagnosticReportBuilder.build(
            fileName = "/storage/emulated/0/Private/TaxReturn2026.docx",
            extension = "docx",
            fileSizeBytes = 8192L,
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            errorCategory = "READ_ERROR",
            appVersion = "1.0.0",
            androidApiLevel = 34
        )
        assertTrue(pathReport.contains("Extension: DOCX"))
        assertFalse(pathReport.contains("TaxReturn"))
        assertFalse(pathReport.contains("/storage/"))
        assertFalse(pathReport.contains("Private"))
    }

    @Test
    fun handlesMissingMimeAndNegativeOrZeroSizeGracefully() {
        val unknownReport = DiagnosticReportBuilder.build(
            fileName = "README",
            extension = "",
            fileSizeBytes = -1L,
            mimeType = null,
            errorCategory = "   ",
            appVersion = "",
            androidApiLevel = 0
        )
        assertTrue(unknownReport.contains("Extension: NONE"))
        assertTrue(unknownReport.contains("Size: Unknown"))
        assertTrue(unknownReport.contains("MIME Type: Unknown"))
        assertTrue(unknownReport.contains("Error Category: GENERIC"))
        assertTrue(unknownReport.contains("Android API: Unknown"))
        assertTrue(unknownReport.contains("App Version: Unknown"))

        val zeroSizeReport = DiagnosticReportBuilder.build(
            fileName = "empty.txt",
            extension = "txt",
            fileSizeBytes = 0L,
            mimeType = "   ",
            errorCategory = "EMPTY",
            appVersion = "1.0.0",
            androidApiLevel = -5
        )
        assertTrue(zeroSizeReport.contains("Size: 0 B (0 bytes)"))
        assertTrue(zeroSizeReport.contains("MIME Type: Unknown"))
        assertTrue(zeroSizeReport.contains("Android API: Unknown"))
    }
}
