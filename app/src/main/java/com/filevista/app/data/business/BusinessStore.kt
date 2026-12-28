package com.filevista.app.data.business

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Locale

/**
 * Atomic, offline, pure-Kotlin JSON store for FileVista Business Studio.
 * Uses a self-contained JSON codec (zero Android `org.json` dependency) so JVM unit tests
 * run directly against a `TemporaryFolder` without mocking or Robolectric.
 */
class BusinessStore(private val storeDir: File) {
    private val lock = Any()
    private val dataFile = File(storeDir, STORE_FILE_NAME)
    private val tempFile = File(storeDir, STORE_TMP_NAME)

    private data class Snapshot(
        val profile: BusinessProfile = BusinessProfile(),
        val invoices: List<InvoiceRecord> = emptyList(),
        val receipts: List<ReceiptRecord> = emptyList(),
        val documents: List<BusinessDocumentRecord> = emptyList()
    )

    private var cachedSnapshot: Snapshot? = null

    fun loadProfile(): BusinessProfile = synchronized(lock) {
        readSnapshotLocked().profile
    }

    fun saveProfile(profile: BusinessProfile): BusinessProfile = synchronized(lock) {
        val current = readSnapshotLocked()
        val updated = current.copy(profile = profile)
        writeSnapshotLocked(updated)
        updated.profile
    }

    fun loadInvoices(): List<InvoiceRecord> = synchronized(lock) {
        readSnapshotLocked().invoices
    }

    fun upsertInvoice(invoice: InvoiceRecord): List<InvoiceRecord> = synchronized(lock) {
        val current = readSnapshotLocked()
        val updatedList = current.invoices
            .filterNot { it.id == invoice.id }
            .let { listOf(invoice) + it }
            .sortedByDescending { it.updatedAtMillis }
        val updated = current.copy(invoices = updatedList)
        writeSnapshotLocked(updated)
        updated.invoices
    }

    fun updateInvoiceStatus(id: String, status: InvoiceStatus, nowMillis: Long): List<InvoiceRecord> =
        synchronized(lock) {
            val current = readSnapshotLocked()
            val updatedList = current.invoices.map { inv ->
                if (inv.id == id) inv.copy(status = status, updatedAtMillis = nowMillis) else inv
            }
            val updated = current.copy(invoices = updatedList)
            writeSnapshotLocked(updated)
            updated.invoices
        }

    fun deleteInvoice(id: String): List<InvoiceRecord> = synchronized(lock) {
        val current = readSnapshotLocked()
        val updated = current.copy(invoices = current.invoices.filterNot { it.id == id })
        writeSnapshotLocked(updated)
        updated.invoices
    }

    fun searchInvoices(
        query: String,
        statusFilter: InvoiceStatus? = null
    ): List<InvoiceRecord> = synchronized(lock) {
        val needle = query.trim().lowercase(Locale.ROOT)
        readSnapshotLocked().invoices.filter { inv ->
            val statusMatches = statusFilter == null || inv.status == statusFilter
            val queryMatches = needle.isEmpty() ||
                inv.invoiceNumber.lowercase(Locale.ROOT).contains(needle) ||
                inv.clientName.lowercase(Locale.ROOT).contains(needle) ||
                inv.clientEmail.lowercase(Locale.ROOT).contains(needle) ||
                inv.notes.lowercase(Locale.ROOT).contains(needle) ||
                inv.items.any { it.description.lowercase(Locale.ROOT).contains(needle) }
            statusMatches && queryMatches
        }
    }

    fun loadReceipts(): List<ReceiptRecord> = synchronized(lock) {
        readSnapshotLocked().receipts
    }

    fun upsertReceipt(receipt: ReceiptRecord): List<ReceiptRecord> = synchronized(lock) {
        val current = readSnapshotLocked()
        val updatedList = current.receipts
            .filterNot { it.id == receipt.id }
            .let { listOf(receipt) + it }
            .sortedByDescending { it.receiptDateMillis }
        val updated = current.copy(receipts = updatedList)
        writeSnapshotLocked(updated)
        updated.receipts
    }

