package dev.alder

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Ultra-Fast Full-Timeline Sequence Fingerprinting & Audio-VAD Live Subtitle Auto-Sync for Alder Android.
 *
 * Speed architecture:
 *   0. Instant 0ms Session Offset Cache: restores locked offset immediately when revisiting a stream+sub.
 *   1. Progressive Tier 1 Lock:
 *        - 2 cues (~3-5s of dialogue) -> ultra-fast snap over ±90s if match is crystal-clear
 *        - 3 cues (~5-9s of dialogue) -> full ±360s lock
 *        - 4+ cues -> full ±360s lock + continuous refinement & PAL<->NTSC instant drift lock (6+ cues)
 *   2. Fast Tier 2 Audio-VAD Fallback (~14-18s): transparent pass-through AudioProcessor computes 10Hz
 *      speech energy and Pearson cross-correlates against the external subtitle over ±120s.
 */
class LiveSubtitleAutoSyncer {

    data class Cue(
        val startMs: Long,
        val endMs: Long,
        val text: String,
    )

    data class SyncLock(
        val offsetMs: Long,
        val score: Double,
        val f1: Double,
        val ratio: Double,
        val cueCount: Int,
        val source: String,
        val detectedSlope: Double = 0.0,
    )

    data class VadResult(
        val offsetMs: Long,
        val r: Double,
        val secondR: Double,
        val margin: Double,
    )

    private data class Anchor(val tMs: Long, val offsetMs: Long)
    private data class VadSample(val tMs: Long, val db: Double)
    private data class CachedSync(val offsetMs: Long, val slope: Double, val refTMs: Long, val ts: Long = System.currentTimeMillis())
    data class PrevPeak(var dMs: Long, var nObs: Int)

    @Volatile
    var autoOffsetMs: Long = 0L
        private set

    @Volatile
    var manualDelayMs: Long = 0L
        private set

    val totalDelayMs: Long
        get() = if (userOverrode) manualDelayMs else autoOffsetMs + manualDelayMs

    @Volatile
    var statusText: String = ""
        private set

    @Volatile
    var userOverrode: Boolean = false

    @Volatile
    var hasExternalSub: Boolean = false
        private set

    @Volatile
    var embeddedLocked: Boolean = false
        private set

    val observedCueCount: Int
        @Synchronized get() = obsCues.size

    @Synchronized
    fun appliedOffsetOrNull(): Long? = appliedOffsetMs

    private var extCues: List<Cue> = emptyList()
    private val obsCues = ArrayList<Cue>(24)
    private var prevTop: PrevPeak? = null
    private val locks = ArrayList<Anchor>(8)
    private var appliedOffsetMs: Long? = null
    private var provisionalLock: Boolean = false
    private var driftSlope: Double = 0.0
    private var driftRefTMs: Long = 0L
    private var driftRefOffsetMs: Long = 0L
    private var currentCacheKey: String? = null

    private val vadSamples = ArrayList<VadSample>(380)
    private var vadLastCandMs: Long? = null
    private var vadLastCandAtMs: Long = 0L
    private var vadLocked: Boolean = false

    var onSyncUpdated: ((offsetMs: Long, status: String) -> Unit)? = null

    @Synchronized
    fun loadExternal(content: String, initialOffsetMs: Long = 0L, cacheKey: String? = null, curPosMs: Long = 0L) {
        val parsed = parseCues(content)
        extCues = parsed
        hasExternalSub = parsed.isNotEmpty()
        obsCues.clear()
        prevTop = null
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLastCandAtMs = 0L
        vadLocked = false
        appliedOffsetMs = null
        provisionalLock = false
        embeddedLocked = false
        driftSlope = 0.0
        driftRefTMs = 0L
        driftRefOffsetMs = 0L
        userOverrode = false
        currentCacheKey = cacheKey
        autoOffsetMs = initialOffsetMs
        manualDelayMs = 0L

        // Instant 0ms restore from in-process session cache if available
        val cached = if (cacheKey != null) sessionCache[cacheKey] else null
        if (hasExternalSub && cached != null) {
            val d = if (abs(cached.slope) >= 0.008) {
                driftSlope = cached.slope
                driftRefTMs = cached.refTMs
                driftRefOffsetMs = cached.offsetMs
                cached.offsetMs + ((curPosMs - cached.refTMs) * cached.slope).roundToLong()
            } else {
                cached.offsetMs
            }
            appliedOffsetMs = d
            autoOffsetMs = d
            embeddedLocked = true
            statusText = if (abs(d) >= MIN_APPLY_OFFSET_MS) {
                "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, d / 1000.0)}s"
            } else {
                "Auto-Sync: in sync"
            }
        } else {
            statusText = if (hasExternalSub) "Syncing…" else ""
        }
    }

    @Synchronized
    fun clear() {
        extCues = emptyList()
        hasExternalSub = false
        obsCues.clear()
        prevTop = null
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLastCandAtMs = 0L
        vadLocked = false
        appliedOffsetMs = null
        provisionalLock = false
        embeddedLocked = false
        driftSlope = 0.0
        currentCacheKey = null
        userOverrode = false
        autoOffsetMs = 0L
        manualDelayMs = 0L
        statusText = ""
    }

