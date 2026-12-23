package com.freespeak.ime.ui

import com.freespeak.ime.model.BuiltinModelCatalog
import com.freespeak.ime.model.EngineType
import com.freespeak.ime.model.ManagedModelItem
import com.freespeak.ime.model.ModelInstallState
import com.freespeak.ime.model.ModelManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.util.Locale

class OnboardingRecommendationsTest {

    private val builtinItems: List<ManagedModelItem> = BuiltinModelCatalog.models.map {
        ManagedModelItem(manifest = it, state = ModelInstallState.NotInstalled, modelDir = File("."))
    }

    @Test
    fun systemLanguageIsPinnedAtTop() {
        val zhFirst = onboardingLanguageCodes(builtinItems, systemCode = "zh", uiLocale = Locale.SIMPLIFIED_CHINESE)
        assertEquals("zh", zhFirst.first())

        val jaFirst = onboardingLanguageCodes(builtinItems, systemCode = "ja", uiLocale = Locale.JAPANESE)
        assertEquals("ja", jaFirst.first())
    }

    @Test
    fun picksFastestSmallestAndLargestForChinese() {
        val picks = pickOnboardingModels(builtinItems, "zh")
        assertEquals("sense-voice-small-int8", picks.speedPick?.manifest?.id)
        assertEquals("fun-asr-mlt-nano-int8", picks.accuracyPick?.manifest?.id)
    }

    @Test
    fun picksFastestSmallestAndLargestForEnglish() {
        val picks = pickOnboardingModels(builtinItems, "en")
        assertEquals("parakeet-tdt_ctc-110m-q4_k", picks.speedPick?.manifest?.id)
        assertEquals("canary-1b-v2-int8", picks.accuracyPick?.manifest?.id)
    }

    @Test
    fun singleMatchingModelDoesNotDuplicateAccuracyPick() {
        val onlyOne = listOf(
            ManagedModelItem(
                manifest = ModelManifest(
                    id = "solo-model",
                    name = "Solo",
                    description = "",
                    engineType = EngineType.FUN_ASR_ONNX,
                    sizeBytes = 100_000L,
                    languages = listOf("th"),
                ),
                state = ModelInstallState.NotInstalled,
                modelDir = File("."),
            )
        )
        val picks = pickOnboardingModels(onlyOne, "th")
        assertEquals("solo-model", picks.speedPick?.manifest?.id)
        assertNull(picks.accuracyPick)
    }
}