    fun deleteReceipt(id: String): List<ReceiptRecord> = synchronized(lock) {
        val current = readSnapshotLocked()
        val updated = current.copy(receipts = current.receipts.filterNot { it.id == id })
        writeSnapshotLocked(updated)
        updated.receipts
    }

    fun searchReceipts(
        query: String,
        categoryFilter: BusinessCategory? = null
    ): List<ReceiptRecord> = synchronized(lock) {
        val needle = query.trim().lowercase(Locale.ROOT)
        readSnapshotLocked().receipts.filter { rec ->
            val catMatches = categoryFilter == null || rec.category == categoryFilter
            val queryMatches = needle.isEmpty() ||
                rec.vendorName.lowercase(Locale.ROOT).contains(needle) ||
                rec.paymentMethod.lowercase(Locale.ROOT).contains(needle) ||
                rec.notes.lowercase(Locale.ROOT).contains(needle) ||
                rec.attachedFileName.orEmpty().lowercase(Locale.ROOT).contains(needle)
            catMatches && queryMatches
        }
    }

    fun loadDocuments(): List<BusinessDocumentRecord> = synchronized(lock) {
        readSnapshotLocked().documents
    }

    fun upsertDocument(document: BusinessDocumentRecord): List<BusinessDocumentRecord> = synchronized(lock) {
        val current = readSnapshotLocked()
        val updatedList = current.documents
            .filterNot { it.id == document.id }
            .let { listOf(document) + it }
            .sortedByDescending { it.addedAtMillis }
        val updated = current.copy(documents = updatedList)
        writeSnapshotLocked(updated)
        updated.documents
    }

    fun deleteDocument(id: String): List<BusinessDocumentRecord> = synchronized(lock) {
        val current = readSnapshotLocked()
        val updated = current.copy(documents = current.documents.filterNot { it.id == id })
        writeSnapshotLocked(updated)
        updated.documents
    }

    fun searchDocuments(
        query: String,
        categoryFilter: BusinessCategory? = null
    ): List<BusinessDocumentRecord> = synchronized(lock) {
        val needle = query.trim().lowercase(Locale.ROOT)
        readSnapshotLocked().documents.filter { doc ->
            val catMatches = categoryFilter == null || doc.category == categoryFilter
            val queryMatches = needle.isEmpty() ||
                doc.title.lowercase(Locale.ROOT).contains(needle) ||
                doc.fileName.lowercase(Locale.ROOT).contains(needle) ||
                doc.notes.lowercase(Locale.ROOT).contains(needle) ||
                doc.tags.any { it.lowercase(Locale.ROOT).contains(needle) }
            catMatches && queryMatches
        }
    }

    private fun readSnapshotLocked(): Snapshot {
        cachedSnapshot?.let { return it }
        if (!dataFile.isFile) {
            return Snapshot().also { cachedSnapshot = it }
        }
        val decoded = try {
            val raw = dataFile.readText(StandardCharsets.UTF_8)
            decodeSnapshot(raw)
        } catch (_: Exception) {
            Snapshot()
        }
        cachedSnapshot = decoded
        return decoded
    }

