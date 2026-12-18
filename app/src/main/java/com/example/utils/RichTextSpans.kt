package com.example.utils

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.data.model.BodySpan
import com.example.data.model.InlineFormatState

object RichTextSpans {
    private fun BodySpan.normalized(): BodySpan = BodySpan(
        text = text,
        color = color,
        bg = bg,
        bold = bold?.takeIf { it },
        italic = italic?.takeIf { it },
        underline = underline?.takeIf { it },
        strikethrough = strikethrough?.takeIf { it }
    )

    private fun BodySpan.sameStyleAs(other: BodySpan): Boolean =
        color == other.color &&
            bg == other.bg &&
            (bold == true) == (other.bold == true) &&
            (italic == true) == (other.italic == true) &&
            (underline == true) == (other.underline == true) &&
            (strikethrough == true) == (other.strikethrough == true)

    fun mergeSpans(list: List<BodySpan>): List<BodySpan> {
        val out = mutableListOf<BodySpan>()
        for (raw in list) {
            if (raw.text.isEmpty()) continue
            val s = raw.normalized()
            val last = out.lastOrNull()
            if (last != null && last.sameStyleAs(s)) {
                out[out.lastIndex] = last.copy(text = last.text + s.text)
            } else {
                out.add(s)
            }
        }
        return out
    }

    /**
     * Reconcile user text edits with existing BodySpans by keeping common prefix and suffix
     * styling intact when typing or deleting inside the editor, applying [typingStyle] to
     * newly inserted characters when provided.
     */
    fun reconcileEditedText(
        oldText: String,
        oldSpans: List<BodySpan>?,
        newText: String,
        typingStyle: InlineFormatState? = null
    ): List<BodySpan>? {
        if (newText.isEmpty()) return null
        val srcRaw = if (!oldSpans.isNullOrEmpty()) oldSpans else if (oldText.isNotEmpty()) listOf(BodySpan(oldText)) else emptyList()
        val joinedOld = srcRaw.joinToString("") { it.text }
        val src = if (joinedOld == oldText) srcRaw else if (oldText.isNotEmpty()) listOf(BodySpan(oldText)) else emptyList()

        val hasOldStyles = src.any { it.hasAnyStyle() }
        val hasTyping = typingStyle?.hasAny() == true
        if (!hasOldStyles && !hasTyping) return null

        var prefixLen = 0
        val minLen = minOf(oldText.length, newText.length)
        while (prefixLen < minLen && oldText[prefixLen] == newText[prefixLen]) {
            prefixLen++
        }

        var suffixLen = 0
        while (
            suffixLen < (minLen - prefixLen) &&
            oldText[oldText.length - 1 - suffixLen] == newText[newText.length - 1 - suffixLen]
        ) {
            suffixLen++
        }

        val out = mutableListOf<BodySpan>()
        // 1. Copy prefix spans [0, prefixLen)
        if (prefixLen > 0) {
            out.addAll(sliceSpans(src, 0, prefixLen))
        }
        // 2. Inserted middle text gets typingStyle (or inherits inline styles if typingStyle == null)
        //    and inherits color/bg from caret neighbor when prefixLen > 0.
        val insertedEnd = newText.length - suffixLen
        if (insertedEnd > prefixLen) {
            val inserted = newText.substring(prefixLen, insertedEnd)
            val inherited = if (prefixLen > 0) spanAt(src, prefixLen - 1) else null
            out.add(
                BodySpan(
                    text = inserted,
                    color = if (typingStyle != null) typingStyle.color else inherited?.color,
                    bg = if (typingStyle != null) typingStyle.bg else inherited?.bg,
                    bold = if (typingStyle != null) typingStyle.bold.takeIf { it } else inherited?.bold?.takeIf { it },
                    italic = if (typingStyle != null) typingStyle.italic.takeIf { it } else inherited?.italic?.takeIf { it },
                    underline = if (typingStyle != null) typingStyle.underline.takeIf { it } else inherited?.underline?.takeIf { it },
                    strikethrough = if (typingStyle != null) typingStyle.strikethrough.takeIf { it } else inherited?.strikethrough?.takeIf { it }
                )
            )
        }
        // 3. Copy suffix spans [oldText.length - suffixLen, oldText.length)
        if (suffixLen > 0) {
            out.addAll(sliceSpans(src, oldText.length - suffixLen, oldText.length))
        }

        val merged = mergeSpans(out)
        val stillStyled = merged.any { it.hasAnyStyle() }
        return if (stillStyled) merged else null
    }

