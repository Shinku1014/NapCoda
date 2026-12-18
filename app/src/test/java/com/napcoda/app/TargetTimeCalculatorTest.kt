package com.napcoda.app

import com.napcoda.app.data.TargetTimeCalculator as C
import com.napcoda.app.data.ParsedHms
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class TargetTimeCalculatorTest {
    private val zone = ZoneId.of("UTC")
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()
    @Test fun futureToday() { assertEquals(ms("2025-01-01T13:00:15Z"), C.computeNextTargetEpochMs(ms("2025-01-01T12:00:00Z"), 13, 0, 15, zone)) }
    @Test fun pastAndEqualRollOver() {
        val expected = ms("2025-01-02T13:00:15Z")
        assertEquals(expected, C.computeNextTargetEpochMs(ms("2025-01-01T13:00:15Z"), 13, 0, 15, zone))
        assertEquals(expected, C.computeNextTargetEpochMs(ms("2025-01-01T14:00:00Z"), 13, 0, 15, zone))
    }
    @Test fun adjustmentAndFloor() {
        assertEquals(900_000L, C.adjustTargetEpochMs(600_000, 5, 0))
        assertEquals(300_000L, C.adjustTargetEpochMs(600_000, -5, 0))
        assertEquals(60_000L, C.adjustTargetEpochMs(120_000, -5, 0))
    }
    @Test fun formats() {
        assertEquals("13:00:15", C.formatHms(ms("2025-01-01T13:00:15Z"), zone))
        assertEquals("00秒", C.formatRemaining(-1))
        assertEquals("00秒", C.formatRemaining(0))
        assertEquals("08秒", C.formatRemaining(8_000))
        assertEquals("42分15秒", C.formatRemaining(2_535_000))
        assertEquals("1小时05分12秒", C.formatRemaining(3_912_000))
    }

    @Test fun parsesHmsAndFullWidthColon() {
        assertEquals(ParsedHms(7, 5, 0), C.parseHms(" 7:05 "))
        assertEquals(ParsedHms(23, 59, 58), C.parseHms("23：59：58"))
        assertEquals(ParsedHms(0, 0, 9), C.parseHms("00:00:09"))
        listOf("", "7", "7:5:2:1", "24:00", "12:60", "12:00:60", "１２:00", "1a:00").forEach {
            assertEquals("$it should be invalid", null, C.parseHms(it))
        }
    }

    @Test fun parsesTimeToNextEpoch() {
        val now = ms("2025-01-01T12:00:00Z")
        assertEquals(ms("2025-01-01T12:00:01Z"), C.parseTimeToNextEpochMs("12:00:01", now, zone))
        assertEquals(ms("2025-01-02T12:00:00Z"), C.parseTimeToNextEpochMs("12:00", now, zone))
        assertEquals(null, C.parseTimeToNextEpochMs("24:00", now, zone))
    }
}
