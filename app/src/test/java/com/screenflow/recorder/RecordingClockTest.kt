package com.screenflow.recorder

import com.screenflow.recorder.engine.RecordingClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingClockTest {

    @Test
    fun `time without pauses is relative to the start`() {
        val clock = RecordingClock(1_000L)
        assertEquals(500L, clock.toMediaTimeUs(1_500L))
        assertEquals(0L, clock.toMediaTimeUs(900L))
    }

    @Test
    fun `pauses are cut out without a gap`() {
        val clock = RecordingClock(0L)
        clock.pause(100L)
        clock.resume(400L)
        clock.pause(600L)
        clock.resume(700L)
        assertEquals(100L, clock.toMediaTimeUs(100L))
        assertEquals(100L, clock.toMediaTimeUs(400L))
        assertEquals(300L, clock.toMediaTimeUs(600L))
        assertEquals(400L, clock.toMediaTimeUs(800L))
    }

    @Test
    fun `frames captured before a pause keep their time even if they arrive later`() {
        val clock = RecordingClock(0L)
        clock.pause(100L)
        assertEquals(90L, clock.toMediaTimeUs(90L))
        assertNull(clock.toMediaTimeUs(150L))
        clock.resume(300L)
        assertEquals(90L, clock.toMediaTimeUs(90L))
        assertEquals(100L, clock.toMediaTimeUs(150L))
    }

    @Test
    fun `repeated pause or resume calls are ignored`() {
        val clock = RecordingClock(0L)
        clock.resume(10L)
        clock.pause(100L)
        clock.pause(150L)
        clock.resume(200L)
        clock.resume(250L)
        assertEquals(200L, clock.toMediaTimeUs(300L))
    }
}
