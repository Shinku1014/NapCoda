package com.napcoda.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.content.pm.ServiceInfo
import com.napcoda.app.R
import com.napcoda.app.data.NapPrefs
import com.napcoda.app.data.TargetTimeCalculator
import com.napcoda.app.databinding.LayoutOverlayBinding
import com.napcoda.app.engine.NapSessionController
import com.napcoda.app.tile.NapCodaTileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class OverlayService : Service() {
    companion object {
        const val ACTION_START = "com.napcoda.app.overlay.START"
        const val ACTION_STOP = "com.napcoda.app.overlay.STOP"
        const val EXTRA_TARGET_OFFSET_SECONDS = "com.napcoda.app.extra.TARGET_OFFSET_SECONDS"
        const val EXTRA_AUTO_START = "com.napcoda.app.extra.AUTO_START"
        private const val CHANNEL_ID = "napcoda_overlay"
        private const val NOTIFICATION_ID = 4101

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java).setAction(ACTION_START))
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var binding: LayoutOverlayBinding? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var ticker: Job? = null
    private var stateCollector: Job? = null
    private var viewAttached = false
    private var isEditingTarget = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForegroundCompat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            else -> {
                startForegroundCompat()
                if (NapSessionController.state.value.targetEpochMs == 0L) {
                    val saved = NapPrefs.loadTargetTime(this)
                    NapSessionController.initializeTarget(TargetTimeCalculator.computeNextTargetEpochMs(System.currentTimeMillis(), saved.hour, saved.minute, saved.second))
                }
                val offsetSeconds = intent?.getIntExtra(EXTRA_TARGET_OFFSET_SECONDS, 0) ?: 0
                if (offsetSeconds > 0) NapSessionController.setTargetEpochMs(System.currentTimeMillis() + offsetSeconds * 1_000L)
                showOverlay()
                isRunning = viewAttached
                updateTile()
                if (intent?.getBooleanExtra(EXTRA_AUTO_START, false) == true) {
                    binding?.root?.post { NapSessionController.startSession(this) }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "NapCoda 悬浮窗", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("悬浮控制器正在运行")
            .setOngoing(true)
            .addAction(0, "关闭", stopIntent)
            .build()
    }

    private fun showOverlay() {
        if (viewAttached) return
        val window = windowManager ?: return
        val viewBinding = LayoutOverlayBinding.inflate(LayoutInflater.from(ContextThemeWrapper(this, R.style.Theme_NapCoda)))
        binding = viewBinding
        val params = WindowManager.LayoutParams(
            (216 * resources.displayMetrics.density + 0.5f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 120; softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN }
        layoutParams = params

        viewBinding.closeOverlayButton.setOnClickListener { stopSelf() }
        viewBinding.overlayTargetInput.setOnTouchListener { input, event ->
            if (event.action == MotionEvent.ACTION_UP && !isEditingTarget && !NapSessionController.state.value.isRunning) {
                enterTargetEditMode(input)
                true
            } else false
        }
        viewBinding.overlayTargetInput.setOnEditorActionListener { input, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_DONE || (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP)) {
                exitTargetEditMode(commit = true)
                true
            } else false
        }
        viewBinding.root.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && isEditingTarget) {
                exitTargetEditMode(commit = true)
                true
            } else false
        }
        viewBinding.startSessionButton.setOnClickListener {
            if (isEditingTarget) exitTargetEditMode(commit = true)
            NapSessionController.startSession(this)
        }
        viewBinding.abortSessionButton.setOnClickListener { NapSessionController.abort() }
        viewBinding.overlayDragHandle.setOnTouchListener(DragListener(window, viewBinding.root, params))

        try {
            window.addView(viewBinding.root, params)
            viewAttached = true
        } catch (_: WindowManager.BadTokenException) {
            binding = null
            stopSelf()
            return
        } catch (_: SecurityException) {
            binding = null
            stopSelf()
            return
        }

        stateCollector = serviceScope.launch {
            NapSessionController.state.collectLatest { state -> renderState(state.targetEpochMs, state.isRunning, state.logs) }
        }
        ticker = serviceScope.launch {
            while (isActive) {
                val target = NapSessionController.state.value.targetEpochMs
                val remaining = target - System.currentTimeMillis()
                binding?.overlayRemainingText?.text = "剩余 ${TargetTimeCalculator.formatRemaining(remaining)}"
                delay(1_000L)
            }
        }
    }

    private fun renderState(target: Long, running: Boolean, logs: List<String>) {
        val b = binding ?: return
        b.startSessionButton.isEnabled = !running
        b.abortSessionButton.isEnabled = running
        b.overlayTargetInput.isEnabled = !running
        if (!isEditingTarget) b.overlayTargetInput.setText(if (target == 0L) "--:--:--" else TargetTimeCalculator.formatHms(target))
        b.overlayLogText.text = logs.joinToString("\n").ifEmpty { "准备就绪" }
        b.overlayLogScroll.post { b.overlayLogScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun enterTargetEditMode(input: View) {
        val b = binding ?: return
        if (isEditingTarget || NapSessionController.state.value.isRunning) return
        val params = layoutParams ?: return
        isEditingTarget = true
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        try { windowManager?.updateViewLayout(b.root, params) } catch (_: IllegalArgumentException) { }
        b.overlayTargetInput.post {
            b.overlayTargetInput.requestFocus()
            b.overlayTargetInput.selectAll()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(b.overlayTargetInput, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun exitTargetEditMode(commit: Boolean) {
        val b = binding ?: return
        if (!isEditingTarget) return
        if (commit) {
            val parsed = TargetTimeCalculator.parseTimeToNextEpochMs(b.overlayTargetInput.text.toString(), System.currentTimeMillis())
            if (parsed != null) {
                NapSessionController.setTargetEpochMs(parsed)
            } else {
                NapSessionController.log("时间格式无效，请用 HH:mm 或 HH:mm:ss")
                val target = NapSessionController.state.value.targetEpochMs
                b.overlayTargetInput.setText(if (target == 0L) "--:--:--" else TargetTimeCalculator.formatHms(target))
            }
        }
        isEditingTarget = false
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(b.overlayTargetInput.windowToken, 0)
        b.overlayTargetInput.clearFocus()
        layoutParams?.let { params ->
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            try { windowManager?.updateViewLayout(b.root, params) } catch (_: IllegalArgumentException) { }
        }
        val target = NapSessionController.state.value.targetEpochMs
        b.overlayTargetInput.setText(if (target == 0L) "--:--:--" else TargetTimeCalculator.formatHms(target))
    }

    private fun updateTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { android.service.quicksettings.TileService.requestListeningState(this, android.content.ComponentName(this, NapCodaTileService::class.java)) }
            catch (_: Exception) { /* Tile refresh is best effort. */ }
        }
    }

    override fun onDestroy() {
        if (isEditingTarget) exitTargetEditMode(commit = true)
        isRunning = false
        updateTile()
        NapSessionController.abort()
        ticker?.cancel()
        stateCollector?.cancel()
        binding?.root?.let { root ->
            if (viewAttached) try { windowManager?.removeView(root) } catch (_: IllegalArgumentException) { }
        }
        viewAttached = false
        binding = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private class DragListener(
        private val windowManager: WindowManager,
        private val view: View,
        private val params: WindowManager.LayoutParams
    ) : View.OnTouchListener {
        private var initialX = 0
        private var initialY = 0
        private var downX = 0f
        private var downY = 0f

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - downX).toInt()
                    params.y = initialY + (event.rawY - downY).toInt()
                    try { windowManager.updateViewLayout(view, params) } catch (_: IllegalArgumentException) { }
                    return true
                }
            }
            return false
        }
    }
}
