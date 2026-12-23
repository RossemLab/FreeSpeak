package com.freespeak.ime.text

import com.freespeak.ime.data.UserSettings
import com.freespeak.ime.engine.AsrInferenceOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberedListFormatterTest {
    @Test fun formatsChineseCardinalsAndOrdinalsWithoutALanguageHint() {
        val expected = "1. 苹果。\n2. 香蕉。\n3. 橘子。"
        assertEquals(expected, NumberedListFormatter.format("第一，苹果。第二，香蕉。第三，橘子。", null))
        assertEquals(expected, NumberedListFormatter.format(" 一，苹果。二，香蕉。三，橘子。", null))
        assertEquals(expected, NumberedListFormatter.format("一、苹果。二、香蕉。三、橘子。", "zh"))
        assertEquals(expected, NumberedListFormatter.format("第１，苹果。第２，香蕉。第３，橘子。", "zh"))
    }

    @Test fun leavesChineseProseAndNonconsecutiveMarkersAlone() {
        for (text in listOf(
            "第一天去东京。第二天去大阪。第三天去北海道。第四天回家。",
            "第一天，去东京。第二天，去大阪。",
            "今天第一，苹果。明天第二，香蕉。",
            "第一 苹果。第二 香蕉。",
            "一 ，苹果。二 ，香蕉。",
            "一，苹果，二，香蕉。",
            "一，苹果。",
            "一，苹果。二，香蕉。四，橘子。",
        )) {
            assertEquals(text, NumberedListFormatter.format(text, "zh"))
        }
    }

    @Test fun recognizesLocalizedSpellouts() {
        assertEquals("1. Apples.\n2. Bananas.", NumberedListFormatter.format("First, Apples. Second, Bananas.", "en"))
        assertEquals("1. pommes.\n2. bananes.", NumberedListFormatter.format("Premier, pommes. Deuxième, bananes.", "fr"))
        assertEquals("1. manzanas.\n2. plátanos.", NumberedListFormatter.format("Primero, manzanas. Segundo, plátanos.", "es"))
        assertEquals("1. яблоко.\n2. банан.", NumberedListFormatter.format("Первый, яблоко. Второй, банан.", "ru"))
        assertEquals("1. りんご。\n2. バナナ。", NumberedListFormatter.format("第一、りんご。第二、バナナ。", "ja"))
        assertEquals("1. 사과.\n2. 바나나.", NumberedListFormatter.format("첫째, 사과. 둘째, 바나나.", "ko"))
        assertEquals("1. सेब।\n2. केला।", NumberedListFormatter.format("पहला, सेब। दूसरा, केला।", "hi"))
        assertEquals(
            "1. pommes.\n2. bananes.",
            NumberedListFormatter.format("Un, pommes. Deux, bananes.", null, preferredLanguages = setOf("fr")),
        )
    }

    @Test fun acceptsLineBoundariesAndPreservesQuotedSentenceEndings() {
        assertEquals("1. Apples\n2. Bananas", NumberedListFormatter.format("One, Apples\nTwo, Bananas", "en"))
        assertEquals("1. 「蘋果。」\n2. 香蕉。", NumberedListFormatter.format("第一，「蘋果。」第二，香蕉。", "zh"))
    }

    @Test fun recognizesUnicodeDigitsIndependentlyOfLanguageAndLeavesNumericNotationAlone() {
        assertEquals("1. تفاح.\n2. موز.", NumberedListFormatter.format("١، تفاح. ٢، موز.", null))
        assertEquals("1. 苹果。\n2. 香蕉。", NumberedListFormatter.format("１．苹果。２．香蕉。", null))
        val prose = "1.50 is the price. 2.75 is the total.\n1,234 apples. 2,345 bananas.\n1:30 and 2:30."
        assertEquals(prose, NumberedListFormatter.format(prose, "en"))
        val times = "１：３０見面。２：３０離開。"
        assertEquals(times, NumberedListFormatter.format(times, "zh"))
    }

    @Test fun keepsNumberingOutsideExistingProseFormattingAndIsIdempotent() {
        val input = "清單如下。第一，買2部Apple Watch。第二，下午2:30用Zoom。以上。"
        val expected = "清單如下。\n1. 買 2 部 Apple Watch。\n2. 下午 2:30 用 Zoom。\n以上。"
        assertEquals(expected, NumberedListFormatter.format(input, "zh", formatProse = TranscriptionSpacing::format))
        assertEquals(expected, NumberedListFormatter.format(expected, "zh", formatProse = TranscriptionSpacing::format))
    }

    @Test fun enablesListsByDefaultIndependentlyOfSpokenNumberConversion() {
        assertTrue(UserSettings(itnEnabled = false).numberedListsEnabled)
        assertTrue(AsrInferenceOptions(itnEnabled = false).numberedListsEnabled)
    }
}
