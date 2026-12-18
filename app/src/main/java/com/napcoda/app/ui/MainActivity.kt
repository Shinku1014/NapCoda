package com.napcoda.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.NumberPicker
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.napcoda.app.data.NapPrefs
import com.napcoda.app.data.TargetTimeCalculator
import com.napcoda.app.databinding.ActivityMainBinding
import com.napcoda.app.engine.NapSessionController
import com.napcoda.app.overlay.OverlayService
import com.napcoda.app.util.PermissionChecker

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        openOverlayAfterNotificationCheck()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupPicker(binding.hourPicker, 23)
        setupPicker(binding.minutePicker, 59)
        setupPicker(binding.secondPicker, 59)
        NapPrefs.loadTargetTime(this).let {
            binding.hourPicker.value = it.hour
            binding.minutePicker.value = it.minute
            binding.secondPicker.value = it.second
            NapSessionController.initializeTarget(TargetTimeCalculator.computeNextTargetEpochMs(System.currentTimeMillis(), it.hour, it.minute, it.second))
        }
        binding.saveTimeButton.setOnClickListener {
            val hour = binding.hourPicker.value
            val minute = binding.minutePicker.value
            val second = binding.secondPicker.value
            NapPrefs.saveTargetTime(this, hour, minute, second)
            NapSessionController.initializeTarget(TargetTimeCalculator.computeNextTargetEpochMs(System.currentTimeMillis(), hour, minute, second))
            if (Build.VERSION.SDK_INT >= 24) android.service.quicksettings.TileService.requestListeningState(this, android.content.ComponentName(this, com.napcoda.app.tile.NapCodaTileService::class.java))
            Toast.makeText(this, "默认目标时间已保存", Toast.LENGTH_SHORT).show()
        }
        binding.openOverlayButton.setOnClickListener { openOverlay() }
        binding.overlayPermissionButton.setOnClickListener { startActivity(PermissionChecker.overlayIntent(this)) }
        binding.listenerPermissionButton.setOnClickListener { startActivity(PermissionChecker.notificationListenerIntent(this)) }
        binding.accessibilityPermissionButton.setOnClickListener { startActivity(PermissionChecker.accessibilityIntent(this)) }
        binding.appDetailsButton.setOnClickListener { startActivity(PermissionChecker.appDetailsIntent(this)) }
    }

    private fun setupPicker(picker: NumberPicker, max: Int) {
        picker.minValue = 0
        picker.maxValue = max
        picker.setFormatter { value -> "%02d".format(value) }
        picker.wrapSelectorWheel = true
    }

    private fun openOverlay() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        openOverlayAfterNotificationCheck()
    }

    private fun openOverlayAfterNotificationCheck() {
        if (!PermissionChecker.hasOverlayPermission(this)) {
            launchSafely(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), Intent(Settings.ACTION_SETTINGS))
            Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_LONG).show()
            return
        }
        OverlayService.start(this)
    }

    private fun launchSafely(primary: Intent, fallback: Intent) {
        try { startActivity(if (primary.resolveActivity(packageManager) != null) primary else fallback) }
        catch (_: Exception) { startActivity(fallback) }
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        binding.overlayStatus.text = "悬浮窗权限：${status(PermissionChecker.hasOverlayPermission(this))}"
        binding.listenerStatus.text = "通知使用权：${status(PermissionChecker.hasNotificationListenerPermission(this))}"
        binding.accessibilityStatus.text = "无障碍服务：${status(PermissionChecker.hasAccessibilityPermission(this))}"
        binding.batteryStatus.text = "省电策略：${if (PermissionChecker.isIgnoringBatteryOptimizations(this)) "已忽略优化" else "请设为无限制"}。小米设备请开启“后台弹出界面”。"
    }

    private fun status(enabled: Boolean) = if (enabled) "已开启" else "未开启"

}