    private fun spanAt(spans: List<BodySpan>, index: Int): BodySpan? {
        var pos = 0
        for (sp in spans) {
            val end = pos + sp.text.length
            if (index in pos until end) return sp
            pos = end
        }
        return null
    }

    private fun sliceSpans(spans: List<BodySpan>, start: Int, end: Int): List<BodySpan> {
        if (end <= start) return emptyList()
        val out = mutableListOf<BodySpan>()
        var pos = 0
        for (sp in spans) {
            val a = pos
            val b = pos + sp.text.length
            pos = b
            val overlapStart = maxOf(a, start)
            val overlapEnd = minOf(b, end)
            if (overlapEnd > overlapStart) {
                out.add(
                    sp.copy(text = sp.text.substring(overlapStart - a, overlapEnd - a))
                )
            }
        }
        return out
    }

    fun sliceRange(
        spans: List<BodySpan>?,
        plain: String,
        start: Int,
        end: Int
    ): List<BodySpan>? {
        val safeStart = start.coerceIn(0, plain.length)
        val safeEnd = end.coerceIn(safeStart, plain.length)
        if (safeEnd <= safeStart) return null
        val src = if (!spans.isNullOrEmpty() && spans.joinToString("") { it.text } == plain) {
            spans
        } else {
            return null
        }
        val sliced = mergeSpans(sliceSpans(src, safeStart, safeEnd))
        return sliced.takeIf { list -> list.any { it.hasAnyStyle() } }
    }

    fun combineSpans(
        beforeText: String,
        beforeSpans: List<BodySpan>?,
        afterText: String,
        afterSpans: List<BodySpan>?
    ): List<BodySpan>? {
        val out = mutableListOf<BodySpan>()
        if (beforeText.isNotEmpty()) {
            val validBefore = beforeSpans?.takeIf { it.joinToString("") { s -> s.text } == beforeText }
            out.addAll(validBefore ?: listOf(BodySpan(beforeText)))
        }
        if (afterText.isNotEmpty()) {
            val validAfter = afterSpans?.takeIf { it.joinToString("") { s -> s.text } == afterText }
            out.addAll(validAfter ?: listOf(BodySpan(afterText)))
        }
        val merged = mergeSpans(out)
        return merged.takeIf { list -> list.any { it.hasAnyStyle() } }
    }

    fun styleRange(
        spans: List<BodySpan>?,
        plain: String,
        start: Int,
        end: Int,
        kind: String, // "color" | "bg"
        value: String?
    ): List<BodySpan>? {
        val safeStart = start.coerceIn(0, plain.length)
        val safeEnd = end.coerceIn(safeStart, plain.length)
        if (safeEnd <= safeStart) return spans
        val src = if (!spans.isNullOrEmpty() && spans.joinToString("") { it.text } == plain) {
            spans
        } else if (plain.isNotEmpty()) {
            listOf(BodySpan(plain))
        } else {
            emptyList()
        }
        if (src.isEmpty()) return null

        val out = mutableListOf<BodySpan>()
        var pos = 0
        for (sp in src) {
            val a = pos
            val b = pos + sp.text.length
            pos = b
            val cuts = sortedSetOf(a, b)
            if (safeStart in (a + 1) until b) cuts.add(safeStart)
            if (safeEnd in (a + 1) until b) cuts.add(safeEnd)
            val cutList = cuts.toList()
            for (i in 0 until cutList.size - 1) {
                val cs = cutList[i]
                val ce = cutList[i + 1]
                if (ce <= cs) continue
                var color = sp.color
                var bg = sp.bg
                if (cs >= safeStart && ce <= safeEnd) {
                    if (kind == "color") color = value else bg = value
                }
                out.add(
                    sp.copy(
                        text = sp.text.substring(cs - a, ce - a),
                        color = color,
                        bg = bg
                    )
                )
            }
        }
        val merged = mergeSpans(out)
        return merged.takeIf { list -> list.any { it.hasAnyStyle() } }
    }

