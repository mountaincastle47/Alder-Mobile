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
        val isProvisional: Boolean = false,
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

    @Volatile private var extCues: List<Cue> = emptyList()
    private val obsCues = ArrayList<Cue>(24)
    private var prevTop: PrevPeak? = null
    private val locks = ArrayList<Anchor>(8)
    @Volatile private var appliedOffsetMs: Long? = null
    private var provisionalLock: Boolean = false
    @Volatile private var driftSlope: Double = 0.0
    @Volatile private var driftRefTMs: Long = 0L
    @Volatile private var driftRefOffsetMs: Long = 0L
    private var currentCacheKey: String? = null

    private val vadSamples = ArrayList<VadSample>(680)
    private var vadLastCandMs: Long? = null
    private var vadLastCandAtMs: Long = 0L
    private var vadLocked: Boolean = false
    private var vadLockedR: Double = -1.0
    private var cachedLock: Boolean = false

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
        vadLockedR = -1.0
        cachedLock = false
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
            cachedLock = true
            // Keep embeddedLocked=false so live embedded cues can silently verify/refine stale caches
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
        vadLockedR = -1.0
        cachedLock = false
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
        vadLockedR = -1.0
        cachedLock = false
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
     * When [isProvisional] is true, the end time is only a placeholder estimate until the cue closes;
     * we never lock solely on guessed provisional end times.
     */
    @Synchronized
    fun onEmbeddedCue(startMs: Long, endMsRaw: Long, isProvisional: Boolean = false): SyncLock? {
        if (!hasExternalSub || userOverrode || extCues.size < 5) return null
        if (startMs < 0L) return null
        val endMs = if (endMsRaw > startMs + 80L) endMsRaw else startMs + 1_800L
        if (endMs - startMs > 25_000L) return null

        var updatedExisting = false
        for (i in (obsCues.size - 1) downTo max(0, obsCues.size - 4)) {
            if (abs(obsCues[i].startMs - startMs) < 80L) {
                val prev = obsCues[i]
                if ((prev.isProvisional && !isProvisional) || abs(endMs - prev.endMs) >= 120L) {
                    obsCues[i] = prev.copy(endMs = endMs, isProvisional = isProvisional)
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
            obsCues.add(Cue(startMs, endMs, "", isProvisional = isProvisional))
            if (obsCues.size > MAX_OBS_CUES) {
                obsCues.removeAt(0)
            }
        }

        val completedCount = obsCues.count { !it.isProvisional }
        if (obsCues.size < MIN_OBS_CUES || (isProvisional && obsCues.size < 3) || completedCount < 2) return null
        val holder = arrayOf(prevTop)
        val lock = findBestOffsetFromCues(obsCues, extCues, appliedOffsetMs, holder)
        prevTop = holder[0]
        if (lock == null) return null
        return applyLock(lock)
    }

    /**
     * Feed a 20Hz (50ms) audio RMS dB measurement when no embedded text track is available.
     * Supports 2-stage progressive refinement (fast lock at ~10-12s, silent refinement if r improves >= 0.08).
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

        if (vadSamples.size < VAD_MIN_SAMPLES || vadSamples.size % 10 != 0) return null
        val res = findBestOffsetFromVad(vadSamples, extCues) ?: return null
        val absOff = abs(res.offsetMs)
        val strong: Boolean
        val candR: Double
        val candM: Double
        val candDt = 3_000L
        if (absOff <= 15_000L) {
            strong = res.r >= 0.50 && res.margin >= 0.14
            candR = 0.42; candM = 0.11
        } else {
            strong = false
            candR = 0.60; candM = 0.18
        }
        var confirmed = false
        if (!strong && res.r >= candR && res.margin >= candM) {
            val prevCand = vadLastCandMs
            if (prevCand != null && (posMs - vadLastCandAtMs) >= candDt && abs(prevCand - res.offsetMs) <= 250L) {
                confirmed = true
            } else if (prevCand == null || abs(prevCand - res.offsetMs) > 250L) {
                vadLastCandMs = res.offsetMs
                vadLastCandAtMs = posMs
            }
        } else if (!strong) {
            vadLastCandMs = null
            vadLastCandAtMs = 0L
        }
        if (!strong && !confirmed) return null

        val isFinal = vadSamples.size >= 440 || (res.r >= 0.58 && res.margin >= 0.16)
        val shouldUpdate = appliedOffsetMs == null ||
            (res.r >= vadLockedR + 0.12 && abs(res.offsetMs - (appliedOffsetMs ?: 0L)) >= 250L)
        if (isFinal) vadLocked = true
        if (!shouldUpdate) return null

        val finalOffset = if (abs(res.offsetMs) >= MIN_APPLY_OFFSET_MS) res.offsetMs else 0L
        appliedOffsetMs = finalOffset
        autoOffsetMs = finalOffset
        vadLockedR = res.r
        if (res.r >= 0.50 && res.margin >= 0.14) {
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

    fun activeLinesAt(mediaPosMs: Long, extraManualMs: Long = 0L): List<String> {
        val cues = extCues
        if (!hasExternalSub || cues.isEmpty()) return emptyList()
        var effectiveOffset = totalDelayMs
        val slope = driftSlope
        val refT = driftRefTMs
        if (!userOverrode && abs(slope) >= 0.008 && refT > 0L) {
            effectiveOffset = (driftRefOffsetMs + ((mediaPosMs - refT) * slope).roundToLong()) + manualDelayMs
        }
        val targetMs = mediaPosMs - effectiveOffset - extraManualMs
        if (targetMs < 0L) return emptyList()

        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= targetMs) lo = mid + 1 else hi = mid
        }
        val active = ArrayList<String>(2)
        var i = lo - 1
        while (i >= 0 && targetMs - cues[i].startMs <= 25_000L) {
            val c = cues[i]
            if (targetMs in c.startMs..c.endMs && c.text.isNotEmpty()) {
                active.add(c.text)
            }
            i--
        }
        if (active.size > 1) active.reverse()
        return active
    }

    private fun applyLock(lock: SyncLock): SyncLock? {
        val cur = appliedOffsetMs
        val isProv = lock.cueCount == 2 || obsCues.any { it.isProvisional }
        if (cur != null && !provisionalLock) {
            val (curMerged, curTotal) = mergeIntervals(obsCues.map { it.startMs to it.endMs })
            val curWinLo = obsCues.first().startMs - 1_800L
            val curWinHi = obsCues.last().endMs + 1_800L
            val (curSc, curF1) = if (curTotal >= 1_200L) {
                evaluateOffset(obsCues, curMerged, curTotal, curWinLo, curWinHi, extCues, cur)
            } else 0.0 to 0.0
            if (curSc >= 0.42) return null
            if (abs(lock.offsetMs - cur) < 600L || lock.cueCount < 4 || lock.score < curSc + 0.22) return null
        }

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

        if (!isProv && lock.cueCount >= 4) embeddedLocked = true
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
        } else if (!provisionalLock) {
            cachedLock = false
            appliedOffsetMs = lock.offsetMs
            autoOffsetMs = lock.offsetMs
            statusText = "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, lock.offsetMs / 1000.0)}s"
            onSyncUpdated?.invoke(lock.offsetMs, statusText)
            currentCacheKey?.let {
                sessionCache[it] = CachedSync(autoOffsetMs, driftSlope, tMid, System.currentTimeMillis())
                notifyCacheChanged()
            }
            return lock.copy(offsetMs = autoOffsetMs)
        } else {
            if (abs(lock.offsetMs - cur) >= UPDATE_HYSTERESIS_MS || !isProv) {
                provisionalLock = isProv
                if (abs(lock.offsetMs - cur) >= UPDATE_HYSTERESIS_MS) {
                    cachedLock = false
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
        }
        return null
    }

    companion object {
        private const val FAST_MAX_SHIFT_MS = 180_000L
        private const val EMB_MAX_SHIFT_MS = 360_000L
        private const val VAD_MAX_SHIFT_MS = 45_000L
        private const val HIST_BIN_MS = 100L
        private const val MIN_APPLY_OFFSET_MS = 80L
        private const val UPDATE_HYSTERESIS_MS = 60L
        private const val MAX_OBS_CUES = 18
        private const val MIN_OBS_CUES = 2
        private const val VAD_STEP_MS = 50L
        private const val VAD_MIN_SAMPLES = 240
        private const val VAD_MAX_SAMPLES = 600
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
            var startW = 0.0
            var endSum = 0.0
            var endCount = 0
            var kIdx = 0
            val kn = kStarts.size
            for (oi in obsCues.indices) {
                val o = obsCues[oi]
                val isTurn = oi == 0 || (o.startMs - obsCues[oi - 1].endMs) >= 400L
                val w = if (isTurn) 2.0 else 1.0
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
                if (bestS < 450L) startSum += w * (1.0 - (bestS.toDouble() / 450.0))
                startW += w
                if (!o.isProvisional) {
                    if (bestE < 480L) endSum += 1.0 - (bestE.toDouble() / 480.0)
                    endCount++
                }
            }
            val startMatch = if (startW > 0.0) startSum / startW else 0.0
            val endMatch = if (endCount > 0) endSum / endCount.toDouble() else startMatch
            val onsetMatch = 0.82 * startMatch + 0.18 * endMatch
            return (0.50 * f1 + 0.50 * onsetMatch) to f1
        }

        private fun refineOffsetWeightedMedian(obsCues: List<Cue>, workExt: List<Cue>, baseD: Long): Long {
            val residuals = ArrayList<Pair<Long, Double>>(obsCues.size)
            for (oi in obsCues.indices) {
                val o = obsCues[oi]
                val isTurn = oi == 0 || (o.startMs - obsCues[oi - 1].endMs) >= 400L
                val w = if (isTurn) 2.0 else 1.0
                val targetK = o.startMs - baseD
                val kLo = lowerBoundCues(workExt, targetK - 600L)
                var bestErr = Long.MAX_VALUE
                var bestR = 0L
                var found = false
                for (j in kLo until workExt.size) {
                    val ks = workExt[j].startMs
                    if (ks > targetK + 600L) break
                    val r = o.startMs - ks - baseD
                    val ae = abs(r)
                    if (ae < bestErr) {
                        bestErr = ae
                        bestR = r
                        found = true
                    }
                }
                if (found && bestErr <= 450L) {
                    residuals.add(bestR to w)
                }
            }
            if (residuals.size < 2) return baseD
            residuals.sortBy { it.first }
            val med = residuals[residuals.size / 2].first
            val devs = LongArray(residuals.size) { abs(residuals[it].first - med) }.apply { sort() }
            val mad = devs[devs.size / 2]
            val thresh = max(80L, (mad * 2.5).roundToLong())
            val filtered = residuals.filter { abs(it.first - med) <= thresh }
            val totalW = filtered.sumOf { it.second }
            if (filtered.isEmpty() || totalW <= 0.0) return baseD
            var acc = 0.0
            for ((r, w) in filtered) {
                acc += w
                if (acc >= totalW * 0.5) return baseD + r
            }
            return baseD + filtered.last().first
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
            val medD = refineOffsetWeightedMedian(obsCues, workExt, top.d)
            val (medSc, medF1) = evaluateOffset(obsCues, obsMerged, obsTotal, winLo, winHi, workExt, medD)
            if (medSc >= fineSc - 0.015) {
                fineD = medD
                fineSc = max(fineSc, medSc)
                fineF1 = medF1
            }
            val polishBase = fineD
            for (step in -2..2) {
                val d = polishBase + step * 10L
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
            if (gridLen !in 180..900) return null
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
                val baseV = acc / wsum
                var flux = 0.0
                if (g > 1) {
                    val diff = baseV - aRaw[g - 2]
                    if (diff > 0.12) flux = min(0.45, diff * 0.8)
                }
                val v = min(1.35, baseV + flux)
                a[g] = v
                sumA += v
                sumA2 += v * v
                val isOn = baseV >= 0.42
                if (isOn) {
                    activeBins++
                    if (firstSp < 0) firstSp = g
                    lastSp = g
                    if (!prevOn) bursts++
                }
                prevOn = isOn
            }
            val fracA = activeBins.toDouble() / gridLen
            if (fracA < 0.12 || fracA > 0.88) return null
            if (bursts < 5 || firstSp < 0 || (lastSp - firstSp) * VAD_STEP_MS < 12_000L) return null
            val varA = sumA2 - (sumA * sumA) / gridLen
            if (varA < 1.2) return null

            val kOrigin = t0 - VAD_MAX_SHIFT_MS
            val padSteps = ((VAD_MAX_SHIFT_MS * 2L) / VAD_STEP_MS).toInt()
            val kLen = gridLen + padSteps + 4
            val kGrid = FloatArray(kLen)
            val onsetSteps = (300L / VAD_STEP_MS).toInt()
            val startI = lowerBoundCues(extCues, kOrigin - 25_000L)
            val kEndTime = t1 + VAD_MAX_SHIFT_MS + 2_000L
            for (i in startI until extCues.size) {
                val c = extCues[i]
                if (c.startMs > kEndTime) break
                val g1 = max(0, ((c.startMs - kOrigin) / VAD_STEP_MS).toInt())
                val g2 = min(kLen - 1, ((c.endMs - kOrigin) / VAD_STEP_MS).toInt())
                val gOn = min(g2, g1 + onsetSteps - 1)
                for (g in g1..gOn) kGrid[g] = 1.5f
                for (g in (gOn + 1)..g2) kGrid[g] = 1.0f
            }
            val kPref = DoubleArray(kLen + 1)
            val k2Pref = DoubleArray(kLen + 1)
            for (i in 0 until kLen) {
                val kv = kGrid[i].toDouble()
                kPref[i + 1] = kPref[i] + kv
                k2Pref[i + 1] = k2Pref[i] + kv * kv
            }

            val maxLag = (VAD_MAX_SHIFT_MS / VAD_STEP_MS).toInt()
            fun corrAt(lag: Int): Double {
                val base = maxLag - lag
                if (base < 0 || base + gridLen > kLen) return -1.0
                val sumK = kPref[base + gridLen] - kPref[base]
                if (sumK < 12.0) return -1.0
                val sumK2 = k2Pref[base + gridLen] - k2Pref[base]
                val varK = sumK2 - (sumK * sumK) / gridLen
                if (varK < 1.5) return -1.0
                var dot = 0.0
                for (g in 0 until gridLen) {
                    val kv = kGrid[base + g]
                    if (kv > 0f) dot += a[g] * kv.toDouble()
                }
                val cov = dot - (sumA * sumK) / gridLen
                return cov / sqrt(varA * varK)
            }

            val scores = HashMap<Int, Double>(maxLag + 2)
            val coarsePeaks = ArrayList<Pair<Int, Double>>(maxLag + 2)
            var lag = -maxLag
            while (lag <= maxLag) {
                val r = corrAt(lag)
                scores[lag] = r
                coarsePeaks.add(lag to r)
                lag += 4
            }
            coarsePeaks.sortByDescending { it.second }
            val topLags = ArrayList<Int>(3)
            for ((cl, _) in coarsePeaks) {
                if (topLags.none { abs(it - cl) < 40 }) {
                    topLags.add(cl)
                    if (topLags.size >= 3) break
                }
            }
            var bestR = -1.0
            var bestLag = 0
            for (center in topLags) {
                for (l in (center - 4)..(center + 4)) {
                    val r = corrAt(l)
                    if (r > bestR) {
                        bestR = r
                        bestLag = l
                    }
                }
            }
            var subLag = bestLag.toDouble()
            val rPrev = corrAt(bestLag - 1)
            val rNext = corrAt(bestLag + 1)
            val denom = rPrev - 2.0 * bestR + rNext
            if (abs(denom) > 1e-6) {
                val frac = 0.5 * (rPrev - rNext) / denom
                if (frac in -0.5..0.5) subLag = bestLag + frac
            }
            var secondR = -1.0
            for ((l, r) in scores) {
                if (abs(l - bestLag) >= 40 && r > secondR) secondR = r
            }
            val zeroR = corrAt(0)
            var finalLag = subLag
            var finalR = bestR
            if (zeroR >= bestR - 0.08 && zeroR >= 0.35) {
                finalLag = 0.0
                finalR = zeroR
            }
            return VadResult((finalLag * VAD_STEP_MS).roundToLong(), finalR, secondR, finalR - max(secondR, 0.0))
        }
    }
}
