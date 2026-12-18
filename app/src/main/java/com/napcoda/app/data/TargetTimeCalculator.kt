package com.napcoda.app.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ParsedHms(val hour: Int, val minute: Int, val second: Int)

object TargetTimeCalculator {
    private val HMS_PATTERN = Regex("^([0-9]{1,2}):([0-9]{1,2})(?::([0-9]{1,2}))?$")

    fun parseHms(input: String): ParsedHms? {
        val match = HMS_PATTERN.matchEntire(input.trim().replace('：', ':')) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val second = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return ParsedHms(hour, minute, second)
    }

    fun parseTimeToNextEpochMs(input: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val parsed = parseHms(input) ?: return null
        return computeNextTargetEpochMs(nowMs, parsed.hour, parsed.minute, parsed.second, zone)
    }

    fun computeNextTargetEpochMs(nowMs: Long, hour: Int, minute: Int, second: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        var target = now.toLocalDate().atTime(hour, minute, second).atZone(zone)
        if (target.toInstant().toEpochMilli() <= nowMs) target = now.toLocalDate().plusDays(1).atTime(hour, minute, second).atZone(zone)
        return target.toInstant().toEpochMilli()
    }
    fun adjustTargetEpochMs(currentTargetMs: Long, deltaMinutes: Int, nowMs: Long): Long =
        (currentTargetMs + deltaMinutes * 60_000L).coerceAtLeast(nowMs + 60_000L)
    fun formatHms(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT).format(Instant.ofEpochMilli(epochMs).atZone(zone))
    fun formatRemaining(remainingMs: Long): String {
        if (remainingMs <= 0) return "00秒"
        val seconds = remainingMs / 1000
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return when { h > 0 -> String.format(Locale.ROOT, "%d小时%02d分%02d秒", h, m, s); m > 0 -> String.format(Locale.ROOT, "%d分%02d秒", m, s); else -> String.format(Locale.ROOT, "%02d秒", s) }
    }
}
