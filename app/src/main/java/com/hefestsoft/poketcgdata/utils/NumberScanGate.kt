package com.hefestsoft.poketcgdata.utils

/** Confirm two matching readings within a short window, allowing missed frames. */
internal class NumberScanGate(private val clockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    private var previous: Pair<String, String>? = null
    private var previousAtMs: Long = 0L

    fun observe(code: Pair<String, String>?): ScannedCardInfo? {
        val now = clockMs()
        if (previous != null && now - previousAtMs > CONFIRM_WINDOW_MS) reset()
        if (code == null) return null
        val last = previous
        previous = code
        previousAtMs = now
        if (last == null || !last.first.equals(code.first, true) || !last.second.equals(code.second, true)) return null
        return ScannedCardInfo(localId = code.first, setTotal = code.second)
    }
    fun reset() { previous = null; previousAtMs = 0L }

    companion object {
        internal const val CONFIRM_WINDOW_MS = 2000L
    }
}
