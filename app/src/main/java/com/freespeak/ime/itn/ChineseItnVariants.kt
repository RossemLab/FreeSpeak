package com.freespeak.ime.itn

/** Adapts written Cantonese and traditional numeral spellings to the bundled WeText grammar. */
internal object ChineseItnVariants {
    private val spellings = mapOf(
        '兩' to "两", '萬' to "万", '億' to "亿", '點' to "点", '負' to "负", '號' to "号",
        '貳' to "贰", '參' to "叁", '陸' to "陆", '〇' to "零",
        '廿' to "二十", '卅' to "三十", '卌' to "四十",
    )
    private val digits = "零〇一二两兩三四五六七八九壹贰貳叁參肆伍陆陸柒捌玖"
    private val integer = "[${digits}十百千万萬亿億兆廿卅卌]+"
    private val number = "[負负]?$integer(?:[點点][$digits]+)?"
    private val money = Regex("($number|[0-9]+(?:\\.[0-9]+)?)蚊(?:([${digits}0-9])(毫子?)?(?![${digits}十百千万萬亿億兆0-9]))?")
    private val percent = Regex("($number|[0-9]+(?:\\.[0-9]+)?)巴仙")
    private val protected = "廿四(?:味|孝|[節节][氣气]|史)|卅六[計计]|[廿卅卌][幾几]|(?<![${digits}十百千万萬亿億兆])萬一"
    private val date = "(?:${integer}年)?${integer}月$integer[日號号]"
    private val time = "$integer[點点](?:半|${integer}分(?:${integer}秒)?)"
    private val fraction = "(?:${integer}分之|百分之)$number"
    private val spans = Regex("$protected|${money.pattern}|${percent.pattern}|$date|$time|$fraction|$number")
    private val protectedSpan = Regex(protected)
    private val writtenNumber = Regex("[+±-]?[0-9]+(?:\\.[0-9]+)?")
    private val formattedSpan = Regex("[-+±0-9:/.,%~万萬亿億兆 ]+")

    fun normalize(text: String, rewrite: (String) -> String): String {
        var start = 0
        return buildString(text.length) {
            for (match in spans.findAll(text)) {
                val span = match.value
                val replacement = when {
                    protectedSpan.matches(span) -> span
                    '蚊' in span -> formatMoney(span, rewrite)
                    span.endsWith("巴仙") -> formatNumber(span.dropLast(2), rewrite)?.plus('%')
                    span.any { it in spellings } -> formatVariant(span, rewrite)
                    else -> continue
                }
                if (match.range.first > start) append(rewritePreservingWhitespace(text.substring(start, match.range.first), rewrite))
                append(replacement ?: span)
                start = match.range.last + 1
            }
            if (start < text.length) append(rewritePreservingWhitespace(text.substring(start), rewrite))
        }
    }

    private fun rewritePreservingWhitespace(text: String, rewrite: (String) -> String): String {
        val start = text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) return text
        val end = text.indexOfLast { !it.isWhitespace() } + 1
        return text.substring(0, start) + rewrite(text.substring(start, end)) + text.substring(end)
    }

    private fun formatMoney(span: String, rewrite: (String) -> String): String? {
        val match = money.matchEntire(span) ?: return null
        val (amount, tenths, unit) = match.destructured
        val whole = formatNumber(amount, rewrite) ?: return null
        val fraction = if (tenths.isEmpty()) "" else (formatNumber(tenths, rewrite) ?: return null) + unit
        return "${whole}蚊$fraction"
    }

    private fun formatNumber(text: String, rewrite: (String) -> String): String? {
        if (writtenNumber.matches(text)) return text
        val canonical = canonicalize(text)
        // WeText leaves isolated single digits as words; explicit currency and percent units
        // make these single digits unambiguous.
        return when (canonical) {
            "零" -> "0"
            "一", "壹" -> "1"
            "二", "两", "贰" -> "2"
            "三", "叁" -> "3"
            "四", "肆" -> "4"
            "五", "伍" -> "5"
            "六", "陆" -> "6"
            "七", "柒" -> "7"
            "八", "捌" -> "8"
            "九", "玖" -> "9"
            else -> rewrite(canonical).takeIf(writtenNumber::matches)
        }
    }

    private fun formatVariant(span: String, rewrite: (String) -> String): String? {
        val written = rewrite(canonicalize(span))
        if (!formattedSpan.matches(written) || written.none { it in '0'..'9' }) return null
        return buildString(written.length) {
            for (char in written) {
                append(when {
                    char == '万' && '萬' in span -> '萬'
                    char == '亿' && '億' in span -> '億'
                    else -> char
                })
            }
        }
    }

    private fun canonicalize(text: String): String = buildString(text.length) {
        for (char in text) append(spellings[char] ?: char.toString())
    }
}
