package com.napcoda.app.media

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellableContinuation
import kotlin.coroutines.resume
import java.util.concurrent.atomic.AtomicBoolean

data class TrackInfo(val title: String, val artist: String, val durationMs: Long)
enum class SkipDirection { PREVIOUS, NEXT }

object NetEaseMediaBridge {
    private const val NETEASE_PACKAGE = "com.netease.cloudmusic"

    fun findNetEaseController(context: Context): MediaController? {
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val listeners = listOf(NapCodaNotificationListenerService.componentName(context))
        return manager.getActiveSessions(listeners.first()).firstOrNull { it.packageName == NETEASE_PACKAGE }
    }

    fun readCurrentTrack(controller: MediaController): TrackInfo? = controller.metadata?.let(::toTrackInfo)

    private fun toTrackInfo(metadata: MediaMetadata): TrackInfo? {
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        return if (title.isNotBlank() && duration > 0L) TrackInfo(title, artist, duration) else null
    }

    suspend fun skipAndAwaitTrack(
        controller: MediaController,
        direction: SkipDirection,
        previousTrack: TrackInfo,
        timeoutMs: Long = 4_500L
    ): TrackInfo = withTimeout(timeoutMs) {
        val completed = AtomicBoolean(false)
        lateinit var continuationRef: CancellableContinuation<TrackInfo>
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                val changed = metadata?.let(::toTrackInfo) ?: return
                if ((changed.title != previousTrack.title || changed.artist != previousTrack.artist) &&
                    completed.compareAndSet(false, true)
                ) {
                    continuationRef.resume(changed)
                }
            }
        }
        try {
            suspendCancellableCoroutine { continuation ->
                continuationRef = continuation
                continuation.invokeOnCancellation { completed.compareAndSet(false, true) }
                try {
                    controller.registerCallback(callback, Handler(Looper.getMainLooper()))
                    when (direction) {
                        SkipDirection.PREVIOUS -> controller.transportControls.skipToPrevious()
                        SkipDirection.NEXT -> controller.transportControls.skipToNext()
                    }
                } catch (error: Exception) {
                    if (completed.compareAndSet(false, true)) {
                        continuation.resumeWith(Result.failure(error))
                    }
                }
            }
        } finally {
            completed.set(true)
            controller.unregisterCallback(callback)
        }
    }

    suspend fun ensurePlayingAndSeek(controller: MediaController, targetPosMs: Long, waitPlayTimeoutMs: Long = 2_500L): Long {
        if (controller.playbackState?.state != PlaybackState.STATE_PLAYING) {
            withTimeout(waitPlayTimeoutMs) {
                val completed = AtomicBoolean(false)
                lateinit var continuationRef: CancellableContinuation<Unit>
                val callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        if (state?.state == PlaybackState.STATE_PLAYING &&
                            completed.compareAndSet(false, true)
                        ) {
                            continuationRef.resume(Unit)
                        }
                    }
                }
                try {
                    suspendCancellableCoroutine { continuation ->
                        continuationRef = continuation
                        continuation.invokeOnCancellation { completed.compareAndSet(false, true) }
                        try {
                            controller.registerCallback(callback, Handler(Looper.getMainLooper()))
                            controller.transportControls.play()
                            if (controller.playbackState?.state == PlaybackState.STATE_PLAYING &&
                                completed.compareAndSet(false, true)
                            ) {
                                continuation.resume(Unit)
                            }
                        } catch (error: Exception) {
                            if (completed.compareAndSet(false, true)) {
                                continuation.resumeWith(Result.failure(error))
                            }
                        }
                    }
                } finally {
                    completed.set(true)
                    controller.unregisterCallback(callback)
                }
            }
            delay(150L)
        }
        controller.transportControls.seekTo(targetPosMs)
        delay(250L)
        val actual = controller.playbackState?.position ?: -1L
        Log.i("NapCoda", "seekTo requested=$targetPosMs actual=$actual")
        return actual
    }
}
