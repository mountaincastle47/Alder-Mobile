package dev.alder

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 100% transparent pass-through AudioProcessor that computes 50ms (20Hz) speech-band (300Hz–3400Hz)
 * dialogue-isolated RMS energy (dBFS) when live Audio-VAD subtitle auto-sync is active.
 * Emits monotonic elapsed audio time `(windowIndex * 50ms)` to eliminate UI-thread polling jitter.
 * On 5.1/7.1 surround tracks it isolates the center (FC) channel against FL/FR music/effects;
 * on stereo tracks it uses Mid-Side suppression. The output audio buffer is bit-identical.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class SpeechVadAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var onRmsWindow: ((elapsedAudioMs: Long, rmsDb: Double) -> Unit)? = null

    private var sampleRate = 48_000
    private var channels = 2
    private var accumSq = 0.0
    private var accumCount = 0L
    private var windowFrames = 2_400L
    private var windowIndex = 0L

    // Zero-allocation 2nd-order biquad cascade (HPF 300Hz + LPF 3400Hz) for speech band
    private var hpB0 = 1.0; private var hpB1 = 0.0; private var hpB2 = 0.0; private var hpA1 = 0.0; private var hpA2 = 0.0
    private var hpX1 = 0.0; private var hpX2 = 0.0; private var hpY1 = 0.0; private var hpY2 = 0.0

    private var lpB0 = 1.0; private var lpB1 = 0.0; private var lpB2 = 0.0; private var lpA1 = 0.0; private var lpA2 = 0.0
    private var lpX1 = 0.0; private var lpX2 = 0.0; private var lpY1 = 0.0; private var lpY2 = 0.0

    private fun computeFilters(sr: Int) {
        val q = 0.7071067811865476
        val hpFreq = 300.0.coerceAtMost(sr * 0.25)
        val hpW0 = 2.0 * PI * hpFreq / sr
        val hpCos = cos(hpW0)
        val hpAlpha = sin(hpW0) / (2.0 * q)
        val hpA0 = 1.0 + hpAlpha
        hpB0 = ((1.0 + hpCos) / 2.0) / hpA0
        hpB1 = (-(1.0 + hpCos)) / hpA0
        hpB2 = hpB0
        hpA1 = (-2.0 * hpCos) / hpA0
        hpA2 = (1.0 - hpAlpha) / hpA0

        val lpFreq = 3400.0.coerceAtMost(sr * 0.42)
        val lpW0 = 2.0 * PI * lpFreq / sr
        val lpCos = cos(lpW0)
        val lpAlpha = sin(lpW0) / (2.0 * q)
        val lpA0 = 1.0 + lpAlpha
        lpB0 = ((1.0 - lpCos) / 2.0) / lpA0
        lpB1 = (1.0 - lpCos) / lpA0
        lpB2 = lpB0
        lpA1 = (-2.0 * lpCos) / lpA0
        lpA2 = (1.0 - lpAlpha) / lpA0
    }

    private fun resetFilterState() {
        hpX1 = 0.0; hpX2 = 0.0; hpY1 = 0.0; hpY2 = 0.0
        lpX1 = 0.0; lpX2 = 0.0; lpY1 = 0.0; lpY2 = 0.0
    }

    private fun bandpass(x: Double): Double {
        val hp = hpB0 * x + hpB1 * hpX1 + hpB2 * hpX2 - hpA1 * hpY1 - hpA2 * hpY2
        hpX2 = hpX1; hpX1 = x; hpY2 = hpY1; hpY1 = hp
        val lp = lpB0 * hp + lpB1 * lpX1 + lpB2 * lpX2 - lpA1 * lpY1 - lpA2 * lpY2
        lpX2 = lpX1; lpX1 = hp; lpY2 = lpY1; lpY1 = lp
        return lp
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        windowFrames = (sampleRate / 20L).coerceAtLeast(400L)
        computeFilters(sampleRate)
        resetFilterState()
        accumSq = 0.0
        accumCount = 0L
        windowIndex = 0L
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        val size = limit - pos
        if (size <= 0) return

        val cb = onRmsWindow
        if (enabled && cb != null) {
            val frameBytes = channels * 2
            var i = pos
            while (i + frameBytes <= limit) {
                val dialogue = when {
                    channels >= 5 -> {
                        val fl = readSample(inputBuffer, i)
                        val fr = readSample(inputBuffer, i + 2)
                        val fc = readSample(inputBuffer, i + 4)
                        val side = 0.5 * (kotlin.math.abs(fl) + kotlin.math.abs(fr))
                        val s = bandpass(fc)
                        val mag = kotlin.math.abs(s) - 0.35 * side
                        if (mag > 0.0) mag else 0.0
                    }
                    channels == 2 -> {
                        val l = readSample(inputBuffer, i)
                        val r = readSample(inputBuffer, i + 2)
                        val mid = bandpass(0.5 * (l + r))
                        val side = 0.5 * kotlin.math.abs(l - r)
                        val mag = kotlin.math.abs(mid) - 0.30 * side
                        if (mag > 0.0) mag else 0.0
                    }
                    else -> {
                        val m = readSample(inputBuffer, i)
                        bandpass(m)
                    }
                }
                accumSq += dialogue * dialogue
                accumCount++
                if (accumCount >= windowFrames) {
                    val rms = sqrt(accumSq / accumCount.toDouble())
                    val db = if (rms > 1e-6) 20.0 * log10(rms) else -80.0
                    val elapsedMs = windowIndex * 50L
                    windowIndex++
                    accumSq = 0.0
                    accumCount = 0L
                    cb(elapsedMs, db)
                }
                i += frameBytes
            }
        }

        // Bit-identical pass-through
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    private fun readSample(buf: ByteBuffer, byteOffset: Int): Double {
        val lo = buf.get(byteOffset).toInt() and 0xFF
        val hi = buf.get(byteOffset + 1).toInt()
        return ((hi shl 8) or lo).toDouble() / 32768.0
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onFlush() {
        accumSq = 0.0
        accumCount = 0L
        windowIndex = 0L
        resetFilterState()
    }
}
