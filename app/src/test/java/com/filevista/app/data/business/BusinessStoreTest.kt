package com.filevista.app.data.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BusinessStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun freshDirectoryLoadsDefaultProfileAndEmptyCollections() {
        val dir = tempFolder.newFolder("fresh_store")
        val store = BusinessStore(dir)

        val profile = store.loadProfile()
        assertEquals(DEFAULT_BUSINESS_ID, profile.businessId)
        assertEquals("ADMIN", profile.ownerRole)
        assertEquals("My Business", profile.businessName)
        assertEquals("₹", profile.currencySymbol)
        assertEquals("INV", profile.invoicePrefix)
        assertTrue(store.loadInvoices().isEmpty())
        assertTrue(store.loadReceipts().isEmpty())
        assertTrue(store.loadDocuments().isEmpty())
    }

    @Test
    fun persistsBusinessProfileAcrossFreshStoreInstances() {
        val dir = tempFolder.newFolder("profile_store")
        val store1 = BusinessStore(dir)
        val saved = BusinessProfile(
            businessId = "biz_1",
            ownerRole = "ADMIN",
            businessName = "Kaveri Systems \"Pvt\" \\ Ltd",
            contactEmail = "billing@kaveri.example",
            contactPhone = "+91 90000 00000",
            address = "Line 1\nChennai 600001",
            taxId = "33ABCDE1234F1Z5",
            currencySymbol = "₹",
            invoicePrefix = "KVR",
            footerNote = "நன்றி — Thank you!",
            updatedAtMillis = 1_700_000_000_000L
        )
        store1.saveProfile(saved)

        val reloaded = BusinessStore(dir).loadProfile()
        assertEquals(saved, reloaded)
    }

    @Test
    fun persistsInvoicesWithLineItemsPdfUriEscapesAndTamilUnicode() {
        val dir = tempFolder.newFolder("invoice_store")
        val store1 = BusinessStore(dir)
        val invoice = InvoiceRecord(
            id = "inv_1",
            invoiceNumber = "INV-2026-0001",
            clientName = "தமிழ் வணிகம் \"Alpha\" \\ Co",
            clientEmail = "accounts@alpha.example",
            clientAddress = "12 MG Road\nMadurai",
            issueDateMillis = 1_700_000_000_000L,
            dueDateMillis = 1_700_086_400_000L,
            status = InvoiceStatus.SENT,
            items = listOf(
                InvoiceLineItem("li_1", "Consulting — வடிவமைப்பு", 2.5, 1500.50),
                InvoiceLineItem("li_2", "Review \"final\"\nnotes", 1.0, 500.0)
            ),
            taxPercent = 18.0,
            discountPercent = 5.0,
            currencySymbol = "₹",
            notes = "Pay via UPI\nRef: \\INV-01",
            linkedPdfUri = "content://media/external/downloads/99",
            updatedAtMillis = 1_700_000_100_000L
        )
        store1.upsertInvoice(invoice)

        val reloaded = BusinessStore(dir).loadInvoices().single()
        assertEquals(invoice, reloaded)
    }

    @Test
    fun persistsReceiptsAndBusinessDocumentsWithAttachmentsAndTags() {
        val dir = tempFolder.newFolder("rec_doc_store")
        val store1 = BusinessStore(dir)
        val receipt = ReceiptRecord(
            id = "rcp_1",
            vendorName = "Cloud Host Inc.",
            category = BusinessCategory.TAX_RECORDS,
            amount = 4999.99,
            currencySymbol = "$",
            receiptDateMillis = 1_700_000_000_000L,
            paymentMethod = "Corporate Card",
            notes = "Annual hosting receipt",
            attachedFileUri = "content://provider/receipt_1.pdf",
            attachedFileName = "receipt_1.pdf",
            updatedAtMillis = 1_700_000_050_000L
        )
        val doc = BusinessDocumentRecord(
            id = "doc_1",
            title = "Master Services Agreement",
            category = BusinessCategory.CONTRACTS,
            fileUri = "content://provider/msa_2026.pdf",
            fileName = "msa_2026.pdf",
            mimeType = "application/pdf",
            fileSizeBytes = 204_800L,
            notes = "Signed copy",
            tags = listOf("legal", "2026", "tamil-தமிழ்"),
            addedAtMillis = 1_700_000_200_000L
        )

        store1.upsertReceipt(receipt)
        store1.upsertDocument(doc)

        val store2 = BusinessStore(dir)
        assertEquals(receipt, store2.loadReceipts().single())
        assertEquals(doc, store2.loadDocuments().single())
    }

    @Test
    fun updateInvoiceStatusPersistsAllTransitions() {
        val dir = tempFolder.newFolder("status_store")
        val store = BusinessStore(dir)
        val base = InvoiceRecord(
            id = "inv_status",
            invoiceNumber = "INV-2026-0005",
            clientName = "Acme Corp",
            issueDateMillis = 1000L,
            dueDateMillis = 2000L,
            status = InvoiceStatus.DRAFT
        )
        store.upsertInvoice(base)

        listOf(InvoiceStatus.SENT, InvoiceStatus.PAID, InvoiceStatus.OVERDUE).forEachIndexed { idx, next ->
            store.updateInvoiceStatus("inv_status", next, 3000L + idx)
            assertEquals(next, BusinessStore(dir).loadInvoices().single().status)
        }
    }

    @Test
    fun deleteOperationsRemoveOnlyTargetRecord() {
        val dir = tempFolder.newFolder("delete_store")
        val store = BusinessStore(dir)
        store.upsertInvoice(InvoiceRecord("i1", invoiceNumber = "INV-2026-0001", clientName = "A", issueDateMillis = 1L, dueDateMillis = 2L))
        store.upsertInvoice(InvoiceRecord("i2", invoiceNumber = "INV-2026-0002", clientName = "B", issueDateMillis = 3L, dueDateMillis = 4L))
        store.upsertReceipt(ReceiptRecord("r1", vendorName = "V1", amount = 10.0, receiptDateMillis = 1L))
        store.upsertReceipt(ReceiptRecord("r2", vendorName = "V2", amount = 20.0, receiptDateMillis = 2L))
        store.upsertDocument(BusinessDocumentRecord("d1", title = "D1", fileUri = "content://1", fileName = "1.pdf"))
        store.upsertDocument(BusinessDocumentRecord("d2", title = "D2", fileUri = "content://2", fileName = "2.pdf"))

        store.deleteInvoice("i1")
        store.deleteReceipt("r1")
        store.deleteDocument("d1")

        val reloaded = BusinessStore(dir)
        assertEquals(listOf("i2"), reloaded.loadInvoices().map { it.id })
        assertEquals(listOf("r2"), reloaded.loadReceipts().map { it.id })
        assertEquals(listOf("d2"), reloaded.loadDocuments().map { it.id })
    }

    @Test
    fun searchInvoicesReceiptsAndDocumentsFilterByQueryAndCategoryOrStatus() {
        val dir = tempFolder.newFolder("search_store")
        val store = BusinessStore(dir)

        store.upsertInvoice(
            InvoiceRecord(
                id = "i1",
                invoiceNumber = "INV-2026-0001",
                clientName = "Horizon Retail",
                status = InvoiceStatus.PAID,
                items = listOf(InvoiceLineItem("li", "POS Integration", 1.0, 100.0)),
                issueDateMillis = 1L,
                dueDateMillis = 2L
            )
        )
        store.upsertInvoice(
            InvoiceRecord(
                id = "i2",
                invoiceNumber = "INV-2026-0002",
                clientName = "Apex Labs",
                status = InvoiceStatus.SENT,
                issueDateMillis = 3L,
                dueDateMillis = 4L
            )
        )
        store.upsertReceipt(
            ReceiptRecord(
                id = "r1",
                vendorName = "Metro Fuel",
                category = BusinessCategory.RECEIPTS,
                amount = 1200.0,
                paymentMethod = "UPI",
                receiptDateMillis = 1L
            )
        )
        store.upsertReceipt(
            ReceiptRecord(
                id = "r2",
                vendorName = "GST Portal",
                category = BusinessCategory.TAX_RECORDS,
                amount = 5000.0,
                paymentMethod = "NetBanking",
                receiptDateMillis = 2L
            )
        )
        store.upsertDocument(
            BusinessDocumentRecord(
                id = "d1",
                title = "Vendor NDA",
                category = BusinessCategory.CONTRACTS,
                fileUri = "content://nda",
                fileName = "nda.pdf",
                tags = listOf("legal", "confidential")
            )
        )
        store.upsertDocument(
            BusinessDocumentRecord(
                id = "d2",
                title = "Q1 Tax Summary",
                category = BusinessCategory.TAX_RECORDS,
                fileUri = "content://tax",
                fileName = "tax_q1.xlsx",
                tags = listOf("gst")
            )
        )

        assertEquals(listOf("i1"), store.searchInvoices("pos integration", InvoiceStatus.PAID).map { it.id })
        assertTrue(store.searchInvoices("horizon", InvoiceStatus.SENT).isEmpty())
        assertEquals(listOf("i2"), store.searchInvoices("apex").map { it.id })

        assertEquals(listOf("r1"), store.searchReceipts("upi", BusinessCategory.RECEIPTS).map { it.id })
        assertEquals(listOf("r2"), store.searchReceipts("", BusinessCategory.TAX_RECORDS).map { it.id })

        assertEquals(listOf("d1"), store.searchDocuments("CONFIDENTIAL", BusinessCategory.CONTRACTS).map { it.id })
        assertEquals(listOf("d2"), store.searchDocuments("tax_q1", BusinessCategory.TAX_RECORDS).map { it.id })
    }

    @Test
    fun recoversGracefullyFromCorruptOrTruncatedJsonFile() {
        val dir = tempFolder.newFolder("corrupt_store")
        val target = File(dir, BusinessStore.STORE_FILE_NAME)
        target.writeText("""{"version":1,"profile":{"businessName":"Broken""", Charsets.UTF_8)

        val store = BusinessStore(dir)
        assertEquals("My Business", store.loadProfile().businessName)
        assertTrue(store.loadInvoices().isEmpty())
        assertTrue(store.loadReceipts().isEmpty())
        assertTrue(store.loadDocuments().isEmpty())
    }

    @Test
    fun concurrentReadsAndWritesCompleteWithoutCorruptionOrErrors() {
        val dir = tempFolder.newFolder("concurrent_store")
        val store = BusinessStore(dir)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..20).map { idx ->
                Callable {
                    store.upsertInvoice(
                        InvoiceRecord(
                            id = "inv_$idx",
                            invoiceNumber = "INV-2026-${idx.toString().padStart(4, '0')}",
                            clientName = "Client $idx",
                            issueDateMillis = idx.toLong(),
                            dueDateMillis = idx.toLong() + 100L,
                            updatedAtMillis = idx.toLong()
                        )
                    )
                    store.loadInvoices().size
                }
            }
            val futures = tasks.map { pool.submit(it) }
            futures.forEach { it.get(15, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }

        val reloaded = BusinessStore(dir).loadInvoices()
        assertEquals(20, reloaded.size)
        assertEquals((1..20).map { "inv_$it" }.toSet(), reloaded.map { it.id }.toSet())
    }
}
