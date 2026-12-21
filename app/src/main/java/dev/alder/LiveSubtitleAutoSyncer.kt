package dev.alder

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Full-Timeline Sequence Fingerprinting & Audio-VAD Live Subtitle Auto-Sync for Alder Android.
 *
 * Tier 1 (Primary): Fingerprints live embedded subtitle cues from ExoPlayer against the entire
 *   parsed external subtitle timeline over [-360s, +360s] using a Multi-Anchor Vote Histogram +
 *   Continuous Speech-Interval F1 matcher, plus continuous linear FPS drift tracking.
 * Tier 2 (Fallback): When no embedded text track exists, correlates a 10Hz adaptive audio-VAD
 *   speech-activity envelope against the external subtitle timeline via Pearson correlation.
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

    @Volatile
    var autoOffsetMs: Long = 0L
        private set

    @Volatile
    var statusText: String = ""
        private set

    @Volatile
    var userOverrode: Boolean = false

    @Volatile
    var hasExternalSub: Boolean = false
        private set

    private var extCues: List<Cue> = emptyList()
    private val obsCues = ArrayList<Cue>(24)
    private val locks = ArrayList<Anchor>(8)
    private var appliedOffsetMs: Long? = null
    private var driftSlope: Double = 0.0
    private var driftRefTMs: Long = 0L
    private var driftRefOffsetMs: Long = 0L

    private val vadSamples = ArrayList<VadSample>(420)
    private var vadLastCandMs: Long? = null
    private var vadLocked: Boolean = false

    var onSyncUpdated: ((offsetMs: Long, status: String) -> Unit)? = null

    @Synchronized
    fun loadExternal(content: String, initialOffsetMs: Long = 0L) {
        val parsed = parseCues(content)
        extCues = parsed
        hasExternalSub = parsed.isNotEmpty()
        obsCues.clear()
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLocked = false
        appliedOffsetMs = null
        driftSlope = 0.0
        driftRefTMs = 0L
        driftRefOffsetMs = 0L
        userOverrode = false
        autoOffsetMs = initialOffsetMs
        statusText = if (hasExternalSub) "Syncing…" else ""
    }

    @Synchronized
    fun clear() {
        extCues = emptyList()
        hasExternalSub = false
        obsCues.clear()
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLocked = false
        appliedOffsetMs = null
        driftSlope = 0.0
        userOverrode = false
        autoOffsetMs = 0L
        statusText = ""
    }

    @Synchronized
    fun onSeek() {
        obsCues.clear()
        vadSamples.clear()
        vadLastCandMs = null
    }

    @Synchronized
    fun forceResync() {
        obsCues.clear()
        locks.clear()
        vadSamples.clear()
        vadLastCandMs = null
        vadLocked = false
        appliedOffsetMs = null
        driftSlope = 0.0
        userOverrode = false
        autoOffsetMs = 0L
        statusText = if (hasExternalSub) "Syncing…" else ""
        onSyncUpdated?.invoke(0L, statusText)
    }

    @Synchronized
    fun onManualDelayAdjusted() {
        userOverrode = true
    }

    /**
     * Feed an observed embedded cue interval (in media PTS ms).
     * Returns the newly locked/refined SyncLock if an update was applied.
     */
    @Synchronized
    fun onEmbeddedCue(startMs: Long, endMsRaw: Long): SyncLock? {
        if (!hasExternalSub || userOverrode || extCues.size < 5) return null
        if (startMs < 0L) return null
        val endMs = if (endMsRaw > startMs + 80L) endMsRaw else startMs + 1_800L
        if (endMs - startMs > 25_000L) return null

        // Deduplicate near-identical cue starts
        for (i in (obsCues.size - 1) downTo max(0, obsCues.size - 4)) {
            if (abs(obsCues[i].startMs - startMs) < 60L) {
                if (endMs > obsCues[i].endMs) {
                    obsCues[i] = obsCues[i].copy(endMs = endMs)
                }
                return null
            }
        }

        // Reset sliding window on seeks or long jumps
        if (obsCues.isNotEmpty()) {
            val prev = obsCues.last().startMs
            if (startMs < prev - 2_000L || startMs > prev + 45_000L) {
                obsCues.clear()
            }
        }

        obsCues.add(Cue(startMs, endMs, ""))
        if (obsCues.size > MAX_OBS_CUES) {
            obsCues.removeAt(0)
        }

        if (obsCues.size < MIN_OBS_CUES) return null
        val lock = findBestOffsetFromCues(obsCues, extCues, appliedOffsetMs) ?: return null
        return applyLock(lock)
    }

    /**
     * Feed a 10Hz audio RMS dB measurement when no embedded text track is available.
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

        if (vadSamples.size < VAD_MIN_SAMPLES || vadSamples.size % 20 != 0) return null
        val res = findBestOffsetFromVad(vadSamples, extCues) ?: return null
        val strong = res.r >= 0.30 && res.margin >= 0.09
        var confirmed = false
        if (!strong && res.r >= 0.22 && res.margin >= 0.05) {
            val prevCand = vadLastCandMs
            if (prevCand != null && abs(prevCand - res.offsetMs) <= 550L) {
                confirmed = true
            } else {
                vadLastCandMs = res.offsetMs
            }
        }
        if (!strong && !confirmed) return null

        vadLocked = true
        val finalOffset = if (abs(res.offsetMs) >= MIN_APPLY_OFFSET_MS) res.offsetMs else 0L
        appliedOffsetMs = finalOffset
        autoOffsetMs = finalOffset
        statusText = if (finalOffset == 0L) {
            "Auto-Sync: in sync"
        } else {
            "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, finalOffset / 1000.0)}s"
        }
        onSyncUpdated?.invoke(finalOffset, statusText)
        return SyncLock(finalOffset, res.r, res.r, res.r / max(res.secondR, 0.05), vadSamples.size, "audio")
    }

    /**
     * Return all external subtitle cue lines active at [mediaPosMs] with current auto-sync + manual delay.
     * Sign convention matches mpv: positive delay shows subtitles LATER -> lookup at (mediaPosMs - totalDelayMs).
     */
    @Synchronized
    fun activeLinesAt(mediaPosMs: Long, manualDelayMs: Long = 0L): List<String> {
        if (!hasExternalSub || extCues.isEmpty()) return emptyList()
        var effectiveAuto = autoOffsetMs
        if (!userOverrode && abs(driftSlope) >= 0.008 && driftRefTMs > 0L) {
            effectiveAuto = driftRefOffsetMs + ((mediaPosMs - driftRefTMs) * driftSlope).roundToLong()
        }
        val targetMs = mediaPosMs - effectiveAuto - manualDelayMs
        if (targetMs < 0L) return emptyList()

        // Binary search first cue with startMs > targetMs, then scan backwards up to 25s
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
        if (cur == null) {
            val chosen = if (abs(lock.offsetMs) < MIN_APPLY_OFFSET_MS) 0L else lock.offsetMs
            appliedOffsetMs = chosen
            autoOffsetMs = chosen
            statusText = if (chosen == 0L) {
                "Auto-Sync: in sync"
            } else {
                "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, chosen / 1000.0)}s"
            }
            onSyncUpdated?.invoke(chosen, statusText)
            return lock.copy(offsetMs = chosen)
        } else if (abs(lock.offsetMs - cur) >= UPDATE_HYSTERESIS_MS) {
            appliedOffsetMs = lock.offsetMs
            autoOffsetMs = lock.offsetMs
            statusText = "Auto-Sync: ${"%+.2f".format(java.util.Locale.US, lock.offsetMs / 1000.0)}s"
            onSyncUpdated?.invoke(lock.offsetMs, statusText)
            return lock
        }
        return null
    }

    companion object {
        private const val EMB_MAX_SHIFT_MS = 360_000L
        private const val VAD_MAX_SHIFT_MS = 120_000L
        private const val HIST_BIN_MS = 100L
        private const val MIN_APPLY_OFFSET_MS = 280L
        private const val UPDATE_HYSTERESIS_MS = 300L
        private const val MAX_OBS_CUES = 18
        private const val MIN_OBS_CUES = 4
        private const val MIN_OBS_SPAN_MS = 10_000L
        private const val VAD_STEP_MS = 100L
        private const val VAD_MIN_SAMPLES = 240
        private const val VAD_MAX_SAMPLES = 400

        private val htmlTagRegex = Regex("<[^>]+>")
        private val assTagRegex = Regex("\\{[^}]*\\}")
        private val srtTsRegex = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
        private val mmssTsRegex = Regex("(\\d{1,2}):(\\d{2})[,.](\\d{1,3})")
        private val assTsRegex = Regex("(\\d+):(\\d{2}):(\\d{2})[.:](\\d{1,2})")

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
                val lines = content.lines()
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

        private fun mergeIntervals(intervals: List<Pair<Long, Long>>): Pair<List<Pair<Long, Long>>, Long> {
            if (intervals.isEmpty()) return emptyList<Pair<Long, Long>>() to 0L
            val sorted = intervals.sortedBy { it.first }
            val out = ArrayList<Pair<Long, Long>>(sorted.size)
            var curS = sorted[0].first
            var curE = sorted[0].second
            for (i in 1 until sorted.size) {
                val (s, e) = sorted[i]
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
            for (i in kLo until extCues.size) {
                val k = extCues[i]
                val ks = k.startMs + deltaMs
                if (ks > winHi) break
                val ke = k.endMs + deltaMs
                if (ke >= winLo) {
                    kStarts.add(ks)
                    val cs = max(ks, winLo)
                    val ce = min(ke, winHi)
                    if (ce > cs) shifted.add(cs to ce)
                }
            }
            if (shifted.isEmpty()) return 0.0 to 0.0

            val (kMerged, kTotal) = mergeIntervals(shifted)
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
            var kIdx = 0
            val kn = kStarts.size
            for (o in obsCues) {
                val es = o.startMs
                while (kIdx + 1 < kn && kStarts[kIdx + 1] < es) kIdx++
                var bestErr = Long.MAX_VALUE
                if (kIdx < kn) bestErr = min(bestErr, abs(es - kStarts[kIdx]))
                if (kIdx + 1 < kn) bestErr = min(bestErr, abs(es - kStarts[kIdx + 1]))
                if (bestErr < 420L) {
                    startSum += 1.0 - (bestErr.toDouble() / 420.0)
                }
            }
            val startMatch = startSum / obsCues.size.toDouble()
            return (0.62 * f1 + 0.38 * startMatch) to f1
        }

        fun findBestOffsetFromCues(
            obsCues: List<Cue>,
            extCues: List<Cue>,
            currentOffsetMs: Long? = null,
        ): SyncLock? {
            findBestOffsetAtScale(obsCues, extCues, currentOffsetMs, 1.0)?.let { return it }
            // Fallback for PAL<->NTSC framerate mismatch (e.g. 25fps subtitle on 23.976fps movie):
            // constant-offset matching smears over a 40-60s window, so check standard 25<->23.976 scales!
            if (obsCues.size >= 7) {
                val palToNtsc = findBestOffsetAtScale(obsCues, extCues, null, 25.0 / 23.976)
                val ntscToPal = findBestOffsetAtScale(obsCues, extCues, null, 23.976 / 25.0)
                return listOfNotNull(palToNtsc, ntscToPal).maxByOrNull { it.score }
            }
            return null
        }

        private fun findBestOffsetAtScale(
            obsCues: List<Cue>,
            extCues: List<Cue>,
            currentOffsetMs: Long?,
            scale: Double,
        ): SyncLock? {
            val nObs = obsCues.size
            if (nObs < MIN_OBS_CUES || extCues.size < 5) return null
            val span = obsCues.last().endMs - obsCues.first().startMs
            if (span < MIN_OBS_SPAN_MS) return null

            val workExt = if (abs(scale - 1.0) < 1e-6) {
                extCues
            } else {
                extCues.map { c ->
                    val ns = (c.startMs * scale).roundToLong()
                    val ne = (c.endMs * scale).roundToLong().coerceAtLeast(ns + 100L)
                    Cue(ns, ne, "")
                }
            }

            val numBins = ((EMB_MAX_SHIFT_MS * 2L) / HIST_BIN_MS).toInt() + 1
            val bins = DoubleArray(numBins)

            fun vote(diffMs: Long, w: Double) {
                if (abs(diffMs) > EMB_MAX_SHIFT_MS) return
                val idx = ((diffMs + EMB_MAX_SHIFT_MS + HIST_BIN_MS / 2L) / HIST_BIN_MS).toInt()
                if (idx in 0 until numBins) bins[idx] += w
            }

            for (e in obsCues) {
                val em = (e.startMs + e.endMs) / 2L
                val kLo = lowerBoundCues(workExt, e.startMs - EMB_MAX_SHIFT_MS - 5_000L)
                for (j in kLo until workExt.size) {
                    val k = workExt[j]
                    if (k.startMs > e.startMs + EMB_MAX_SHIFT_MS + 5_000L) break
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

            val peaks = ArrayList<Pair<Long, Double>>()
            for (b in 1 until (numBins - 1)) {
                val v = smooth[b]
                if (v > 1.5 && v >= smooth[b - 1] && v >= smooth[b + 1]) {
                    peaks.add((b * HIST_BIN_MS - EMB_MAX_SHIFT_MS) to v)
                }
            }
            peaks.sortByDescending { it.second }

            val candidates = ArrayList<Long>(14)
            fun addCand(d: Long) {
                if (candidates.none { abs(it - d) < 1_200L }) candidates.add(d)
            }
            for ((d, _) in peaks) {
                addCand(d)
                if (candidates.size >= 12) break
            }
            addCand(0L)
            if (currentOffsetMs != null && abs(currentOffsetMs) <= EMB_MAX_SHIFT_MS) {
                addCand(currentOffsetMs)
            }

            val (obsMerged, obsTotal) = mergeIntervals(obsCues.map { it.startMs to it.endMs })
            if (obsTotal < 1_500L) return null
            val winLo = obsCues.first().startMs - 2_000L
            val winHi = obsCues.last().endMs + 2_000L

            data class Eval(val d: Long, val sc: Double, val f1: Double)
            val evals = ArrayList<Eval>(candidates.size)
            for (baseD in candidates) {
                var bestD = baseD
                var bestSc = -1.0
                var bestF1 = 0.0
                for (step in -10..10) {
                    val d = baseD + step * 50L
                    val (sc, f1) = evaluateOffset(obsCues, obsMerged, obsTotal, winLo, winHi, workExt, d)
                    if (sc > bestSc) {
                        bestSc = sc
                        bestF1 = f1
                        bestD = d
                    }
                }
                evals.add(Eval(bestD, bestSc, bestF1))
            }
            evals.sortByDescending { it.sc }
            val top = evals.firstOrNull() ?: return null

            var fineD = top.d
            var fineSc = top.sc
            var fineF1 = top.f1
            for (step in -6..6) {
                val d = top.d + step * 10L
                val (sc, f1) = evaluateOffset(obsCues, obsMerged, obsTotal, winLo, winHi, workExt, d)
                if (sc > fineSc) {
                    fineSc = sc
                    fineF1 = f1
                    fineD = d
                }
            }

            val secondSc = evals.drop(1).firstOrNull { abs(it.d - fineD) >= 2_500L }?.sc ?: 0.0
            val ratio = fineSc / max(secondSc, 0.05)
            val margin = fineSc - secondSc

            val isScaled = abs(scale - 1.0) > 0.005
            val confident = if (isScaled) {
                fineF1 >= 0.55 && fineSc >= 0.54 && ratio >= 1.25 && margin >= 0.10
            } else {
                fineF1 >= 0.42 && (
                    (nObs == 4 && fineF1 >= 0.62 && fineSc >= 0.60 && ratio >= 1.48 && margin >= 0.15) ||
                    (nObs >= 5 && fineSc >= 0.52 && ratio >= 1.30 && margin >= 0.11) ||
                    (nObs >= 7 && fineSc >= 0.46 && ratio >= 1.18 && margin >= 0.07) ||
                    (nObs >= 8 && fineF1 >= 0.70 && fineSc >= 0.62 && ratio >= 1.07 && margin >= 0.045) ||
                    (nObs >= 11 && fineSc >= 0.43 && ratio >= 1.12 && margin >= 0.055)
                )
            }
            if (!confident) return null

            // Convert (scale, fineD) into local delay at window midpoint tMid + exact linear drift slope:
            // emb_t = scale * raw_t + fineD => raw_t = (emb_t - fineD) / scale
            // delay(emb_t) = emb_t - raw_t = ((scale - 1) / scale) * emb_t + fineD / scale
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
            if (t1 - t0 < 22_000L) return null

            val dbs = DoubleArray(n) { samples[it].db }.apply { sort() }
            val p20 = dbs[max(0, floor(n * 0.20).toInt())]
            val p85 = dbs[min(n - 1, floor(n * 0.85).toInt())]
            val dr = p85 - p20
            if (dr < 6.0) return null
            val thr = max(-48.0, p20 + 0.42 * dr)

            val gridLen = ((t1 - t0) / VAD_STEP_MS).toInt() + 1
            if (gridLen !in 200..500) return null
            val aRaw = ByteArray(gridLen)
            for (s in samples) {
                val g = ((s.tMs - t0 + VAD_STEP_MS / 2L) / VAD_STEP_MS).toInt()
                if (g in 0 until gridLen && s.db >= thr) aRaw[g] = 1
            }

            val a = ByteArray(gridLen)
            var sumA = 0.0
            for (g in 0 until gridLen) {
                var cnt = 0
                for (d in -1..1) {
                    val idx = g + d
                    if (idx in 0 until gridLen && aRaw[idx].toInt() == 1) cnt++
                }
                if (cnt >= 2) {
                    a[g] = 1
                    sumA += 1.0
                }
            }
            val fracA = sumA / gridLen
            if (fracA < 0.08 || fracA > 0.88) return null
            val varA = sumA - (sumA * sumA) / gridLen
            if (varA < 1.0) return null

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
                if (sumK < 10.0 || sumK > gridLen - 10.0) return -1.0
                var dot = 0
                for (g in 0 until gridLen) {
                    if (a[g].toInt() == 1 && kGrid[base + g].toInt() == 1) dot++
                }
                val cov = dot - (sumA * sumK) / gridLen
                val varK = sumK - (sumK * sumK) / gridLen
                if (varK < 1.0) return -1.0
                return cov / sqrt(varA * varK)
            }

            val scores = HashMap<Int, Double>(maxLag + 2)
            var bestR = -1.0
            var bestLag = 0
            var lag = -maxLag
            while (lag <= maxLag) {
                val r = corrAt(lag)
                scores[lag] = r
                if (r > bestR) {
                    bestR = r
                    bestLag = lag
                }
                lag += 2
            }
            for (l in (bestLag - 2)..(bestLag + 2)) {
                val r = corrAt(l)
                if (r > bestR) {
                    bestR = r
                    bestLag = l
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
