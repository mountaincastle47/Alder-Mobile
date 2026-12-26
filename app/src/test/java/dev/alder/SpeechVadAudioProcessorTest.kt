package dev.alder

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class SpeechVadAudioProcessorTest {
    @Test fun passesAudioThroughBitIdenticallyAndIsolatesSpeechBand() {
        val vad = SpeechVadAudioProcessor()
        vad.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        val rmsValues = mutableListOf<Double>()
        vad.enabled = true
        vad.onRmsWindow = { _, db -> rmsValues += db }

        val frames = 9_600 // 200ms -> 2 windows
        val input = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 1000.0 * i / 48_000.0) * 16_000.0).toInt().toShort()
            input.putShort(s)
            input.putShort(s)
        }
        input.flip()
        val orig = ByteArray(input.remaining())
        input.duplicate().get(orig)

        vad.queueInput(input)
        val out = vad.output
        val actual = ByteArray(out.remaining())
        out.get(actual)

        assertTrue("Output PCM must be bit-identical to input", orig.contentEquals(actual))
        assertTrue("Expected at least 1 RMS window", rmsValues.isNotEmpty())
        assertTrue("1kHz speech-band mid tone should have strong energy (> -25 dB), got ${rmsValues.last()}", rmsValues.last() > -25.0)

        // Now verify 50Hz sub-bass is strongly attenuated compared to 1kHz speech band
        val bassRms = mutableListOf<Double>()
        vad.onRmsWindow = { _, db -> bassRms += db }
        val bass = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 50.0 * i / 48_000.0) * 16_000.0).toInt().toShort()
            bass.putShort(s)
            bass.putShort(s)
        }
        bass.flip()
        vad.queueInput(bass)
        assertTrue("50Hz sub-bass must be attenuated below 1kHz tone", bassRms.last() < rmsValues.last() - 12.0)
        assertEquals(rmsValues.size, bassRms.size)
    }
}
