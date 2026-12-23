package com.freespeak.ime.text

/** Normalizes word spacing at numeric and mixed-script boundaries in transcriptions. */
internal object TranscriptionSpacing {
    private const val DIGITS = """\p{Nd}+"""
    // An ASCII hyphen after a Latin letter can join a compound such as COVID-19.
    private const val SIGN = """(?:[+−±＋－]|(?<!\p{sc=Latin})-)"""
    private const val CURRENCY = """\p{Sc}"""
    private const val ORDINAL = """(?i:st|nd|rd|th)(?!\p{sc=Latin})|[ªº]"""
    private const val EXPONENT = """[Ee][+\-−]?$DIGITS"""
    private const val NUMBER_BODY = """(?:$DIGITS(?:[.,:/\-٫٬．：／－]$DIGITS)*|[.٫．]$DIGITS)"""
    private const val ISO_TIMESTAMP = """[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(?::[0-9]{2}(?:\.[0-9]+)?)?(?:Z|[+\-][0-9]{2}:[0-9]{2})?"""
    private const val NUMBER = """(?:$SIGN$CURRENCY?|$CURRENCY$SIGN?)?$NUMBER_BODY(?:$EXPONENT|$ORDINAL)?[%％٪‰‱\p{Sc}]?"""

    // Keep links and email addresses intact, including internationalized hosts, paths and names.
    private const val URL = """(?i:https?://|www\.)[^\p{Z}\p{Cc}<>"“”‘’、。，；！？（）【】《》]+"""
    private const val EMAIL_PART = """[\p{L}\p{M}\p{Nd}._%+\-]"""
    private const val EMAIL = """(?<!$EMAIL_PART)$EMAIL_PART+@[\p{L}\p{M}\p{Nd}.\-]+\.[\p{L}\p{M}]{2,}"""
    private val spans = Regex("""$URL|$EMAIL|($ISO_TIMESTAMP|$NUMBER)""")

    private enum class ScriptGroup { EAST_OR_SOUTHEAST_ASIAN, OTHER }

    fun format(text: String): String {
        var copiedUntil = 0
        return buildString(text.length) {
            for (match in spans.findAll(text)) {
                val start = match.range.first
                val end = match.range.last + 1
                if (match.groups[1] == null) {
                    appendMixedScriptText(text, copiedUntil, start)
                    append(text, start, end)
                    copiedUntil = end
                    continue
                }

                var before = start
                var after = end
                while (before > copiedUntil && text[before - 1].code.isHorizontalSpace()) before--
                while (after < text.length && text[after].code.isHorizontalSpace()) after++
                val spaceBefore = before > copiedUntil && text.codePointBefore(before).let {
                    Character.isLetter(it) || it.isCombiningMark()
                }
                val spaceAfter = after < text.length && Character.isLetter(text.codePointAt(after))

                appendMixedScriptText(text, copiedUntil, if (spaceBefore) before else start)
                if (spaceBefore) append(' ')
                append(text, start, end)
                if (spaceAfter) append(' ')
                copiedUntil = if (spaceAfter) after else end
            }
            appendMixedScriptText(text, copiedUntil, text.length)
        }
    }

    private fun StringBuilder.appendMixedScriptText(text: String, start: Int, end: Int) {
        var previousGroup: ScriptGroup? = null
        var previousLetterEnd = start
        var copiedUntil = start
        var index = start
        while (index < end) {
            val codePoint = text.codePointAt(index)
            val next = index + Character.charCount(codePoint)
            when {
                Character.isLetter(codePoint) -> {
                    val group = codePoint.scriptGroup()
                    if (group != null && previousGroup != null && group != previousGroup) {
                        append(text, copiedUntil, previousLetterEnd)
                        append(' ')
                        copiedUntil = index
                    }
                    previousGroup = group
                    previousLetterEnd = next
                }
                index == previousLetterEnd && codePoint.extendsLetter() -> previousLetterEnd = next
                !codePoint.isHorizontalSpace() -> previousGroup = null
            }
            index = next
        }
        append(text, copiedUntil, end)
    }

    private fun Int.scriptGroup(): ScriptGroup? {
        // These Japanese kana modifiers are shared by scripts in Unicode.
        if (this == 0x30FC || this == 0xFF70 || this in 0xFF9E..0xFF9F) {
            return ScriptGroup.EAST_OR_SOUTHEAST_ASIAN
        }
        return when (Character.UnicodeScript.of(this)) {
            Character.UnicodeScript.HAN,
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HANGUL,
            Character.UnicodeScript.THAI,
            Character.UnicodeScript.LAO,
            Character.UnicodeScript.KHMER,
            Character.UnicodeScript.MYANMAR -> ScriptGroup.EAST_OR_SOUTHEAST_ASIAN
            Character.UnicodeScript.COMMON,
            Character.UnicodeScript.INHERITED,
            Character.UnicodeScript.UNKNOWN -> null
            else -> ScriptGroup.OTHER
        }
    }

    private fun Int.isHorizontalSpace(): Boolean =
        this == '\t'.code || Character.getType(this) == Character.SPACE_SEPARATOR.toInt()

    private fun Int.extendsLetter(): Boolean = this == 0x200C || this == 0x200D || isCombiningMark()

    private fun Int.isCombiningMark(): Boolean = when (Character.getType(this)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }
}
