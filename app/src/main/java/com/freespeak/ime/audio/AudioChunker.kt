package com.freespeak.ime.audio

import com.freespeak.ime.model.EngineType
import com.freespeak.ime.model.ModelManifest
import kotlin.math.abs

/**
 * Splits long 16kHz mono PCM recordings into model-safe chunks at natural speech pauses
 * (or lowest-energy valleys when no VAD pause is available) and rejoins per-chunk transcripts.
 */
object AudioChunker {
    const val SAMPLE_RATE = AudioRecorder.SAMPLE_RATE
    const val FRAME_SIZE = VadSilenceFilter.CHUNK_SIZE // 512 samples = 32ms @ 16kHz
    const val MIN_BISECT_SAMPLES = 4 * SAMPLE_RATE

    private const val MIN_CHUNK_FLOOR_SECONDS = 3
    private const val PAUSE_DURATION_CAP_FRAMES = 32 // ~1.024s: strong sentence boundary

    /**
     * Conservative single-pass audio duration limit (in seconds) for [manifest], leaving
     * comfortable headroom for prompt tokens, output generation budget, and mobile RAM.
     */
    fun maxChunkDurationSeconds(manifest: ModelManifest): Int {
        val cfg = manifest.runtimeConfig
        return when (manifest.engineType) {
            EngineType.QWEN3_ASR -> {
                val tightContext = cfg.maxDecoderContext != null && cfg.maxDecoderContext <= 512
                val tightOutput = cfg.maxNewTokens <= 128
                if (tightContext || tightOutput) 20 else 25
            }
            EngineType.FUN_ASR_ONNX -> {
                val isTripleLlm = cfg.encoderFile != null && cfg.decoderFile != null && cfg.embeddingFile != null
                if (isTripleLlm && cfg.maxDecoderContext != null && cfg.maxDecoderContext <= 512) 20 else 30
            }
            EngineType.CANARY_ONNX,
            EngineType.CANARY_GGUF,
            EngineType.PARAKEET_GGUF,
            EngineType.FLUID_TDT,
            -> 30
        }
    }

    fun maxChunkSamples(manifest: ModelManifest): Int =
        maxChunkDurationSeconds(manifest) * SAMPLE_RATE

    /**
     * Splits [samples] into contiguous chunks each at most [maxChunkSamples] long.
     * Returns `listOf(samples)` without copying when [samples] already fits in a single pass.
     */
    fun split(
        samples: FloatArray,
        pauses: List<AudioPause> = emptyList(),
        maxChunkSamples: Int,
        minChunkSamples: Int = defaultMinChunkSamples(maxChunkSamples),
    ): List<FloatArray> {
        require(maxChunkSamples > 0) { "maxChunkSamples must be positive" }
        if (samples.size <= maxChunkSamples) {
            return listOf(samples)
        }

        val effectiveMin = minChunkSamples.coerceIn(1, maxChunkSamples / 2)
        val chunks = ArrayList<FloatArray>((samples.size / maxChunkSamples) + 2)
        var start = 0

        while (start < samples.size) {
            val remaining = samples.size - start
            if (remaining <= maxChunkSamples) {
                chunks.add(samples.copyOfRange(start, samples.size))
                break
            }

            val remainingChunks = (remaining + maxChunkSamples - 1) / maxChunkSamples
            val idealSplit = start + (remaining / remainingChunks)
            val windowStart = start + effectiveMin
            val windowEnd = minOf(start + maxChunkSamples, samples.size - effectiveMin)
                .coerceAtLeast(windowStart)

            val splitIndex = selectBestPause(pauses, windowStart, windowEnd, idealSplit)
                ?: findLowestEnergySplit(samples, windowStart, windowEnd, idealSplit)

            chunks.add(samples.copyOfRange(start, splitIndex))
            start = splitIndex
        }

        return chunks
    }

