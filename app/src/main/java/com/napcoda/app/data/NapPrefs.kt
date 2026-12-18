package com.napcoda.app.data

import android.content.Context

object NapPrefs {
    data class TargetTime(val hour: Int, val minute: Int, val second: Int)
    fun loadTargetTime(context: Context): TargetTime {
        val p = context.getSharedPreferences("napcoda_prefs", Context.MODE_PRIVATE)
        return TargetTime(p.getInt("hour", 13).coerceIn(0, 23), p.getInt("minute", 0).coerceIn(0, 59), p.getInt("second", 15).coerceIn(0, 59))
    }
    fun saveTargetTime(context: Context, hour: Int, minute: Int, second: Int) {
        context.getSharedPreferences("napcoda_prefs", Context.MODE_PRIVATE).edit()
            .putInt("hour", hour.coerceIn(0, 23)).putInt("minute", minute.coerceIn(0, 59))
            .putInt("second", second.coerceIn(0, 59)).apply()
    }
}
