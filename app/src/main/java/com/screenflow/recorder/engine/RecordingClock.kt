package com.screenflow.recorder.engine

/**
 * Rechnet Systemzeit (System.nanoTime-Basis, Mikrosekunden) in Videozeit ohne Pausen um.
 * Bild und Ton nutzen dieselbe Uhr und bleiben dadurch auch nach mehreren Pausen synchron.
 */
class RecordingClock(private val startUs: Long) {

    private class Pause(val fromUs: Long, var untilUs: Long?)

    private val pauses = mutableListOf<Pause>()

    @Synchronized
    fun pause(nowUs: Long) {
        if (pauses.lastOrNull()?.untilUs == null && pauses.isNotEmpty()) return
        pauses += Pause(fromUs = nowUs, untilUs = null)
    }

    @Synchronized
    fun resume(nowUs: Long) {
        val open = pauses.lastOrNull() ?: return
        if (open.untilUs == null) open.untilUs = nowUs
    }

    /** Videozeit zum Zeitpunkt [systemUs]; null, wenn er in die laufende Pause faellt. */
    @Synchronized
    fun toMediaTimeUs(systemUs: Long): Long? {
        var pausedUs = 0L
        for (pause in pauses) {
            if (systemUs < pause.fromUs) break
            val untilUs = pause.untilUs ?: return null
            pausedUs += minOf(systemUs, untilUs) - pause.fromUs
        }
        return (systemUs - startUs - pausedUs).coerceAtLeast(0L)
    }
}
