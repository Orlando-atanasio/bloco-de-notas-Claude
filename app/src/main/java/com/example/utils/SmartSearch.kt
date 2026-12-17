package com.example.utils

import com.example.data.model.Folder
import com.example.data.model.Note
import java.text.Normalizer
import java.util.Locale

object SmartSearch {
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val QUERY_SPLIT_REGEX = Regex("[\\s/\\-_,.;:!?()]+")
    private val WORD_SPLIT_REGEX = Regex("[^\\p{Alnum}]+")

    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .trim()
    }

    private fun compactAlnum(normalized: String): String {
        return WORD_SPLIT_REGEX.replace(normalized, "")
    }

    private fun extractWords(normalized: String): List<String> {
        return normalized.split(WORD_SPLIT_REGEX).filter { it.isNotEmpty() }
    }

    private fun tokenizeQuery(normalizedQuery: String): List<String> {
        val rawTokens = normalizedQuery.split(QUERY_SPLIT_REGEX).filter { it.isNotEmpty() }
        return if (rawTokens.isNotEmpty()) rawTokens else listOf(normalizedQuery)
    }

    fun searchFolders(folders: List<Folder>, query: String): List<Folder> {
        val normQuery = normalize(query)
        if (normQuery.isEmpty()) return emptyList()

        return folders
            .asSequence()
            .withIndex()
            .filter { it.value.id != "trash" && it.value.id != "all" }
            .mapNotNull { indexed ->
                val score = scoreMatch(
                    query = normQuery,
                    primaryFields = listOf(indexed.value.name),
                    secondaryFields = emptyList()
                )
                if (score > 0) Triple(indexed.value, score, indexed.index) else null
            }
            .sortedWith(
                compareByDescending<Triple<Folder, Int, Int>> { it.second }
                    .thenBy { it.third }
            )
            .map { it.first }
            .toList()
    }

    fun searchNotes(
        notes: List<Note>,
        folders: List<Folder>,
        folderId: String,
        query: String
    ): List<Note> {
        val baseNotes = if (folderId == "trash") {
            notes.filter { it.deletedAt != null }
        } else {
            notes.filter { it.deletedAt == null && (folderId == "all" || it.folderId == folderId) }
        }

        val normQuery = normalize(query)
        if (normQuery.isEmpty()) {
            return if (folderId == "trash") {
                baseNotes.sortedByDescending { it.deletedAt ?: "" }
            } else {
                baseNotes.sortedByDescending { it.updatedAt }
            }
        }

        val folderNamesById = folders.associate { it.id to it.name }

        return baseNotes
            .asSequence()
            .mapNotNull { note ->
                val folderName = folderNamesById[note.folderId].orEmpty()
                val primary = listOf(note.title, folderName)
                val secondary = if (note.isLockedClosed) {
                    emptyList()
                } else {
                    buildList {
                        if (note.body.isNotBlank()) add(note.body)
                        note.checklist?.forEach { item ->
                            if (item.text.isNotBlank()) add(item.text)
                        }
                        note.resolvedTables().forEach { tbl ->
                            tbl.headers.forEach { header ->
                                if (header.isNotBlank()) add(header)
                            }
                            tbl.rows.forEach { row ->
                                row.forEach { cell ->
                                    if (cell.isNotBlank()) add(cell)
                                }
                            }
                        }
                    }
                }
                val score = scoreMatch(
                    query = normQuery,
                    primaryFields = primary,
                    secondaryFields = secondary
                )
                if (score > 0) note to score else null
            }
            .sortedWith(
                compareByDescending<Pair<Note, Int>> { it.second }
                    .thenByDescending { it.first.updatedAt }
            )
            .map { it.first }
            .toList()
    }

    fun scoreMatch(
        query: String,
        primaryFields: List<String>,
        secondaryFields: List<String>
    ): Int {
        val normQuery = normalize(query)
        if (normQuery.isEmpty()) return 1

        val tokens = tokenizeQuery(normQuery)
        val compactQuery = compactAlnum(normQuery)

        val normPrimary = primaryFields.map { normalize(it) }.filter { it.isNotEmpty() }
        val normSecondary = secondaryFields.map { normalize(it) }.filter { it.isNotEmpty() }
        if (normPrimary.isEmpty() && normSecondary.isEmpty()) return 0

        val primaryWords = normPrimary.flatMap { extractWords(it) }
        val secondaryWords = normSecondary.flatMap { extractWords(it) }
        val primaryCompact = normPrimary.map { compactAlnum(it) }
        val secondaryCompact = normSecondary.map { compactAlnum(it) }

        var allPrimaryWordStart = true
        var allPrimarySubstring = true
        var allAnyWordStart = true
        var allAnyExactSubstring = true

        for (token in tokens) {
            val tokenCompact = compactAlnum(token)

            val inPrimaryWordStart = primaryWords.any { it.startsWith(token) }
            val inSecondaryWordStart = secondaryWords.any { it.startsWith(token) }

            val inPrimarySubstring = normPrimary.any { it.contains(token) } ||
                (tokenCompact.isNotEmpty() && primaryCompact.any { it.contains(tokenCompact) })
            val inSecondarySubstring = normSecondary.any { it.contains(token) } ||
                (tokenCompact.isNotEmpty() && secondaryCompact.any { it.contains(tokenCompact) })

            val exactMatched = inPrimarySubstring || inSecondarySubstring

            if (!inPrimaryWordStart) allPrimaryWordStart = false
            if (!inPrimarySubstring) allPrimarySubstring = false
            if (!inPrimaryWordStart && !inSecondaryWordStart) allAnyWordStart = false
            if (!exactMatched) allAnyExactSubstring = false

            if (!exactMatched) {
                // Allow typo tolerance only on tokens of length >= 5 so short middle-letter searches stay precise
                if (token.length < 5) return 0
                val fuzzyPrimary = primaryWords.any { wordMatchesFuzzy(token, it) }
                val fuzzySecondary = secondaryWords.any { wordMatchesFuzzy(token, it) }
                if (!fuzzyPrimary && !fuzzySecondary) {
                    return 0
                }
            }
        }

        // Also check full compact query match (e.g. "casareforma" matching "Casa Reforma")
        val fullPrefixPrimary = normPrimary.any { it.startsWith(normQuery) } ||
            (compactQuery.isNotEmpty() && primaryCompact.any { it.startsWith(compactQuery) })

        var score = 100
        if (fullPrefixPrimary) score += 300
        if (allPrimaryWordStart) score += 200
        if (allPrimarySubstring) score += 120
        if (allAnyWordStart) score += 60
        if (allAnyExactSubstring) score += 40
        return score
    }

    private fun wordMatchesFuzzy(token: String, word: String): Boolean {
        if (word.length < 4) return false
        if (damerauLevenshteinAtMostOne(token, word)) return true
        // Check prefix of longer word (e.g. "refrom" against "reforma")
        if (word.length > token.length) {
            val prefix = word.substring(0, token.length)
            if (damerauLevenshteinAtMostOne(token, prefix)) return true
        }
        return false
    }

    internal fun damerauLevenshteinAtMostOne(a: String, b: String): Boolean {
        if (a == b) return true
        val lenA = a.length
        val lenB = b.length
        if (kotlin.math.abs(lenA - lenB) > 1) return false

        if (lenA == lenB) {
            var diffs = 0
            var firstDiff = -1
            for (i in 0 until lenA) {
                if (a[i] != b[i]) {
                    diffs++
                    if (diffs == 1) {
                        firstDiff = i
                    } else if (diffs == 2) {
                        // Adjacent transposition check
                        if (i == firstDiff + 1 && a[firstDiff] == b[i] && a[i] == b[firstDiff]) {
                            continue
                        }
                        return false
                    } else {
                        return false
                    }
                }
            }
            return diffs <= 2
        }

        val shorter = if (lenA < lenB) a else b
        val longer = if (lenA < lenB) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] != longer[j]) {
                if (skipped) return false
                skipped = true
                j++
            } else {
                i++
                j++
            }
        }
        return true
    }
}
