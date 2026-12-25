package dev.alder

import androidx.media3.common.MimeTypes
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * An add-on's subtitle file made ready for ExoPlayer, as Stremio's streaming server does it for its own player: SubDL
 * sends .zip archives and many files are in the old Windows code page of their language, and ExoPlayer reads neither
 * (a zip showed nothing, Arabic or Polish showed as broken letters). The file is unpacked, turned into UTF-8 and kept
 * in [dir]; its format comes from the text, not the link (OpenSubtitles' links have no file extension).
 */
internal object SubtitleFiles {
    class Ready(val file: File, val mimeType: String)

    private const val MAX_SUBTITLE = 16 * 1024 * 1024 // a film's subtitle is under 1 MB; a packed file can't open to more

    /** Blocks on the network: off the main thread. */
    fun prepare(dir: File, sub: Subtitle): Ready {
        val name = "sub2-" + java.security.MessageDigest.getInstance("SHA-256").digest(sub.url.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        File(dir, "$name.txt").takeIf { it.exists() }?.let { it.setLastModified(System.currentTimeMillis()); return Ready(it, mimeOf(it.readText())) }
        val (rawUrl, sencHint) = SubtitleDecoder.rawSubtitleUrl(sub.url)
        val rawBytes = if (rawUrl != sub.url) {
            runCatching { Http.bytes(rawUrl, strict = true) }.getOrElse { Http.bytes(sub.url, strict = true) }
        } else {
            Http.bytes(sub.url, strict = true)
        }
        val text = decode(unpack(rawBytes), sub.lang, sencHint)
        dir.mkdirs()
        // Files not used for a week go; a new one is written whole, then named, so a cut write is never served.
        val weekAgo = System.currentTimeMillis() - 7 * 24 * 3600_000L
        dir.listFiles()?.filter { (it.name.startsWith("sub-") || it.name.startsWith("sub2-")) && it.lastModified() < weekAgo }?.forEach { it.delete() }
        val file = File(dir, "$name.txt")
        File.createTempFile(name, ".tmp", dir).apply { writeText(text); if (!renameTo(file)) { delete(); error("subtitle not saved") } }
        return Ready(file, mimeOf(text))
    }

    /** The subtitle inside a .zip or .gz, or the bytes as they are. */
    internal fun unpack(bytes: ByteArray): ByteArray = when {
        bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() ->
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                generateSequence { zip.nextEntry }.firstOrNull { e ->
                    !e.isDirectory && e.name.substringAfterLast('.').lowercase() in setOf("srt", "vtt", "ass", "ssa")
                }?.let { zip.readLimited(MAX_SUBTITLE) } ?: error("no subtitle in the archive")
            }
        bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte() ->
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readLimited(MAX_SUBTITLE) }
        else -> bytes
    }

    /** Full Unicode / legacy-charset decoding via SubtitleDecoder. */
    internal fun decode(bytes: ByteArray, lang: String, sencHint: String? = null): String =
        SubtitleDecoder.decode(bytes, lang, sencHint)

    internal fun mimeOf(text: String): String = text.trimStart().let {
        when {
            it.startsWith("WEBVTT") -> MimeTypes.TEXT_VTT
            it.startsWith("[Script Info]", ignoreCase = true) || "\n[Events]" in it -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }
}
