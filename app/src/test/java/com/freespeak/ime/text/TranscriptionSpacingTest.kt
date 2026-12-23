package com.freespeak.ime.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptionSpacingTest {
    @Test fun separatesChineseAndLatinWordsInBothDirections() {
        assertEquals(
            "我用 Apple Watch 記錄運動，也會用 USB-C 充電。",
            TranscriptionSpacing.format("我用Apple Watch記錄運動，也會用　\tUSB-C  充電。"),
        )
        assertEquals("𠀀 Cafe\u0301 店與 ＡＢＣ 公司", TranscriptionSpacing.format("𠀀Cafe\u0301店與ＡＢＣ公司"))
    }

    @Test fun separatesOtherMixedScripts() {
        assertEquals("我正在学 русский", TranscriptionSpacing.format("我正在学русский"))
        assertEquals("新しい iPhone を買った", TranscriptionSpacing.format("新しいiPhoneを買った"))
        assertEquals("スーパー Google", TranscriptionSpacing.format("スーパーGoogle"))
        assertEquals("ｺｰﾋｰ Google", TranscriptionSpacing.format("ｺｰﾋｰGoogle"))
        assertEquals("갤럭시 App 출시", TranscriptionSpacing.format("갤럭시App출시"))
        assertEquals("ใช้ Google แปลภาษา", TranscriptionSpacing.format("ใช้Googleแปลภาษา"))
        assertEquals("词汇 العَرَبِيَّة 漢字", TranscriptionSpacing.format("词汇العَرَبِيَّة漢字"))
    }

    @Test fun preservesPunctuationAndWhitespaceOutsideMixedBoundaries() {
        val text = "漢字（Apple），中文\nApple  Watch\tApp\n今日はカタカナとひらがな。"
        assertEquals(text, TranscriptionSpacing.format(text))
    }

    @Test fun appliesMixedScriptAndNumberSpacingTogether() {
        val text = "買咗2部Apple Watch，下午2:30用Zoom開會。"
        val expected = "買咗 2 部 Apple Watch，下午 2:30 用 Zoom 開會。"
        assertEquals(expected, TranscriptionSpacing.format(text))
        assertEquals(expected, TranscriptionSpacing.format(expected))
    }

    @Test fun separatesNumbersFromWordsAcrossScripts() {
        assertEquals("共有 250 人，完成率 68%。", TranscriptionSpacing.format("共有250人，完成率68%。"))
        assertEquals("買咗 25 個，共 15 蚊 8 毫。", TranscriptionSpacing.format("買咗25個，共15蚊8毫。"))
        assertEquals(
            "箱は 3 個、дано 2 места، عدد ٣ عناصر",
            TranscriptionSpacing.format("箱は3個、дано2места، عدد٣عناصر"),
        )
        assertEquals(
            "There are 35 students and 10 kg of rice.",
            TranscriptionSpacing.format("There are  35students and 10kg of rice."),
        )
        assertEquals("𠀀 ５ 個", TranscriptionSpacing.format("𠀀５個"))
        assertEquals("Cafe\u0301 2 places", TranscriptionSpacing.format("Cafe\u03012places"))
    }

    @Test fun preservesPunctuationAndNumericNotation() {
        assertEquals(
            "費用 $12.50，溫度 −3.5 度；下午 2:30 見。比例 1/2。",
            TranscriptionSpacing.format("費用$12.50，溫度−3.5度；下午2:30見。比例1/2。"),
        )
        assertEquals(
            "排第 21st 位，指數 1e-3，時間 2026-12-23T15:30:00Z。",
            TranscriptionSpacing.format("排第21st位，指數1e-3，時間2026-12-23T15:30:00Z。"),
        )
        assertEquals("（12.5%）、[1,234.56]、100–200", TranscriptionSpacing.format("（12.5%）、[1,234.56]、100–200"))
        assertEquals(
            "温度 －３．５ 度、０５／２８ の午後 ２：３０",
            TranscriptionSpacing.format("温度－３．５度、０５／２８の午後２：３０"),
        )
        assertEquals("السعر ١٢٫٥ دولار", TranscriptionSpacing.format("السعر١٢٫٥دولار"))
        assertEquals("COVID-19, temperature −3 degrees", TranscriptionSpacing.format("COVID-19, temperature−3degrees"))
    }

    @Test fun preservesLinksLineBreaksAndOtherWhitespace() {
        val text = "Visit https://example.com/v2 or mail test2@example.com.\n有  2\t 人  \n3個\n"
        val expected = "Visit https://example.com/v2 or mail test2@example.com.\n有 2 人  \n3 個\n"
        assertEquals(expected, TranscriptionSpacing.format(text))
        assertEquals(expected, TranscriptionSpacing.format(expected))
    }

    @Test fun preservesMixedScriptLinksAndEmails() {
        val text = "官網：https://例子.example/中文App2頁面，信箱：客服2team@例子.example。請用Chrome開啟。"
        val expected = "官網：https://例子.example/中文App2頁面，信箱：客服2team@例子.example。請用 Chrome 開啟。"
        assertEquals(expected, TranscriptionSpacing.format(text))
    }
}
