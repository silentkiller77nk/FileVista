package com.filevista.app.data.business

import androidx.compose.runtime.Immutable

const val DEFAULT_BUSINESS_ID = "default_local"

@Immutable
data class BusinessProfile(
    val businessId: String = DEFAULT_BUSINESS_ID,
    val ownerRole: String = "ADMIN",
    val businessName: String = "My Business",
    val contactEmail: String = "",
    val contactPhone: String = "",
    val address: String = "",
    val taxId: String = "",
    val currencySymbol: String = "₹",
    val invoicePrefix: String = "INV",
    val footerNote: String = "Thank you for your business.",
    val updatedAtMillis: Long = 0L
)

enum class InvoiceStatus(val label: String) {
    DRAFT("Draft"),
    SENT("Sent"),
    PAID("Paid"),
    OVERDUE("Overdue")
}

@Immutable
data class InvoiceLineItem(
    val id: String,
    val description: String,
    val quantity: Double,
    val unitPrice: Double
)

@Immutable
data class InvoiceTotals(
    val subtotal: Double,
    val discountAmount: Double,
    val taxableAmount: Double,
    val taxAmount: Double,
    val grandTotal: Double
)

@Immutable
data class InvoiceRecord(
    val id: String,
    val businessId: String = DEFAULT_BUSINESS_ID,
    val invoiceNumber: String,
    val clientName: String,
    val clientEmail: String = "",
    val clientAddress: String = "",
    val issueDateMillis: Long,
    val dueDateMillis: Long,
    val status: InvoiceStatus = InvoiceStatus.DRAFT,
    val items: List<InvoiceLineItem> = emptyList(),
    val taxPercent: Double = 0.0,
    val discountPercent: Double = 0.0,
    val currencySymbol: String = "₹",
    val notes: String = "",
    val linkedPdfUri: String? = null,
    val updatedAtMillis: Long = issueDateMillis
)

enum class BusinessCategory(val displayName: String) {
    INVOICES("Invoices"),
    RECEIPTS("Receipts"),
    CONTRACTS("Contracts"),
    QUOTES("Quotes"),
    TAX_RECORDS("Tax Records"),
    GENERAL("General")
}

@Immutable
data class ReceiptRecord(
    val id: String,
    val businessId: String = DEFAULT_BUSINESS_ID,
    val vendorName: String,
    val category: BusinessCategory = BusinessCategory.RECEIPTS,
    val amount: Double,
    val currencySymbol: String = "₹",
    val receiptDateMillis: Long,
    val paymentMethod: String = "Bank Transfer",
    val notes: String = "",
    val attachedFileUri: String? = null,
    val attachedFileName: String? = null,
    val updatedAtMillis: Long = receiptDateMillis
)

@Immutable
data class BusinessDocumentRecord(
    val id: String,
    val businessId: String = DEFAULT_BUSINESS_ID,
    val title: String,
    val category: BusinessCategory = BusinessCategory.GENERAL,
    val fileUri: String,
    val fileName: String,
    val mimeType: String? = null,
    val fileSizeBytes: Long = -1L,
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val addedAtMillis: Long = 0L
)

@Immutable
data class BusinessTemplate(
    val id: String,
    val name: String,
    val description: String,
    val category: BusinessCategory,
    val defaultItems: List<InvoiceLineItem>,
    val defaultTaxPercent: Double,
    val defaultNotes: String,
    val invoicePrefix: String
)
