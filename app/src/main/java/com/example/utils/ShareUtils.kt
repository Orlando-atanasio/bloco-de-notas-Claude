package com.example.utils

import com.example.data.model.Note

object ShareUtils {
    fun buildShareText(note: Note): String {
        val parts = mutableListOf<String>()
        val title = note.title.trim()
        if (title.isNotEmpty()) parts.add(title)
        val body = note.body.trim()
        if (body.isNotEmpty()) parts.add(body)
        val checklist = note.checklist
        if (!checklist.isNullOrEmpty()) {
            val lines = checklist
                .filter { it.text.trim().isNotEmpty() }
                .map { "${if (it.checked) "☑" else "☐"} ${it.text.trim()}" }
            if (lines.isNotEmpty()) parts.add(lines.joinToString("\n"))
        }
        note.resolvedTables().forEach { table ->
            val rows = (listOf(table.headers) + table.rows)
                .map { row -> row.joinToString(" | ").trim() }
                .filter { row -> row.replace(Regex("[\\s|]"), "").isNotEmpty() }
            if (rows.isNotEmpty()) parts.add(rows.joinToString("\n"))
        }
        return parts.joinToString("\n\n").trim()
    }
}
