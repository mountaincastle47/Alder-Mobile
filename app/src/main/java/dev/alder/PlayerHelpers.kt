package dev.alder

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.DefaultLoadControl
import org.json.JSONObject
import java.util.Locale

internal fun lowerSourceHeight(height: Int): Int? = listOf(1080, 720, 480).firstOrNull { it < height }
internal fun upNextWindow(durationMs: Long) = minOf(25_000L, maxOf(15_000L, durationMs / 60))
internal fun plausibleEpisode(durationMs: Long) = durationMs >= 2 * 60_000L

internal const val QUIET_EPISODES = 3
internal const val SLEEP_TIMER = 60 * 60_000L

internal fun askStillWatching(endedQuietly: Int) = endedQuietly >= QUIET_EPISODES

internal fun sleepLabel(
    stopAfter: Boolean,
    sleepAt: Long,
    now: Long,
    afterEpisode: String = "After this episode",
    inMinutes: String = "In %1\$d min",
    off: String = "Off",
) = when {
    stopAfter -> afterEpisode
    sleepAt > now -> inMinutes.format(((sleepAt - now + 59_999) / 60_000).toInt())
    else -> off
}

internal fun formatTiming(
    delay: Long,
    onTime: String = "On time",
    earlier: String = "%1\$+.2f s  earlier",
    later: String = "%1\$+.2f s  later",
) = when {
    delay == 0L -> onTime
    delay < 0L -> earlier.format(delay / 1000f)
    else -> later.format(delay / 1000f)
}

internal data class TrackChoice(
    val id: String,
    val name: String,
    val tag: String = "",
    val langCode: String? = null,
    val isSelected: Boolean = false,
    val isOff: Boolean = false,
)

internal fun partitionPinnedTracks(
    tracks: List<TrackChoice>,
    preferredLang: String?,
    recentLangs: List<String>,
): Pair<List<TrackChoice>, List<TrackChoice>> {
    val pinned = mutableListOf<TrackChoice>()
    val seen = mutableSetOf<String>()

    fun pin(track: TrackChoice) {
        if (seen.add(track.id)) pinned.add(track)
    }

    tracks.firstOrNull { it.isOff }?.let(::pin)
    tracks.firstOrNull { it.isSelected && !it.isOff }?.let(::pin)
    if (!preferredLang.isNullOrBlank()) {
        tracks.firstOrNull { !it.isOff && Languages.match(it.langCode, preferredLang) > 0 && it.id !in seen }?.let(::pin)
    }
    for (recent in recentLangs) {
        if (recent.isBlank()) continue
        tracks.firstOrNull { !it.isOff && Languages.match(it.langCode, recent) > 0 && it.id !in seen }?.let(::pin)
    }
    return pinned to tracks.filter { it.id !in seen }
}

internal fun updateRecentLanguages(recents: List<String>, newLang: String, maxCount: Int = 3): List<String> {
    val code = Languages.code(newLang) ?: newLang.trim().lowercase()
    if (code.isBlank() || code == "und") return recents
    val list = recents.filterNot { Languages.same(it, code) || it.equals(code, ignoreCase = true) }.toMutableList()
    list.add(0, code)
    return list.take(maxCount)
}

internal fun <T> chunkGrid(tracks: List<T>, columns: Int = 3): List<List<T>> {
    require(columns > 0)
    return tracks.chunked(columns)
}

internal fun playerPauseFacts(
    subtitle: String,
    endClock: String?,
    isTrailer: Boolean,
    isLive: Boolean,
    endsAt: String = "Ends %1\$s",
): String = listOfNotNull(
    subtitle.takeIf { it.isNotBlank() },
    endClock?.takeIf { it.isNotBlank() && !isTrailer && !isLive }?.let { endsAt.format(it) },
).joinToString(Screen.DOT)

internal enum class BadgeBrand { NONE, DOLBY, DTS, SUBTITLES, DEBRID }

