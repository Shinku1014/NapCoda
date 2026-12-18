package com.napcoda.app

import com.napcoda.app.engine.FinalSeekDecision
import com.napcoda.app.engine.TimingMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingMathTest {
    @Test fun computesTimerMinutesWithTailGuard() {
        assertEquals(4, TimingMath.computeTimerMinutes(5 * 60_000L, 60_000L))
        assertEquals(4, TimingMath.computeTimerMinutes(5 * 60_000L + 30_000L, 120_000L))
        assertEquals(1, TimingMath.computeTimerMinutes(30_000L, 120_000L))
        assertEquals(1, TimingMath.computeTimerMinutes(-1L, -10L))
        assertTrue(TimingMath.computeTimerMinutes(0L, 0L) >= 1)
    }

    @Test fun computesFinalSeekDecision() {
        assertEquals(FinalSeekDecision(false, 0L, 0L), TimingMath.computeFinalSeek(30_000L, 40_000L, 60_000L))
        assertEquals(FinalSeekDecision(false, 20_000L, 0L), TimingMath.computeFinalSeek(80_000L, 60_000L, 60_000L))
        assertEquals(FinalSeekDecision(true, 0L, 60_000L), TimingMath.computeFinalSeek(100_000L, 40_000L, 60_000L))
        assertEquals(FinalSeekDecision(true, 1L, 60_000L), TimingMath.computeFinalSeek(100_001L, 40_000L, 60_000L))
        assertEquals(FinalSeekDecision(false, 60_000L, 0L), TimingMath.computeFinalSeek(60_000L, 0L, 0L))
    }
}