    @Synchronized
    fun onSeek() {
        obsCues.clear()
        prevTop = null
        vadSamples.clear()
        vadLastCandMs = null
        vadLastCandAtMs = 0L
    }

    @Synchronized
    fun forceResync() {
        currentCacheKey?.let {
            sessionCache.remove(it)
            notifyCacheChanged()
        }
        obsCues.clear()
        prevTop = null
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLastCandAtMs = 0L
        vadLocked = false
        appliedOffsetMs = null
        provisionalLock = false
        embeddedLocked = false
        driftSlope = 0.0
        userOverrode = false
        autoOffsetMs = 0L
        manualDelayMs = 0L
        statusText = if (hasExternalSub) "Syncing…" else ""
        onSyncUpdated?.invoke(0L, statusText)
    }

    @Synchronized
    fun resetToZero() {
        currentCacheKey?.let {
            sessionCache.remove(it)
            notifyCacheChanged()
        }
        obsCues.clear()
        prevTop = null
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLastCandAtMs = 0L
        vadLocked = false
        appliedOffsetMs = 0L
        provisionalLock = false
        driftSlope = 0.0
        driftRefTMs = 0L
        driftRefOffsetMs = 0L
        autoOffsetMs = 0L
        manualDelayMs = 0L
        userOverrode = true
        statusText = "Reset (0.0s)"
        onSyncUpdated?.invoke(0L, statusText)
    }

    @Synchronized
    fun setManualDelay(totalMsRaw: Long) {
        val clamped = totalMsRaw.coerceIn(-360_000L, 360_000L)
        if (clamped == 0L) {
            currentCacheKey?.let { sessionCache.remove(it) }
        }
        obsCues.clear()
        prevTop = null
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLastCandAtMs = 0L
        vadLocked = false
        appliedOffsetMs = clamped
        provisionalLock = false
        driftSlope = 0.0
        driftRefTMs = 0L
        driftRefOffsetMs = 0L
        autoOffsetMs = 0L
        manualDelayMs = clamped
        userOverrode = true
        statusText = "Manual: ${"%+.2f".format(java.util.Locale.US, clamped / 1000.0)}s"
        onSyncUpdated?.invoke(clamped, statusText)
    }

    @Synchronized
    fun onManualDelayAdjusted() {
        userOverrode = true
    }

    /**
     * Feed an observed embedded cue interval (in media PTS ms).
     * Supports immediate provisional feeding on cue start (with endMs updated when the cue ends).
     */
    @Synchronized
    fun onEmbeddedCue(startMs: Long, endMsRaw: Long): SyncLock? {
        if (!hasExternalSub || userOverrode || extCues.size < 5) return null
        if (startMs < 0L) return null
        val endMs = if (endMsRaw > startMs + 80L) endMsRaw else startMs + 1_800L
        if (endMs - startMs > 25_000L) return null

        var updatedExisting = false
        for (i in (obsCues.size - 1) downTo max(0, obsCues.size - 4)) {
            if (abs(obsCues[i].startMs - startMs) < 80L) {
                if (abs(endMs - obsCues[i].endMs) >= 120L) {
                    obsCues[i] = obsCues[i].copy(endMs = endMs)
                    updatedExisting = true
                    break
                }
                return null
            }
        }

        if (!updatedExisting) {
            if (obsCues.isNotEmpty()) {
                val prev = obsCues.last().startMs
                if (startMs < prev - 2_000L || startMs > prev + 45_000L) {
                    obsCues.clear()
                    prevTop = null
                }
            }
            obsCues.add(Cue(startMs, endMs, ""))
            if (obsCues.size > MAX_OBS_CUES) {
                obsCues.removeAt(0)
            }
        }

        if (obsCues.size < MIN_OBS_CUES) return null
        val holder = arrayOf(prevTop)
        val lock = findBestOffsetFromCues(obsCues, extCues, appliedOffsetMs, holder)
        prevTop = holder[0]
        if (lock == null) return null
        return applyLock(lock)
    }

