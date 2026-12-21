package dev.alder

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 100% transparent pass-through AudioProcessor that computes 100ms RMS energy (dBFS)
 * when live Audio-VAD subtitle auto-sync is active (videos without embedded text subtitles).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class SpeechVadAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var onRmsWindow: ((rmsDb: Double) -> Unit)? = null

    private var sampleRate = 48_000
    private var channels = 2
    private var accumSq = 0.0
    private var accumCount = 0L
    private var windowSamples = 4_800L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        windowSamples = (sampleRate / 10L).coerceAtLeast(800L) * channels
        accumSq = 0.0
        accumCount = 0L
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - pos
        if (size <= 0) return

        if (enabled && onRmsWindow != null) {
            var i = pos
            while (i + 1 < limit) {
                val lo = inputBuffer.get(i).toInt() and 0xFF
                val hi = inputBuffer.get(i + 1).toInt()
                val sample = ((hi shl 8) or lo).toDouble() / 32768.0
                accumSq += sample * sample
                accumCount++
                if (accumCount >= windowSamples) {
                    val rms = sqrt(accumSq / accumCount.toDouble())
                    val db = if (rms > 1e-6) 20.0 * log10(rms) else -80.0
                    accumSq = 0.0
                    accumCount = 0L
                    onRmsWindow?.invoke(db)
                }
                i += 2
            }
        }

        // Bit-identical pass-through
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onFlush() {
        accumSq = 0.0
        accumCount = 0L
    }
}
