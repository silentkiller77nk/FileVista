package com.filevista.app.ui.business

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.filevista.app.data.business.BusinessCategory
import com.filevista.app.data.business.BusinessDocumentRecord
import com.filevista.app.data.business.BusinessProfile
import com.filevista.app.data.business.InvoiceCalculator
import com.filevista.app.data.business.InvoiceLineItem
import com.filevista.app.data.business.InvoiceRecord
import com.filevista.app.data.business.InvoiceStatus
import com.filevista.app.data.business.ReceiptRecord
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.JetBrainsMonoFontFamily
import java.util.UUID

private class EditableLineItem(
    val id: String,
    initialDescription: String,
    initialQuantity: String,
    initialUnitPrice: String
) {
    var description by mutableStateOf(initialDescription)
    var quantity by mutableStateOf(initialQuantity)
    var unitPrice by mutableStateOf(initialUnitPrice)

    fun toModel(): InvoiceLineItem = InvoiceLineItem(
        id = id,
        description = description.trim(),
        quantity = quantity.toDoubleOrNull() ?: 0.0,
        unitPrice = unitPrice.toDoubleOrNull() ?: 0.0
    )
}

@Composable
fun InvoiceEditorDialog(
    initialInvoice: InvoiceRecord,
    onDismiss: () -> Unit,
    onSave: (InvoiceRecord, Boolean) -> Unit
) {
    var invoiceNumber by remember(initialInvoice.id, initialInvoice.invoiceNumber) {
        mutableStateOf(initialInvoice.invoiceNumber)
    }
    var clientName by remember(initialInvoice.id) { mutableStateOf(initialInvoice.clientName) }
    var clientEmail by remember(initialInvoice.id) { mutableStateOf(initialInvoice.clientEmail) }
    var clientAddress by remember(initialInvoice.id) { mutableStateOf(initialInvoice.clientAddress) }
    var status by remember(initialInvoice.id) { mutableStateOf(initialInvoice.status) }
    var taxText by remember(initialInvoice.id) {
        mutableStateOf(if (initialInvoice.taxPercent > 0.0) initialInvoice.taxPercent.toString() else "0")
    }
    var discountText by remember(initialInvoice.id) {
        mutableStateOf(if (initialInvoice.discountPercent > 0.0) initialInvoice.discountPercent.toString() else "0")
    }
    var notes by remember(initialInvoice.id) { mutableStateOf(initialInvoice.notes) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val lineItems = remember(initialInvoice.id, initialInvoice.invoiceNumber) {
        mutableStateListOf<EditableLineItem>().apply {
            val seed = initialInvoice.items.ifEmpty {
                listOf(InvoiceLineItem(UUID.randomUUID().toString(), "", 1.0, 0.0))
            }
            seed.forEach { item ->
                add(
                    EditableLineItem(
                        id = item.id,
                        initialDescription = item.description,
                        initialQuantity = if (item.quantity == item.quantity.toLong().toDouble()) {
                            item.quantity.toLong().toString()
                        } else {
                            item.quantity.toString()
                        },
                        initialUnitPrice = if (item.unitPrice == 0.0) "" else item.unitPrice.toString()
                    )
                )
            }
        }
    }

    val modelItems = lineItems.map { it.toModel() }
    val taxPercent = taxText.toDoubleOrNull() ?: 0.0
    val discountPercent = discountText.toDoubleOrNull() ?: 0.0
    val totals = InvoiceCalculator.calculateTotals(modelItems, taxPercent, discountPercent)
    val currency = initialInvoice.currencySymbol.ifBlank { "₹" }

    fun buildInvoiceOrValidate(): InvoiceRecord? {
        if (invoiceNumber.isBlank()) {
            validationError = "Invoice number is required."
            return null
        }
        if (clientName.isBlank()) {
            validationError = "Client name is required."
            return null
        }
        val cleanItems = modelItems.filter { it.description.isNotBlank() || it.unitPrice > 0.0 }
        if (cleanItems.isEmpty()) {
            validationError = "Add at least one line item."
            return null
        }
        validationError = null
        return initialInvoice.copy(
            invoiceNumber = invoiceNumber.trim(),
            clientName = clientName.trim(),
            clientEmail = clientEmail.trim(),
            clientAddress = clientAddress.trim(),
            status = status,
            items = cleanItems,
            taxPercent = taxPercent.coerceIn(0.0, 100.0),
            discountPercent = discountPercent.coerceIn(0.0, 100.0),
            notes = notes.trim()
        )
    }

    val extended = FileVistaTheme.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(20.dp),
            color = extended.paperSurface,
            border = BorderStroke(1.dp, extended.borderHairline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
            ) {
                Text(
                    text = if (initialInvoice.id.isBlank()) "New Invoice" else "Edit Invoice",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = invoiceNumber,
                        onValueChange = { invoiceNumber = it },
                        label = { Text("Invoice Number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientName,
                        onValueChange = { clientName = it },
                        label = { Text("Client Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientEmail,
                        onValueChange = { clientEmail = it },
                        label = { Text("Client Email (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientAddress,
                        onValueChange = { clientAddress = it },
                        label = { Text("Client Address (Optional)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Status",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        InvoiceStatus.entries.forEach { candidate ->
                            FilterChip(
                                selected = status == candidate,
                                onClick = { status = candidate },
                                label = { Text(candidate.label) }
                            )
                        }
                    }

                    HorizontalDivider(color = extended.borderHairline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Line Items",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        TextButton(
                            onClick = {
                                lineItems.add(EditableLineItem(UUID.randomUUID().toString(), "", "1", ""))
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Row")
                        }
                    }

                    lineItems.forEachIndexed { idx, row ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = extended.canvasBackdrop,
                            border = BorderStroke(1.dp, extended.borderHairline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = row.description,
                                        onValueChange = { row.description = it },
                                        label = { Text("Item ${idx + 1} Description") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (lineItems.size > 1) {
                                        IconButton(onClick = { lineItems.removeAt(idx) }) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "Remove item"
                                            )
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = row.quantity,
                                        onValueChange = { row.quantity = it },
                                        label = { Text("Qty") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = row.unitPrice,
                                        onValueChange = { row.unitPrice = it },
                                        label = { Text("Unit Price ($currency)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1.4f)
                                    )
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = taxText,
                            onValueChange = { taxText = it },
                            label = { Text("Tax %") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = discountText,
                            onValueChange = { discountText = it },
                            label = { Text("Discount %") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes / Payment Terms") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = extended.canvasBackdrop,
                        border = BorderStroke(1.dp, extended.borderHairline)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SummaryLine("Subtotal", InvoiceCalculator.formatCurrency(totals.subtotal, currency))
                            if (totals.discountAmount > 0.0) {
                                SummaryLine(
                                    "Discount",
                                    "-${InvoiceCalculator.formatCurrency(totals.discountAmount, currency)}"
                                )
                            }
                            if (totals.taxAmount > 0.0) {
                                SummaryLine("Tax", InvoiceCalculator.formatCurrency(totals.taxAmount, currency))
                            }
                            HorizontalDivider(color = extended.borderHairline)
                            SummaryLine(
                                "Grand Total",
                                InvoiceCalculator.formatCurrency(totals.grandTotal, currency),
                                emphasized = true
                            )
                        }
                    }

                    if (validationError != null) {
                        Text(
                            text = validationError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = { buildInvoiceOrValidate()?.let { onSave(it, false) } }
                    ) {
                        Text("Save")
                    }
                    Button(
                        onClick = { buildInvoiceOrValidate()?.let { onSave(it, true) } }
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save & PDF")
                    }
                }
            }
        }
    }
}

@Composable
fun ReceiptEditorDialog(
    initialReceipt: ReceiptRecord,
    onDismiss: () -> Unit,
    onAttachFile: ((UriString: String, fileName: String) -> Unit) -> Unit,
    onSave: (ReceiptRecord) -> Unit
) {
    var vendor by remember(initialReceipt.id) { mutableStateOf(initialReceipt.vendorName) }
    var amountText by remember(initialReceipt.id) {
        mutableStateOf(if (initialReceipt.amount > 0.0) initialReceipt.amount.toString() else "")
    }
    var category by remember(initialReceipt.id) { mutableStateOf(initialReceipt.category) }
    var paymentMethod by remember(initialReceipt.id) { mutableStateOf(initialReceipt.paymentMethod) }
    var notes by remember(initialReceipt.id) { mutableStateOf(initialReceipt.notes) }
    var attachedUri by remember(initialReceipt.id) { mutableStateOf(initialReceipt.attachedFileUri) }
    var attachedName by remember(initialReceipt.id) { mutableStateOf(initialReceipt.attachedFileName) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialReceipt.id.isBlank()) "New Receipt" else "Edit Receipt") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = vendor,
                    onValueChange = { vendor = it },
                    label = { Text("Vendor / Payee") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (${initialReceipt.currencySymbol})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = paymentMethod,
                    onValueChange = { paymentMethod = it },
                    label = { Text("Payment Method") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BusinessCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayName) }
                        )
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        onAttachFile { uri, name ->
                            attachedUri = uri
                            attachedName = name
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = attachedName ?: "Attach Receipt File (PDF / Image)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = amountText.toDoubleOrNull() ?: 0.0
                    if (vendor.isBlank()) {
                        error = "Vendor name is required."
                        return@Button
                    }
                    if (amount <= 0.0) {
                        error = "Enter a valid amount greater than 0."
                        return@Button
                    }
                    onSave(
                        initialReceipt.copy(
                            vendorName = vendor.trim(),
                            category = category,
                            amount = amount,
                            paymentMethod = paymentMethod.trim().ifBlank { "Bank Transfer" },
                            notes = notes.trim(),
                            attachedFileUri = attachedUri,
                            attachedFileName = attachedName
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun BusinessDocumentDialog(
    initialDocument: BusinessDocumentRecord,
    onDismiss: () -> Unit,
    onSave: (BusinessDocumentRecord) -> Unit
) {
    var title by remember(initialDocument.id) { mutableStateOf(initialDocument.title) }
    var category by remember(initialDocument.id) { mutableStateOf(initialDocument.category) }
    var tagsText by remember(initialDocument.id) { mutableStateOf(initialDocument.tags.joinToString(", ")) }
    var notes by remember(initialDocument.id) { mutableStateOf(initialDocument.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categorize Business File") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = initialDocument.fileName,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Document Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BusinessCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayName) }
                        )
                    }
                }
                OutlinedTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it },
                    label = { Text("Tags (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val tags = tagsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    onSave(
                        initialDocument.copy(
                            title = title.trim().ifBlank { initialDocument.fileName },
                            category = category,
                            tags = tags,
                            notes = notes.trim()
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun BusinessProfileDialog(
    profile: BusinessProfile,
    onDismiss: () -> Unit,
    onSave: (BusinessProfile) -> Unit
) {
    var businessName by remember(profile) { mutableStateOf(profile.businessName) }
    var email by remember(profile) { mutableStateOf(profile.contactEmail) }
    var phone by remember(profile) { mutableStateOf(profile.contactPhone) }
    var address by remember(profile) { mutableStateOf(profile.address) }
    var taxId by remember(profile) { mutableStateOf(profile.taxId) }
    var currency by remember(profile) { mutableStateOf(profile.currencySymbol) }
    var prefix by remember(profile) { mutableStateOf(profile.invoicePrefix) }
    var footer by remember(profile) { mutableStateOf(profile.footerNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Business Profile") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = businessName,
                    onValueChange = { businessName = it },
                    label = { Text("Business Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Contact Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Contact Phone") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Business Address") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = taxId,
                    onValueChange = { taxId = it },
                    label = { Text("Tax / GST ID (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currency,
                        onValueChange = { currency = it.take(4) },
                        label = { Text("Currency") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it.take(8) },
                        label = { Text("Prefix") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = footer,
                    onValueChange = { footer = it },
                    label = { Text("Invoice Footer Note") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        profile.copy(
                            businessName = businessName.trim().ifBlank { "My Business" },
                            contactEmail = email.trim(),
                            contactPhone = phone.trim(),
                            address = address.trim(),
                            taxId = taxId.trim(),
                            currencySymbol = currency.trim().ifBlank { "₹" },
                            invoicePrefix = prefix.trim().uppercase().ifBlank { "INV" },
                            footerNote = footer.trim().ifBlank { "Thank you for your business." }
                        )
                    )
                }
            ) {
                Text("Save Profile")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SummaryLine(label: String, value: String, emphasized: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = if (emphasized) {
                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = if (emphasized) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = (if (emphasized) {
                MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.bodySmall
            }).copy(fontFamily = JetBrainsMonoFontFamily)
        )
    }
}