    /**
     * Feed a 10Hz audio RMS dB measurement when no embedded text track is available.
     * Evaluates every 1.0s once 14s collected (~2x faster lock).
     */
    @Synchronized
    fun onAudioRms(posMs: Long, rmsDbRaw: Double): SyncLock? {
        if (!hasExternalSub || userOverrode || vadLocked || extCues.size < 10) return null
        if (posMs < 0L) return null
        val rmsDb = if (rmsDbRaw.isNaN() || rmsDbRaw.isInfinite() || rmsDbRaw < -80.0) -80.0 else min(0.0, rmsDbRaw)

        if (vadSamples.isNotEmpty()) {
            val prev = vadSamples.last().tMs
            if (posMs < prev - 500L || posMs > prev + 3_000L) {
                vadSamples.clear()
                vadLastCandMs = null
                return null
            }
        }

        vadSamples.add(VadSample(posMs, rmsDb))
        if (vadSamples.size > VAD_MAX_SAMPLES) {
            vadSamples.removeAt(0)
        }

        if (vadSamples.size < VAD_MIN_SAMPLES || vadSamples.size % 5 != 0) return null
        val res = findBestOffsetFromVad(vadSamples, extCues) ?: return null
        val nS = vadSamples.size
        val strong: Boolean
        val candR: Double
        val candM: Double
        val candDt: Long
        when {
            nS < 120 -> {
                strong = res.r >= 0.58 && res.margin >= 0.18
                candR = 0.44; candM = 0.14; candDt = 1_400L
            }
            nS < 180 -> {
                strong = res.r >= 0.42 && res.margin >= 0.13
                candR = 0.34; candM = 0.10; candDt = 1_000L
            }
            else -> {
                strong = res.r >= 0.32 && res.margin >= 0.10
                candR = 0.28; candM = 0.08; candDt = 1_400L
            }
        }
        var confirmed = false
        if (!strong && res.r >= candR && res.margin >= candM) {
            val prevCand = vadLastCandMs
            if (prevCand != null && (posMs - vadLastCandAtMs) >= candDt && abs(prevCand - res.offsetMs) <= 350L) {
                confirmed = true
            } else if (prevCand == null || abs(prevCand - res.offsetMs) > 350L) {
                vadLastCandMs = res.offsetMs
                vadLastCandAtMs = posMs
            }
        } else if (!strong) {
            vadLastCandMs = null
            vadLastCandAtMs = 0L
        }
        if (!strong && !confirmed) return null

        vadLocked = true
        val finalOffset = if (abs(res.offsetMs) >= MIN_APPLY_OFFSET_MS) res.offsetMs else 0L
        appliedOffsetMs = finalOffset
        autoOffsetMs = finalOffset
        if (res.r >= 0.40 && res.margin >= 0.12) {
            currentCacheKey?.let {
                sessionCache[it] = CachedSync(finalOffset, 0.0, posMs, System.currentTimeMillis())
                notifyCacheChanged()
            }
        }
        statusText = if (finalOffset == 0L) {
            "Auto-Sync: in sync"
        } else {
            "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, finalOffset / 1000.0)}s"
        }
        onSyncUpdated?.invoke(finalOffset, statusText)
        return SyncLock(finalOffset, res.r, res.r, res.r / max(res.secondR, 0.05), vadSamples.size, "audio")
    }

