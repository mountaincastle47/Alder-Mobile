package dev.alder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmiConverterTest {
    @Test
    fun convertsSmiCuesAndSkipsNbspClearCues() {
        val smi = """
            <SAMI>
            <HEAD><STYLE TYPE="text/css">P { margin-left: 8pt; }</STYLE></HEAD>
            <BODY>
            <SYNC Start=1000><P Class=KRCC>
            Hello<br>World &amp; Friends!
            <SYNC Start=3500><P Class=KRCC>&nbsp;
            <SYNC Start=5000><P Class="KRCC"><i>Second cue</i>
            <SYNC Start=8000><P Class=KRCC>&nbsp;
            </BODY>
            </SAMI>
        """.trimIndent()
        val srt = SmiConverter.toSrt(smi)
        assertTrue(srt.contains("1\n00:00:01,000 --> 00:00:03,500\nHello\nWorld & Friends!"))
        assertTrue(srt.contains("2\n00:00:05,000 --> 00:00:08,000\nSecond cue"))
        assertFalse(srt.contains("&nbsp;"))
    }

    @Test
    fun decodesCp949KoreanBytes() {
        val cp949 = byteArrayOf(0xBE.toByte(), 0xC8.toByte(), 0xB3.toByte(), 0xE7.toByte())
        assertEquals("안녕", SmiConverter.decodeBytes(cp949))
    }
}
