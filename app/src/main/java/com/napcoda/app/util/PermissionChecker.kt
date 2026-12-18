package com.napcoda.app.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.napcoda.app.accessibility.NapCodaAccessibilityService
import com.napcoda.app.media.NapCodaNotificationListenerService

object PermissionChecker {
    fun hasOverlayPermission(context: Context) = Settings.canDrawOverlays(context)
    private fun containsComponent(value: String?, component: ComponentName): Boolean = value?.split(':')?.any { it.equals(component.flattenToString(), true) || it.equals(component.flattenToShortString(), true) } == true
    fun hasNotificationListenerPermission(context: Context): Boolean = containsComponent(Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners"), ComponentName(context, NapCodaNotificationListenerService::class.java)) || NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    fun hasAccessibilityPermission(context: Context): Boolean = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1 && containsComponent(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), ComponentName(context, NapCodaAccessibilityService::class.java))
    fun isIgnoringBatteryOptimizations(context: Context) = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)
    private fun safe(context: Context, intent: Intent): Intent = if (intent.resolveActivity(context.packageManager) != null) intent else Intent(Settings.ACTION_SETTINGS)
    fun overlayIntent(context: Context): Intent = safe(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    fun notificationListenerIntent(context: Context): Intent = safe(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    fun accessibilityIntent(context: Context): Intent = safe(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun appDetailsIntent(context: Context): Intent = safe(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
}
