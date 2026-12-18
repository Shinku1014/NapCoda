package com.napcoda.app.accessibility

import kotlin.math.abs

data class WheelColumnSpec(
    val name: String,
    val minX: Int,
    val maxX: Int,
    val centerX: Float,
    val selectedCenterY: Float,
    val rowHeightPx: Float
)

data class TextNodeSnapshot(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

val HOURS_COL = WheelColumnSpec("hour", 116, 501, 308.5f, 1753f, 96f)
val MINUTES_COL = WheelColumnSpec("minute", 562, 947, 754.5f, 1753f, 96f)

fun findSelectedWheelValue(nodes: List<TextNodeSnapshot>, column: WheelColumnSpec): Int? =
    nodes.asSequence()
        .mapNotNull { node ->
            val text = node.text.trim()
            if (text.isEmpty() || !text.all { it in '0'..'9' }) return@mapNotNull null
            val value = text.toIntOrNull() ?: return@mapNotNull null
            if (node.centerX !in column.minX.toFloat()..column.maxX.toFloat()) return@mapNotNull null
            if (abs(node.centerY - column.selectedCenterY) > column.rowHeightPx * 1.5f) return@mapNotNull null
            node to value
        }
        .minByOrNull { (node, _) -> abs(node.centerY - column.selectedCenterY) }
        ?.second

fun computeWheelSwipeStep(current: Int, target: Int, maxStep: Int = 5): Int {
    require(maxStep >= 0) { "maxStep must be non-negative" }
    return (target - current).coerceIn(-maxStep, maxStep)
}

fun computeSwipeEndY(
    startY: Float,
    step: Int,
    rowHeightPx: Float,
    minY: Float = 1480f,
    maxY: Float = 2020f
): Float {
    require(minY <= maxY) { "minY must not exceed maxY" }
    return (startY - step * rowHeightPx).coerceIn(minY, maxY)
}