internal data class PlayerBadge(val brand: BadgeBrand, val label: String, val code: String? = null, val accent: Boolean = false)

internal fun playerBadges(
    stream: Stream?,
    videoHeight: Int = 0,
    videoWidth: Int = 0,
    audioLanguage: String? = null,
    audioMime: String? = null,
    audioLabel: String? = null,
    audioChannels: Int = 0,
    subtitleLanguage: String? = null,
): List<PlayerBadge> {
    if (stream == null && videoHeight <= 0 && audioMime == null && audioLanguage == null && subtitleLanguage == null) return emptyList()
    val out = mutableListOf<PlayerBadge>()
    val height = maxOf(videoHeight.takeIf { it > 0 } ?: stream?.height ?: 0, videoWidth * 9 / 16)
    when {
        height >= 1800 -> out += PlayerBadge(BadgeBrand.NONE, "4K", accent = true)
        height >= 1260 -> out += PlayerBadge(BadgeBrand.NONE, "1440p")
        height >= 900 -> out += PlayerBadge(BadgeBrand.NONE, "1080p")
        height >= 600 -> out += PlayerBadge(BadgeBrand.NONE, "720p")
        height >= 480 -> out += PlayerBadge(BadgeBrand.NONE, "${height}p")
    }
    if (stream?.dolbyVision == true) out += PlayerBadge(BadgeBrand.DOLBY, "VISION", accent = true)
    if (stream?.hdr == true && !stream.dolbyVision) out += PlayerBadge(BadgeBrand.NONE, "HDR", accent = true)

    val words = "${stream?.filename.orEmpty()} ${stream?.title.orEmpty()} ${stream?.description.orEmpty()} ${audioLabel.orEmpty()}".lowercase()
    val unknown = audioMime == null
    val dolbyTrack = unknown || audioMime == MimeTypes.AUDIO_E_AC3 || audioMime == MimeTypes.AUDIO_E_AC3_JOC ||
        audioMime == MimeTypes.AUDIO_TRUEHD
    val dtsTrack = audioMime?.startsWith("audio/vnd.dts") == true
    val atmos = audioMime == MimeTypes.AUDIO_E_AC3_JOC || (dolbyTrack && "atmos" in words)
    val trueHd = audioMime == MimeTypes.AUDIO_TRUEHD || (unknown && "truehd" in words)
    val dolbyDigital = audioMime == MimeTypes.AUDIO_E_AC3 || audioMime == MimeTypes.AUDIO_AC3 ||
        (unknown && Regex("\\b(ddp?|e-?ac-?3|ac-?3|dolby.?digital)(\\b|\\d)").containsMatchIn(words))
    val dtsX = (unknown || dtsTrack) && Regex("dts[-_.: ]?x\\b").containsMatchIn(words)
    val dtsHd = audioMime == MimeTypes.AUDIO_DTS_HD || ((unknown || dtsTrack) && Regex("dts[-_.: ]?hd").containsMatchIn(words))
    val dts = dtsTrack || (unknown && Regex("\\bdts\\b").containsMatchIn(words))

    when {
        atmos -> out += PlayerBadge(BadgeBrand.DOLBY, "ATMOS", accent = true)
        trueHd -> out += PlayerBadge(BadgeBrand.DOLBY, "TRUEHD")
        dtsX -> out += PlayerBadge(BadgeBrand.DTS, "X", accent = true)
        dtsHd -> out += PlayerBadge(BadgeBrand.DTS, "HD")
        dts -> out += PlayerBadge(BadgeBrand.DTS, "")
        dolbyDigital -> out += PlayerBadge(BadgeBrand.DOLBY, "AUDIO")
    }

    val langName = audioLanguage?.let { Languages.code(it)?.let(Languages::name) ?: it }
        ?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
    val channels = when {
        audioChannels == 8 -> "7.1"
        audioChannels == 6 -> "5.1"
        audioChannels == 2 -> "2.0"
        audioChannels == 1 -> "1.0"
        audioChannels > 0 -> null
        Regex("(?<!\\d)7[ ._-]?1\\b").containsMatchIn(words) -> "7.1"
        Regex("(?<!\\d)5[ ._-]?1\\b").containsMatchIn(words) -> "5.1"
        else -> null
    }
    val audioTag = listOfNotNull(langName, channels.takeIf { langName != null || (!atmos && !dtsX) })
        .joinToString(" ").ifEmpty { null }
    if (audioTag != null) out += PlayerBadge(BadgeBrand.NONE, audioTag)

    val subName = subtitleLanguage?.let { Languages.code(it)?.let(Languages::name) ?: it }
        ?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
    if (subName != null) out += PlayerBadge(BadgeBrand.SUBTITLES, subName)

    if (stream?.remux == true) out += PlayerBadge(BadgeBrand.NONE, "REMUX")
    stream?.debrid?.let { d ->
        out += PlayerBadge(BadgeBrand.DEBRID, d.short, code = d.tag, accent = true)
    }
    return out
}

