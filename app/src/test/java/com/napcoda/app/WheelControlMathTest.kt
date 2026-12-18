package com.napcoda.app

import com.napcoda.app.accessibility.HOURS_COL
import com.napcoda.app.accessibility.MINUTES_COL
import com.napcoda.app.accessibility.TextNodeSnapshot
import com.napcoda.app.accessibility.computeSwipeEndY
import com.napcoda.app.accessibility.computeWheelSwipeStep
import com.napcoda.app.accessibility.findSelectedWheelValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WheelControlMathTest {
    @Test fun selectsNearestNumericNodeInsideSpecifiedColumn() {
        val nodes = listOf(
            TextNodeSnapshot("47", 562, 1600, 947, 1696),
            TextNodeSnapshot(" 49 ", 562, 1705, 947, 1801),
            TextNodeSnapshot("50", 562, 1801, 947, 1897),
            TextNodeSnapshot("7", 116, 1705, 501, 1801),
            TextNodeSnapshot("x", 562, 1705, 947, 1801)
        )
        assertEquals(49, findSelectedWheelValue(nodes, MINUTES_COL))
        assertEquals(7, findSelectedWheelValue(nodes, HOURS_COL))
    }

    @Test fun rejectsNodesOutsideSelectedBandOrUnparseableValues() {
        val nodes = listOf(
            TextNodeSnapshot("999999999999999999999", 562, 1705, 947, 1801),
            TextNodeSnapshot("12x", 562, 1705, 947, 1801),
            TextNodeSnapshot("12", 562, 1900, 947, 1996),
            TextNodeSnapshot("13", 100, 1705, 400, 1801)
        )
        assertNull(findSelectedWheelValue(nodes, MINUTES_COL))
    }

    @Test fun clampsStepAndPreservesDirection() {
        assertEquals(5, computeWheelSwipeStep(2, 12))
        assertEquals(-5, computeWheelSwipeStep(12, 2))
        assertEquals(0, computeWheelSwipeStep(5, 5))
        assertEquals(-2, computeWheelSwipeStep(5, 3))
    }

    @Test fun computesSwipeDirectionAndClampsScreenY() {
        assertEquals(1480f, computeSwipeEndY(1753f, 5, 96f))
        assertEquals(2020f, computeSwipeEndY(1753f, -5, 96f))
        assertEquals(1480f, computeSwipeEndY(1753f, 10, 96f))
        assertEquals(2020f, computeSwipeEndY(1753f, -10, 96f))
    }
}
