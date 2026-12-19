package com.example.data.model

data class ChecklistItem(
    val id: String,
    val text: String,
    val checked: Boolean
)

data class TableData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val id: String = "table_0",
    val position: Int? = null,
    val beforeChecklist: Boolean? = null
)

data class NoteFormat(
    val hierarchy: String = "title",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val checklistPosition: Int? = null,
    val tablePosition: Int? = null,
    val tableBeforeChecklist: Boolean? = null,
    val scanPosition: Int? = null,
    val fontSizeSp: Int? = null
)

data class InlineFormatState(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val color: String? = null,
    val bg: String? = null
) {
    fun hasAny(): Boolean = bold || italic || underline || strikethrough || color != null || bg != null

    fun isActive(kind: String): Boolean = when (kind) {
        "bold" -> bold
        "italic" -> italic
        "underline" -> underline
        "strikethrough" -> strikethrough
        else -> false
    }

    fun withKind(kind: String, value: Boolean): InlineFormatState = when (kind) {
        "bold" -> copy(bold = value)
        "italic" -> copy(italic = value)
        "underline" -> copy(underline = value)
        "strikethrough" -> copy(strikethrough = value)
        else -> this
    }

    fun toggled(kind: String): InlineFormatState = withKind(kind, !isActive(kind))
}

data class BodySpan(
    val text: String,
    val color: String? = null,
    val bg: String? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
    val strikethrough: Boolean? = null
) {
    fun hasAnyStyle(): Boolean =
        color != null || bg != null || bold == true || italic == true || underline == true || strikethrough == true

    fun hasInlineStyle(kind: String): Boolean = when (kind) {
        "bold" -> bold == true
        "italic" -> italic == true
        "underline" -> underline == true
        "strikethrough" -> strikethrough == true
        else -> false
    }

    fun withInlineStyle(kind: String, active: Boolean): BodySpan {
        val flag = active.takeIf { it }
        return when (kind) {
            "bold" -> copy(bold = flag)
            "italic" -> copy(italic = flag)
            "underline" -> copy(underline = flag)
            "strikethrough" -> copy(strikethrough = flag)
            else -> this
        }
    }
}

data class Note(
    val id: String,
    val folderId: String,
    val title: String,
    val body: String,
    val updatedAt: String,
    val timeFormatted: String,
    val dateCategory: String = "Hoje",
    val isPinned: Boolean = false,
    val isLocked: Boolean = false,
    val isUnlockedTemp: Boolean = false,
    val lockSalt: String? = null,
    val lockHash: String? = null,
    val passwordHint: String? = null,
    val checklist: List<ChecklistItem>? = null,
    val table: TableData? = null,
    val subtitle: String? = null,
    val hasScan: Boolean = false,
    val scanDataUrl: String? = null,
    val drawingDataUrl: String? = null,
    val deletedAt: String? = null,
    val format: NoteFormat? = null,
    val bodySpans: List<BodySpan>? = null,
    val pageBackground: String? = null,
    val pageColor: String? = null,
    val tables: List<TableData>? = null,
    val cryptoVersion: Int = 0
) {
    val isLockedClosed: Boolean
        get() = isLocked && !isUnlockedTemp

    val isV1ProtectedClosed: Boolean
        get() = cryptoVersion == 1 && isLockedClosed

    val isUnsupportedCryptoVersion: Boolean
        get() = cryptoVersion != 0 && cryptoVersion != 1

    val isEditorReadOnly: Boolean
        get() = isLockedClosed || isUnsupportedCryptoVersion

    val isV1ReadOnly: Boolean
        get() = isV1ProtectedClosed || isUnsupportedCryptoVersion

    fun displayListTitle(): String =
        when {
            title.isNotBlank() -> title
            isV1ProtectedClosed -> "Nota protegida"
            else -> "Sem título"
        }

    fun resolvedTables(): List<TableData> {
        val list = if (!tables.isNullOrEmpty()) tables else listOfNotNull(table)
        return list.mapIndexed { idx, tbl ->
            val rawId = (tbl.id as String?) ?: ""
            val stableId = rawId.ifBlank { "table_$idx" }
            val safeHeaders = (tbl.headers as List<String>?)?.map { (it as String?) ?: "" } ?: emptyList()
            val safeRows = (tbl.rows as List<List<String>>?)?.map { row ->
                (row as List<String>?)?.map { (it as String?) ?: "" } ?: emptyList()
            } ?: emptyList()
            val pos = tbl.position ?: if (idx == 0) format?.tablePosition else null
            val beforeChk = tbl.beforeChecklist ?: if (idx == 0) format?.tableBeforeChecklist else null
            if (stableId == rawId && safeHeaders === tbl.headers && safeRows === tbl.rows && pos == tbl.position && beforeChk == tbl.beforeChecklist) tbl
            else tbl.copy(id = stableId, headers = safeHeaders, rows = safeRows, position = pos, beforeChecklist = beforeChk)
        }
    }

    fun isEmpty(): Boolean {
        val hasText = title.trim().isNotEmpty() || body.trim().isNotEmpty()
        val hasChecklist = checklist?.any { it.text.trim().isNotEmpty() } == true
        val hasTable = resolvedTables().any { tbl ->
            tbl.headers.any { it.trim().isNotEmpty() } ||
                tbl.rows.flatten().any { it.trim().isNotEmpty() }
        }
        return !hasText && !hasChecklist && !hasTable &&
            scanDataUrl.isNullOrBlank() && drawingDataUrl.isNullOrBlank()
    }
}

data class Folder(
    val id: String,
    val name: String,
    val icon: String? = null,
    val isSmart: Boolean = false,
    val isSystemRoot: Boolean = false
)

enum class FolderSortOrder {
    ASC,
    DESC,
    CUSTOM
}

fun List<Folder>.sortedAlphabeticallyPtBr(ascending: Boolean): List<Folder> {
    val collator = java.text.Collator.getInstance(java.util.Locale("pt", "BR")).apply {
        strength = java.text.Collator.PRIMARY
    }
    val comparator = Comparator<Folder> { a, b ->
        val primary = collator.compare(a.name.trim(), b.name.trim())
        val secondary = if (primary != 0) primary else a.name.compareTo(b.name, ignoreCase = true)
        val ordered = if (secondary != 0) secondary else a.id.compareTo(b.id)
        if (ascending) ordered else -ordered
    }
    return this.sortedWith(comparator)
}

fun List<Folder>.detectAlphabeticalSortOrder(): FolderSortOrder {
    if (size < 2) return FolderSortOrder.ASC
    val collator = java.text.Collator.getInstance(java.util.Locale("pt", "BR")).apply {
        strength = java.text.Collator.PRIMARY
    }
    val isAsc = zipWithNext().all { (a, b) -> collator.compare(a.name.trim(), b.name.trim()) <= 0 }
    if (isAsc) return FolderSortOrder.ASC
    val isDesc = zipWithNext().all { (a, b) -> collator.compare(a.name.trim(), b.name.trim()) >= 0 }
    if (isDesc) return FolderSortOrder.DESC
    return FolderSortOrder.CUSTOM
}

data class PhotoTransform(
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val rotate: Float = 0f
)

data class UserProfile(
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val photo: String? = null,
    val photoTransform: PhotoTransform? = null
)

data class ShareDraft(
    val title: String,
    val body: String
)