internal class PlaybackCheckpoint {
    var handedOff: Boolean = false
        private set
    var resumeOnReturn: Boolean = false
        private set
    private var pauseCommitted = false
    private var externalCommitted = false

    fun onHandOffStarted() {
        handedOff = true
        resumeOnReturn = false
    }

    fun onHandOffCancelled() {
        handedOff = false
    }

    fun captureResumeOnPause(playWhenReady: Boolean, finishing: Boolean) {
        resumeOnReturn = playWhenReady && !finishing && !handedOff
    }

    fun consumeResumeOnReturn(finishing: Boolean, destroyed: Boolean, prepared: Boolean): Boolean {
        val shouldResume = resumeOnReturn && !finishing && !destroyed && !handedOff && prepared
        resumeOnReturn = false
        return shouldResume
    }

    fun onResume(finishing: Boolean) {
        if (!handedOff && !externalCommitted && !finishing) {
            pauseCommitted = false
        }
    }

    fun commitOnPause(eligible: Boolean, action: () -> Unit): Boolean {
        if (!eligible || handedOff || pauseCommitted || externalCommitted) return false
        pauseCommitted = true
        action()
        return true
    }

    fun commitExternal(eligible: Boolean, action: () -> Unit): Boolean {
        if (!eligible || externalCommitted) return false
        externalCommitted = true
        pauseCommitted = true
        action()
        return true
    }
}

internal fun commitStopCheckpoint(
    record: () -> JSONObject?,
    nextVideoId: String?,
    push: (JSONObject) -> Unit,
    stop: (JSONObject, String?) -> Unit = Library::stopped,
): Boolean {
    val recorded = record() ?: return false
    val snapshot = JSONObject(recorded.toString())
    stop(snapshot, nextVideoId)
    push(snapshot)
    return true
}

internal fun selectedSubtitleTrackIndex(
    disabled: Boolean,
    addonSelected: Boolean,
    embeddedCount: Int,
    embeddedSelectedIndex: Int,
    addonSubUrls: List<String>,
    chosenSubUrl: String?,
): Int = when {
    disabled -> 0
    addonSelected -> {
        val idx = if (chosenSubUrl == null) -1 else addonSubUrls.indexOfFirst { it == chosenSubUrl }
        if (idx >= 0) 1 + embeddedCount + idx else -1
    }
    embeddedSelectedIndex >= 0 -> 1 + embeddedSelectedIndex
    else -> 0
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun resizeModeFor(fit: String) = when (fit) {
    "zoom" -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    "stretch" -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
    else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun bufferBytesFor(maxHeap: Long): Int? {
    val mb = 1024L * 1024
    return (maxHeap - 250 * mb).coerceAtMost(200 * mb).takeIf { it > DefaultLoadControl.DEFAULT_VIDEO_BUFFER_SIZE }?.toInt()
}
