package com.freespeak.ime.text

import com.ibm.icu.text.RuleBasedNumberFormat
import com.ibm.icu.util.ULocale
import java.text.Normalizer
import java.text.ParsePosition
import java.util.Locale

/** Recognizes consecutive, explicitly delimited list markers in one dictation. */
internal object NumberedListFormatter {
    private const val HORIZONTAL = """[\t\p{Zs}]"""
    private const val LINE_BREAK = """[\r\n\u2028\u2029]"""
    private const val LOCAL_STOPS = "。｡！？؟۔।॥։።፧"
    private const val CLOSING_QUOTES = """[”’」』"')\]]"""
    private const val SENTENCE_STOP = """(?:[$LOCAL_STOPS]+|[.!?]+(?=[\s\p{Z}]|$CLOSING_QUOTES|$))$CLOSING_QUOTES*"""
    private val sentenceEnd = Regex("""($SENTENCE_STOP)|$LINE_BREAK""")
    private val itemMarker = Regex(
        // Match at the beginning of the dictation, line or sentence, never after a comma.
        """(?:\A|(?<=$LINE_BREAK)|(?<=[$LOCAL_STOPS]$CLOSING_QUOTES{0,3})|(?<=[.!?]$CLOSING_QUOTES{0,3})(?=$HORIZONTAL))""" +
            """$HORIZONTAL*+([\p{L}\p{Nd}][\p{L}\p{M}\p{Nd}\p{Zs}\t'’\-\u00ad\u200c\u200dºª]{0,63}?)""" +
            """([,，、､:：،.．。)）])$HORIZONTAL*+""",
    )
    private val adjacentItems = Regex("""$HORIZONTAL*(?:\r\n|$LINE_BREAK)?$HORIZONTAL*""")
    private val horizontalSpace = Regex("""$HORIZONTAL+""")
    private val decimalDigits = Regex("""\p{Nd}+""")
    private val numericSeparators = ".,，．،:："

    private data class Item(
        val start: Int,
        val bodyStart: Int,
        val end: Int,
        val number: Int,
    )

    fun format(
        text: String,
        language: String?,
        preferredLanguages: Set<String> = emptySet(),
        formatProse: (String) -> String = { it },
    ): String {
        val markers = itemMarker.findAll(text).toList()
        if (markers.size < 2) return formatProse(text)

        val spellouts by lazy { Spellouts(language, preferredLanguages) }
        val items = markers.mapNotNull { marker ->
            val rawLabel = marker.groupValues[1]
            val label = rawLabel.trimEnd()
            val separator = marker.groupValues[2].single()
            val bodyStart = marker.range.last + 1
            val next = text.codePointAtOrNull(bodyStart) ?: return@mapNotNull null
            if (Character.isDigit(next) && separator in numericSeparators && text[bodyStart - 1] == separator) {
                return@mapNotNull null // A decimal, thousands separator or time.
            }
            if (label != rawLabel && label.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }) {
                return@mapNotNull null // Chinese markers must be immediately followed by punctuation.
            }

            val number = readDigits(label.removePrefix("第")) ?: spellouts.read(label) ?: return@mapNotNull null
            val stop = sentenceEnd.find(text, bodyStart)
            if (stop?.range?.first == bodyStart) return@mapNotNull null
            val end = when {
                stop == null -> text.length
                stop.groups[1] != null -> stop.range.last + 1
                else -> stop.range.first
            }
            Item(marker.range.first, bodyStart, end, number)
        }

        val lists = mutableListOf<List<Item>>()
        var start = 0
        while (start < items.size) {
            var end = start + 1
            while (end < items.size && items[end].number != 1 && items[end].start >= items[end - 1].end &&
                adjacentItems.matches(text.substring(items[end - 1].end, items[end].start))
            ) {
                end++
            }
            val block = items.subList(start, end)
            if (block.size >= 2 && block.withIndex().all { (index, item) -> item.number == index + 1 }) {
                lists.add(block)
            }
            start = end
        }
        if (lists.isEmpty()) return formatProse(text)

        return buildString(text.length) {
            var cursor = 0
            for (list in lists) {
                if (cursor < list.first().start) append(formatProse(text.substring(cursor, list.first().start)))
                if (isNotEmpty() && !last().isLineBreak()) append('\n')
                list.forEachIndexed { index, item ->
                    if (index > 0) append('\n')
                    append(item.number).append(". ")
                    append(formatProse(text.substring(item.bodyStart, item.end).trimEnd()))
                }
                cursor = list.last().end
                while (cursor < text.length && text[cursor].isWhitespace() && !text[cursor].isLineBreak()) cursor++
                if (cursor < text.length && !text[cursor].isLineBreak()) append('\n')
            }
            if (cursor < text.length) append(formatProse(text.substring(cursor)))
        }
    }

    private fun readDigits(label: String): Int? {
        if (!decimalDigits.matches(label)) return null
        return buildString(label.length) {
            label.codePoints().forEach { append(Character.digit(it, 10)) }
        }.toIntOrNull()?.takeIf { it > 0 }
    }

    private class Spellouts(language: String?, preferredLanguages: Set<String>) {
        private val locales = (listOfNotNull(language) + preferredLanguages + listOf("en", "zh", "zh-Hant", "yue"))
            .map { ULocale.forLanguageTag(it.replace('_', '-')) }
            .filter { it.language.isNotEmpty() && it.language != "auto" }
            .distinct()
        private val readers = mutableMapOf<ULocale, RuleBasedNumberFormat?>()
        private val numbers = mutableMapOf<String, Int?>()

        fun read(label: String): Int? {
            val normalized = horizontalSpace.replace(Normalizer.normalize(label, Normalizer.Form.NFC), " ")
                .lowercase(Locale.ROOT)
            if (normalized in numbers) return numbers[normalized]
            val number = locales.firstNotNullOfOrNull { locale ->
                val reader = readers.getOrPut(locale) {
                    RuleBasedNumberFormat(locale, RuleBasedNumberFormat.SPELLOUT).takeIf {
                        // ICU falls back to root for languages without spellout rules.
                        it.getLocale(ULocale.VALID_LOCALE).language == locale.language
                    }
                } ?: return@firstNotNullOfOrNull null
                val position = ParsePosition(0)
                val value = reader.parse(normalized, position).toDouble()
                value.toInt().takeIf { position.index == normalized.length && it > 0 && it.toDouble() == value }
            }
            numbers[normalized] = number
            return number
        }
    }

    private fun String.codePointAtOrNull(index: Int): Int? = if (index < length) codePointAt(index) else null

    private fun Char.isLineBreak(): Boolean = this == '\r' || this == '\n' || this == '\u2028' || this == '\u2029'
}
