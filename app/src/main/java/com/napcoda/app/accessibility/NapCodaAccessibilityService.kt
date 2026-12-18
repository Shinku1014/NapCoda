package com.napcoda.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

class NapCodaAccessibilityService : AccessibilityService() {
    companion object {
        private const val TAG = "NapCoda"
        private const val NETEASE_PACKAGE = "com.netease.cloudmusic"

        @Volatile
        var instance: NapCodaAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Accessibility service connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        Log.i(TAG, "Accessibility service unbound")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {
        Log.i(TAG, "Accessibility service interrupted")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    /** Returns only NetEase roots, even when NapCoda's overlay owns the active window. */
    fun findNetEaseRoots(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        fun addIfNetEase(root: AccessibilityNodeInfo?) {
            if (root?.packageName?.toString() != NETEASE_PACKAGE) return
            // AccessibilityNodeInfo equality is backed by the platform node identity.
            if (roots.none { it == root }) roots += root
        }

        // AccessibilityService.windows is supplied in z-order. Retain that order so
        // the highest NetEase window is inspected first, while ignoring our own overlay.
        runCatching { windows }.getOrNull()?.forEach { window ->
            runCatching { window.root }.getOrNull()?.let(::addIfNetEase)
        }
        // The active root is useful on devices where it is omitted from windows.
        runCatching { rootInActiveWindow }.getOrNull()?.let(::addIfNetEase)
        return roots
    }

    suspend fun clickNodeOrCenter(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
        }

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false
        return dispatchTap(bounds.exactCenterX(), bounds.exactCenterY())
    }

    suspend fun dispatchTap(x: Float, y: Float, durationMs: Long = 60L): Boolean =
        dispatchGesturePath(x, y, x, y, durationMs)

    suspend fun dispatchSlowSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L,
    ): Boolean = dispatchGesturePath(startX, startY, endX, endY, durationMs)

    private suspend fun dispatchGesturePath(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
    ): Boolean = withTimeout(3_000L) {
        suspendCancellableCoroutine { continuation ->
            val resumed = AtomicBoolean(false)
            val callback = object : GestureResultCallback() {
                private fun complete(result: Boolean) {
                    if (!resumed.compareAndSet(false, true)) return
                    continuation.resume(result)
                }

                override fun onCompleted(gestureDescription: GestureDescription?) {
                    complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    complete(false)
                }
            }
            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(endX, endY)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(1L)))
                .build()
            val accepted = runCatching {
                dispatchGesture(gesture, callback, Handler(Looper.getMainLooper()))
            }.getOrDefault(false)
            if (!accepted) callback.onCancelled(null)
        }
    }
}
