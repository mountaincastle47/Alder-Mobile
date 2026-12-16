package dev.alder

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun castChipLabel(member: CastMember): String = member.name

internal fun heroCastPreview(allMembers: List<CastMember>, maxCount: Int = 3): List<CastMember> {
    if (allMembers.isEmpty() || maxCount <= 0) return emptyList()
    val directors = allMembers.filter { it.isDirector }
    val actors = allMembers.filterNot { it.isDirector }
    if (actors.isEmpty()) return directors.take(maxCount)
    val ordered = listOfNotNull(directors.firstOrNull()) + actors
    return ordered.take(maxCount)
}

private val dayPattern = Regex("\\d{4}-\\d{2}-\\d{2}")

private class EpisodeDates {
    val utcDay = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") }
    val utcTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val localDay = SimpleDateFormat("yyyy-MM-dd", Locale.US)
}
private val episodeDates = object : ThreadLocal<EpisodeDates>() { override fun initialValue() = EpisodeDates() }

internal fun isEpisodeAired(released: String?, now: Long = System.currentTimeMillis()): Boolean {
    if (released.isNullOrBlank()) return true
    val day = released.take(10).takeIf { it.matches(dayPattern) } ?: return true
    val f = episodeDates.get()!!
    if (runCatching { f.utcDay.parse(day) }.getOrNull() == null) return true

    if (released.length >= 19 && released.contains('T')) {
        val full = runCatching { f.utcTime.parse(released.take(19)) }.getOrNull()
        if (full != null && full.time <= now) return true
    }

    f.localDay.timeZone = TimeZone.getDefault()
    val localToday = f.localDay.format(Date(now))
    val utcToday = f.utcDay.format(Date(now))
    return day <= localToday || day <= utcToday
}

internal fun airDay(released: String?, locale: Locale = Locale.getDefault()): String? {
    val day = released?.take(10)?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: return null
    val source = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") }
    val parsed = runCatching { source.parse(day) }.getOrNull() ?: return null
    return SimpleDateFormat("d MMM", locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(parsed)
}

internal fun isRecentlyAired(released: String?, now: Long = System.currentTimeMillis()): Boolean {
    if (!isEpisodeAired(released, now)) return false
    val day = released?.take(10)?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: return false
    val source = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") }
    val parsed = runCatching { source.parse(day) }.getOrNull() ?: return false
    val age = now - parsed.time
    return age in 0..(8L * 24 * 60 * 60 * 1000L)
}

internal fun episodeDate(value: String?, locale: Locale = Locale.getDefault()): String? {
    val day = value?.take(10)?.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } ?: return null
    val source = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") }
    val parsed = runCatching { source.parse(day) }.getOrNull() ?: return null
    return SimpleDateFormat("d MMM yyyy", locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(parsed)
}

internal enum class HeroControlFocus { PLAY, TRAILER, START_OVER, LIST, INFO, CAST }

internal data class HeroFocusState(val control: HeroControlFocus = HeroControlFocus.PLAY, val castIndex: Int = 0)

internal data class DetailsOverlayState(
    val guideOpen: Boolean = false,
    val infoOpen: Boolean = false,
    val similarOpen: Boolean = false,
    val filmographyOpen: Boolean = false,
) {
    val anyOpen: Boolean get() = guideOpen || infoOpen || similarOpen || filmographyOpen
}

internal enum class FilmographyReturnTarget { LAST_FOCUSED_ACTOR, INFO_OVERLAY, PLAY_BUTTON }

internal fun shouldShowHero(overlays: DetailsOverlayState): Boolean = !overlays.anyOpen

internal fun shouldRefreshHeroOnOverlayClose(heroNeedsRefresh: Boolean, overlays: DetailsOverlayState): Boolean =
    heroNeedsRefresh && !overlays.anyOpen

internal fun shouldCloseInfoOnRestart(infoOpen: Boolean, filmographyOpen: Boolean): Boolean =
    infoOpen && !filmographyOpen

internal fun shouldRefreshInfoOnCastLoad(infoOpen: Boolean, filmographyOpen: Boolean): Boolean =
    infoOpen && !filmographyOpen

internal fun shouldIncludeResumeAtExtra(resumeAt: Long, startOver: Boolean): Boolean =
    !startOver && resumeAt > 0L

internal fun resolveHeroFocusTarget(
    saved: HeroFocusState,
    hasTrailer: Boolean,
    hasStartOver: Boolean,
    castCount: Int,
): HeroFocusState = when (saved.control) {
    HeroControlFocus.TRAILER -> if (hasTrailer) saved else HeroFocusState(HeroControlFocus.PLAY)
    HeroControlFocus.START_OVER -> if (hasStartOver) saved else HeroFocusState(HeroControlFocus.PLAY)
    HeroControlFocus.CAST -> if (castCount > 0) {
        HeroFocusState(HeroControlFocus.CAST, saved.castIndex.coerceIn(0, castCount - 1))
    } else {
        HeroFocusState(HeroControlFocus.PLAY)
    }
    HeroControlFocus.PLAY, HeroControlFocus.LIST, HeroControlFocus.INFO -> saved
}

internal fun resolveFilmographyReturnTarget(actorAttached: Boolean, infoOpen: Boolean): FilmographyReturnTarget = when {
    actorAttached -> FilmographyReturnTarget.LAST_FOCUSED_ACTOR
    infoOpen -> FilmographyReturnTarget.INFO_OVERLAY
    else -> FilmographyReturnTarget.PLAY_BUTTON
}

internal fun resolveFilmographyHeroFocus(actorAttached: Boolean, castIndex: Int): HeroFocusState =
    if (actorAttached && castIndex >= 0) HeroFocusState(HeroControlFocus.CAST, castIndex)
    else HeroFocusState(HeroControlFocus.PLAY)
