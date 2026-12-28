package com.filevista.app.ui.business

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.filevista.app.data.business.BusinessCategory
import com.filevista.app.data.business.BusinessDocumentRecord
import com.filevista.app.data.business.BusinessProfile
import com.filevista.app.data.business.BusinessStore
import com.filevista.app.data.business.BusinessTemplate
import com.filevista.app.data.business.InvoiceCalculator
import com.filevista.app.data.business.InvoicePdfGenerator
import com.filevista.app.data.business.InvoiceRecord
import com.filevista.app.data.business.InvoiceStatus
import com.filevista.app.data.business.ReceiptRecord
import com.filevista.app.data.business.SavedInvoicePdf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar
import java.util.UUID

enum class BusinessTab(val label: String) {
    INVOICES("Invoices"),
    RECEIPTS("Receipts"),
    DOCUMENTS("Documents"),
    TEMPLATES("Templates")
}

@Immutable
data class BusinessUiState(
    val isLoading: Boolean = true,
    val profile: BusinessProfile = BusinessProfile(),
    val invoices: List<InvoiceRecord> = emptyList(),
    val receipts: List<ReceiptRecord> = emptyList(),
    val documents: List<BusinessDocumentRecord> = emptyList(),
    val searchQuery: String = "",
    val activeTab: BusinessTab = BusinessTab.INVOICES,
    val selectedStatusFilter: InvoiceStatus? = null,
    val selectedCategoryFilter: BusinessCategory? = null,
    val exportingInvoiceId: String? = null,
    val pendingSafPdfInvoice: InvoiceRecord? = null,
    val statusMessage: String? = null,
    val lastExportedPdf: SavedInvoicePdf? = null
) {
    val pendingAmount: Double
        get() = invoices
            .filter { it.status == InvoiceStatus.SENT || it.status == InvoiceStatus.OVERDUE }
            .sumOf { InvoiceCalculator.calculateTotals(it.items, it.taxPercent, it.discountPercent).grandTotal }
}

