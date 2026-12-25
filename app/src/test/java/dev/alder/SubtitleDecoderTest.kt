package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleDecoderTest {
    @Test fun stripsSubencodingSegmentAndExtractsSenc() {
        val (raw, hint) = SubtitleDecoder.rawSubtitleUrl(
            "https://subs5.strem.io/en/download/subencoding-stremio-utf8/src-api/file/1956021262",
        )
        assertEquals("https://subs5.strem.io/en/download/src-api/file/1956021262", raw)
        assertEquals(null, hint)

        val (raw2, hint2) = SubtitleDecoder.rawSubtitleUrl(
            "https://subs5.strem.io/en/download/subencoding-stremio-utf8/src-api/file/1953518321?senc=cp1250",
        )
        assertEquals("https://subs5.strem.io/en/download/src-api/file/1953518321?senc=cp1250", raw2)
        assertEquals("cp1250", hint2)
    }

    @Test fun decodesKoreanCp949UnhintedAndWithBomTrap() {
        val cp949 = byteArrayOf(0xBE.toByte(), 0xC8.toByte(), 0xB3.toByte(), 0xE7.toByte())
        assertEquals("안녕", SubtitleDecoder.decode(cp949))
        assertEquals("안녕", SubtitleDecoder.decode(cp949, "ko"))

        val bomTrap = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + cp949
        assertEquals("안녕", SubtitleDecoder.decode(bomTrap, "ko"))
    }

    @Test fun decodesWorldLanguageLegacyCodePages() {
        // Polish CP1250: złoty
        assertEquals("złoty", SubtitleDecoder.decode("złoty".toByteArray(Charset.forName("windows-1250")), "pl"))
        // Russian CP1251: Привет
        assertEquals("Привет", SubtitleDecoder.decode("Привет".toByteArray(Charset.forName("windows-1251")), "ru"))
        // Japanese Shift_JIS: こんにちは
        assertEquals("こんにちは", SubtitleDecoder.decode("こんにちは".toByteArray(Charset.forName("windows-31j")), "ja"))
        // Chinese GBK: 你好世界
        assertEquals("你好世界", SubtitleDecoder.decode("你好世界".toByteArray(Charset.forName("GBK")), "zh"))
        // Hebrew CP1255: שלום
        assertEquals("שלום", SubtitleDecoder.decode("שלום".toByteArray(Charset.forName("windows-1255")), "he"))
        // Arabic CP1256: مرحبا
        assertEquals("مرحبا", SubtitleDecoder.decode("مرحبا".toByteArray(Charset.forName("windows-1256")), "ar"))
        // Turkish CP1254: ğışçöü
        assertEquals("ğışçöü", SubtitleDecoder.decode("ğışçöü".toByteArray(Charset.forName("windows-1254")), "tr"))
    }

    @Test fun repairsLatin1DoubleEncodedMojibake() {
        val orig = "Привет мир, это тест субтитров"
        val mojibake = String(orig.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(orig, SubtitleDecoder.decode(mojibake.toByteArray(Charsets.UTF_8), "ru"))
    }

    @Test fun flagsCorruptedFffdText() {
        assertTrue(SubtitleDecoder.looksCorrupted("ψل by Ŭ\uFFFD\uFFFD\uFFFD jinubeck@naver.com", "ko"))
        assertFalse(SubtitleDecoder.looksCorrupted("밴쉬 지난 이야기 피드백은 jinubeck@naver.com", "ko"))
    }
}