    /**
     * Splits a single [chunk] into two non-empty halves at the lowest-energy point near its
     * midpoint. Used as a reactive fallback if an unknown/custom model throws
     * `AsrInputTooLongException` on a chunk that was already within the nominal limit.
     */
    fun bisectAtLowestEnergy(
        chunk: FloatArray,
        minHalfSamples: Int = MIN_BISECT_SAMPLES / 2,
    ): Pair<FloatArray, FloatArray>? {
        if (chunk.size < maxOf(MIN_BISECT_SAMPLES, minHalfSamples * 2)) return null
        val ideal = chunk.size / 2
        val halfWindow = maxOf(FRAME_SIZE, chunk.size / 6)
        val windowStart = maxOf(minHalfSamples, ideal - halfWindow)
        val windowEnd = minOf(chunk.size - minHalfSamples, ideal + halfWindow)
            .coerceAtLeast(windowStart)
        val splitIndex = findLowestEnergySplit(chunk, windowStart, windowEnd, ideal)
        if (splitIndex <= 0 || splitIndex >= chunk.size) return null
        return chunk.copyOfRange(0, splitIndex) to chunk.copyOfRange(splitIndex, chunk.size)
    }

    /**
     * Joins per-chunk transcript strings, avoiding extraneous spaces around CJK ideographs,
     * Kana, and CJK/full-width punctuation while inserting a single space for space-delimited
     * scripts (Latin, Cyrillic, Hangul, digits, etc.).
     */
    fun joinTranscripts(parts: List<String>): String {
        val sb = StringBuilder()
        for (raw in parts) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            if (sb.isNotEmpty()) {
                val prev = sb[sb.length - 1]
                val next = part[0]
                if (!prev.isWhitespace() && !next.isWhitespace() && !isCjkNoSpaceChar(prev) && !isCjkNoSpaceChar(next)) {
                    sb.append(' ')
                }
            }
            sb.append(part)
        }
        return sb.toString()
    }

    private fun defaultMinChunkSamples(maxChunkSamples: Int): Int =
        minOf(maxChunkSamples / 2, maxOf(MIN_CHUNK_FLOOR_SECONDS * SAMPLE_RATE, maxChunkSamples / 4))

    private fun selectBestPause(
        pauses: List<AudioPause>,
        windowStart: Int,
        windowEnd: Int,
        idealSplit: Int,
    ): Int? {
        if (pauses.isEmpty()) return null
        val span = maxOf(1, windowEnd - windowStart).toDouble()
        var bestIndex: Int? = null
        var bestScore = Double.NEGATIVE_INFINITY

        for (pause in pauses) {
            val pos = pause.sampleIndex
            if (pos < windowStart || pos > windowEnd) continue
            val durationScore = minOf(pause.originalDurationFrames, PAUSE_DURATION_CAP_FRAMES) /
                PAUSE_DURATION_CAP_FRAMES.toDouble()
            val distancePenalty = abs(pos - idealSplit) / span
            val score = durationScore * 2.0 - distancePenalty * 0.6
            if (score > bestScore) {
                bestScore = score
                bestIndex = pos
            }
        }
        return bestIndex
    }

    private fun findLowestEnergySplit(
        samples: FloatArray,
        windowStart: Int,
        windowEnd: Int,
        idealSplit: Int,
    ): Int {
        if (windowEnd - windowStart < FRAME_SIZE) {
            return idealSplit.coerceIn(windowStart, windowEnd)
        }

        val span = maxOf(1, windowEnd - windowStart).toDouble()
        var bestSplit = idealSplit.coerceIn(windowStart, windowEnd)
        var bestCost = Double.POSITIVE_INFINITY

        var frameStart = windowStart
        while (frameStart + FRAME_SIZE <= windowEnd) {
            var sumSq = 0.0
            val frameEnd = frameStart + FRAME_SIZE
            for (i in frameStart until frameEnd) {
                val s = samples[i].toDouble()
                sumSq += s * s
            }
            val meanSq = sumSq / FRAME_SIZE
            val midpoint = frameStart + FRAME_SIZE / 2
            val distRatio = abs(midpoint - idealSplit) / span
            // Tie-break flat/silent regions gently toward idealSplit without overriding real energy valleys
            val cost = meanSq + distRatio * 1e-6
            if (cost < bestCost) {
                bestCost = cost
                bestSplit = midpoint
            }
            frameStart += FRAME_SIZE
        }

        return bestSplit.coerceIn(windowStart, windowEnd)
    }

    private fun isCjkNoSpaceChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x3000..0x303F || // CJK symbols & punctuation
            code in 0x3040..0x30FF ||    // Hiragana & Katakana
            code in 0x3400..0x4DBF ||    // CJK Unified Ideographs Extension A
            code in 0x4E00..0x9FFF ||    // CJK Unified Ideographs
            code in 0xF900..0xFAFF ||    // CJK Compatibility Ideographs
            code in 0xFF00..0xFFEF       // Fullwidth forms & punctuation
    }
}
