package com.screenflow.recorder.util

import com.screenflow.recorder.data.model.OrientationOption
import com.screenflow.recorder.data.model.ResolutionPreset
import com.screenflow.recorder.data.model.VideoBitrateOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoDimensions(
    val width: Int,
    val height: Int
)

object RecordingMath {

    /**
     * Berechnet die Zielaufloesung mit erhaltenem Seitenverhaeltnis und
     * 16-Pixel-Ausrichtung (Alignment) fuer maximale Hardware-Encoder-Kompatibilitaet.
     */
    fun calculateVideoDimensions(
        screenWidth: Int,
        screenHeight: Int,
        preset: ResolutionPreset,
        orientation: OrientationOption
    ): VideoDimensions {
        val safeW = max(screenWidth, 320)
        val safeH = max(screenHeight, 320)

        val (orientedW, orientedH) = when (orientation) {
            OrientationOption.AUTO -> safeW to safeH
            OrientationOption.PORTRAIT -> min(safeW, safeH) to max(safeW, safeH)
            OrientationOption.LANDSCAPE -> max(safeW, safeH) to min(safeW, safeH)
        }

        if (preset == ResolutionPreset.NATIVE || preset.shortSidePx <= 0) {
            return VideoDimensions(
                width = alignTo16(orientedW),
                height = alignTo16(orientedH)
            )
        }

        val currentShortSide = min(orientedW, orientedH)
        val scale = if (currentShortSide > preset.shortSidePx) {
            preset.shortSidePx.toDouble() / currentShortSide.toDouble()
        } else {
            1.0
        }

        val targetW = alignTo16((orientedW * scale).roundToInt())
        val targetH = alignTo16((orientedH * scale).roundToInt())
        return VideoDimensions(width = max(targetW, 256), height = max(targetH, 256))
    }

    /**
     * Berechnet eine optimale Bitrate (in bps), wenn der Nutzer "Automatisch" gewaehlt hat.
     */
    fun resolveVideoBitrate(
        dimensions: VideoDimensions,
        fps: Int,
        option: VideoBitrateOption,
        isHevc: Boolean
    ): Int {
        if (option != VideoBitrateOption.AUTO) return option.bps
        val pixelsPerSecond = dimensions.width.toLong() * dimensions.height.toLong() * fps.toLong()
        // Richtwert: ~0.12 Bit pro Pixel fuer H.264, ~0.085 fuer H.265
        val bitsPerPixel = if (isHevc) 0.085 else 0.12
        val rawBitrate = (pixelsPerSecond * bitsPerPixel).toLong()
        return rawBitrate.coerceIn(3_000_000L, 32_000_000L).toInt()
    }

    /**
     * Mischt zwei 16-Bit-PCM-Signale (Internes Audio + Mikrofon) mit Soft-Clipping-Schutz.
     */
    fun mixPcm16(internalSamples: ShortArray, micSamples: ShortArray, count: Int): ByteArray {
        val out = ByteArray(count * 2)
        for (i in 0 until count) {
            val internal = internalSamples[i].toInt()
            val mic = micSamples[i].toInt()
            // Leicht abgesenktes Mischverhaeltnis, damit Sprache ueber Spiel-/App-Sound klar bleibt
            val mixed = ((internal * 0.85f) + (mic * 0.95f))
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            out[i * 2] = (mixed.toInt() and 0xFF).toByte()
            out[i * 2 + 1] = ((mixed.toInt() shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun shortArrayToLeBytes(samples: ShortArray, count: Int): ByteArray {
        val out = ByteArray(count * 2)
        for (i in 0 until count) {
            val s = samples[i].toInt()
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun alignTo16(value: Int): Int {
        val aligned = (value / 16) * 16
        return max(aligned, 16)
    }

    /** Entfernt nur Zeichen, die in Dateinamen verboten sind; Umlaute und Emojis bleiben erhalten. */
    fun sanitizeFileName(name: String): String =
        name.trim()
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            // Ein fuehrender Punkt wuerde die Datei verstecken
            .trimStart('.')
            .trim()

    /** Geschaetzte Aufnahmedauer in Minuten, bis der Speicher (abzueglich Reserve) voll ist. */
    fun estimateRecordingMinutes(freeBytes: Long, videoBps: Int, audioBps: Int, reserveBytes: Long): Long {
        val bytesPerMinute = (videoBps.toLong() + audioBps.toLong()) * 60L / 8L
        if (bytesPerMinute <= 0L) return 0L
        return (freeBytes - reserveBytes).coerceAtLeast(0L) / bytesPerMinute
    }

    fun buildFileName(prefix: String, now: Date = Date()): String {
        val cleanPrefix = sanitizeFileName(prefix).replace(' ', '_').ifBlank { "ScreenFlow" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now)
        return "${cleanPrefix}_${stamp}.mp4"
    }

    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.GERMANY, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.GERMANY, "%.1f MB", mb)
        return String.format(Locale.GERMANY, "%.2f GB", mb / 1024.0)
    }
}