    /**
     * Toggles [kind] ("bold" | "italic" | "underline" | "strikethrough") across [start, end).
     * If all characters in the range already have [kind], turns it off; otherwise turns it on.
     * Returns the updated spans (or null if unstyled) and the resulting active boolean for [kind].
     */
    fun toggleInlineStyleRange(
        spans: List<BodySpan>?,
        plain: String,
        start: Int,
        end: Int,
        kind: String
    ): Pair<List<BodySpan>?, Boolean> {
        val safeStart = start.coerceIn(0, plain.length)
        val safeEnd = end.coerceIn(safeStart, plain.length)
        if (safeEnd <= safeStart || plain.isEmpty()) return spans to false

        val src = if (!spans.isNullOrEmpty() && spans.joinToString("") { it.text } == plain) {
            spans
        } else {
            listOf(BodySpan(plain))
        }

        val selectedSlices = sliceSpans(src, safeStart, safeEnd)
        val allAlreadyActive = selectedSlices.isNotEmpty() && selectedSlices.all { it.hasInlineStyle(kind) }
        val nextActive = !allAlreadyActive

        val out = mutableListOf<BodySpan>()
        var pos = 0
        for (sp in src) {
            val a = pos
            val b = pos + sp.text.length
            pos = b
            val cuts = sortedSetOf(a, b)
            if (safeStart in (a + 1) until b) cuts.add(safeStart)
            if (safeEnd in (a + 1) until b) cuts.add(safeEnd)
            val cutList = cuts.toList()
            for (i in 0 until cutList.size - 1) {
                val cs = cutList[i]
                val ce = cutList[i + 1]
                if (ce <= cs) continue
                val sliced = sp.copy(text = sp.text.substring(cs - a, ce - a))
                val updated = if (cs >= safeStart && ce <= safeEnd) {
                    sliced.withInlineStyle(kind, nextActive)
                } else {
                    sliced
                }
                out.add(updated)
            }
        }
        val merged = mergeSpans(out)
        val result = merged.takeIf { list -> list.any { it.hasAnyStyle() } }
        return result to nextActive
    }

    fun stylesAt(
        spans: List<BodySpan>?,
        plain: String,
        selStart: Int,
        selEnd: Int
    ): InlineFormatState {
        if (plain.isEmpty() || spans.isNullOrEmpty()) return InlineFormatState()
        if (spans.joinToString("") { it.text } != plain) return InlineFormatState()

        val min = minOf(selStart, selEnd).coerceIn(0, plain.length)
        val max = maxOf(selStart, selEnd).coerceIn(min, plain.length)
        if (max > min) {
            val selected = sliceSpans(spans, min, max)
            if (selected.isEmpty()) return InlineFormatState()
            val commonColor = selected.map { it.color }.distinct().singleOrNull()
            val commonBg = selected.map { it.bg }.distinct().singleOrNull()
            return InlineFormatState(
                bold = selected.all { it.bold == true },
                italic = selected.all { it.italic == true },
                underline = selected.all { it.underline == true },
                strikethrough = selected.all { it.strikethrough == true },
                color = commonColor,
                bg = commonBg
            )
        }
        val probeIndex = if (min > 0) min - 1 else 0
        val sp = spanAt(spans, probeIndex) ?: return InlineFormatState()
        return InlineFormatState(
            bold = sp.bold == true,
            italic = sp.italic == true,
            underline = sp.underline == true,
            strikethrough = sp.strikethrough == true,
            color = sp.color,
            bg = sp.bg
        )
    }

