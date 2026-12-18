package com.napcoda.app.engine

import android.content.Context
import android.util.Log
import com.napcoda.app.data.TargetTimeCalculator
import com.napcoda.app.accessibility.NapCodaAccessibilityService
import com.napcoda.app.accessibility.NetEaseSleepTimerAutomator
import com.napcoda.app.media.NetEaseMediaBridge
import com.napcoda.app.media.SkipDirection
import com.napcoda.app.util.PermissionChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class SessionUiState(val isRunning: Boolean = false, val targetEpochMs: Long = 0L, val logs: List<String> = emptyList())

object NapSessionController {
    private const val MAX_LOG_LINES = 30
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableState = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = mutableState.asStateFlow()
    private var runJob: Job? = null

    @Volatile var sleepTimerHook: (suspend (timerMin: Int, endDurationMs: Long) -> Unit)? = null

    fun initializeTarget(targetEpochMs: Long) {
        synchronized(lock) {
            if (!mutableState.value.isRunning && mutableState.value.targetEpochMs == 0L) {
                mutableState.value = mutableState.value.copy(targetEpochMs = targetEpochMs)
            }
        }
    }

    fun setTargetEpochMs(epochMs: Long) {
        synchronized(lock) {
            if (mutableState.value.isRunning) return
            mutableState.value = mutableState.value.copy(targetEpochMs = epochMs)
            appendLogLocked("目标时间：${TargetTimeCalculator.formatHms(epochMs)}")
        }
    }

    fun startSession(context: Context) {
        synchronized(lock) {
            if (mutableState.value.isRunning) return
            val target = mutableState.value.targetEpochMs
            val now = System.currentTimeMillis()
            if (target <= now + 5_000L) {
                appendLogLocked("无法开始：目标时间需晚于当前时间至少 5 秒")
                return
            }
            val appContext = context.applicationContext
            if (!PermissionChecker.hasNotificationListenerPermission(appContext)) {
                appendLogLocked("无法开始：请先开启通知使用权")
                return
            }
            val hook = sleepTimerHook
            if (hook == null && !PermissionChecker.hasAccessibilityPermission(appContext)) {
                appendLogLocked("无法开始：请先开启 NapCoda 无障碍服务")
                return
            }
            if (hook == null && NapCodaAccessibilityService.instance == null) {
                appendLogLocked("无法开始：NapCoda 无障碍服务尚未连接，请重新开启无障碍服务")
                return
            }
            mutableState.value = mutableState.value.copy(isRunning = true)
            appendLogLocked("开始执行，目标 ${TargetTimeCalculator.formatHms(target)}，剩余 ${TargetTimeCalculator.formatRemaining(target - now)}")
            runJob = scope.launch {
                try {
                    appendLog("STAGE INIT")
                    val controller = NetEaseMediaBridge.findNetEaseController(appContext)
                        ?: error("未找到网易云音乐 MediaSession")
                    val endTrack = NetEaseMediaBridge.readCurrentTrack(controller)
                        ?: error("无法读取网易云当前曲目元数据")
                    appendLog("已绑定网易云 MediaSession：${endTrack.title} / ${endTrack.durationMs}ms")

                    var accumulatedMs = endTrack.durationMs
                    var currentTrack = endTrack
                    var steps = 0
                    appendLog("STAGE SCAN_BACKWARD")
                    while (accumulatedMs < target - System.currentTimeMillis()) {
                        check(steps < 80) { "向前扫描超过 80 首，已停止以防止循环播放死循环" }
                        val nextTrack = NetEaseMediaBridge.skipAndAwaitTrack(
                            controller, SkipDirection.PREVIOUS, currentTrack
                        )
                        accumulatedMs += nextTrack.durationMs
                        currentTrack = nextTrack
                        steps++
                        appendLog("SCAN_BACKWARD step=$steps title=${nextTrack.title} duration=${nextTrack.durationMs} accumulated=$accumulatedMs")
                    }

                    val remainingMs = target - System.currentTimeMillis()
                    val timerMin = TimingMath.computeTimerMinutes(remainingMs, endTrack.durationMs)
                    appendLog("SLEEP_TIMER timerMin=$timerMin targetHour=${timerMin / 60} targetMinute=${timerMin % 60}")
                    appendLog("STAGE SET_SLEEP_TIMER")
                    if (hook != null) hook(timerMin, endTrack.durationMs)
                    else NetEaseSleepTimerAutomator.configureSleepTimer(timerMin, ::appendLog)

                    appendLog("STAGE FINAL_SEEK_AND_PLAY")
                    val finalRemainingMs = target - System.currentTimeMillis()
                    val decision = TimingMath.computeFinalSeek(accumulatedMs, finalRemainingMs, currentTrack.durationMs)
                    var seekPosMs = decision.seekPosMs
                    if (decision.needSkipNext) {
                        val following = NetEaseMediaBridge.skipAndAwaitTrack(controller, SkipDirection.NEXT, currentTrack)
                        currentTrack = following
                        seekPosMs = (accumulatedMs - decision.overflowDeltaMs - (target - System.currentTimeMillis())).coerceAtLeast(0L)
                    }
                    val actualPosMs = NetEaseMediaBridge.ensurePlayingAndSeek(controller, seekPosMs)
                    appendLog("FINAL_SEEK_AND_PLAY expectedSeekMs=$seekPosMs actualPosMs=$actualPosMs driftMs=${if (actualPosMs >= 0L) actualPosMs - seekPosMs else -1L} state=STATE_PLAYING")
                } catch (cancelled: CancellationException) {
                    appendLog("会话已取消")
                    throw cancelled
                } catch (failure: Exception) {
                    appendLog("会话失败：${failure.message ?: failure.javaClass.simpleName}")
                } finally {
                    withContext(NonCancellable) {
                        synchronized(lock) {
                            mutableState.value = mutableState.value.copy(isRunning = false)
                            runJob = null
                        }
                    }
                }
            }
        }
    }

    fun abort() {
        synchronized(lock) {
            runJob?.cancel()
            if (mutableState.value.isRunning) appendLogLocked("正在中止")
        }
    }

    fun log(message: String) = synchronized(lock) { appendLogLocked(message) }
    private fun appendLog(message: String) = log(message)
    private fun appendLogLocked(message: String) {
        val timestamp = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.now())
        mutableState.value = mutableState.value.copy(logs = (mutableState.value.logs + "$timestamp $message").takeLast(MAX_LOG_LINES))
        Log.i("NapCoda", message)
    }
}
