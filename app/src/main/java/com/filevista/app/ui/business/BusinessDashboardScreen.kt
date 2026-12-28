package com.filevista.app.ui.business

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.data.SafFileRepository
import com.filevista.app.data.billing.EntitlementState
import com.filevista.app.data.billing.FeatureGate
import com.filevista.app.data.billing.SubscriptionTier
import com.filevista.app.data.business.BusinessCategory
import com.filevista.app.data.business.BusinessDocumentRecord
import com.filevista.app.data.business.BusinessTemplatesCatalog
import com.filevista.app.data.business.InvoiceCalculator
import com.filevista.app.data.business.InvoicePdfGenerator
import com.filevista.app.data.business.InvoiceRecord
import com.filevista.app.data.business.InvoiceStatus
import com.filevista.app.data.business.ReceiptRecord
import com.filevista.app.data.model.FileItem
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.billing.PremiumUpgradeDialog
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessDashboardScreen(
    viewModel: BusinessViewModel,
    safRepository: SafFileRepository,
    onOpenUriInViewer: (String) -> Unit,
    modifier: Modifier = Modifier,
    entitlement: EntitlementState = EntitlementState(),
    onOpenPlans: (() -> Unit)? = null
) {
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val state by viewModel.state.collectAsState()
    val hasBusinessAccess = remember(entitlement) {
        onOpenPlans == null || FeatureGate.canUseBusinessActions(entitlement)
    }

    var editingInvoice by remember { mutableStateOf<InvoiceRecord?>(null) }
    var editingReceipt by remember { mutableStateOf<ReceiptRecord?>(null) }
    var editingDocument by remember { mutableStateOf<BusinessDocumentRecord?>(null) }
    var showProfileDialog by rememberSaveable { mutableStateOf(false) }
    var showBusinessUpgradeDialog by rememberSaveable { mutableStateOf(false) }
    var deleteConfirmTarget by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var pendingReceiptAttachCallback by remember { mutableStateOf<((String, String) -> Unit)?>(null) }

    fun requireBusinessAccess(action: () -> Unit) {
        if (hasBusinessAccess) action() else showBusinessUpgradeDialog = true
    }

    val receiptFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val callback = pendingReceiptAttachCallback
            pendingReceiptAttachCallback = null
            coroutineScope.launch {
                val imported = withContext(Dispatchers.IO) {
                    safRepository.importDocuments(listOf(uri)).files.firstOrNull()
                }
                if (imported != null) {
                    callback?.invoke(imported.uriString, imported.name)
                } else {
                    snackbarHostState.showSnackbar("Unable to access the selected receipt file.")
                }
            }
        }
    }

    val businessDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val imported = withContext(Dispatchers.IO) {
                    safRepository.importDocuments(listOf(uri)).files.firstOrNull()
                }
                if (imported != null) {
                    editingDocument = BusinessDocumentRecord(
                        id = "",
                        title = imported.name.substringBeforeLast('.').ifBlank { imported.name },
                        category = state.selectedCategoryFilter ?: BusinessCategory.GENERAL,
                        fileUri = imported.uriString,
                        fileName = imported.name,
                        mimeType = imported.mimeType,
                        fileSizeBytes = imported.sizeBytes,
                        addedAtMillis = System.currentTimeMillis()
                    )
                } else {
                    snackbarHostState.showSnackbar("Unable to access the selected document.")
                }
            }
        }
    }

    val invoicePdfCreateLauncher = rememberLauncherForActivityResult(
        contract = CreateInvoicePdfContract()
    ) { destUri ->
        val pending = state.pendingSafPdfInvoice
        viewModel.consumePendingSafPdfInvoice()
        if (destUri != null && pending != null) {
            viewModel.exportInvoicePdfToUri(pending, destUri)
        }
    }

    LaunchedEffect(state.pendingSafPdfInvoice) {
        val pending = state.pendingSafPdfInvoice ?: return@LaunchedEffect
        try {
            invoicePdfCreateLauncher.launch(InvoicePdfGenerator.buildSuggestedFileName(pending))
        } catch (_: ActivityNotFoundException) {
            viewModel.consumePendingSafPdfInvoice()
            snackbarHostState.showSnackbar("No folder picker available on this device.")
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        viewModel.consumeStatusMessage()
    }

    val extended = FileVistaTheme.colors
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

    val filteredInvoices = remember(state.invoices, state.searchQuery, state.selectedStatusFilter) {
        val q = state.searchQuery.trim().lowercase(Locale.ROOT)
        state.invoices.filter { inv ->
            (state.selectedStatusFilter == null || inv.status == state.selectedStatusFilter) &&
                (q.isEmpty() ||
                    inv.invoiceNumber.lowercase(Locale.ROOT).contains(q) ||
                    inv.clientName.lowercase(Locale.ROOT).contains(q) ||
                    inv.notes.lowercase(Locale.ROOT).contains(q))
        }
    }

    val filteredReceipts = remember(state.receipts, state.searchQuery, state.selectedCategoryFilter) {
        val q = state.searchQuery.trim().lowercase(Locale.ROOT)
        state.receipts.filter { rec ->
            (state.selectedCategoryFilter == null || rec.category == state.selectedCategoryFilter) &&
                (q.isEmpty() ||
                    rec.vendorName.lowercase(Locale.ROOT).contains(q) ||
                    rec.paymentMethod.lowercase(Locale.ROOT).contains(q) ||
                    rec.notes.lowercase(Locale.ROOT).contains(q))
        }
    }

    val filteredDocuments = remember(state.documents, state.searchQuery, state.selectedCategoryFilter) {
        val q = state.searchQuery.trim().lowercase(Locale.ROOT)
        state.documents.filter { doc ->
            (state.selectedCategoryFilter == null || doc.category == state.selectedCategoryFilter) &&
                (q.isEmpty() ||
                    doc.title.lowercase(Locale.ROOT).contains(q) ||
                    doc.fileName.lowercase(Locale.ROOT).contains(q) ||
                    doc.tags.any { it.lowercase(Locale.ROOT).contains(q) })
        }
    }

    fun openNewInvoice() {
        val now = System.currentTimeMillis()
        editingInvoice = InvoiceRecord(
            id = "",
            invoiceNumber = viewModel.nextInvoiceNumber(),
            clientName = "",
            issueDateMillis = now,
            dueDateMillis = now + (15L * 24L * 60L * 60L * 1000L),
            status = InvoiceStatus.DRAFT,
            currencySymbol = state.profile.currencySymbol,
            notes = state.profile.footerNote,
            updatedAtMillis = now
        )
    }

    fun openNewReceipt() {
        val now = System.currentTimeMillis()
        editingReceipt = ReceiptRecord(
            id = "",
            vendorName = "",
            category = BusinessCategory.RECEIPTS,
            amount = 0.0,
            currencySymbol = state.profile.currencySymbol,
            receiptDateMillis = now,
            paymentMethod = "Bank Transfer",
            updatedAtMillis = now
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.BUSINESS_SCREEN),
        containerColor = extended.canvasBackdrop,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = extended.chromeSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Column(
                            modifier = Modifier.clickable { requireBusinessAccess { showProfileDialog = true } }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = state.profile.businessName.ifBlank { "Business Studio" },
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Edit business profile",
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "Offline Business Studio",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        Button(
                            onClick = { requireBusinessAccess { openNewInvoice() } },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 12.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Invoice", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = extended.borderHairline)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!hasBusinessAccess && onOpenPlans != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extended.premiumGold.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, extended.premiumGold.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Preview mode — upgrade to Business Premium to create & export.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenPlans) {
                            Text("View Plans", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "Invoices",
                    value = state.invoices.size.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Pending",
                    value = InvoiceCalculator.formatCurrency(state.pendingAmount, state.profile.currencySymbol),
                    modifier = Modifier.weight(1.4f),
                    accent = extended.premiumGold
                )
                MetricTile(
                    label = "Receipts",
                    value = state.receipts.size.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Docs",
                    value = state.documents.size.toString(),
                    modifier = Modifier.weight(0.9f)
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                singleLine = true,
                placeholder = { Text("Search invoices, clients, receipts, docs…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            TabRow(
                selectedTabIndex = state.activeTab.ordinal,
                containerColor = extended.chromeSurface
            ) {
                BusinessTab.entries.forEach { tab ->
                    Tab(
                        selected = state.activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (state.activeTab == tab) FontWeight.Bold else FontWeight.Medium
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }

            when (state.activeTab) {
                BusinessTab.INVOICES -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.selectedStatusFilter == null,
                            onClick = { viewModel.selectStatusFilter(null) },
                            label = { Text("All") }
                        )
                        InvoiceStatus.entries.forEach { st ->
                            FilterChip(
                                selected = state.selectedStatusFilter == st,
                                onClick = { viewModel.selectStatusFilter(st) },
                                label = { Text(st.label) }
                            )
                        }
                    }

                    if (state.isLoading) {
                        LoadingPlaceholder()
                    } else if (filteredInvoices.isEmpty()) {
                        EmptyBusinessCard(
                            icon = Icons.Default.PictureAsPdf,
                            title = "No invoices yet",
                            description = "Create a professional A4 invoice PDF completely offline or start from a template.",
                            primaryLabel = "Create First Invoice",
                            onPrimaryClick = { requireBusinessAccess { openNewInvoice() } }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filteredInvoices,
                                key = { it.id },
                                contentType = { "invoice_card" }
                            ) { invoice ->
                                InvoiceCard(
                                    invoice = invoice,
                                    dateFormat = dateFormat,
                                    isExporting = state.exportingInvoiceId == invoice.id,
                                    onEdit = { requireBusinessAccess { editingInvoice = invoice } },
                                    onCycleStatus = { requireBusinessAccess { viewModel.cycleInvoiceStatus(invoice) } },
                                    onExportPdf = { requireBusinessAccess { viewModel.exportInvoicePdf(invoice) } },
                                    onOpenPdf = { invoice.linkedPdfUri?.let(onOpenUriInViewer) },
                                    onDelete = {
                                        requireBusinessAccess {
                                            deleteConfirmTarget = "Delete ${invoice.invoiceNumber}?" to {
                                                viewModel.deleteInvoice(invoice.id)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                BusinessTab.RECEIPTS -> {
                    CategoryFilterRow(
                        selected = state.selectedCategoryFilter,
                        onSelect = viewModel::selectCategoryFilter,
                        trailingActionLabel = "+ Receipt",
                        onTrailingAction = { requireBusinessAccess { openNewReceipt() } }
                    )

                    if (filteredReceipts.isEmpty()) {
                        EmptyBusinessCard(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            title = "No receipts logged",
                            description = "Track vendor expenses and attach receipt photos or PDFs stored locally.",
                            primaryLabel = "Add Receipt",
                            onPrimaryClick = { requireBusinessAccess { openNewReceipt() } }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filteredReceipts,
                                key = { it.id },
                                contentType = { "receipt_card" }
                            ) { receipt ->
                                ReceiptCard(
                                    receipt = receipt,
                                    dateFormat = dateFormat,
                                    onEdit = { requireBusinessAccess { editingReceipt = receipt } },
                                    onOpenAttachment = { receipt.attachedFileUri?.let(onOpenUriInViewer) },
                                    onDelete = {
                                        requireBusinessAccess {
                                            deleteConfirmTarget = "Delete receipt from ${receipt.vendorName}?" to {
                                                viewModel.deleteReceipt(receipt.id)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                BusinessTab.DOCUMENTS -> {
                    CategoryFilterRow(
                        selected = state.selectedCategoryFilter,
                        onSelect = viewModel::selectCategoryFilter,
                        trailingActionLabel = "+ Add File",
                        onTrailingAction = {
                            requireBusinessAccess {
                                try {
                                    businessDocPicker.launch(arrayOf("*/*"))
                                } catch (_: ActivityNotFoundException) {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("No file picker available on this device.")
                                    }
                                }
                            }
                        }
                    )

                    if (filteredDocuments.isEmpty()) {
                        EmptyBusinessCard(
                            icon = Icons.Default.FolderOpen,
                            title = "No business files organized",
                            description = "Tag contracts, quotes, tax records, and spreadsheets from your device for instant offline access.",
                            primaryLabel = "Add Business File",
                            onPrimaryClick = {
                                requireBusinessAccess {
                                    try {
                                        businessDocPicker.launch(arrayOf("*/*"))
                                    } catch (_: ActivityNotFoundException) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("No file picker available on this device.")
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filteredDocuments,
                                key = { it.id },
                                contentType = { "business_doc_card" }
                            ) { doc ->
                                BusinessDocumentCard(
                                    document = doc,
                                    onOpen = { onOpenUriInViewer(doc.fileUri) },
                                    onEdit = { requireBusinessAccess { editingDocument = doc } },
                                    onDelete = {
                                        requireBusinessAccess {
                                            deleteConfirmTarget = "Remove \"${doc.title}\" from Business Studio?" to {
                                                viewModel.deleteDocument(doc.id)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                BusinessTab.TEMPLATES -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(
                            items = BusinessTemplatesCatalog.all,
                            key = { it.id },
                            contentType = { "business_template_card" }
                        ) { template ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = extended.paperSurface,
                                border = BorderStroke(1.dp, extended.borderHairline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = template.name,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = extended.primaryAccent.copy(alpha = 0.12f)
                                        ) {
                                            Text(
                                                text = template.invoicePrefix,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = extended.primaryAccent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = template.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${template.defaultItems.size} items · Tax ${template.defaultTaxPercent.toInt()}%",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMonoFontFamily
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(
                                            onClick = {
                                                requireBusinessAccess {
                                                    editingInvoice = viewModel.createDraftFromTemplate(template)
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                        ) {
                                            Text("Use Template")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingInvoice?.let { draft ->
        InvoiceEditorDialog(
            initialInvoice = draft,
            onDismiss = { editingInvoice = null },
            onSave = { saved, exportPdf ->
                editingInvoice = null
                viewModel.saveInvoice(saved, exportPdfAfterSave = exportPdf)
            }
        )
    }

    editingReceipt?.let { draft ->
        ReceiptEditorDialog(
            initialReceipt = draft,
            onDismiss = { editingReceipt = null },
            onAttachFile = { callback ->
                pendingReceiptAttachCallback = callback
                try {
                    receiptFilePicker.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("No file picker available on this device.")
                    }
                }
            },
            onSave = { saved ->
                editingReceipt = null
                viewModel.saveReceipt(saved)
            }
        )
    }

    editingDocument?.let { draft ->
        BusinessDocumentDialog(
            initialDocument = draft,
            onDismiss = { editingDocument = null },
            onSave = { saved ->
                editingDocument = null
                viewModel.saveDocument(saved)
            }
        )
    }

    if (showProfileDialog) {
        BusinessProfileDialog(
            profile = state.profile,
            onDismiss = { showProfileDialog = false },
            onSave = { updated ->
                showProfileDialog = false
                viewModel.saveProfile(updated)
            }
        )
    }

    deleteConfirmTarget?.let { (message, onConfirm) ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Confirm Delete") },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteConfirmTarget = null
                        onConfirm()
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBusinessUpgradeDialog && onOpenPlans != null) {
        PremiumUpgradeDialog(
            requiredTier = SubscriptionTier.BUSINESS_PREMIUM,
            title = "Business Premium Required",
            message = "Includes all Personal Premium benefits (ad-free + Text & Code Editor) plus unlimited Invoices, Receipts, PDF generation, and Templates from ₹149/month.",
            onDismiss = { showBusinessUpgradeDialog = false },
            onViewPlans = onOpenPlans
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface
) {
    val extended = FileVistaTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = extended.paperSurface,
        border = BorderStroke(1.dp, extended.borderHairline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategoryFilterRow(
    selected: BusinessCategory?,
    onSelect: (BusinessCategory?) -> Unit,
    trailingActionLabel: String,
    onTrailingAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text("All") }
            )
            BusinessCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selected == cat,
                    onClick = { onSelect(cat) },
                    label = { Text(cat.displayName) }
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        TextButton(onClick = onTrailingAction) {
            Text(trailingActionLabel, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun InvoiceCard(
    invoice: InvoiceRecord,
    dateFormat: SimpleDateFormat,
    isExporting: Boolean,
    onEdit: () -> Unit,
    onCycleStatus: () -> Unit,
    onExportPdf: () -> Unit,
    onOpenPdf: () -> Unit,
    onDelete: () -> Unit
) {
    val extended = FileVistaTheme.colors
    val totals = remember(invoice.items, invoice.taxPercent, invoice.discountPercent) {
        InvoiceCalculator.calculateTotals(invoice.items, invoice.taxPercent, invoice.discountPercent)
    }
    val statusColor = when (invoice.status) {
        InvoiceStatus.DRAFT -> MaterialTheme.colorScheme.onSurfaceVariant
        InvoiceStatus.SENT -> extended.primaryAccent
        InvoiceStatus.PAID -> Color(0xFF10B981)
        InvoiceStatus.OVERDUE -> MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = extended.paperSurface,
        border = BorderStroke(1.dp, extended.borderHairline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = invoice.clientName.ifBlank { "Unnamed Client" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${invoice.invoiceNumber} · ${dateFormat.format(Date(invoice.issueDateMillis))}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = InvoiceCalculator.formatCurrency(totals.grandTotal, invoice.currencySymbol),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.14f),
                        modifier = Modifier.clickable(onClick = onCycleStatus)
                    ) {
                        Text(
                            text = invoice.status.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onExportPdf,
                    enabled = !isExporting,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export PDF", style = MaterialTheme.typography.labelSmall)
                }
                if (!invoice.linkedPdfUri.isNullOrBlank()) {
                    TextButton(onClick = onOpenPdf) {
                        Text("Open PDF", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit invoice", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete invoice", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ReceiptCard(
    receipt: ReceiptRecord,
    dateFormat: SimpleDateFormat,
    onEdit: () -> Unit,
    onOpenAttachment: () -> Unit,
    onDelete: () -> Unit
) {
    val extended = FileVistaTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = extended.paperSurface,
        border = BorderStroke(1.dp, extended.borderHairline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = receipt.vendorName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${receipt.category.displayName} · ${receipt.paymentMethod} · ${dateFormat.format(Date(receipt.receiptDateMillis))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = InvoiceCalculator.formatCurrency(receipt.amount, receipt.currencySymbol),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!receipt.attachedFileUri.isNullOrBlank()) {
                    TextButton(onClick = onOpenAttachment, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = receipt.attachedFileName ?: "Open Receipt",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit receipt", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete receipt", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun BusinessDocumentCard(
    document: BusinessDocumentRecord,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val extended = FileVistaTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        color = extended.paperSurface,
        border = BorderStroke(1.dp, extended.borderHairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = null,
                tint = extended.primaryAccent,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${document.category.displayName} · ${FileItem.formatFileSize(document.fileSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (document.tags.isNotEmpty()) {
                    Text(
                        text = document.tags.joinToString(" · ") { "#$it" },
                        style = MaterialTheme.typography.labelSmall,
                        color = extended.primaryAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Edit, contentDescription = "Edit document", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove document", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun EmptyBusinessCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit
) {
    val extended = FileVistaTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(18.dp),
        color = extended.paperSurface,
        border = BorderStroke(1.dp, extended.borderHairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = extended.primaryAccent,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onPrimaryClick, shape = RoundedCornerShape(12.dp)) {
                Text(primaryLabel)
            }
        }
    }
}

@Composable
private fun LoadingPlaceholder() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator()
    }
}

private class CreateInvoicePdfContract : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: Context, input: String): Intent {
        return Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_TITLE, input)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        return intent.takeIf { resultCode == Activity.RESULT_OK }?.data
    }
}
