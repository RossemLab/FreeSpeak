package com.freespeak.ime.text

import org.junit.Assert.assertEquals
import org.junit.Test

class NumberSpacingTest {
    @Test fun separatesNumbersFromWordsAcrossScripts() {
        assertEquals("共有 250 人，完成率 68%。", NumberSpacing.format("共有250人，完成率68%。"))
        assertEquals("買咗 25 個，共 15 蚊 8 毫。", NumberSpacing.format("買咗25個，共15蚊8毫。"))
        assertEquals(
            "箱は 3 個、дано 2 места، عدد ٣ عناصر",
            NumberSpacing.format("箱は3個、дано2места، عدد٣عناصر"),
        )
        assertEquals(
            "There are 35 students and 10 kg of rice.",
            NumberSpacing.format("There are  35students and 10kg of rice."),
        )
        assertEquals("𠀀 ５ 個", NumberSpacing.format("𠀀５個"))
        assertEquals("Cafe\u0301 2 places", NumberSpacing.format("Cafe\u03012places"))
    }

    @Test fun preservesPunctuationAndNumericNotation() {
        assertEquals(
            "費用 $12.50，溫度 −3.5 度；下午 2:30 見。比例 1/2。",
            NumberSpacing.format("費用$12.50，溫度−3.5度；下午2:30見。比例1/2。"),
        )
        assertEquals(
            "排第 21st 位，指數 1e-3，時間 2026-12-23T15:30:00Z。",
            NumberSpacing.format("排第21st位，指數1e-3，時間2026-12-23T15:30:00Z。"),
        )
        assertEquals("（12.5%）、[1,234.56]、100–200", NumberSpacing.format("（12.5%）、[1,234.56]、100–200"))
        assertEquals(
            "温度 －３．５ 度、０５／２８ の午後 ２：３０",
            NumberSpacing.format("温度－３．５度、０５／２８の午後２：３０"),
        )
        assertEquals("السعر ١٢٫٥ دولار", NumberSpacing.format("السعر١٢٫٥دولار"))
        assertEquals("COVID-19, temperature −3 degrees", NumberSpacing.format("COVID-19, temperature−3degrees"))
    }

    @Test fun preservesLinksLineBreaksAndOtherWhitespace() {
        val text = "Visit https://example.com/v2 or mail test2@example.com.\n有  2\t 人  \n3個\n"
        val expected = "Visit https://example.com/v2 or mail test2@example.com.\n有 2 人  \n3 個\n"
        assertEquals(expected, NumberSpacing.format(text))
        assertEquals(expected, NumberSpacing.format(expected))
    }
}
