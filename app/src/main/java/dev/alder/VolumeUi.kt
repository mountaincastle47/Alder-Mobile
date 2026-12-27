package dev.alder

import kotlin.math.roundToInt

/**
 * Pure volume tier and label helpers (API-23 safe) powering the
 * Stremio-Kai-style 4-state speaker icon and centered Volume HUD.
 */
object VolumeUi {
    enum class VolumeTier { MUTED, LOW, MEDIUM, HIGH }

    const val HUD_DURATION_MS = 1_100L

    fun clampPercent(percent: Int): Int = percent.coerceIn(0, 100)

    fun percentFromStream(current: Int, max: Int): Int {
        if (max <= 0 || current <= 0) return 0
        return ((current.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }

    fun tier(percent: Int, muted: Boolean = false): VolumeTier {
        val p = clampPercent(percent)
        return when {
            muted || p <= 0 -> VolumeTier.MUTED
            p <= 33 -> VolumeTier.LOW
            p <= 66 -> VolumeTier.MEDIUM
            else -> VolumeTier.HIGH
        }
    }

    fun formatLabel(percent: Int, muted: Boolean = false): String {
        val p = clampPercent(percent)
        return if (muted || p <= 0) "Muted" else "$p%"
    }
}