    fun toAnnotatedString(
        body: String,
        spans: List<BodySpan>?,
        isBold: Boolean = false,
        isItalic: Boolean = false,
        isUnderline: Boolean = false,
        isStrikethrough: Boolean = false,
        defaultTextColor: Color = Color.Black
    ): AnnotatedString {
        val joinedSpans = spans?.joinToString("") { it.text }
        val effectiveSpans = if (!spans.isNullOrEmpty() && joinedSpans == body) {
            spans
        } else {
            listOf(BodySpan(body))
        }

        return buildAnnotatedString {
            for (sp in effectiveSpans) {
                val explicitFgColor = parseHexColor(sp.color)
                val bgColor = parseHexColor(sp.bg) ?: Color.Unspecified
                val fgColor = resolveReadableTextColor(
                    explicitFgColor = explicitFgColor,
                    defaultTextColor = defaultTextColor,
                    bgColor = bgColor
                )
                val spanBold = (sp.bold == true) || isBold
                val spanItalic = (sp.italic == true) || isItalic
                val spanUnderline = (sp.underline == true) || isUnderline
                val spanStrikethrough = (sp.strikethrough == true) || isStrikethrough
                val decorations = buildList {
                    if (spanUnderline) add(TextDecoration.Underline)
                    if (spanStrikethrough) add(TextDecoration.LineThrough)
                }
                val spanDecoration = when {
                    decorations.isEmpty() -> null
                    decorations.size == 1 -> decorations.first()
                    else -> TextDecoration.combine(decorations)
                }
                pushStyle(
                    SpanStyle(
                        color = fgColor,
                        background = bgColor,
                        fontWeight = if (spanBold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (spanItalic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = spanDecoration
                    )
                )
                append(sp.text)
                pop()
            }
        }
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val lumA = a.luminance()
        val lumB = b.luminance()
        val lighter = maxOf(lumA, lumB)
        val darker = minOf(lumA, lumB)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun resolveReadableTextColor(
        explicitFgColor: Color?,
        defaultTextColor: Color,
        bgColor: Color
    ): Color {
        val candidate = explicitFgColor ?: defaultTextColor
        if (bgColor == Color.Unspecified || bgColor.alpha <= 0.1f) {
            return candidate
        }
        val minContrast = if (explicitFgColor == null) 4.5f else 2.5f
        if (contrastRatio(candidate, bgColor) >= minContrast) {
            return candidate
        }
        val darkInk = Color(0xFF1C1C1E)
        val lightInk = Color.White
        return if (contrastRatio(darkInk, bgColor) >= contrastRatio(lightInk, bgColor)) {
            darkInk
        } else {
            lightInk
        }
    }

    fun parseHexColor(hex: String?): Color? {
        if (hex.isNullOrBlank()) return null
        return runCatching {
            val clean = hex.removePrefix("#")
            val argb = when (clean.length) {
                6 -> (0xFF000000L or clean.toLong(16)).toInt()
                8 -> clean.toLong(16).toInt()
                else -> return null
            }
            Color(argb)
        }.getOrNull()
    }

    fun mixWithWhite(hex: String, amount: Float): Color? =
        mixWithColor(hex, Color.White, amount)

    fun mixWithColor(hex: String, target: Color, amount: Float): Color? {
        val base = parseHexColor(hex) ?: return null
        val r = base.red + (target.red - base.red) * amount
        val g = base.green + (target.green - base.green) * amount
        val b = base.blue + (target.blue - base.blue) * amount
        return Color(r, g, b, 1f)
    }

    fun mixForTheme(
        hex: String,
        isDark: Boolean,
        lightWhiteAmount: Float = 0.72f,
        darkBaseAmount: Float = 0.76f
    ): Color? {
        return if (isDark) {
            mixWithColor(hex, Color(0xFF1C1C1E), darkBaseAmount)
        } else {
            mixWithWhite(hex, lightWhiteAmount)
        }
    }
}
