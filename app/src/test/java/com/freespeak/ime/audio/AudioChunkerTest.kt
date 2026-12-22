package com.freespeak.ime.audio

import com.freespeak.ime.engine.AsrEngine
import com.freespeak.ime.engine.AsrInferenceOptions
import com.freespeak.ime.engine.AsrInputTooLongException
import com.freespeak.ime.engine.AsrTranscriptionResult
import com.freespeak.ime.engine.EngineManager
import com.freespeak.ime.model.BuiltinModelCatalog
import com.freespeak.ime.model.EngineType
import com.freespeak.ime.model.ModelManifest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class AudioChunkerTest {

    private val sr = AudioChunker.SAMPLE_RATE

    @Test
    fun `short audio returns original array without splitting`() {
        val samples = FloatArray(10 * sr) { it.toFloat() }
        val chunks = AudioChunker.split(samples, maxChunkSamples = 20 * sr)
        assertEquals(1, chunks.size)
        assertSame(samples, chunks[0])
    }

    @Test
    fun `prefers longer VAD sentence pause over short breath pause`() {
        val total = 32 * sr
        val samples = FloatArray(total) { i -> (i % 100) / 100f }
        val pauses = listOf(
            AudioPause(sampleIndex = 12 * sr, originalDurationFrames = 4),  // ~128ms brief breath
            AudioPause(sampleIndex = 17 * sr, originalDurationFrames = 35), // ~1.12s sentence break
            AudioPause(sampleIndex = 23 * sr, originalDurationFrames = 5),  // ~160ms brief breath
        )

        val chunks = AudioChunker.split(samples, pauses = pauses, maxChunkSamples = 25 * sr)
        assertEquals(2, chunks.size)
        assertEquals(17 * sr, chunks[0].size)
        assertEquals(15 * sr, chunks[1].size)
        assertLosslessConcat(samples, chunks)
    }

    @Test
    fun `balanced splitting avoids tiny orphan tail chunk`() {
        // 28s audio with 25s max should split near ~14s rather than 25s + 3s
        val total = 28 * sr
        val samples = FloatArray(total) { 0.2f }
        val pauses = listOf(
            AudioPause(sampleIndex = 14 * sr, originalDurationFrames = 20),
            AudioPause(sampleIndex = 24 * sr, originalDurationFrames = 20),
        )

        val chunks = AudioChunker.split(samples, pauses = pauses, maxChunkSamples = 25 * sr)
        assertEquals(2, chunks.size)
        assertEquals(14 * sr, chunks[0].size)
        assertEquals(14 * sr, chunks[1].size)
    }

    @Test
    fun `falls back to lowest energy valley when no VAD pauses are available`() {
        val total = 30 * sr
        val samples = FloatArray(total) { i ->
            (0.4 * sin(2.0 * PI * 300.0 * i / sr)).toFloat()
        }
        // Carve a quiet valley around 16s (512 samples of silence)
        val quietCenter = 16 * sr
        for (i in (quietCenter - 1024) until (quietCenter + 1024)) {
            samples[i] = 0.0001f
        }

        val chunks = AudioChunker.split(samples, pauses = emptyList(), maxChunkSamples = 20 * sr)
        assertEquals(2, chunks.size)
        assertTrue(
            "Expected split near quiet valley at $quietCenter, got ${chunks[0].size}",
            chunks[0].size in (quietCenter - 1024)..(quietCenter + 1024),
        )
        assertTrue(chunks.all { it.size <= 20 * sr })
        assertLosslessConcat(samples, chunks)
    }

    @Test
    fun `multi-minute audio splits cleanly with zero lost samples`() {
        val total = 135 * sr // 2m 15s
        val samples = FloatArray(total) { i -> ((i * 31) % 997) / 1000f }
        val pauses = (1..12).map { idx ->
            AudioPause(sampleIndex = idx * 10 * sr, originalDurationFrames = 18)
        }

        val maxChunk = 20 * sr
        val chunks = AudioChunker.split(samples, pauses = pauses, maxChunkSamples = maxChunk)
        assertTrue("Expected at least 7 chunks, got ${chunks.size}", chunks.size >= 7)
        assertTrue(chunks.all { it.size in 1..maxChunk })
        assertLosslessConcat(samples, chunks)
    }

    @Test
    fun `per-model chunk duration limits match context budgets`() {
        val byId = BuiltinModelCatalog.models.associateBy { it.id }
        assertEquals(20, AudioChunker.maxChunkDurationSeconds(byId.getValue("rumble-2-flash-int8")))
        assertEquals(20, AudioChunker.maxChunkDurationSeconds(byId.getValue("qwen3-asr-0.6b-int8")))
        assertEquals(20, AudioChunker.maxChunkDurationSeconds(byId.getValue("fun-asr-nano-int8")))
        assertEquals(30, AudioChunker.maxChunkDurationSeconds(byId.getValue("fun-asr-mlt-nano-int8")))
        assertEquals(30, AudioChunker.maxChunkDurationSeconds(byId.getValue("sense-voice-small-int8")))
        assertEquals(30, AudioChunker.maxChunkDurationSeconds(byId.getValue("canary-1b-v2-q4_k")))
        assertEquals(30, AudioChunker.maxChunkDurationSeconds(byId.getValue("parakeet-ultra-q4_k")))
        assertEquals(30, AudioChunker.maxChunkDurationSeconds(byId.getValue("fluid-speech-pro-int8")))
    }

    @Test
    fun `joinTranscripts handles CJK, Latin, Korean, Japanese, and mixed scripts`() {
        assertEquals(
            "今天天气很好。我们去公园吧。",
            AudioChunker.joinTranscripts(listOf("今天天气很好。", "我们去公园吧。")),
        )
        assertEquals(
            "Hello world. How are you?",
            AudioChunker.joinTranscripts(listOf("Hello world.", "  ", "How are you?")),
        )
        assertEquals(
            "안녕하세요. 반갑습니다.",
            AudioChunker.joinTranscripts(listOf("안녕하세요.", "반갑습니다.")),
        )
        assertEquals(
            "これはテストです。よろしくお願いします。",
            AudioChunker.joinTranscripts(listOf("これはテストです。", "よろしくお願いします。")),
        )
        assertEquals(
            "我用Android开发应用",
            AudioChunker.joinTranscripts(listOf("我用Android", "开发应用")),
        )
    }

    @Test
    fun `EngineManager transcribeChunks merges multi-chunk results and bisects on AsrInputTooLongException`() = runBlocking {
        val manifest = BuiltinModelCatalog.models.first { it.id == "fun-asr-nano-int8" }
        val hardLimitSamples = 12 * sr // Simulate a custom model whose actual capacity is smaller than 20s
        var callIndex = 0
        val fakeEngine = object : AsrEngine {
            override val engineType: EngineType = EngineType.FUN_ASR_ONNX
            override val isLoaded: Boolean = true
            override suspend fun load(modelDir: File, manifest: ModelManifest, numThreads: Int) = Result.success(Unit)
            override suspend fun transcribe(pcm16k: FloatArray, options: AsrInferenceOptions): Result<AsrTranscriptionResult> {
                if (pcm16k.size > hardLimitSamples) {
                    return Result.failure(AsrInputTooLongException())
                }
                callIndex++
                return Result.success(
                    AsrTranscriptionResult(
                        text = "段$callIndex。",
                        detectedLanguage = "zh",
                        inferenceTimeMs = 100L,
                        outputLimited = callIndex == 2,
                    )
                )
            }
            override fun release() {}
        }

        // 18s fits under nominal 20s limit, so initial split is 1 chunk -> engine rejects (>12s) -> reactive bisect into 2 halves!
        val audio18s = FloatArray(18 * sr) { 0.1f }
        val result = EngineManager.transcribeChunks(
            engine = fakeEngine,
            manifest = manifest,
            pcm16k = audio18s,
            pauses = emptyList(),
            options = AsrInferenceOptions(language = "auto"),
        ).getOrThrow()

        assertEquals("段1。段2。", result.text)
        assertEquals("zh", result.detectedLanguage)
        assertEquals(200L, result.inferenceTimeMs)
        assertTrue(result.outputLimited)
    }

    private fun assertLosslessConcat(original: FloatArray, chunks: List<FloatArray>) {
        assertEquals(original.size, chunks.sumOf { it.size })
        val merged = FloatArray(original.size)
        var pos = 0
        for (c in chunks) {
            System.arraycopy(c, 0, merged, pos, c.size)
            pos += c.size
        }
        assertArrayEquals(original, merged, 0f)
    }
}