class BusinessViewModel(
    private val store: BusinessStore,
    private val appContext: Context
) : ViewModel() {
    private val _state = MutableStateFlow(BusinessUiState())
    val state: StateFlow<BusinessUiState> = _state.asStateFlow()

    init {
        reloadAll()
    }

    fun reloadAll() {
        viewModelScope.launch {
            val (profile, invoices, receipts, documents) = withContext(Dispatchers.IO) {
                Quadruple(
                    store.loadProfile(),
                    store.loadInvoices(),
                    store.loadReceipts(),
                    store.loadDocuments()
                )
            }
            _state.update {
                it.copy(
                    isLoading = false,
                    profile = profile,
                    invoices = invoices,
                    receipts = receipts,
                    documents = documents
                )
            }
        }
    }

    fun selectTab(tab: BusinessTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun selectStatusFilter(status: InvoiceStatus?) {
        _state.update { it.copy(selectedStatusFilter = status) }
    }

    fun selectCategoryFilter(category: BusinessCategory?) {
        _state.update { it.copy(selectedCategoryFilter = category) }
    }

    fun consumeStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun consumePendingSafPdfInvoice() {
        _state.update { it.copy(pendingSafPdfInvoice = null) }
    }

    fun nextInvoiceNumber(prefixOverride: String? = null): String {
        val current = _state.value
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val prefix = prefixOverride ?: current.profile.invoicePrefix
        return InvoiceCalculator.nextInvoiceNumber(
            prefix = prefix,
            year = year,
            existingNumbers = current.invoices.map { it.invoiceNumber }
        )
    }

    fun saveProfile(profile: BusinessProfile) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.saveProfile(profile.copy(updatedAtMillis = System.currentTimeMillis()))
            }
            _state.update { it.copy(profile = saved, statusMessage = "Business profile saved.") }
        }
    }

    fun saveInvoice(invoice: InvoiceRecord, exportPdfAfterSave: Boolean = false) {
        viewModelScope.launch {
            val stamped = invoice.copy(
                id = invoice.id.ifBlank { UUID.randomUUID().toString() },
                updatedAtMillis = System.currentTimeMillis()
            )
            val updated = withContext(Dispatchers.IO) { store.upsertInvoice(stamped) }
            _state.update {
                it.copy(
                    invoices = updated,
                    statusMessage = if (exportPdfAfterSave) null else "Saved ${stamped.invoiceNumber}."
                )
            }
            if (exportPdfAfterSave) {
                exportInvoicePdf(stamped)
            }
        }
    }

    fun cycleInvoiceStatus(invoice: InvoiceRecord) {
        val next = when (invoice.status) {
            InvoiceStatus.DRAFT -> InvoiceStatus.SENT
            InvoiceStatus.SENT -> InvoiceStatus.PAID
            InvoiceStatus.PAID -> InvoiceStatus.OVERDUE
            InvoiceStatus.OVERDUE -> InvoiceStatus.DRAFT
        }
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                store.updateInvoiceStatus(invoice.id, next, System.currentTimeMillis())
            }
            _state.update {
                it.copy(
                    invoices = updated,
                    statusMessage = "${invoice.invoiceNumber} marked as ${next.label}."
                )
            }
        }
    }

    fun deleteInvoice(invoiceId: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { store.deleteInvoice(invoiceId) }
            _state.update { it.copy(invoices = updated, statusMessage = "Invoice deleted.") }
        }
    }

    fun exportInvoicePdf(invoice: InvoiceRecord) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _state.update { it.copy(pendingSafPdfInvoice = invoice) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(exportingInvoiceId = invoice.id) }
            val result = withContext(Dispatchers.IO) {
                InvoicePdfGenerator.saveInvoicePdfToDownloads(
                    context = appContext,
                    invoice = invoice,
                    profile = _state.value.profile
                )
            }
            result.onSuccess { saved ->
                val updatedInvoices = withContext(Dispatchers.IO) {
                    store.upsertInvoice(
                        invoice.copy(
                            linkedPdfUri = saved.uri.toString(),
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
                _state.update {
                    it.copy(
                        invoices = updatedInvoices,
                        exportingInvoiceId = null,
                        lastExportedPdf = saved,
                        statusMessage = "Exported ${saved.fileName} to ${saved.destinationLabel}."
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        exportingInvoiceId = null,
                        statusMessage = error.message ?: "Unable to export invoice PDF."
                    )
                }
            }
        }
    }

    fun exportInvoicePdfToUri(invoice: InvoiceRecord, destinationUri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(exportingInvoiceId = invoice.id) }
            val fileName = InvoicePdfGenerator.buildSuggestedFileName(invoice)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = appContext.contentResolver.openOutputStream(destinationUri, "wt")
                        ?: appContext.contentResolver.openOutputStream(destinationUri)
                        ?: throw IOException("Unable to open the destination file.")
                    out.use { stream ->
                        InvoicePdfGenerator.generateToOutputStream(invoice, _state.value.profile, stream)
                    }
                    SavedInvoicePdf(destinationUri, fileName, "selected folder")
                }
            }
            result.onSuccess { saved ->
                val updatedInvoices = withContext(Dispatchers.IO) {
                    store.upsertInvoice(
                        invoice.copy(
                            linkedPdfUri = saved.uri.toString(),
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
                _state.update {
                    it.copy(
                        invoices = updatedInvoices,
                        exportingInvoiceId = null,
                        lastExportedPdf = saved,
                        statusMessage = "Exported $fileName."
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        exportingInvoiceId = null,
                        statusMessage = error.message ?: "Unable to export invoice PDF."
                    )
                }
            }
        }
    }

    fun saveReceipt(receipt: ReceiptRecord) {
        viewModelScope.launch {
            val stamped = receipt.copy(
                id = receipt.id.ifBlank { UUID.randomUUID().toString() },
                updatedAtMillis = System.currentTimeMillis()
            )
            val updated = withContext(Dispatchers.IO) { store.upsertReceipt(stamped) }
            _state.update { it.copy(receipts = updated, statusMessage = "Receipt saved.") }
        }
    }

    fun deleteReceipt(receiptId: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { store.deleteReceipt(receiptId) }
            _state.update { it.copy(receipts = updated, statusMessage = "Receipt deleted.") }
        }
    }

    fun saveDocument(document: BusinessDocumentRecord) {
        viewModelScope.launch {
            val stamped = document.copy(
                id = document.id.ifBlank { UUID.randomUUID().toString() },
                addedAtMillis = if (document.addedAtMillis > 0L) document.addedAtMillis else System.currentTimeMillis()
            )
            val updated = withContext(Dispatchers.IO) { store.upsertDocument(stamped) }
            _state.update { it.copy(documents = updated, statusMessage = "Document added to Business Studio.") }
        }
    }

    fun deleteDocument(documentId: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { store.deleteDocument(documentId) }
            _state.update { it.copy(documents = updated, statusMessage = "Document removed.") }
        }
    }

    fun createDraftFromTemplate(template: BusinessTemplate): InvoiceRecord {
        val now = System.currentTimeMillis()
        val due = now + (15L * 24L * 60L * 60L * 1000L)
        return InvoiceRecord(
            id = "",
            invoiceNumber = nextInvoiceNumber(template.invoicePrefix),
            clientName = "",
            issueDateMillis = now,
            dueDateMillis = due,
            status = InvoiceStatus.DRAFT,
            items = template.defaultItems.map { item ->
                item.copy(id = UUID.randomUUID().toString())
            },
            taxPercent = template.defaultTaxPercent,
            discountPercent = 0.0,
            currencySymbol = _state.value.profile.currencySymbol,
            notes = template.defaultNotes,
            updatedAtMillis = now
        )
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}

class BusinessViewModelFactory(
    private val store: BusinessStore,
    private val appContext: Context
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BusinessViewModel::class.java)) {
            return BusinessViewModel(store, appContext.applicationContext) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
