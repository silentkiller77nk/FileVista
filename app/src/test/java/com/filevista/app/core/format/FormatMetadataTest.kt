package com.filevista.app.core.format

import com.filevista.app.data.model.FileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FormatMetadataTest {

    @Test
    fun freeAndPremiumAccessTiersMatchLockedV2Mapping() {
        val expectedFree = setOf(
            FileType.PDF,
            FileType.TXT,
            FileType.MD,
            FileType.JPG,
            FileType.JPEG,
            FileType.PNG,
            FileType.WEBP,
            FileType.GIF,
            FileType.BMP,
            FileType.PYTHON,
            FileType.UNKNOWN
        )

        val actualFree = FileType.entries.filter { it.accessTier == AccessTier.FREE }.toSet()
        val actualPremium = FileType.entries.filter { it.accessTier == AccessTier.PREMIUM }.toSet()

        assertEquals(expectedFree, actualFree)
        assertEquals(25, actualPremium.size)
        assertEquals(
            FileType.entries.size,
            actualFree.size + actualPremium.size
        )

        FileType.entries.forEach { type ->
            val expectedTier = if (type in expectedFree) AccessTier.FREE else AccessTier.PREMIUM
            assertEquals("Unexpected AccessTier for ${type.name}", expectedTier, type.accessTier)
        }
    }

    @Test
    fun yamlAndYmlResolveToCodeStudioPremium() {
        listOf("config.yaml", "docker-compose.yml", "SAMPLE.YAML").forEach { fileName ->
            val resolved = FileType.fromFileName(fileName)
            assertEquals("Expected YAML for $fileName", FileType.YAML, resolved)
            assertEquals(FormatCategory.CODE, resolved.studioCategory)
            assertEquals(AccessTier.PREMIUM, resolved.accessTier)
        }
    }

    @Test
    fun everyConcreteFileTypeMapsToNonUnsupportedStudioCategoryAndUnknownMapsToUnsupported() {
        FileType.entries.filter { it != FileType.UNKNOWN }.forEach { type ->
            assertNotEquals(
                "${type.name} must not use FormatCategory.UNSUPPORTED",
                FormatCategory.UNSUPPORTED,
                type.studioCategory
            )
        }
        assertEquals(FormatCategory.UNSUPPORTED, FileType.UNKNOWN.studioCategory)
    }

    @Test
    fun odtRtfAndDocResolveToDocumentStudioPremium() {
        val cases = listOf(
            "notes.odt" to FileType.ODT,
            "memo.rtf" to FileType.RTF,
            "legacy.doc" to FileType.DOC,
            "REPORT.DOC" to FileType.DOC
        )
        cases.forEach { (fileName, expectedType) ->
            val resolved = FileType.fromFileName(fileName)
            assertEquals("Expected $expectedType for $fileName", expectedType, resolved)
            assertEquals(FormatCategory.DOCUMENT, resolved.studioCategory)
            assertEquals(AccessTier.PREMIUM, resolved.accessTier)
        }
    }

    @Test
    fun odsXlsOdpAndPptResolveToSpreadsheetAndPresentationPremium() {
        val spreadsheetCases = listOf(
            "budget.ods" to FileType.ODS,
            "ledger.xls" to FileType.XLS,
            "REPORT.XLS" to FileType.XLS
        )
        spreadsheetCases.forEach { (fileName, expectedType) ->
            val resolved = FileType.fromFileName(fileName)
            assertEquals("Expected $expectedType for $fileName", expectedType, resolved)
            assertEquals(FormatCategory.SPREADSHEET, resolved.studioCategory)
            assertEquals(AccessTier.PREMIUM, resolved.accessTier)
        }

        val presentationCases = listOf(
            "deck.odp" to FileType.ODP,
            "slides.ppt" to FileType.PPT,
            "TALK.PPT" to FileType.PPT
        )
        presentationCases.forEach { (fileName, expectedType) ->
            val resolved = FileType.fromFileName(fileName)
            assertEquals("Expected $expectedType for $fileName", expectedType, resolved)
            assertEquals(FormatCategory.PRESENTATION, resolved.studioCategory)
            assertEquals(AccessTier.PREMIUM, resolved.accessTier)
        }
    }

    @Test
    fun unimplementedFutureFormatsRemainUnknown() {
        val futureExtensions = listOf("zip", "7z", "exe", "apk", "mp3", "bin")
        futureExtensions.forEach { ext ->
            assertEquals(
                "Extension .$ext must still resolve to FileType.UNKNOWN",
                FileType.UNKNOWN,
                FileType.fromFileName("sample.$ext")
            )
            assertEquals(
                "Extension .$ext must still resolve to FileType.UNKNOWN via fromExtension",
                FileType.UNKNOWN,
                FileType.fromExtension(ext)
            )
        }
    }
}
