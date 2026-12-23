package com.freespeak.ime.text

/** Separates written numbers from neighboring words while keeping numeric notation intact. */
internal object NumberSpacing {
    private const val DIGITS = """\p{Nd}+"""
    // An ASCII hyphen after a Latin letter can join a compound such as COVID-19.
    private const val SIGN = """(?:[+−±＋－]|(?<!\p{sc=Latin})-)"""
    private const val CURRENCY = """\p{Sc}"""
    private const val ORDINAL = """(?i:st|nd|rd|th)(?!\p{sc=Latin})|[ªº]"""
    private const val EXPONENT = """[Ee][+\-−]?$DIGITS"""
    private const val NUMBER_BODY = """(?:$DIGITS(?:[.,:/\-٫٬．：／－]$DIGITS)*|[.٫．]$DIGITS)"""
    private const val ISO_TIMESTAMP = """[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(?::[0-9]{2}(?:\.[0-9]+)?)?(?:Z|[+\-][0-9]{2}:[0-9]{2})?"""
    private const val NUMBER = """(?:$SIGN$CURRENCY?|$CURRENCY$SIGN?)?$NUMBER_BODY(?:$EXPONENT|$ORDINAL)?[%％٪‰‱\p{Sc}]?"""

    // ITN also emits links and email addresses. Their digits are identifiers, not word boundaries.
    private const val URL = """(?i:https?://|www\.)[A-Za-z0-9._~:/?#@!$&'()*+,;=%\[\]\-]+"""
    private const val EMAIL = """(?<![A-Za-z0-9._%+\-])[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"""
    private val spans = Regex("""$URL|$EMAIL|($ISO_TIMESTAMP|$NUMBER)""")

    fun format(text: String): String {
        var copiedUntil = 0
        return buildString(text.length) {
            for (match in spans.findAll(text)) {
                val number = match.groups[1] ?: continue
                val start = number.range.first
                val end = number.range.last + 1
                var before = start
                var after = end
                while (before > copiedUntil && text[before - 1].isHorizontalSpace()) before--
                while (after < text.length && text[after].isHorizontalSpace()) after++
                val spaceBefore = before > copiedUntil && isWord(text.codePointBefore(before))
                val spaceAfter = after < text.length && Character.isLetter(text.codePointAt(after))

                append(text, copiedUntil, if (spaceBefore) before else start)
                if (spaceBefore) append(' ')
                append(text, start, end)
                if (spaceAfter) append(' ')
                copiedUntil = if (spaceAfter) after else end
            }
            append(text, copiedUntil, text.length)
        }
    }

    private fun Char.isHorizontalSpace(): Boolean =
        this == '\t' || Character.getType(this) == Character.SPACE_SEPARATOR.toInt()

    private fun isWord(codePoint: Int): Boolean = Character.isLetter(codePoint) || when (Character.getType(codePoint)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }
}
