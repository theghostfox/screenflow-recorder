package com.screenflow.recorder

import com.screenflow.recorder.data.model.OrientationOption
import com.screenflow.recorder.data.model.ResolutionPreset
import com.screenflow.recorder.data.model.VideoBitrateOption
import com.screenflow.recorder.util.RecordingMath
import com.screenflow.recorder.util.VideoDimensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class RecordingMathTest {

    @Test
    fun `calculateVideoDimensions scales down to 720p with 16px alignment`() {
        val dims = RecordingMath.calculateVideoDimensions(
            screenWidth = 1080,
            screenHeight = 2400,
            preset = ResolutionPreset.HD_720,
            orientation = OrientationOption.PORTRAIT
        )
        assertEquals(720, dims.width)
        assertEquals(1600, dims.height)
        assertEquals(0, dims.width % 16)
        assertEquals(0, dims.height % 16)
    }

    @Test
    fun `calculateVideoDimensions honors landscape orientation`() {
        val dims = RecordingMath.calculateVideoDimensions(
            screenWidth = 1080,
            screenHeight = 2340,
            preset = ResolutionPreset.FHD_1080,
            orientation = OrientationOption.LANDSCAPE
        )
        assertTrue(dims.width > dims.height)
        assertEquals(0, dims.width % 16)
        assertEquals(0, dims.height % 16)
    }

    @Test
    fun `resolveVideoBitrate uses lower auto bitrate for HEVC than H264`() {
        val dims = VideoDimensions(1080, 1920)
        val avc = RecordingMath.resolveVideoBitrate(dims, 60, VideoBitrateOption.AUTO, isHevc = false)
        val hevc = RecordingMath.resolveVideoBitrate(dims, 60, VideoBitrateOption.AUTO, isHevc = true)
        assertTrue(hevc < avc)
        assertTrue(hevc >= 3_000_000)
    }

    @Test
    fun `mixPcm16 clamps extreme values without overflow`() {
        val internal = shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE)
        val mic = shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE)
        val mixedBytes = RecordingMath.mixPcm16(internal, mic, 2)
        assertEquals(4, mixedBytes.size)
        val sample0 = ((mixedBytes[1].toInt() shl 8) or (mixedBytes[0].toInt() and 0xFF)).toShort()
        val sample1 = ((mixedBytes[3].toInt() shl 8) or (mixedBytes[2].toInt() and 0xFF)).toShort()
        assertEquals(Short.MAX_VALUE, sample0)
        assertEquals(Short.MIN_VALUE, sample1)
    }

    @Test
    fun `formatDuration formats minutes and hours properly`() {
        assertEquals("00:05", RecordingMath.formatDuration(5_000L))
        assertEquals("02:15", RecordingMath.formatDuration(135_000L))
        assertEquals("01:01:01", RecordingMath.formatDuration(3_661_000L))
    }

    @Test
    fun `buildFileName sanitizes unsafe characters`() {
        val name = RecordingMath.buildFileName("My/Screen:Clip", Date(0L))
        assertTrue(name.startsWith("My_Screen_Clip_"))
        assertTrue(name.endsWith(".mp4"))
        assertTrue(RecordingMath.buildFileName("Grüße an Jörg", Date(0L)).startsWith("Grüße_an_Jörg_"))
        assertTrue(RecordingMath.buildFileName(" ", Date(0L)).startsWith("ScreenFlow_"))
    }

    @Test
    fun `sanitizeFileName keeps umlauts and removes forbidden characters`() {
        assertEquals("Übung für Größe", RecordingMath.sanitizeFileName(" Übung für Größe "))
        assertEquals("a_b_c_d", RecordingMath.sanitizeFileName("a/b\\c:d"))
        assertEquals("versteckt", RecordingMath.sanitizeFileName(".versteckt"))
    }

    @Test
    fun `estimateRecordingMinutes subtracts the reserve`() {
        // 8 Mbit/s = 60 MB pro Minute
        assertEquals(10L, RecordingMath.estimateRecordingMinutes(700_000_000L, 8_000_000, 0, 100_000_000L))
        assertEquals(0L, RecordingMath.estimateRecordingMinutes(50L, 8_000_000, 0, 100L))
    }
}