    private fun writeSnapshotLocked(snapshot: Snapshot) {
        if (!ensureDir()) {
            throw IOException("Unable to create Business Studio storage directory.")
        }
        val json = encodeSnapshot(snapshot).toByteArray(StandardCharsets.UTF_8)
        FileOutputStream(tempFile).use { stream ->
            stream.write(json)
            stream.flush()
            try {
                stream.fd.sync()
            } catch (_: IOException) {
                // Best-effort fsync.
            }
        }
        try {
            Files.move(
                tempFile.toPath(),
                dataFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tempFile.toPath(),
                dataFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: IOException) {
            if (!tempFile.renameTo(dataFile)) {
                tempFile.copyTo(dataFile, overwrite = true)
                tempFile.delete()
            }
        }
        syncDirQuietly()
        cachedSnapshot = snapshot
    }

    private fun ensureDir(): Boolean {
        if (storeDir.isDirectory) return true
        return try {
            storeDir.mkdirs() && storeDir.isDirectory
        } catch (_: Exception) {
            false
        }
    }

    private fun syncDirQuietly() {
        try {
            FileChannel.open(storeDir.toPath(), StandardOpenOption.READ).use { channel ->
                channel.force(true)
            }
        } catch (_: Exception) {
            // Directory fsync unsupported on some filesystems (e.g. Windows).
        }
    }

    private fun encodeSnapshot(s: Snapshot): String {
        val root = linkedMapOf<String, JsonValue>(
            "version" to JsonValue.Num(SCHEMA_VERSION.toDouble()),
            "profile" to encodeProfile(s.profile),
            "invoices" to JsonValue.Arr(s.invoices.map(::encodeInvoice)),
            "receipts" to JsonValue.Arr(s.receipts.map(::encodeReceipt)),
            "documents" to JsonValue.Arr(s.documents.map(::encodeDocument))
        )
        return JsonCodec.stringify(JsonValue.Obj(root))
    }

    private fun encodeProfile(p: BusinessProfile): JsonValue.Obj = JsonValue.Obj(
        linkedMapOf(
            "businessId" to JsonValue.Str(p.businessId),
            "ownerRole" to JsonValue.Str(p.ownerRole),
            "businessName" to JsonValue.Str(p.businessName),
            "contactEmail" to JsonValue.Str(p.contactEmail),
            "contactPhone" to JsonValue.Str(p.contactPhone),
            "address" to JsonValue.Str(p.address),
            "taxId" to JsonValue.Str(p.taxId),
            "currencySymbol" to JsonValue.Str(p.currencySymbol),
            "invoicePrefix" to JsonValue.Str(p.invoicePrefix),
            "footerNote" to JsonValue.Str(p.footerNote),
            "updatedAtMillis" to JsonValue.LongNum(p.updatedAtMillis)
        )
    )

    private fun encodeInvoice(inv: InvoiceRecord): JsonValue.Obj = JsonValue.Obj(
        linkedMapOf(
            "id" to JsonValue.Str(inv.id),
            "businessId" to JsonValue.Str(inv.businessId),
            "invoiceNumber" to JsonValue.Str(inv.invoiceNumber),
            "clientName" to JsonValue.Str(inv.clientName),
            "clientEmail" to JsonValue.Str(inv.clientEmail),
            "clientAddress" to JsonValue.Str(inv.clientAddress),
            "issueDateMillis" to JsonValue.LongNum(inv.issueDateMillis),
            "dueDateMillis" to JsonValue.LongNum(inv.dueDateMillis),
            "status" to JsonValue.Str(inv.status.name),
            "items" to JsonValue.Arr(inv.items.map { item ->
                JsonValue.Obj(
                    linkedMapOf(
                        "id" to JsonValue.Str(item.id),
                        "description" to JsonValue.Str(item.description),
                        "quantity" to JsonValue.Num(item.quantity),
                        "unitPrice" to JsonValue.Num(item.unitPrice)
                    )
                )
            }),
            "taxPercent" to JsonValue.Num(inv.taxPercent),
            "discountPercent" to JsonValue.Num(inv.discountPercent),
            "currencySymbol" to JsonValue.Str(inv.currencySymbol),
            "notes" to JsonValue.Str(inv.notes),
            "linkedPdfUri" to inv.linkedPdfUri?.let(JsonValue::Str).orNull(),
            "updatedAtMillis" to JsonValue.LongNum(inv.updatedAtMillis)
        )
    )

    private fun encodeReceipt(r: ReceiptRecord): JsonValue.Obj = JsonValue.Obj(
        linkedMapOf(
            "id" to JsonValue.Str(r.id),
            "businessId" to JsonValue.Str(r.businessId),
            "vendorName" to JsonValue.Str(r.vendorName),
            "category" to JsonValue.Str(r.category.name),
            "amount" to JsonValue.Num(r.amount),
            "currencySymbol" to JsonValue.Str(r.currencySymbol),
            "receiptDateMillis" to JsonValue.LongNum(r.receiptDateMillis),
            "paymentMethod" to JsonValue.Str(r.paymentMethod),
            "notes" to JsonValue.Str(r.notes),
            "attachedFileUri" to r.attachedFileUri?.let(JsonValue::Str).orNull(),
            "attachedFileName" to r.attachedFileName?.let(JsonValue::Str).orNull(),
            "updatedAtMillis" to JsonValue.LongNum(r.updatedAtMillis)
        )
    )

    private fun encodeDocument(d: BusinessDocumentRecord): JsonValue.Obj = JsonValue.Obj(
        linkedMapOf(
            "id" to JsonValue.Str(d.id),
            "businessId" to JsonValue.Str(d.businessId),
            "title" to JsonValue.Str(d.title),
            "category" to JsonValue.Str(d.category.name),
            "fileUri" to JsonValue.Str(d.fileUri),
            "fileName" to JsonValue.Str(d.fileName),
            "mimeType" to d.mimeType?.let(JsonValue::Str).orNull(),
            "fileSizeBytes" to JsonValue.LongNum(d.fileSizeBytes),
            "notes" to JsonValue.Str(d.notes),
            "tags" to JsonValue.Arr(d.tags.map(JsonValue::Str)),
            "addedAtMillis" to JsonValue.LongNum(d.addedAtMillis)
        )
    )

    private fun decodeSnapshot(raw: String): Snapshot {
        val root = JsonCodec.parse(raw) as? JsonValue.Obj ?: return Snapshot()
        val profile = (root["profile"] as? JsonValue.Obj)?.let(::decodeProfile) ?: BusinessProfile()
        val invoices = (root["invoices"] as? JsonValue.Arr)?.items
            ?.mapNotNull { (it as? JsonValue.Obj)?.let(::decodeInvoice) }
            .orEmpty()
        val receipts = (root["receipts"] as? JsonValue.Arr)?.items
            ?.mapNotNull { (it as? JsonValue.Obj)?.let(::decodeReceipt) }
            .orEmpty()
        val documents = (root["documents"] as? JsonValue.Arr)?.items
            ?.mapNotNull { (it as? JsonValue.Obj)?.let(::decodeDocument) }
            .orEmpty()
        return Snapshot(profile, invoices, receipts, documents)
    }

    private fun decodeProfile(obj: JsonValue.Obj): BusinessProfile = BusinessProfile(
        businessId = obj.str("businessId").ifBlank { DEFAULT_BUSINESS_ID },
        ownerRole = obj.str("ownerRole").ifBlank { "ADMIN" },
        businessName = obj.str("businessName").ifBlank { "My Business" },
        contactEmail = obj.str("contactEmail"),
        contactPhone = obj.str("contactPhone"),
        address = obj.str("address"),
        taxId = obj.str("taxId"),
        currencySymbol = obj.str("currencySymbol").ifBlank { "₹" },
        invoicePrefix = obj.str("invoicePrefix").ifBlank { "INV" },
        footerNote = obj.str("footerNote").ifBlank { "Thank you for your business." },
        updatedAtMillis = obj.long("updatedAtMillis")
    )

    private fun decodeInvoice(obj: JsonValue.Obj): InvoiceRecord? {
        val id = obj.str("id").takeIf { it.isNotBlank() } ?: return null
        val number = obj.str("invoiceNumber").takeIf { it.isNotBlank() } ?: return null
        val statusName = obj.str("status")
        val status = InvoiceStatus.entries.firstOrNull { it.name == statusName } ?: InvoiceStatus.DRAFT
        val items = (obj["items"] as? JsonValue.Arr)?.items?.mapNotNull { elem ->
            val itemObj = elem as? JsonValue.Obj ?: return@mapNotNull null
            val itemId = itemObj.str("id").ifBlank { return@mapNotNull null }
            InvoiceLineItem(
                id = itemId,
                description = itemObj.str("description"),
                quantity = itemObj.double("quantity"),
                unitPrice = itemObj.double("unitPrice")
            )
        }.orEmpty()
        val issueDate = obj.long("issueDateMillis")
        return InvoiceRecord(
            id = id,
            businessId = obj.str("businessId").ifBlank { DEFAULT_BUSINESS_ID },
            invoiceNumber = number,
            clientName = obj.str("clientName"),
            clientEmail = obj.str("clientEmail"),
            clientAddress = obj.str("clientAddress"),
            issueDateMillis = issueDate,
            dueDateMillis = obj.long("dueDateMillis"),
            status = status,
            items = items,
            taxPercent = obj.double("taxPercent"),
            discountPercent = obj.double("discountPercent"),
            currencySymbol = obj.str("currencySymbol").ifBlank { "₹" },
            notes = obj.str("notes"),
            linkedPdfUri = obj.nullableStr("linkedPdfUri"),
            updatedAtMillis = obj.long("updatedAtMillis").takeIf { it > 0L } ?: issueDate
        )
    }

    private fun decodeReceipt(obj: JsonValue.Obj): ReceiptRecord? {
        val id = obj.str("id").takeIf { it.isNotBlank() } ?: return null
        val catName = obj.str("category")
        val category = BusinessCategory.entries.firstOrNull { it.name == catName }
            ?: BusinessCategory.RECEIPTS
        val date = obj.long("receiptDateMillis")
        return ReceiptRecord(
            id = id,
            businessId = obj.str("businessId").ifBlank { DEFAULT_BUSINESS_ID },
            vendorName = obj.str("vendorName"),
            category = category,
            amount = obj.double("amount"),
            currencySymbol = obj.str("currencySymbol").ifBlank { "₹" },
            receiptDateMillis = date,
            paymentMethod = obj.str("paymentMethod").ifBlank { "Bank Transfer" },
            notes = obj.str("notes"),
            attachedFileUri = obj.nullableStr("attachedFileUri"),
            attachedFileName = obj.nullableStr("attachedFileName"),
            updatedAtMillis = obj.long("updatedAtMillis").takeIf { it > 0L } ?: date
        )
    }

    private fun decodeDocument(obj: JsonValue.Obj): BusinessDocumentRecord? {
        val id = obj.str("id").takeIf { it.isNotBlank() } ?: return null
        val fileUri = obj.str("fileUri").takeIf { it.isNotBlank() } ?: return null
        val catName = obj.str("category")
        val category = BusinessCategory.entries.firstOrNull { it.name == catName }
            ?: BusinessCategory.GENERAL
        val tags = (obj["tags"] as? JsonValue.Arr)?.items
            ?.mapNotNull { (it as? JsonValue.Str)?.value?.takeIf { t -> t.isNotBlank() } }
            .orEmpty()
        return BusinessDocumentRecord(
            id = id,
            businessId = obj.str("businessId").ifBlank { DEFAULT_BUSINESS_ID },
            title = obj.str("title").ifBlank { obj.str("fileName") },
            category = category,
            fileUri = fileUri,
            fileName = obj.str("fileName"),
            mimeType = obj.nullableStr("mimeType"),
            fileSizeBytes = obj.long("fileSizeBytes", default = -1L),
            notes = obj.str("notes"),
            tags = tags,
            addedAtMillis = obj.long("addedAtMillis")
        )
    }

    private fun JsonValue?.orNull(): JsonValue = this ?: JsonValue.Null

    companion object {
        const val STORE_FILE_NAME = "business_store_v1.json"
        private const val STORE_TMP_NAME = "business_store_v1.json.tmp"
        private const val SCHEMA_VERSION = 1

        fun forAppFilesDir(filesDir: File): BusinessStore =
            BusinessStore(File(filesDir, "business_studio"))
    }
}

private sealed interface JsonValue {
    data class Obj(val fields: Map<String, JsonValue>) : JsonValue {
        operator fun get(key: String): JsonValue? = fields[key]
        fun str(key: String): String = (fields[key] as? Str)?.value.orEmpty()
        fun nullableStr(key: String): String? = (fields[key] as? Str)?.value?.takeIf { it.isNotBlank() }
        fun long(key: String, default: Long = 0L): Long = when (val v = fields[key]) {
            is LongNum -> v.value
            is Num -> v.value.toLong()
            else -> default
        }
        fun double(key: String, default: Double = 0.0): Double = when (val v = fields[key]) {
            is Num -> if (v.value.isFinite()) v.value else default
            is LongNum -> v.value.toDouble()
            else -> default
        }
    }

    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val value: Double) : JsonValue
    data class LongNum(val value: Long) : JsonValue
    data object Null : JsonValue
}