    @Synchronized
    fun activeLinesAt(mediaPosMs: Long, extraManualMs: Long = 0L): List<String> {
        if (!hasExternalSub || extCues.isEmpty()) return emptyList()
        var effectiveOffset = totalDelayMs
        if (!userOverrode && abs(driftSlope) >= 0.008 && driftRefTMs > 0L) {
            effectiveOffset = (driftRefOffsetMs + ((mediaPosMs - driftRefTMs) * driftSlope).roundToLong()) + manualDelayMs
        }
        val targetMs = mediaPosMs - effectiveOffset - extraManualMs
        if (targetMs < 0L) return emptyList()

        var lo = 0
        var hi = extCues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (extCues[mid].startMs <= targetMs) lo = mid + 1 else hi = mid
        }
        val active = ArrayList<String>(2)
        var i = lo - 1
        while (i >= 0 && targetMs - extCues[i].startMs <= 25_000L) {
            val c = extCues[i]
            if (targetMs in c.startMs..c.endMs && c.text.isNotEmpty()) {
                active.add(c.text)
            }
            i--
        }
        if (active.size > 1) active.reverse()
        return active
    }

    private fun applyLock(lock: SyncLock): SyncLock? {
        val tMid = (obsCues.first().startMs + obsCues.last().endMs) / 2L
        if (abs(lock.detectedSlope) >= 0.008) {
            driftSlope = lock.detectedSlope
            driftRefTMs = tMid
            driftRefOffsetMs = lock.offsetMs
        }
        if (locks.isEmpty() || abs(tMid - locks.last().tMs) >= 45_000L) {
            locks.add(Anchor(tMid, lock.offsetMs))
            if (locks.size > 8) locks.removeAt(0)
        } else {
            locks[locks.lastIndex] = Anchor(tMid, lock.offsetMs)
        }

        if (locks.size >= 2) {
            val dt = locks.last().tMs - locks.first().tMs
            val dd = locks.last().offsetMs - locks.first().offsetMs
            if (abs(dt) >= 60_000L && abs(dd) >= 900L) {
                val slope = dd.toDouble() / dt.toDouble()
                if (abs(slope) in 0.008..0.075) {
                    driftSlope = slope
                    driftRefTMs = locks.last().tMs
                    driftRefOffsetMs = locks.last().offsetMs
                }
            }
        }

        val cur = appliedOffsetMs
        val isProv = lock.cueCount == 2
        embeddedLocked = true
        vadLocked = true
        if (cur == null) {
            val chosen = if (abs(lock.offsetMs) < MIN_APPLY_OFFSET_MS) 0L else lock.offsetMs
            appliedOffsetMs = chosen
            provisionalLock = isProv
            autoOffsetMs = chosen
            if (!isProv) {
                currentCacheKey?.let {
                    sessionCache[it] = CachedSync(chosen, driftSlope, tMid, System.currentTimeMillis())
                    notifyCacheChanged()
                }
            }
            statusText = if (chosen == 0L) {
                "Auto-Sync: in sync"
            } else {
                "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, chosen / 1000.0)}s"
            }
            onSyncUpdated?.invoke(chosen, statusText)
            return lock.copy(offsetMs = chosen)
        } else if (abs(lock.offsetMs - cur) >= UPDATE_HYSTERESIS_MS || (provisionalLock && !isProv)) {
            provisionalLock = isProv
            if (abs(lock.offsetMs - cur) >= UPDATE_HYSTERESIS_MS) {
                appliedOffsetMs = lock.offsetMs
                autoOffsetMs = lock.offsetMs
                statusText = "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, lock.offsetMs / 1000.0)}s"
                onSyncUpdated?.invoke(lock.offsetMs, statusText)
            }
            if (!isProv) {
                currentCacheKey?.let {
                    sessionCache[it] = CachedSync(autoOffsetMs, driftSlope, tMid, System.currentTimeMillis())
                    notifyCacheChanged()
                }
            }
            return lock.copy(offsetMs = autoOffsetMs)
        }
        return null
    }

    companion object {
        private const val FAST_MAX_SHIFT_MS = 180_000L
        private const val EMB_MAX_SHIFT_MS = 360_000L
        private const val VAD_MAX_SHIFT_MS = 120_000L
        private const val HIST_BIN_MS = 100L
        private const val MIN_APPLY_OFFSET_MS = 280L
        private const val UPDATE_HYSTERESIS_MS = 300L
        private const val MAX_OBS_CUES = 18
        private const val MIN_OBS_CUES = 2
        private const val VAD_STEP_MS = 100L
        private const val VAD_MIN_SAMPLES = 100
        private const val VAD_MAX_SAMPLES = 320
        private const val MAX_CACHE_ENTRIES = 120

        private val sessionCache = java.util.concurrent.ConcurrentHashMap<String, CachedSync>()
        @Volatile var onCacheChanged: ((String) -> Unit)? = null
        private val htmlTagRegex = Regex("<[^>]+>")
        private val assTagRegex = Regex("\\{[^}]*\\}")
        private val srtTsRegex = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
        private val mmssTsRegex = Regex("(\\d{1,2}):(\\d{2})[,.](\\d{1,3})")
        private val assTsRegex = Regex("(\\d+):(\\d{2}):(\\d{2})[.:](\\d{1,2})")

        fun clearSessionCache() {
            sessionCache.clear()
        }

        private fun notifyCacheChanged() {
            val cb = onCacheChanged ?: return
            runCatching { cb(exportCacheJson()) }
        }

        fun exportCacheJson(): String {
            val entries = sessionCache.entries.sortedByDescending { it.value.ts }.take(MAX_CACHE_ENTRIES)
            if (entries.size < sessionCache.size) {
                val keep = entries.map { it.key }.toSet()
                sessionCache.keys.removeAll { it !in keep }
            }
            val arr = org.json.JSONArray()
            for ((k, v) in entries) {
                arr.put(
                    org.json.JSONObject()
                        .put("k", k)
                        .put("d", v.offsetMs)
                        .put("s", v.slope)
                        .put("r", v.refTMs)
                        .put("t", v.ts)
                )
            }
            return arr.toString()
        }

        fun importCacheJson(json: String?) {
            if (json.isNullOrBlank()) return
            runCatching {
                val arr = org.json.JSONArray(json)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val k = o.optString("k", "").takeIf { it.isNotEmpty() } ?: continue
                    val d = o.optLong("d", 0L)
                    val s = o.optDouble("s", 0.0)
                    val r = o.optLong("r", 0L)
                    val t = o.optLong("t", System.currentTimeMillis())
                    sessionCache[k] = CachedSync(d, s, r, t)
                }
            }
        }

        fun parseCues(raw: String): List<Cue> {
            val content = raw.removePrefix("\uFEFF")
            val cues = ArrayList<Cue>()
            val isAss = content.contains("[Events]", ignoreCase = true) || content.contains("Dialogue:", ignoreCase = true)

            if (isAss) {
                for (line in content.lineSequence()) {
                    val trimmed = line.trimStart()
                    if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) continue
                    val parts = trimmed.substringAfter(':').split(',', limit = 10)
                    if (parts.size < 10) continue
                    val s = parseAssTs(parts[1]) ?: continue
                    val e = parseAssTs(parts[2]) ?: continue
                    if (e <= s + 80L || e - s > 25_000L) continue
                    val text = parts[9]
                        .replace("\\N", "\n")
                        .replace("\\n", "\n")
                        .replace(assTagRegex, "")
                        .trim()
                    cues.add(Cue(s, e, text))
                }
            }

            if (cues.isEmpty()) {
                val lines = SubtitleFiles.sanitizeSrtVtt(content).lines()
                var i = 0
                while (i < lines.size) {
                    val line = lines[i]
                    val arrow = line.indexOf("-->")
                    if (arrow > 0) {
                        val s = parseSrtVttTs(line.substring(0, arrow))
                        val e = parseSrtVttTs(line.substring(arrow + 3))
                        val textLines = ArrayList<String>(3)
                        i++
                        while (i < lines.size && lines[i].isNotBlank() && !lines[i].contains("-->")) {
                            val cleaned = lines[i]
                                .replace(htmlTagRegex, "")
                                .replace(assTagRegex, "")
                                .trim()
                            if (cleaned.isNotEmpty()) textLines.add(cleaned)
                            i++
                        }
                        if (s != null && e != null && e > s + 80L && e - s <= 25_000L) {
                            cues.add(Cue(s, e, textLines.joinToString("\n")))
                        }
                        continue
                    }
                    i++
                }
            }

            cues.sortWith(compareBy<Cue>({ it.startMs }, { it.endMs }))
            return cues
        }

        private fun parseSrtVttTs(raw: String): Long? {
            srtTsRegex.find(raw)?.let { m ->
                val h = m.groupValues[1].toLong()
                val min = m.groupValues[2].toLong()
                val sec = m.groupValues[3].toLong()
                val fracStr = m.groupValues[4]
                val ms = when (fracStr.length) {
                    1 -> fracStr.toLong() * 100L
                    2 -> fracStr.toLong() * 10L
                    else -> fracStr.substring(0, 3).toLong()
                }
                return h * 3_600_000L + min * 60_000L + sec * 1_000L + ms
            }
            mmssTsRegex.find(raw)?.let { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    1 -> fracStr.toLong() * 100L
                    2 -> fracStr.toLong() * 10L
                    else -> fracStr.substring(0, 3).toLong()
                }
                return min * 60_000L + sec * 1_000L + ms
            }
            return null
        }

        private fun parseAssTs(raw: String): Long? {
            val m = assTsRegex.find(raw) ?: return null
            val h = m.groupValues[1].toLong()
            val min = m.groupValues[2].toLong()
            val sec = m.groupValues[3].toLong()
            val csStr = m.groupValues[4]
            val cs = if (csStr.length == 1) csStr.toLong() * 10L else csStr.substring(0, 2).toLong()
            return h * 3_600_000L + min * 60_000L + sec * 1_000L + cs * 10L
        }

        private fun mergeSortedIntervals(intervals: List<Pair<Long, Long>>): Pair<List<Pair<Long, Long>>, Long> {
            if (intervals.isEmpty()) return emptyList<Pair<Long, Long>>() to 0L
            val out = ArrayList<Pair<Long, Long>>(intervals.size)
            var curS = intervals[0].first
            var curE = intervals[0].second
            for (i in 1 until intervals.size) {
                val (s, e) = intervals[i]
                if (s <= curE + 20L) {
                    if (e > curE) curE = e
                } else {
                    out.add(curS to curE)
                    curS = s
                    curE = e
                }
            }
            out.add(curS to curE)
            var total = 0L
            for ((s, e) in out) total += (e - s)
            return out to total
        }

        private fun mergeIntervals(intervals: List<Pair<Long, Long>>): Pair<List<Pair<Long, Long>>, Long> {
            if (intervals.isEmpty()) return emptyList<Pair<Long, Long>>() to 0L
            return mergeSortedIntervals(intervals.sortedBy { it.first })
        }

        private fun lowerBoundCues(cues: List<Cue>, targetMs: Long): Int {
            var lo = 0
            var hi = cues.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (cues[mid].startMs < targetMs) lo = mid + 1 else hi = mid
            }
            return lo
        }

        private fun evaluateOffset(
            obsCues: List<Cue>,
            obsMerged: List<Pair<Long, Long>>,
            obsTotal: Long,
            winLo: Long,
            winHi: Long,
            extCues: List<Cue>,
            deltaMs: Long,
        ): Pair<Double, Double> {
            val kLo = lowerBoundCues(extCues, winLo - deltaMs - 25_000L)
            val shifted = ArrayList<Pair<Long, Long>>(24)
            val kStarts = ArrayList<Long>(24)
            val kEnds = ArrayList<Long>(24)
            for (i in kLo until extCues.size) {
                val k = extCues[i]
                val ks = k.startMs + deltaMs
                if (ks > winHi) break
                val ke = k.endMs + deltaMs
                if (ke >= winLo) {
                    kStarts.add(ks)
                    kEnds.add(ke)
                    val cs = max(ks, winLo)
                    val ce = min(ke, winHi)
                    if (ce > cs) shifted.add(cs to ce)
                }
            }
            if (shifted.isEmpty()) return 0.0 to 0.0

            val (kMerged, kTotal) = mergeSortedIntervals(shifted)
            var overlap = 0L
            var i = 0
            var j = 0
            while (i < obsMerged.size && j < kMerged.size) {
                val a = obsMerged[i]
                val b = kMerged[j]
                val s = max(a.first, b.first)
                val e = min(a.second, b.second)
                if (e > s) overlap += (e - s)
                if (a.second < b.second) i++ else j++
            }
            val f1 = (2.0 * overlap.toDouble()) / ((obsTotal + kTotal).toDouble() + 1e-6)

            var startSum = 0.0
            var endSum = 0.0
            var kIdx = 0
            val kn = kStarts.size
            for (o in obsCues) {
                val es = o.startMs
                val ee = o.endMs
                while (kIdx + 1 < kn && kStarts[kIdx + 1] < es) kIdx++
                var bestS = Long.MAX_VALUE
                var bestE = Long.MAX_VALUE
                val loK = max(0, kIdx - 1)
                val hiK = min(kn - 1, kIdx + 1)
                for (kk in loK..hiK) {
                    bestS = min(bestS, abs(es - kStarts[kk]))
                    bestE = min(bestE, abs(ee - kEnds[kk]))
                }
                if (bestS < 420L) startSum += 1.0 - (bestS.toDouble() / 420.0)
                if (bestE < 480L) endSum += 1.0 - (bestE.toDouble() / 480.0)
            }
            val edgeMatch = (0.68 * startSum + 0.32 * endSum) / obsCues.size.toDouble()
            return (0.60 * f1 + 0.40 * edgeMatch) to f1
        }

        fun findBestOffsetFromCues(
            obsCues: List<Cue>,
            extCues: List<Cue>,
            currentOffsetMs: Long? = null,
            prevPeakHolder: Array<PrevPeak?>? = null,
        ): SyncLock? {
            val nObs = obsCues.size
            if (nObs < MIN_OBS_CUES) return null
            val searchWin = if (nObs == 2) FAST_MAX_SHIFT_MS else EMB_MAX_SHIFT_MS
            findBestOffsetAtScale(obsCues, extCues, currentOffsetMs, 1.0, searchWin, prevPeakHolder)?.let { return it }
            if (nObs >= 6) {
                val palToNtsc = findBestOffsetAtScale(obsCues, extCues, null, 25.0 / 23.976, EMB_MAX_SHIFT_MS, null)
                val ntscToPal = findBestOffsetAtScale(obsCues, extCues, null, 23.976 / 25.0, EMB_MAX_SHIFT_MS, null)
                return listOfNotNull(palToNtsc, ntscToPal).maxByOrNull { it.score }
            }
            return null
        }

        private fun findBestOffsetAtScale(
            obsCues: List<Cue>,
            extCues: List<Cue>,
            currentOffsetMs: Long?,
            scale: Double,
            maxShiftMs: Long,
            prevPeakHolder: Array<PrevPeak?>?,
        ): SyncLock? {
            val nObs = obsCues.size
            if (nObs < MIN_OBS_CUES || extCues.size < 5) return null
            val span = obsCues.last().endMs - obsCues.first().startMs
            if (nObs == 2 && span < 2_200L) return null
            if (nObs == 3 && span < 3_500L) return null
            if (nObs >= 4 && span < 4_800L) return null

            val isScaled = abs(scale - 1.0) > 0.005
            val workExt = if (!isScaled) {
                extCues
            } else {
                extCues.map { c ->
                    val ns = (c.startMs * scale).roundToLong()
                    val ne = (c.endMs * scale).roundToLong().coerceAtLeast(ns + 100L)
                    Cue(ns, ne, "")
                }
            }

            val numBins = ((maxShiftMs * 2L) / HIST_BIN_MS).toInt() + 1
            val bins = DoubleArray(numBins)

            fun vote(diffMs: Long, w: Double) {
                if (abs(diffMs) > maxShiftMs) return
                val idx = ((diffMs + maxShiftMs + HIST_BIN_MS / 2L) / HIST_BIN_MS).toInt()
                if (idx in 0 until numBins) bins[idx] += w
            }

            for (e in obsCues) {
                val em = (e.startMs + e.endMs) / 2L
                val kLo = lowerBoundCues(workExt, e.startMs - maxShiftMs - 5_000L)
                for (j in kLo until workExt.size) {
                    val k = workExt[j]
                    if (k.startMs > e.startMs + maxShiftMs + 5_000L) break
                    val km = (k.startMs + k.endMs) / 2L
                    vote(e.startMs - k.startMs, 2.0)
                    vote(em - km, 1.5)
                    vote(e.endMs - k.endMs, 1.0)
                }
            }

            val smooth = DoubleArray(numBins)
            for (b in 0 until numBins) {
                var v = bins[b]
                if (b >= 1) v += 0.75 * bins[b - 1]
                if (b + 1 < numBins) v += 0.75 * bins[b + 1]
                if (b >= 2) v += 0.25 * bins[b - 2]
                if (b + 2 < numBins) v += 0.25 * bins[b + 2]
                smooth[b] = v
            }

            val minPeak = if (nObs == 2) 4.5 else 2.0
            val peaks = ArrayList<Pair<Long, Double>>()
            for (b in 1 until (numBins - 1)) {
                val v = smooth[b]
                if (v >= minPeak && v >= smooth[b - 1] && v >= smooth[b + 1]) {
                    peaks.add((b * HIST_BIN_MS - maxShiftMs) to v)
                }
            }
            peaks.sortByDescending { it.second }

            val candidates = ArrayList<Long>(10)
            fun addCand(d: Long) {
                if (candidates.none { abs(it - d) < 1_200L }) candidates.add(d)
            }
            for ((d, _) in peaks) {
                addCand(d)
                if (candidates.size >= 6) break
            }
            addCand(0L)
            if (currentOffsetMs != null && abs(currentOffsetMs) <= maxShiftMs) {
                addCand(currentOffsetMs)
            }

            val (obsMerged, obsTotal) = mergeIntervals(obsCues.map { it.startMs to it.endMs })
            if (obsTotal < 1_200L) return null
            val winLo = obsCues.first().startMs - 1_800L
            val winHi = obsCues.last().endMs + 1_800L

            data class Eval(val d: Long, val sc: Double, val f1: Double)
            val coarseEvals = ArrayList<Eval>(candidates.size)
            for (baseD in candidates) {
                var bestD = baseD
                var bestSc = -1.0
                var bestF1 = 0.0
                for (step in -3..3) {
                    val d = baseD + step * 100L
                    val (sc, f1) = evaluateOffset(obsCues, obsMerged, obsTotal, winLo, winHi, workExt, d)
                    if (sc > bestSc) {
                        bestSc = sc
                        bestF1 = f1
                        bestD = d
                    }
                }
                coarseEvals.add(Eval(bestD, bestSc, bestF1))
            }
            coarseEvals.sortByDescending { it.sc }
            val evals = ArrayList<Eval>(coarseEvals.size)
            for ((idx, ce) in coarseEvals.withIndex()) {
                if (idx < 2) {
                    var bestD = ce.d
                    var bestSc = ce.sc
                    var bestF1 = ce.f1
                    for (step in -3..3) {
                        val d = ce.d + step * 25L
                        val (sc, f1) = evaluateOffset(obsCues, obsMerged, obsTotal, winLo, winHi, workExt, d)
                        if (sc > bestSc) {
                            bestSc = sc
                            bestF1 = f1
                            bestD = d
                        }
                    }
                    evals.add(Eval(bestD, bestSc, bestF1))
                } else {
                    evals.add(ce)
                }
            }
            evals.sortByDescending { it.sc }
            val top = evals.firstOrNull() ?: return null

            var fineD = top.d
            var fineSc = top.sc
            var fineF1 = top.f1
            for (step in -2..2) {
                val d = top.d + step * 10L
                val (sc, f1) = evaluateOffset(obsCues, obsMerged, obsTotal, winLo, winHi, workExt, d)
                if (sc > fineSc) {
                    fineSc = sc
                    fineF1 = f1
                    fineD = d
                }
            }

            val secondSc = evals.drop(1).firstOrNull { abs(it.d - fineD) >= 2_200L }?.sc ?: 0.0
            val ratio = fineSc / max(secondSc, 0.05)
            val margin = fineSc - secondSc
            val prevPeak = prevPeakHolder?.get(0)
            val agreesPrev = prevPeak != null && prevPeak.nObs == (nObs - 1) && abs(fineD - prevPeak.dMs) <= 300L
            if (!isScaled && prevPeakHolder != null) {
                prevPeakHolder[0] = PrevPeak(fineD, nObs)
            }

            val extremeOff = abs(fineD) > 180_000L
            val confident = when {
                isScaled -> nObs >= 6 && span >= 14_000L && fineF1 >= 0.65 && fineSc >= 0.62 && ratio >= 1.35 && margin >= 0.13
                extremeOff -> (nObs >= 5 && agreesPrev && fineF1 >= 0.54 && fineSc >= 0.54 && ratio >= 1.22 && margin >= 0.09) ||
                    (nObs >= 6 && fineF1 >= 0.52 && fineSc >= 0.52 && ratio >= 1.22 && margin >= 0.09) ||
                    (nObs >= 9 && fineF1 >= 0.46 && fineSc >= 0.46 && ratio >= 1.16 && margin >= 0.075)
                nObs == 2 -> fineF1 >= 0.74 && fineSc >= 0.76 && ratio >= 1.48 && margin >= 0.20
                nObs == 3 -> (agreesPrev && fineF1 >= 0.56 && fineSc >= 0.58 && ratio >= 1.15 && margin >= 0.08) ||
                    (fineF1 >= 0.62 && fineSc >= 0.64 && ratio >= 1.32 && margin >= 0.14)
                nObs == 4 -> (agreesPrev && fineF1 >= 0.50 && fineSc >= 0.52 && ratio >= 1.14 && margin >= 0.075) ||
                    (fineF1 >= 0.50 && fineSc >= 0.52 && ratio >= 1.26 && margin >= 0.11)
                nObs >= 5 -> (agreesPrev && fineF1 >= 0.46 && fineSc >= 0.48 && ratio >= 1.12 && margin >= 0.07) ||
                    (fineF1 >= 0.44 && fineSc >= 0.48 && ratio >= 1.22 && margin >= 0.09) ||
                    (nObs >= 7 && fineF1 >= 0.40 && fineSc >= 0.44 && ratio >= 1.16 && margin >= 0.065) ||
                    (nObs >= 8 && fineF1 >= 0.64 && fineSc >= 0.58 && ratio >= 1.08 && margin >= 0.05) ||
                    (nObs >= 10 && fineF1 >= 0.38 && fineSc >= 0.42 && ratio >= 1.12 && margin >= 0.055)
                else -> false
            }
            if (!confident) return null

            val tMid = (obsCues.first().startMs + obsCues.last().endMs) / 2L
            val slope = if (isScaled) (scale - 1.0) / scale else 0.0
            val localOffsetMs = if (isScaled) {
                (slope * tMid.toDouble() + fineD.toDouble() / scale).roundToLong()
            } else {
                fineD
            }
            return SyncLock(localOffsetMs, fineSc, fineF1, ratio, nObs, if (isScaled) "embedded-fps" else "embedded", slope)
        }

        private fun findBestOffsetFromVad(samples: List<VadSample>, extCues: List<Cue>): VadResult? {
            val n = samples.size
            if (n < VAD_MIN_SAMPLES || extCues.size < 10) return null
            val t0 = samples.first().tMs
            val t1 = samples.last().tMs
            if (t1 - t0 < 9_500L) return null

            val dbs = DoubleArray(n) { samples[it].db }.apply { sort() }
            val p12 = dbs[max(0, floor(n * 0.12).toInt())]
            val p85 = dbs[min(n - 1, floor(n * 0.85).toInt())]
            val dr = p85 - p12
            if (dr < 6.0) return null

            val gridLen = ((t1 - t0) / VAD_STEP_MS).toInt() + 1
            if (gridLen !in 90..450) return null
            val aRaw = DoubleArray(gridLen)
            for (s in samples) {
                val g = ((s.tMs - t0 + VAD_STEP_MS / 2L) / VAD_STEP_MS).toInt()
                if (g in 0 until gridLen) {
                    val norm = ((s.db - p12) / dr).coerceIn(0.0, 1.0)
                    if (norm > aRaw[g]) aRaw[g] = norm
                }
            }

            val a = DoubleArray(gridLen)
            var sumA = 0.0
            var sumA2 = 0.0
            var activeBins = 0
            var bursts = 0
            var firstSp = -1
            var lastSp = -1
            var prevOn = false
            for (g in 0 until gridLen) {
                var acc = 0.0
                var wsum = 0.0
                for (d in -1..1) {
                    val idx = g + d
                    if (idx in 0 until gridLen) {
                        val w = if (d == 0) 2.0 else 1.0
                        acc += w * aRaw[idx]
                        wsum += w
                    }
                }
                val v = acc / wsum
                a[g] = v
                sumA += v
                sumA2 += v * v
                val isOn = v >= 0.42
                if (isOn) {
                    activeBins++
                    if (firstSp < 0) firstSp = g
                    lastSp = g
                    if (!prevOn) bursts++
                }
                prevOn = isOn
            }
            val fracA = activeBins.toDouble() / gridLen
            if (fracA < 0.14 || fracA > 0.85) return null
            if (bursts < 4 || firstSp < 0 || (lastSp - firstSp) * VAD_STEP_MS < 8_000L) return null
            val varA = sumA2 - (sumA * sumA) / gridLen
            if (varA < 0.8) return null

            val kOrigin = t0 - VAD_MAX_SHIFT_MS
            val padSteps = ((VAD_MAX_SHIFT_MS * 2L) / VAD_STEP_MS).toInt()
            val kLen = gridLen + padSteps + 4
            val kGrid = ByteArray(kLen)
            val startI = lowerBoundCues(extCues, kOrigin - 25_000L)
            val kEndTime = t1 + VAD_MAX_SHIFT_MS + 2_000L
            for (i in startI until extCues.size) {
                val c = extCues[i]
                if (c.startMs > kEndTime) break
                val g1 = max(0, ((c.startMs - kOrigin) / VAD_STEP_MS).toInt())
                val g2 = min(kLen - 1, ((c.endMs - kOrigin) / VAD_STEP_MS).toInt())
                for (g in g1..g2) kGrid[g] = 1
            }
            val kPref = IntArray(kLen + 1)
            for (i in 0 until kLen) kPref[i + 1] = kPref[i] + kGrid[i].toInt()

            val maxLag = (VAD_MAX_SHIFT_MS / VAD_STEP_MS).toInt()
            fun corrAt(lag: Int): Double {
                val base = maxLag - lag
                if (base < 0 || base + gridLen > kLen) return -1.0
                val sumK = (kPref[base + gridLen] - kPref[base]).toDouble()
                if (sumK < 8.0 || sumK > gridLen - 8.0) return -1.0
                var dot = 0.0
                for (g in 0 until gridLen) {
                    if (kGrid[base + g].toInt() == 1) dot += a[g]
                }
                val cov = dot - (sumA * sumK) / gridLen
                val varK = sumK - (sumK * sumK) / gridLen
                if (varK < 1.0) return -1.0
                return cov / sqrt(varA * varK)
            }

            val scores = HashMap<Int, Double>(maxLag + 2)
            val coarsePeaks = ArrayList<Pair<Int, Double>>(maxLag + 2)
            var lag = -maxLag
            while (lag <= maxLag) {
                val r = corrAt(lag)
                scores[lag] = r
                coarsePeaks.add(lag to r)
                lag += 2
            }
            coarsePeaks.sortByDescending { it.second }
            val topLags = ArrayList<Int>(3)
            for ((cl, _) in coarsePeaks) {
                if (topLags.none { abs(it - cl) < 20 }) {
                    topLags.add(cl)
                    if (topLags.size >= 3) break
                }
            }
            var bestR = -1.0
            var bestLag = 0
            for (center in topLags) {
                for (l in (center - 2)..(center + 2)) {
                    val r = corrAt(l)
                    if (r > bestR) {
                        bestR = r
                        bestLag = l
                    }
                }
            }
            var secondR = -1.0
            for ((l, r) in scores) {
                if (abs(l - bestLag) >= 20 && r > secondR) secondR = r
            }
            return VadResult(bestLag * VAD_STEP_MS, bestR, secondR, bestR - max(secondR, 0.0))
        }
    }
}
