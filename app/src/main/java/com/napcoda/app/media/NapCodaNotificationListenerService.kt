package com.napcoda.app.media
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.util.Log

class NapCodaNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        Log.i("NapCoda", "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        isConnected = false
        super.onListenerDisconnected()
        Log.i("NapCoda", "Notification listener disconnected")
    }

    companion object {
        @Volatile var isConnected: Boolean = false
            private set

        fun componentName(context: Context) = ComponentName(context, NapCodaNotificationListenerService::class.java)
    }
}