private object JsonCodec {
    private const val MAX_DEPTH = 32

    fun stringify(value: JsonValue): String = buildString {
        writeValue(value, this)
    }

    private fun writeValue(value: JsonValue, out: StringBuilder) {
        when (value) {
            is JsonValue.Obj -> {
                out.append('{')
                var first = true
                for ((k, v) in value.fields) {
                    if (!first) out.append(',')
                    first = false
                    writeString(k, out)
                    out.append(':')
                    writeValue(v, out)
                }
                out.append('}')
            }
            is JsonValue.Arr -> {
                out.append('[')
                value.items.forEachIndexed { idx, item ->
                    if (idx > 0) out.append(',')
                    writeValue(item, out)
                }
                out.append(']')
            }
            is JsonValue.Str -> writeString(value.value, out)
            is JsonValue.Num -> out.append(if (value.value.isFinite()) value.value.toString() else "0")
            is JsonValue.LongNum -> out.append(value.value)
            JsonValue.Null -> out.append("null")
        }
    }

    private fun writeString(value: String, out: StringBuilder) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '"' -> out.append("\\\"")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch.code < 0x20) {
                    out.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
    }

    fun parse(input: String): JsonValue? {
        val parser = Reader(input)
        val result = parser.readValue(0) ?: return null
        parser.skipWs()
        return if (parser.isAtEnd()) result else null
    }

    private class Reader(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun readValue(depth: Int): JsonValue? {
            if (depth > MAX_DEPTH) return null
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()?.let(JsonValue::Str)
                'n' -> if (consumeLiteral("null")) JsonValue.Null else null
                't' -> if (consumeLiteral("true")) JsonValue.Num(1.0) else null
                'f' -> if (consumeLiteral("false")) JsonValue.Num(0.0) else null
                else -> readNumber()
            }
        }

        private fun readObject(depth: Int): JsonValue.Obj? {
            pos++ // '{'
            val map = linkedMapOf<String, JsonValue>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return JsonValue.Obj(map)
            }
            while (pos < src.length) {
                skipWs()
                if (pos >= src.length || src[pos] != '"') return null
                val key = readString() ?: return null
                skipWs()
                if (pos >= src.length || src[pos] != ':') return null
                pos++
                val value = readValue(depth) ?: return null
                map[key] = value
                skipWs()
                if (pos >= src.length) return null
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonValue.Obj(map)
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun readArray(depth: Int): JsonValue.Arr? {
            pos++ // '['
            val list = mutableListOf<JsonValue>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return JsonValue.Arr(list)
            }
            while (pos < src.length) {
                val value = readValue(depth) ?: return null
                list.add(value)
                skipWs()
                if (pos >= src.length) return null
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonValue.Arr(list)
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun readString(): String? {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) return null
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) return null
                                val code = src.substring(pos, pos + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> return null
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            return null
        }

        private fun readNumber(): JsonValue? {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos == start) return null
            val token = src.substring(start, pos)
            return if (!isFloat) {
                token.toLongOrNull()?.let(JsonValue::LongNum)
                    ?: token.toDoubleOrNull()?.let(JsonValue::Num)
            } else {
                token.toDoubleOrNull()?.let(JsonValue::Num)
            }
        }

        private fun consumeLiteral(lit: String): Boolean {
            if (!src.startsWith(lit, pos)) return false
            pos += lit.length
            return true
        }
    }
}
