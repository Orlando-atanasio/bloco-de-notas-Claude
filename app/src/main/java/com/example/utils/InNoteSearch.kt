package com.example.utils

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import com.example.data.model.Note
import com.example.data.model.TableData

/**
 * Representa uma ocorrência de busca interna dentro de qualquer seção da nota.
 */
sealed class InNoteSearchMatch {
    data class Title(val start: Int, val end: Int) : InNoteSearchMatch()
    data class Body(val globalStart: Int, val globalEnd: Int) : InNoteSearchMatch()
    data class Checklist(
        val itemId: String,
        val itemIndex: Int,
        val start: Int,
        val end: Int
    ) : InNoteSearchMatch()
    data class TableHeader(
        val tableId: String,
        val tableIndex: Int,
        val colIndex: Int,
        val start: Int,
        val end: Int
    ) : InNoteSearchMatch()
    data class TableCell(
        val tableId: String,
        val tableIndex: Int,
        val rowIndex: Int,
        val colIndex: Int,
        val start: Int,
        val end: Int
    ) : InNoteSearchMatch()
}

object InNoteSearch {
    const val DEFAULT_MAX_MATCHES = 200

    fun findMatches(
        note: Note,
        query: String,
        maxMatches: Int = DEFAULT_MAX_MATCHES
    ): List<InNoteSearchMatch> {
        if (query.isEmpty() || maxMatches <= 0) return emptyList()
        val q = query.lowercase()
        val step = q.length.coerceAtLeast(1)
        val matches = mutableListOf<InNoteSearchMatch>()

        fun scanText(source: String, onHit: (start: Int, end: Int) -> Unit) {
            if (matches.size >= maxMatches || source.isEmpty()) return
            val lower = source.lowercase()
            var idx = lower.indexOf(q)
            while (idx >= 0 && matches.size < maxMatches) {
                val end = (idx + q.length).coerceAtMost(source.length)
                onHit(idx, end)
                idx = lower.indexOf(q, idx + step)
            }
        }

        // 1. Título
        scanText(note.title) { start, end ->
            matches.add(InNoteSearchMatch.Title(start, end))
        }

        // 2. Corpo
        scanText(note.body) { start, end ->
            matches.add(InNoteSearchMatch.Body(start, end))
        }

        // 3. Checklist
        note.checklist?.forEachIndexed { idx, item ->
            if (matches.size >= maxMatches) return@forEachIndexed
            scanText(item.text) { start, end ->
                matches.add(InNoteSearchMatch.Checklist(item.id, idx, start, end))
            }
        }

        // 4. Tabelas (cabeçalhos e células)
        val resolvedTables: List<TableData> = note.tables?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(note.table)
        resolvedTables.forEachIndexed { tableIdx, table ->
            if (matches.size >= maxMatches) return@forEachIndexed
            table.headers.forEachIndexed { colIdx, header ->
                if (matches.size >= maxMatches) return@forEachIndexed
                scanText(header) { start, end ->
                    matches.add(InNoteSearchMatch.TableHeader(table.id, tableIdx, colIdx, start, end))
                }
            }
            table.rows.forEachIndexed { rowIdx, row ->
                if (matches.size >= maxMatches) return@forEachIndexed
                row.forEachIndexed { colIdx, cell ->
                    if (matches.size >= maxMatches) return@forEachIndexed
                    scanText(cell) { start, end ->
                        matches.add(InNoteSearchMatch.TableCell(table.id, tableIdx, rowIdx, colIdx, start, end))
                    }
                }
            }
        }

        return matches
    }

    /**
     * Aplica realce visual temporário sobre um [AnnotatedString] sem alterar os spans persistidos.
     */
    fun applyHighlights(
        source: AnnotatedString,
        ranges: List<IntRange>,
        activeRange: IntRange?,
        highlightColor: Color,
        activeHighlightColor: Color
    ): AnnotatedString {
        if (ranges.isEmpty() || source.text.isEmpty()) return source
        val maxLen = source.text.length
        return AnnotatedString.Builder(source).apply {
            ranges.forEach { range ->
                val start = range.first.coerceIn(0, maxLen)
                val end = (range.last + 1).coerceIn(start, maxLen)
                if (end > start) {
                    val isActive = activeRange != null && activeRange == range
                    addStyle(
                        style = SpanStyle(
                            background = if (isActive) activeHighlightColor else highlightColor
                        ),
                        start = start,
                        end = end
                    )
                }
            }
        }.toAnnotatedString()
    }
}
