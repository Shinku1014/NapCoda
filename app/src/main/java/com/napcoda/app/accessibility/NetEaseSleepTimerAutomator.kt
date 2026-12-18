package com.napcoda.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** Configures NetEase's native sleep timer before NapCoda performs its final seek. */
object NetEaseSleepTimerAutomator {
    private const val MORE_ID = "com.netease.cloudmusic:id/moreBtnNew1"
    private const val MAX_HOUR_SWIPES = 15
    private const val MAX_MINUTE_SWIPES = 20

    suspend fun configureSleepTimer(timerMin: Int, log: (String) -> Unit) {
        require(timerMin >= 1) { "睡眠定时至少需要 1 分钟" }
        val service = NapCodaAccessibilityService.instance ?: error("无障碍服务未连接")
        val targetHour = (timerMin / 60).coerceAtLeast(0)
        val targetMinute = (timerMin % 60).coerceAtLeast(0)

        coroutineContext.ensureActive()
        val more = awaitNode(service, 3_000L) {
            it.viewIdResourceName == MORE_ID || it.contentDescription?.toString() == "更多菜单"
        }
        check(service.clickNodeOrCenter(more)) { "无法点击网易云更多菜单" }
        log("SLEEP_TIMER click=更多菜单")

        coroutineContext.ensureActive()
        val sleepTimer = awaitNode(service, 3_000L) { it.text?.toString() == "定时关闭" }
        check(service.clickNodeOrCenter(sleepTimer)) { "无法打开网易云定时关闭" }
        log("SLEEP_TIMER click=定时关闭")

        coroutineContext.ensureActive()
        log("SLEEP_TIMER songEnd=keep_user_setting")

        coroutineContext.ensureActive()
        val custom = awaitNode(service, 3_000L) { it.text?.toString() == "自定义" }
        check(service.clickNodeOrCenter(custom)) { "无法打开自定义定时" }
        log("SLEEP_TIMER click=自定义")
        delay(200L)

        coroutineContext.ensureActive()
        adjustWheel(service, HOURS_COL, targetHour, MAX_HOUR_SWIPES, log)
        coroutineContext.ensureActive()
        adjustWheel(service, MINUTES_COL, targetMinute, MAX_MINUTE_SWIPES, log)

        coroutineContext.ensureActive()
        val confirm = awaitNode(service, 3_000L) { it.text?.toString() == "确定" }
        check(service.clickNodeOrCenter(confirm)) { "无法确认自定义定时" }
        log("SLEEP_TIMER click=确定 timerMin=$timerMin")

        // On the probed NetEase build, this confirms the wheel dialog and returns
        // to the sleep timer sheet; the sheet's countdown starts immediately.
        delay(300L)
        coroutineContext.ensureActive()
        val player = awaitPlayer(service, 3_000L)
        if (!player) {
            for (attempt in 0 until 2) {
                coroutineContext.ensureActive()
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                delay(250L)
                if (isPlayerVisible(service)) break
            }
        }
        check(isPlayerVisible(service)) { "确认定时后未能返回网易云 PlayerActivity" }
        log("SLEEP_TIMER returned=PlayerActivity")
    }

    private suspend fun adjustWheel(
        service: NapCodaAccessibilityService,
        column: WheelColumnSpec,
        target: Int,
        maxIterations: Int,
        log: (String) -> Unit,
    ) {
        repeat(maxIterations) {
            coroutineContext.ensureActive()
            val currentNodes = snapshotTextNodes(service)
            val current = findSelectedWheelValue(currentNodes, column)
                ?: error("无法读取${column.name}滚轮当前值")
            val step = computeWheelSwipeStep(current, target)
            log("SLEEP_TIMER wheel=${column.name} cur=$current target=$target step=$step")
            if (step == 0) return
            val endY = computeSwipeEndY(column.selectedCenterY, step, column.rowHeightPx)
            check(service.dispatchSlowSwipe(column.centerX, column.selectedCenterY, column.centerX, endY, 320L)) {
                "${column.name}滚轮滑动被取消"
            }
            delay(220L)
        }
        val current = findSelectedWheelValue(snapshotTextNodes(service), column)
        check(current == target) { "${column.name}滚轮未收敛：current=$current target=$target" }
    }

    private suspend fun awaitPlayer(service: NapCodaAccessibilityService, timeoutMs: Long): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            coroutineContext.ensureActive()
            if (isPlayerVisible(service)) return true
            delay(100L)
        }
        return false
    }

    private fun isPlayerVisible(service: NapCodaAccessibilityService): Boolean =
        findNodeInRoots(service) {
            it.viewIdResourceName == MORE_ID || it.contentDescription?.toString() == "更多菜单"
        } != null

    private suspend fun awaitNode(
        service: NapCodaAccessibilityService,
        timeoutMs: Long,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            coroutineContext.ensureActive()
            findNodeInRoots(service, predicate)?.let { return it }
            delay(100L)
        }
        error("等待网易云界面节点超时")
    }

    private fun findNodeInRoots(
        service: NapCodaAccessibilityService,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? = service.findNetEaseRoots().firstNotNullOfOrNull { root -> findNode(root, predicate) }

    private fun findNode(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (predicate(node)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            findNode(child, predicate)?.let { return it }
        }
        return null
    }

    private fun snapshotTextNodes(service: NapCodaAccessibilityService): List<TextNodeSnapshot> {
        val result = mutableListOf<TextNodeSnapshot>()
        fun visit(node: AccessibilityNodeInfo) {
            val text = node.text?.toString()
            if (!text.isNullOrBlank()) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty) result += TextNodeSnapshot(text, rect.left, rect.top, rect.right, rect.bottom)
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        service.findNetEaseRoots().forEach(::visit)
        return result
    }
}
