package com.napcoda.app.tile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.napcoda.app.data.NapPrefs
import com.napcoda.app.data.TargetTimeCalculator
import com.napcoda.app.overlay.OverlayService
import com.napcoda.app.ui.OverlayLaunchActivity

class NapCodaTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.state = if (OverlayService.isRunning) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) tile.subtitle = NapPrefs.loadTargetTime(this).let { TargetTimeCalculator.formatHms(System.currentTimeMillis().let { now -> TargetTimeCalculator.computeNextTargetEpochMs(now, it.hour, it.minute, it.second) }) }
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, OverlayLaunchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
