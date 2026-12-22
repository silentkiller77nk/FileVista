package com.filevista.app.data.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.test.TestFixtureContentProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class FilePreviewRepositoryInstrumentedTest {

    private lateinit var repo: FilePreviewRepository

    @Before
    fun setUp() {
        TestFixtureContentProvider.resetFixtures()
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        repo = FilePreviewRepository(resolver)
    }

    @After
    fun tearDown() {
        repo.close()
    }

    private fun itemFor(id: String, name: String, mime: String? = null, sizeBytes: Long = 1024L): FileItem {
        val uri = TestFixtureContentProvider.uriFor(id).toString()
        return FileItem(
            id = uri,
            name = name,
            uriString = uri,
            fileType = FileType.resolve(name, mime),
            sizeBytes = sizeBytes,
            lastModified = 1000L,
            mimeType = mime
        )
    }

    @Test
    fun previewsPdfPagesImagesSvgHtmlJsonXmlCsvAndOfficeFixtures() {
        val pdf1 = repo.load(itemFor("valid_pdf", "sample.pdf", "application/pdf")) as PreviewContent.Pdf
        assertEquals(2, pdf1.pageCount)
        assertEquals(0, pdf1.pageIndex)
        val pdf2 = repo.renderPdfPage(itemFor("valid_pdf", "sample.pdf", "application/pdf"), 1)
        assertEquals(1, pdf2.pageIndex)
        repo.recycleBitmap(pdf1.bitmap)
        repo.recycleBitmap(pdf2.bitmap)

        val png = repo.load(itemFor("valid_png", "sample.png", "image/png")) as PreviewContent.Image
        assertEquals(64, png.bitmap.width)
        repo.recycleBitmap(png.bitmap)

        val svg = repo.load(itemFor("valid_svg", "sample.svg", "image/svg+xml")) as PreviewContent.Image
        assertEquals(120, svg.bitmap.width)
        assertEquals(60, svg.bitmap.height)
        repo.recycleBitmap(svg.bitmap)

        val html = repo.load(itemFor("valid_html", "sample.html", "text/html")) as PreviewContent.Text
        assertTrue(html.isHtml)
        assertTrue(html.value.contains("FileVista HTML"))
        assertFalse(html.value.contains("alert('xss')"))

        val json = repo.load(itemFor("valid_json", "sample.json", "application/json")) as PreviewContent.Text
        assertTrue(json.value.contains("\"app\": \"FileVista\""))

        val csv = repo.load(itemFor("valid_csv", "sample.csv", "text/csv")) as PreviewContent.Csv
        assertEquals(listOf("Name", "Role"), csv.rows[0])

        val docx = repo.load(itemFor("valid_docx", "sample.docx")) as PreviewContent.Docx
        assertEquals("FileVista Sample DOCX", docx.blocks[0].text)

        val xlsx = repo.load(itemFor("valid_xlsx", "sample.xlsx")) as PreviewContent.Xlsx
        assertEquals("Sheet1", xlsx.sheets[0].name)

        val pptx = repo.load(itemFor("valid_pptx", "sample.pptx")) as PreviewContent.Pptx
        assertEquals("FileVista Sample PPTX", pptx.slides[0].groups[0].text)
    }

    @Test
    fun rejectsOversizedOoxmlStreamEvenWhenSizeBytesIsUnknownMinusOne() {
        val err = assertThrows(IOException::class.java) {
            repo.load(itemFor("oversized_ooxml_docx", "huge.docx", sizeBytes = -1L))
        }
        assertTrue(err.message?.contains("25 MB", ignoreCase = true) == true)
    }

    @Test
    fun capsBigTextAndSingleLineCsvAndRejectsOversizedImages() {
        val bigText = repo.load(itemFor("big_text_1mb", "big.txt", "text/plain", sizeBytes = 1024L * 1024L)) as PreviewContent.Text
        assertTrue(bigText.truncated)
        assertTrue(bigText.value.startsWith("FileVista large text stress"))

        val bigCsv = repo.load(itemFor("oversized_csv", "single_line.csv", "text/csv", sizeBytes = 600L * 1024L)) as PreviewContent.Csv
        assertTrue(bigCsv.truncated)
        assertEquals(1, bigCsv.rows.size)
        assertEquals("col1", bigCsv.rows[0][0])
        assertEquals(CsvParser.DEFAULT_MAX_CELL_CHARS, bigCsv.rows[0][1].length)

        val sizeLimitErr = assertThrows(IOException::class.java) {
            repo.load(itemFor("valid_png", "big_meta.png", "image/png", sizeBytes = 33L * 1024L * 1024L))
        }
        assertTrue(sizeLimitErr.message?.contains("32 MB", ignoreCase = true) == true)

        val streamLimitErr = assertThrows(IOException::class.java) {
            repo.load(itemFor("big_image_33mb", "big.png", "image/png", sizeBytes = -1L))
        }
        assertTrue(streamLimitErr.message?.contains("32 MB", ignoreCase = true) == true)
    }

    @Test
    fun handlesDeeplyNestedAndNegativeDepthJsonSafely() {
        val deep = repo.load(itemFor("deep_json", "deep.json", "application/json")) as PreviewContent.Text
        assertTrue(deep.value.startsWith("[[["))

        val neg = repo.load(itemFor("negative_depth_json", "neg.json", "application/json")) as PreviewContent.Text
        assertTrue(neg.warning != null)
    }

    @Test
    fun rejectsCorruptFilesUnsupportedZipAndNonContentUris() {
        assertThrows(IOException::class.java) {
            repo.load(itemFor("corrupt_pdf", "corrupt.pdf", "application/pdf"))
        }
        assertThrows(IOException::class.java) {
            repo.load(itemFor("corrupt_docx", "corrupt.docx"))
        }
        assertThrows(IOException::class.java) {
            repo.load(itemFor("corrupt_png", "wrong_ext.png", "image/png"))
        }
        assertThrows(IOException::class.java) {
            repo.load(itemFor("unsupported_zip", "archive.zip", "application/zip"))
        }
        assertThrows(SecurityException::class.java) {
            repo.load(
                FileItem(
                    id = "file:///etc/passwd",
                    name = "passwd.txt",
                    uriString = "file:///etc/passwd",
                    fileType = FileType.TXT,
                    sizeBytes = 10,
                    lastModified = 0
                )
            )
        }
    }
}
