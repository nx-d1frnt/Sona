package com.sona.player.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {

    @Test
    fun isActiveReflectsCountdownAndEndOfTrack() {
        assertFalse(SleepTimerState().isActive)
        assertFalse(SleepTimerState(remainingMs = 0L, stopAfterCurrentTrack = false).isActive)
        assertTrue(SleepTimerState(remainingMs = 60_000L).isActive)
        assertTrue(SleepTimerState(stopAfterCurrentTrack = true).isActive)
    }

    @Test
    fun formatRemainingHandlesSecondsMinutesAndHours() {
        assertEquals("0:00", SleepTimerState.formatRemaining(0L))
        assertEquals("0:01", SleepTimerState.formatRemaining(1L))
        assertEquals("0:05", SleepTimerState.formatRemaining(5_000L))
        assertEquals("1:00", SleepTimerState.formatRemaining(60_000L))
        assertEquals("14:59", SleepTimerState.formatRemaining(14 * 60_000L + 58_100L))
        assertEquals("1:05:09", SleepTimerState.formatRemaining(3909_000L))
    }
}
